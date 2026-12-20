import test from 'node:test'
import assert from 'node:assert/strict'
import { DatabaseSync } from 'node:sqlite'
import { readFileSync } from 'node:fs'
import { generateKeyPairSync, verify } from 'node:crypto'
import worker from './index.mjs'

function fixture() {
  const db = new DatabaseSync(':memory:')
  db.exec('PRAGMA foreign_keys=ON')
  db.exec(readFileSync(new URL('schema.sql', import.meta.url), 'utf8'))
  const env = {
    REGISTER_TOKEN: 'registration-test',
    WEBHOOK_TOKEN: 'sender-test',
    DB: { batch: list => list.map(stmt => stmt.run()), prepare(sql) {
      const stmt = db.prepare(sql)
      return { bind: (...args) => ({
        first: () => stmt.get(...args), all: () => ({results:stmt.all(...args)}),
        run: () => ({ success: true, changes: stmt.run(...args).changes })
      }) }
    } }
  }
  const call = (path, auth, payload, method = 'POST') => worker.fetch(new Request('https://test.example/api/' + path, {
    method, headers: { Authorization: 'Bearer ' + auth, 'Content-Type': 'application/json' },
    body: JSON.stringify(payload)
  }), env)
  const device = { id: crypto.randomUUID(), key: crypto.randomUUID(), token: 'token1' }
  return { call, env, device }
}

test('registration and device management require their own credentials', async () => {
  const { call, env, device } = fixture()
  const route = 'device/' + device.id
  assert.equal((await call('register', env.WEBHOOK_TOKEN, device)).status, 401)
  assert.equal((await call('register', env.REGISTER_TOKEN, device)).status, 204)
  assert.equal((await call(route, env.REGISTER_TOKEN, undefined, 'DELETE')).status, 401)
  assert.equal((await call('webhook/' + device.id, device.key, {})).status, 401)
  assert.equal((await call('webhook/' + device.id, env.WEBHOOK_TOKEN, { message: 'é'.repeat(2100) })).status, 413)
  assert.equal((await call(route, device.key, undefined, 'DELETE')).status, 204)
  assert.equal((await call('webhook/' + device.id, env.WEBHOOK_TOKEN, {})).status, 404)
})

test('OAuth signature, refreshed token, nested payload, caching and FCM failures', async t => {
  const { call, env, device } = fixture()
  const project = 'demo-' + crypto.randomUUID().slice(0, 8)
  const { publicKey, privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
  env.FIREBASE_SERVICE_ACCOUNT = JSON.stringify({
    private_key: privateKey.export({ format: 'pem', type: 'pkcs8' }),
    private_key_id: crypto.randomUUID(), client_email: 'test@example.org', project_id: project
  })
  const payload = { title: 'Test', message: 'Order', order: { id: 42 } }
  let grants = 0, sent = 0
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url === 'https://oauth2.googleapis.com/token') {
      grants++
      const [header, data, signature] = options.body.get('assertion').split('.')
      assert.ok(verify('RSA-SHA256', Buffer.from(header + '.' + data), publicKey, Buffer.from(signature, 'base64url')))
      return Response.json({ access_token: 'access', expires_in: 3600 })
    }
    assert.equal(url, 'https://fcm.googleapis.com/v1/projects/' + project + '/messages:send')
    assert.equal(options.headers.Authorization, 'Bearer access')
    const { message } = JSON.parse(options.body)
    assert.equal(message.token, 'updated-token')
    assert.equal(message.data.device, device.id)
    assert.deepEqual(JSON.parse(message.data.payload), payload)
    if (++sent === 1) return Response.json({ name: 'test-id' })
    return Response.json({ error: { details: [{ errorCode: 'UNREGISTERED' }] } }, { status: 404 })
  })
  await call('register', env.REGISTER_TOKEN, device)
  assert.equal((await call('device/' + device.id, device.key, { token: 'updated-token' }, 'PUT')).status, 204)
  const post = () => call('webhook/' + device.id, env.WEBHOOK_TOKEN, payload)
  assert.equal((await post()).status, 202)
  assert.equal((await post()).status, 410)
  assert.equal(grants, 1)
})

test('Worker rejects redirects without forwarding OAuth or FCM credentials', async t => {
  const { call, env, device } = fixture()
  const { privateKey } = generateKeyPairSync('rsa', { modulusLength: 2048 })
  env.FIREBASE_SERVICE_ACCOUNT = JSON.stringify({
    private_key: privateKey.export({ format: 'pem', type: 'pkcs8' }),
    private_key_id: crypto.randomUUID(), client_email: 'test@example.org', project_id: 'demo-notify'
  })
  await call('register', env.REGISTER_TOKEN, device)
  const requests = []
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    requests.push([new URL(url).hostname, options.redirect])
    if (requests.length === 2) return Response.json({ access_token: 'test', expires_in: 3600 })
    return Response.redirect('https://other.example/', 307)
  })
  const post = () => call('webhook/' + device.id, env.WEBHOOK_TOKEN, { title: 'Test' })
  const oauth = await post()
  assert.equal(oauth.status, 502)
  assert.deepEqual(await oauth.json(), { error: 'Firebase OAuth failed' })
  const fcm = await post()
  assert.equal(fcm.status, 502)
  assert.deepEqual(await fcm.json(), { error: 'FCM request failed' })
  assert.deepEqual(requests, [
    ['oauth2.googleapis.com', 'manual'],
    ['oauth2.googleapis.com', 'manual'],
    ['fcm.googleapis.com', 'manual']
  ])
})

test('malformed service account returns a safe configuration error', async () => {
  const { call, env, device } = fixture()
  await call('register', env.REGISTER_TOKEN, device)
  env.FIREBASE_SERVICE_ACCOUNT = 'invalid secret'
  const response = await call('webhook/' + device.id, env.WEBHOOK_TOKEN, {})
  assert.equal(response.status, 503)
  assert.deepEqual(await response.json(), { error: 'Invalid FIREBASE_SERVICE_ACCOUNT' })
})

test('invalid Firebase project paths never reach Google', async t => {
  const { call, env, device } = fixture()
  await call('register', env.REGISTER_TOKEN, device)
  const network = t.mock.method(globalThis, 'fetch', () => { throw new Error('unexpected request') })
  for (const project_id of [undefined, '', '../foreign', 'project?query']) {
    env.FIREBASE_SERVICE_ACCOUNT = JSON.stringify({
      project_id, client_email: 'test@example.org', private_key: 'fake', private_key_id: 'fake'
    })
    const result = await call('webhook/' + device.id, env.WEBHOOK_TOKEN, {})
    assert.equal(result.status, 503)
    assert.deepEqual(await result.json(), { error: 'Invalid Firebase project ID' })
  }
  assert.equal(network.mock.callCount(), 0)
})

test('the active D1 binding has a database name and UUID', () => {
  const template = readFileSync(new URL('wrangler.toml', import.meta.url), 'utf8')
  assert.ok(/^database_id\s*=\s*"[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}"\s*$/im.test(template))
  assert.ok(/^database_name\s*=\s*"[^"]+"\s*$/m.test(template))
  assert.match(template, /^binding\s*=\s*"DB"\s*$/m)
})

test('receipt writes require a device key and reads require the sender token', async () => {
  const { call, env, device } = fixture()
  await call('register', env.REGISTER_TOKEN, device)
  const route = 'receipt/' + device.id + '/' + crypto.randomUUID()
  assert.equal((await call(route+'?state=opened', env.WEBHOOK_TOKEN)).status, 401)
  assert.equal((await call(route+'?state=opened', device.key)).status, 204)
  assert.equal((await call(route+'?state=received', device.key)).status, 204)
  assert.equal((await call(route, device.key, undefined, 'GET')).status, 401)
  const result = await (await call(route, env.WEBHOOK_TOKEN, undefined, 'GET')).json()
  assert.ok(result.received && result.opened)
})

test('optional sender IP filtering and per-device rate limits', async () => {
  const { call, env, device } = fixture()
  await call('register', env.REGISTER_TOKEN, device)
  const send = () => call('webhook/' + device.id,env.WEBHOOK_TOKEN,{})
  env.ALLOWED_IPS = '192.0.2.1'
  assert.equal((await send()).status,403)
  env.ALLOWED_IPS = ''
  env.REQUESTS_PER_MINUTE = '1'
  assert.equal((await send()).status,503)
  assert.equal((await send()).status,429)
})

test('rotating the device key invalidates the previous key and protects topic changes', async () => {
  const {call,env,device}=fixture()
  await call('register',env.REGISTER_TOKEN,device)
  const key=crypto.randomUUID()
  assert.equal((await call('rotate/'+device.id,env.WEBHOOK_TOKEN,{key})).status,401)
  assert.equal((await call('rotate/'+device.id,device.key,{key})).status,204)
  assert.equal((await call('topics/'+device.id,device.key,{topics:['orders']})).status,401)
  assert.equal((await call('topics/'+device.id,key,{topics:['orders']})).status,204)
  assert.equal((await call('topics/'+device.id,key,{topics:['bad topic']})).status,400)
  assert.equal((await call('broadcast',key,{topic:'orders',payload:{}})).status,401)
  assert.equal((await call('broadcast',env.WEBHOOK_TOKEN,{topic:'other',payload:{}})).status,404)
})

test('broadcast, retries, topic selection and a single missed heartbeat alert', async t => {
  const {call,env,device}=fixture()
  const {privateKey}=generateKeyPairSync('rsa',{modulusLength:2048})
  env.FIREBASE_SERVICE_ACCOUNT=JSON.stringify({private_key:privateKey.export({format:'pem',type:'pkcs8'}),
    private_key_id:crypto.randomUUID(),client_email:'test@example.org',project_id:'notify-test'})
  const other={id:crypto.randomUUID(),key:crypto.randomUUID(),token:'token2'}
  for (const d of [device,other]) await call('register',env.REGISTER_TOKEN,d)
  const sent=[]
  t.mock.method(globalThis,'fetch',async (url,opts)=>{
    if (url.includes('oauth2.googleapis.com')) return Response.json({access_token:'test',expires_in:3600})
    const msg=JSON.parse(opts.body).message
    sent.push(msg)
    if (sent.length===1) return Response.json({}, {status:503})
    return Response.json({name:'id'})
  })
  const send = body => call('broadcast',env.WEBHOOK_TOKEN,{payload:{title:'Hello'},...body})
  assert.equal((await send({devices:[device.id,other.id]})).status,202)
  assert.equal(sent.length,3)
  assert.equal(sent[0].token,sent[1].token)
  assert.ok(Number(sent[0].data.sentAt)>0)
  await call('topics/'+device.id,device.key,{topics:['sales']})
  assert.equal((await send({topic:'sales'})).status,202)
  assert.equal(sent.at(-1).token,device.token)
  const ping = () => call('heartbeat/'+device.id,env.WEBHOOK_TOKEN,{name:'api',minutes:5})
  assert.equal((await ping()).status,204)
  await worker.scheduled({},env)
  assert.equal(sent.length,4)
  await env.DB.prepare('UPDATE monitors SET due=0').bind().run()
  await worker.scheduled({},env)
  await worker.scheduled({},env)
  assert.equal(sent.length,5)
  assert.equal(JSON.parse(sent.at(-1).data.payload).title,'Heartbeat missed')
  await ping()
  assert.equal((await call('heartbeat/'+device.id,env.WEBHOOK_TOKEN,{name:'api',stop:true})).status,204)
  assert.equal((await env.DB.prepare('SELECT * FROM monitors').bind().all()).results.length,0)
})

test('scoped keys, one-use QR, private logs and session revocation', async () => {
  const {call,env,device}=fixture()
  env.ADMIN_TOKEN=crypto.randomUUID()
  const admin = body=>call('admin',env.ADMIN_TOKEN,body)
  assert.equal((await call('admin',env.REGISTER_TOKEN,{action:'list'})).status,401)
  const issue = async scope => (await admin({action:'issue',scope,name:'CI',minutes:30,device:scope==='pair'?'':device.id})).json()
  const qr = await issue('pair')
  assert.equal((await call('register',qr.token,device)).status,204)
  assert.equal((await call('register',qr.token,device)).status,401)
  const key = await issue('send')
  const route='webhook/'+device.id
  assert.equal((await call('webhook/'+crypto.randomUUID(),key.token,{})).status,401)
  assert.equal((await call(route,key.token,{})).status,503)
  const reader=await issue('receipts')
  assert.equal((await call(route,reader.token,{})).status,401)
  assert.equal((await call('receipt/'+device.id+'/'+crypto.randomUUID(),reader.token,undefined,'GET')).status,200)
  const list=await (await admin({action:'list'})).json()
  assert.equal(list.logs[0].status,503)
  assert.equal(list.keys.length,2)
  for(const secret of [key.token,device.key,device.token]) assert.ok(!JSON.stringify(list).includes(secret))
  await admin({action:'revoke',id:key.id})
  assert.equal((await call(route,key.token,{})).status,401)
  await admin({action:'disconnect',id:device.id})
  assert.equal((await (await admin({action:'list'})).json()).sessions.length,0)
})

test('expiry, API separation and optional usage',async t=>{
  const {env,call,device}=fixture()
  env.ADMIN_TOKEN=crypto.randomUUID()
  const admin=body=>call('admin',env.ADMIN_TOKEN,body)
  const key=await (await admin({action:'issue',scope:'send',minutes:1,name:'temporary'})).json()
  assert.equal((await call('register',key.token,device)).status,401)
  assert.equal((await call('admin',key.token,{action:'list'})).status,401)
  env.DB.prepare('UPDATE grants SET expires=?').bind(Date.now()-1).run()
  assert.equal((await call('webhook/'+device.id,key.token,{})).status,401)
  assert.equal((await (await admin({action:'list'})).json()).usage,null)
  Object.assign(env,{CF_ACCOUNT_ID:'mock',CF_DATABASE_ID:'demo',CF_SCRIPT_NAME:'notify',CF_ANALYTICS_TOKEN:'analytics'})
  const original=globalThis.fetch
  t.after(()=>{globalThis.fetch=original})
  globalThis.fetch=async(url,opts)=>{
    assert.equal(url,'https://api.cloudflare.com/client/v4/graphql')
    assert.equal(opts.redirect,'error')
    assert.equal(opts.headers.Authorization,'Bearer analytics')
    return Response.json({data:{viewer:{accounts:[{workersInvocationsAdaptive:[{sum:{requests:100}}],
      d1AnalyticsAdaptiveGroups:[{sum:{rowsRead:200,rowsWritten:20}}]}]}}})
  }
  const dashboard=await (await admin({action:'list'})).json()
  assert.equal(dashboard.usage.requests,100)
  assert.equal(dashboard.usage.rowsWritten,20)
})

test('encrypt helper uses independent nonces and hides the body',async()=>{
  const {seal}=await import('./encrypt.mjs')
  const payload={message:'private content'}
  const key=Buffer.alloc(32,1).toString('base64')
  const first=seal(payload,key), second=seal(payload,key)
  assert.notEqual(first.iv,second.iv)
  assert.ok(!JSON.stringify(first).includes(payload.message))
  assert.throws(()=>seal(payload,'bad'))
})

test('one time sharing mirrors webhook to distinct FCM tokens and supports owner revocation',async t=>{
  const {call,device,env}=fixture()
  const {privateKey}=generateKeyPairSync('rsa',{modulusLength:2048})
  const client={project:'demo-share',sender:'123',appId:'1:123:android:abc',apiKey:'A'+'x'.repeat(38)}
  env.FIREBASE_SERVICE_ACCOUNT=JSON.stringify({project_id:client.project,private_key:privateKey.export({format:'pem',type:'pkcs8'}),
    private_key_id:crypto.randomUUID(),client_email:'test@example.org'})
  const sent=[]
  t.mock.method(globalThis,'fetch',async (url,options)=>{
    if(url.includes('oauth2.')) return Response.json({access_token:'ok',expires_in:3600})
    sent.push(JSON.parse(options.body).message)
    return Response.json({name:'ok'})
  })
  await call('register',env.REGISTER_TOKEN,device)
  const own=(action,fields={})=>call('share',device.key,{action,id:device.id,...fields})
  const guest={id:crypto.randomUUID(),key:crypto.randomUUID(),token:'token2',label:'Second'}
  assert.equal((await call('share',guest.key,{action:'invite',id:device.id,client})).status,401)
  const first=await (await own('invite',{client,digits:6})).json()
  const {code}=await (await own('invite',{client,digits:6})).json()
  assert.match(code,/^[A-HJ-NP-Z2-9]{6}$/)
  assert.equal((await call('share',first.code,{action:'preview'})).status,410)
  assert.deepEqual((await (await call('share',code,{action:'preview'})).json()).client,client)
  assert.equal((await call('share',code,{action:'join',...guest,token:device.token})).status,409)
  assert.equal((await call('share',code,{action:'join',...guest})).status,200)
  assert.equal((await call('share',code,{action:'join',...guest})).status,410)
  assert.equal((await call('share',guest.key,{action:'invite',id:guest.id,client})).status,403)
  const list=await (await own('list')).json()
  assert.equal(list.phones[0].child,guest.id)
  assert.ok(!JSON.stringify(list).includes(guest.key))
  const send=()=>call('webhook/'+device.id,env.WEBHOOK_TOKEN,{message:'hello'})
  assert.equal((await (await send()).json()).linked.accepted,1)
  assert.deepEqual(sent.map(m=>m.token).sort(),['token1','token2'])
  assert.equal(sent.find(m=>m.token===guest.token).data.device,guest.id)
  await own('remove',{child:guest.id})
  sent.length=0
  await send()
  assert.deepEqual(sent.map(m=>m.token),['token1'])
  const last=await (await own('invite',{client,digits:6})).json()
  await own('cancel')
  assert.equal((await call('share',last.code,{action:'preview'})).status,410)
})

test('expired invites and primary removal stop sharing',async()=>{
  const {call,env,device}=fixture()
  env.FIREBASE_SERVICE_ACCOUNT=JSON.stringify({project_id:'demo-share'})
  const client={project:'demo-share',sender:'123',appId:'1:123:android:abc',apiKey:'A'+'x'.repeat(38)}
  await call('register',env.REGISTER_TOKEN,device)
  const invite=async()=> (await (await call('share',device.key,{action:'invite',id:device.id,client})).json()).code
  const expired=await invite()
  env.DB.prepare('UPDATE invites SET expires=0').bind().run()
  assert.equal((await call('share',expired,{action:'preview'})).status,410)
  const guest={id:crypto.randomUUID(),key:crypto.randomUUID(),token:'token2'}
  assert.equal((await call('share',await invite(),{action:'join',...guest})).status,200)
  const code=await invite()
  await call('device/'+device.id,device.key,undefined,'DELETE')
  assert.equal((await call('share',code,{action:'preview'})).status,410)
  assert.equal((await call('device/'+guest.id,guest.key,{token:'token3'},'PUT')).status,404)
})

test('pairing attempts are limited independently from webhooks',async()=>{
  const {call,env,device}=fixture()
  for(let i=0;i<12;i++) assert.equal((await call('share','ABC234',{action:'preview'})).status,410)
  assert.equal((await call('share','ABC234',{action:'preview'})).status,429)
  assert.equal((await call('register',env.REGISTER_TOKEN,device)).status,204)
})
