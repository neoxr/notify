const encoder = new TextEncoder()
const oauth = 'https://oauth2.googleapis.com/token'
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/
const bytes = value => encoder.encode(value)
const b64 = data => btoa(String.fromCharCode(...data)).replaceAll('+', '-').replaceAll('/', '_').replace(/=+$/, '')
const encode = obj => b64(bytes(JSON.stringify(obj)))
const digest = async value => b64(new Uint8Array(await crypto.subtle.digest('SHA-256', bytes(value))))
const error = (status, message) => Response.json({ error: message }, { status })
const done = () => new Response(null, { status: 204 })
let cached

async function postGoogle(url, options) {
  const response = await fetch(url, {
    ...options, method: 'POST', redirect: 'manual', signal: AbortSignal.timeout(10000)
  })
  if (response.status >= 300 && response.status < 400) throw new Error('Unexpected Google redirect')
  return response
}

let refreshing
async function accessToken(account) {
  if (refreshing && refreshing.id===account.private_key_id) return refreshing.task
  const entry={id:account.private_key_id,task:requestToken(account)}
  refreshing=entry
  try { return await entry.task }
  finally { if (refreshing===entry) refreshing=undefined }
}

async function requestToken(account) {
  const now = Math.floor(Date.now() / 1000)
  if (cached?.key === account.private_key_id && cached?.expires > now) return cached.token
  const pem = account.private_key.replace(/-----[^-]+-----|\s/g, '')
  const algorithm = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }
  const key = await crypto.subtle.importKey('pkcs8', Uint8Array.from(atob(pem), c => c.charCodeAt(0)),
    algorithm, false, ['sign'])
  const unsigned = encode({ alg: 'RS256', typ: 'JWT' }) + '.' + encode({
    iss: account.client_email, aud: oauth, iat: now, exp: now + 3600,
    scope: 'https://www.googleapis.com/auth/firebase.messaging'
  })
  const signature = await crypto.subtle.sign(algorithm, key, bytes(unsigned))
  const response = await postGoogle(oauth, {
    body: new URLSearchParams({
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: unsigned + '.' + b64(new Uint8Array(signature))
    })
  })
  const result = await response.json()
  if (!response.ok || !result.access_token) throw new Error('OAuth failed')
  cached = { key: account.private_key_id, token: result.access_token, expires: now + result.expires_in - 60 }
  return cached.token
}

async function deliver(env, id, device, payload) {
  const data = { device: id, payload: JSON.stringify(payload), source: 'FCM', sentAt: String(Date.now()) }
  if (payload.receipt === true) data.event = crypto.randomUUID()
  if (bytes(JSON.stringify(data)).length > 4000) return error(413, 'Payload exceeds FCM limit')
  let account
  try {
    account = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT)
    if (!account?.private_key || !account.client_email || !account.private_key_id) throw new Error()
  } catch {
    return error(503, 'Invalid FIREBASE_SERVICE_ACCOUNT')
  }
  const project = account.project_id
  if (typeof project !== 'string' || !/^[a-z][a-z0-9-]*[a-z0-9]$/.test(project)) {
    return error(503, 'Invalid Firebase project ID')
  }
  let token
  try { token = await accessToken(account) }
  catch { return error(502, 'Firebase OAuth failed') }
  const send = () => postGoogle('https://fcm.googleapis.com/v1/projects/' + project + '/messages:send', {
    headers: { Authorization: 'Bearer ' + token, 'Content-Type': 'application/json' },
    body: JSON.stringify({ message: { token: device.token, data, android: { priority: 'HIGH' } } })
  })
  let response = await send()
  if (response.status >= 500 && !response.headers.has('Retry-After')) {
    await response.body?.cancel()
    await new Promise(resolve => setTimeout(resolve, 1000 + Math.random()*500))
    response = await send()
  }
  const result = await response.json()
  if (response.status === 401) cached = undefined
  if (result.error?.details?.some(item => item.errorCode === 'UNREGISTERED')) {
    return error(410, 'Device token expired')
  }
  if (!response.ok) return error(response.status === 429 ? 429 : 502, 'FCM rejected notification')
  return Response.json({ accepted: true, id: result.name, event: data.event }, { status: 202 })
}

const label = /^[a-zA-Z0-9_.-]{1,48}$/
const tables = [
  'CREATE TABLE IF NOT EXISTS subscriptions(device TEXT,topic TEXT,PRIMARY KEY(device,topic))',
  'CREATE TABLE IF NOT EXISTS monitors(device TEXT,name TEXT,due INTEGER,PRIMARY KEY(device,name))'
]
async function prepare(env) {
  for (const sql of tables) await env.DB.prepare(sql).bind().run()
}

async function senderGuard(request, env, key) {
  const allowed = (env.ALLOWED_IPS || '').split(',').map(ip => ip.trim()).filter(Boolean)
  if (allowed.length && !allowed.includes(request.headers.get('CF-Connecting-IP'))) return error(403, 'IP denied')
  const limit = Number(env.REQUESTS_PER_MINUTE)
  if (Number.isInteger(limit) && limit > 0) {
    await env.DB.prepare('CREATE TABLE IF NOT EXISTS limits(device TEXT PRIMARY KEY,minute INTEGER,hits INTEGER)').bind().run()
    const row = await env.DB.prepare('INSERT INTO limits VALUES(?,?,1) ON CONFLICT(device) DO UPDATE SET minute=excluded.minute,hits=CASE WHEN limits.minute=excluded.minute THEN hits+1 ELSE 1 END RETURNING hits')
      .bind(key,Math.floor(Date.now()/60000)).first()
    if (row.hits > limit) return error(429, 'Rate limited')
  }
}

// Optional control plane. Never use device credentials or registration tokens as admin credentials.
const adminTables = [
  'CREATE TABLE IF NOT EXISTS grants(id TEXT PRIMARY KEY,hash TEXT UNIQUE,name TEXT,scope TEXT,device TEXT,expires INTEGER)',
  'CREATE TABLE IF NOT EXISTS deliveries(id INTEGER PRIMARY KEY,device TEXT,status INTEGER,at INTEGER)'
]
let initialized
async function ensureAdmin(env) {
  if (initialized === env.DB) return
  for (const sql of adminTables) await env.DB.prepare(sql).bind().run()
  initialized = env.DB
}

async function authorized(env, bearer, scope, id) {
  if (!bearer) return false
  if (scope === 'pair' ? bearer === env.REGISTER_TOKEN : bearer === env.WEBHOOK_TOKEN) return true
  if (!env.ADMIN_TOKEN || !bearer.startsWith('nt_')) return false
  await ensureAdmin(env)
  const sql = scope === 'pair'
    ? "DELETE FROM grants WHERE hash=? AND scope='pair' AND expires>? RETURNING id"
    : "SELECT id FROM grants WHERE hash=? AND expires>? AND scope=? AND (device='' OR device=?)"
  const params = [await digest(bearer),Date.now()]
  if (scope !== 'pair') params.push(scope,id)
  return !!await env.DB.prepare(sql).bind(...params).first()
}

export async function usage(env) {
  const {CF_ACCOUNT_ID: account, CF_ANALYTICS_TOKEN: auth, CF_SCRIPT_NAME: script, CF_DATABASE_ID: db} = env
  if (!account || !auth || !script || !db) return null
  const now = new Date().toISOString()
  const query = `query($account: String!, $script: String!, $db: String!, $start: Time!, $end: Time!) {
    viewer { accounts(filter:{accountTag:$account}) {
      workersInvocationsAdaptive(limit:1, filter:{scriptName:$script, datetime_geq:$start, datetime_lt:$end}) { sum { requests } }
      d1AnalyticsAdaptiveGroups(limit:1, filter:{databaseId:$db, datetime_geq:$start, datetime_lt:$end}) { sum { rowsRead rowsWritten } }
    } }
  }`
  const response = await fetch('https://api.cloudflare.com/client/v4/graphql', {
    method:'POST',redirect:'error',headers:{Authorization:'Bearer '+auth,'Content-Type':'application/json'},
    body:JSON.stringify({query,variables:{account,script,db,start:now.slice(0,10)+'T00:00:00Z',end:now}})
  })
  const json = await response.json()
  const row = json.data?.viewer?.accounts?.[0]
  if (!response.ok || json.errors?.length || !row) return null
  return {day:now.slice(0,10),requests:row.workersInvocationsAdaptive[0]?.sum.requests ?? 0,
    ...row.d1AnalyticsAdaptiveGroups[0]?.sum}
}

async function admin(request,env) {
  if (!env.ADMIN_TOKEN || env.ADMIN_TOKEN.length < 32 || [env.REGISTER_TOKEN,env.WEBHOOK_TOKEN].includes(env.ADMIN_TOKEN)
      || request.headers.get('Authorization') !== 'Bearer '+env.ADMIN_TOKEN) return error(401,'Unauthorized')
  if (request.method !== 'POST' || !request.headers.get('Content-Type')?.startsWith('application/json')) return error(400,'Expected POST JSON')
  if (+request.headers.get('Content-Length') > 4096) return error(413,'Too large')
  const body = await request.json().catch(()=>null)
  if (!body) return error(400,'Invalid JSON')
  await ensureAdmin(env)
  const q = (sql,...args) => env.DB.prepare(sql).bind(...args)
  const now = Date.now()
  const reply = data => Response.json(data,{headers:{'Cache-Control':'no-store'}})
  await q('DELETE FROM grants WHERE expires<=?',now).run()
  if (body.action === 'list') {
    const sessions = (await q('SELECT id,updated_at FROM devices ORDER BY updated_at DESC LIMIT 100').all()).results
    const keys = (await q('SELECT id,name,scope,device,expires FROM grants ORDER BY expires LIMIT 100').all()).results
    const logs = (await q('SELECT device,status,at FROM deliveries WHERE at>? ORDER BY id DESC LIMIT 50',now-7*86400000).all()).results
    return reply({sessions,keys,logs,usage:await usage(env).catch(()=>null)})
  }
  if (body.action === 'issue') {
    const {scope,name,device=''} = body
    if (!['pair','send','receipts'].includes(scope) || typeof name !== 'string' || !name.trim() || name.length>48 ||
        typeof device !== 'string' || (device && (!uuid.test(device) || scope==='pair'))) return error(400,'Invalid key options')
    const minutes = scope==='pair' ? 5 : body.minutes
    if (!Number.isInteger(minutes) || minutes<1 || minutes>525600) return error(400,'Invalid expiry')
    const token = 'nt_'+b64(crypto.getRandomValues(new Uint8Array(32)))
    const id = crypto.randomUUID(), expires = now + minutes*60000
    await q('INSERT INTO grants VALUES(?,?,?,?,?,?)',id,await digest(token),name,scope,device,expires).run()
    return reply({id,token,expires})
  }
  if (!uuid.test(body.id)) return error(400,'Invalid ID')
  if (body.action === 'revoke') await q('DELETE FROM grants WHERE id=?',body.id).run()
  else if (body.action === 'disconnect') {
    await prepare(env)
    await ensureSharing(env)
    await env.DB.batch([q('DELETE FROM devices WHERE id IN (SELECT child FROM links WHERE owner=?)',body.id),
      q('DELETE FROM devices WHERE id=?',body.id),q('DELETE FROM grants WHERE device=?',body.id),
      q('DELETE FROM subscriptions WHERE device=?',body.id),q('DELETE FROM monitors WHERE device=?',body.id)])
  } else return error(400,'Unknown action')
  return reply({ok:true})
}

async function logDelivery(env,id,status) {
  if (!env.ADMIN_TOKEN) return
  await ensureAdmin(env)
  await env.DB.prepare('INSERT INTO deliveries(device,status,at) VALUES(?,?,?)').bind(id,status,Date.now()).run()
  await env.DB.prepare('DELETE FROM deliveries WHERE id <= (SELECT max(id)-500 FROM deliveries) OR at<?').bind(Date.now()-7*86400000).run()
}

async function sendOne(env,id,device,body) {
  let response
  try { response = await deliver(env,id,device,body) }
  catch { response = error(502,'FCM request failed') }
  await logDelivery(env,id,response.status).catch(()=>{})
  return response
}

async function extra(request,env,path) {
  const [,action,id] = path.match(/^\/api\/(topics|rotate|heartbeat)\/([^/]+)$/) || []
  const batch = path === '/api/broadcast'
  if (!action && !batch) return
  if (request.method !== 'POST' || (!batch && !uuid.test(id))) return error(400,'Invalid request')
  const bearer = request.headers.get('Authorization')?.match(/^Bearer (\S+)$/)?.[1]
  const sender = batch || action === 'heartbeat'
  if (!bearer || (sender && bearer !== env.WEBHOOK_TOKEN)) return error(401,'Unauthorized')
  if (sender) {
    const blocked = await senderGuard(request,env,batch ? 'broadcast' : id)
    if (blocked) return blocked
  }
  const device = batch ? null : await env.DB.prepare('SELECT key_hash, token FROM devices WHERE id=?').bind(id).first()
  if (!batch && !device) return error(404,'Unknown device')
  if (!request.headers.get('Content-Type')?.startsWith('application/json')) return error(415,'JSON required')
  if (Number(request.headers.get('Content-Length')) > 16384) return error(413,'Request too large')
  const raw = await request.text()
  if (bytes(raw).length > 16384) return error(413,'Request too large')
  let body
  try { body = JSON.parse(raw) } catch { return error(400,'Invalid JSON') }
  if (!body || typeof body !== 'object' || Array.isArray(body)) return error(400,'Expected object')
  if (!sender && device.key_hash !== await digest(bearer)) return error(401,'Unauthorized')
  if (action === 'rotate') {
    if (typeof body.key !== 'string' || !uuid.test(body.key)) return error(400,'Invalid new key')
    const row = await env.DB.prepare('UPDATE devices SET key_hash=? WHERE id=? AND key_hash=? RETURNING id')
      .bind(await digest(body.key),id,device.key_hash).first()
    return row ? done() : error(409,'Device changed')
  }
  await prepare(env)
  if (action === 'topics') {
    if (!Array.isArray(body.topics) || body.topics.length > 16 || !body.topics.every(v => typeof v === 'string' && label.test(v))) return error(400,'Invalid topics')
    const statements = [env.DB.prepare('DELETE FROM subscriptions WHERE device=?').bind(id)]
    for (const topic of new Set(body.topics)) statements.push(env.DB.prepare('INSERT INTO subscriptions VALUES(?,?)').bind(id,topic))
    await env.DB.batch(statements)
    return done()
  }
  if (action === 'heartbeat') {
    if (typeof body.name !== 'string' || !label.test(body.name)) return error(400,'Invalid monitor name')
    if (body.stop === true) {
      await env.DB.prepare('DELETE FROM monitors WHERE device=? AND name=?').bind(id,body.name).run()
    } else {
      if (!Number.isInteger(body.minutes) || body.minutes < 5 || body.minutes > 10080) return error(400,'Expected 5 to 10080 minutes')
      await env.DB.prepare('INSERT OR REPLACE INTO monitors VALUES(?,?,?)').bind(id,body.name,Date.now()+60000*body.minutes).run()
    }
    return done()
  }
  const { topic, devices, payload } = body
  if (!payload || typeof payload !== 'object' || Array.isArray(payload) || (topic !== undefined) === (devices !== undefined))
    return error(400,'Specify payload and either topic or devices')
  let rows
  if (topic !== undefined) {
    if (typeof topic !== 'string' || !label.test(topic)) return error(400,'Invalid topic')
    rows = (await env.DB.prepare('SELECT id,token FROM devices JOIN subscriptions ON id=device WHERE topic=? ORDER BY id LIMIT 17').bind(topic).all()).results
  } else {
    if (!Array.isArray(devices) || !devices.length || devices.length > 16 || !devices.every(v => typeof v === 'string' && uuid.test(v))) return error(400,'Expected 1 to 16 device IDs')
    const ids = [...new Set(devices)]
    rows = (await env.DB.prepare('SELECT id,token FROM devices WHERE id IN (' + ids.map(()=>'?').join(',') + ')').bind(...ids).all()).results
    if (rows.length !== ids.length) return error(404,'Unknown device')
  }
  if (!rows.length) return error(404,'No subscribers')
  if (rows.length > 16) return error(413,'Use batches of up to 16 devices')
  const results = []
  for (const row of rows) {
    const response = await sendOne(env,row.id,row,payload)
    const {event} = await response.json()
    results.push({device:row.id,status:response.status,event})
  }
  return Response.json({results},{status:results.every(r=>r.status===202) ? 202 : 207})
}

async function checkHeartbeats(env) {
  await prepare(env)
  const now = Date.now()
  const {results} = await env.DB.prepare('SELECT device,name,due,token FROM monitors JOIN devices ON device=id WHERE due<=? ORDER BY due LIMIT 8').bind(now).all()
  for (const row of results) {
    const claim = await env.DB.prepare('UPDATE monitors SET due=? WHERE device=? AND name=? AND due=? RETURNING device')
      .bind(now+600000,row.device,row.name,row.due).first()
    if (!claim) continue
    const response = await sendOne(env,row.device,row,{title:'Heartbeat missed',message:row.name,icon:'alert',priority:'high',id:'heartbeat-'+row.name})
    if ([202,410].includes(response.status)) await env.DB.prepare('DELETE FROM monitors WHERE device=? AND name=? AND due=?')
      .bind(row.device,row.name,now+600000).run()
  }
}

let sharedDB
async function ensureSharing(env) {
  if (sharedDB===env.DB) return
  for (const sql of [
    'CREATE TABLE IF NOT EXISTS pair_attempts(ip TEXT PRIMARY KEY,minute INTEGER,hits INTEGER)',
    'CREATE TABLE IF NOT EXISTS invites(owner TEXT PRIMARY KEY REFERENCES devices(id) ON DELETE CASCADE ON UPDATE CASCADE, hash TEXT UNIQUE, expires INTEGER, profile TEXT)',
    'CREATE TABLE IF NOT EXISTS links(child TEXT PRIMARY KEY REFERENCES devices(id) ON DELETE CASCADE ON UPDATE CASCADE, owner TEXT REFERENCES devices(id) ON DELETE CASCADE ON UPDATE CASCADE, label TEXT, created INTEGER)',
    'CREATE INDEX IF NOT EXISTS links_owner ON links(owner)'
  ]) await env.DB.prepare(sql).bind().run()
  sharedDB=env.DB
}

async function pairing(request,env) {
  const auth=request.headers.get('Authorization')?.match(/^Bearer (\S+)$/)?.[1]
  if (!auth) return error(401,'Unauthorized')
  if (request.method!=='POST' || !request.headers.get('Content-Type')?.startsWith('application/json')) return error(400,'POST JSON required')
  if (Number(request.headers.get('Content-Length'))>8192) return error(413,'Too large')
  const body=await request.json().catch(()=>null)
  if (!body || bytes(JSON.stringify(body)).length>8192) return error(400,'Invalid request')
  const q=(sql,...params)=>env.DB.prepare(sql).bind(...params)
  const reply=data=>Response.json(data,{headers:{'Cache-Control':'no-store'}})
  const now=Date.now()
  const {action,id}=body
  await ensureSharing(env)
  if (action==='preview' || action==='join') {
    if (!/^(?:[A-HJ-NP-Z2-9]{6}|[A-HJ-NP-Z2-9]{8})$/.test(auth)) return error(410,'Invalid or expired code')
    const minute=Math.floor(now/60000)
    const ip=await digest(request.headers.get('CF-Connecting-IP') || 'local')
    const attempts=await q('INSERT INTO pair_attempts VALUES(?,?,1) ON CONFLICT(ip) DO UPDATE SET hits=CASE WHEN pair_attempts.minute=excluded.minute THEN hits+1 ELSE 1 END,minute=excluded.minute RETURNING hits',ip,minute).first()
    if (attempts.hits>12) return error(429,'Try again in one minute')
    const hash=await digest(auth)
    const invite=await q('SELECT owner,profile FROM invites WHERE hash=? AND expires>?',hash,now).first()
    if (!invite) return error(410,'Invalid or expired code')
    if (action==='preview') return reply(JSON.parse(invite.profile))
    if (!uuid.test(id) || !uuid.test(body.key) || typeof body.token!=='string' || !/^\S{1,4096}$/.test(body.token))
      return error(400,'Invalid device')
    if (await q('SELECT id FROM devices WHERE token=? OR id=?',body.token,id).first()) return error(409,'Already registered')
    // The atomic claim also rejects a second simultaneous redemption.
    const claim=await q('DELETE FROM invites WHERE hash=? AND expires>? RETURNING owner',hash,now).first()
    if (!claim) return error(410,'Already used')
    await env.DB.batch([
      q('INSERT INTO devices VALUES(?,?,?,?)',id,await digest(body.key),body.token,now),
      q('INSERT INTO links VALUES(?,?,?,?)',id,claim.owner,String(body.label||'Android').slice(0,40),now)
    ])
    return reply({owner:claim.owner})
  }
  if (!uuid.test(id) || !await q('SELECT id FROM devices WHERE id=? AND key_hash=?',id,await digest(auth)).first())
    return error(401,'Unauthorized')
  if (await q('SELECT child FROM links WHERE child=?',id).first()) return error(403,'Only the primary phone can share')
  if (action==='list') return reply({active:!!await q('SELECT owner FROM invites WHERE owner=? AND expires>?',id,now).first(),phones:(await q('SELECT child,label,created FROM links WHERE owner=? ORDER BY created DESC',id).all()).results})
  if (action==='cancel') {
    await q('DELETE FROM invites WHERE owner=?',id).run()
    return reply({ok:true})
  }
  if (action==='remove' && uuid.test(body.child)) {
    await q('DELETE FROM devices WHERE id=? AND EXISTS(SELECT 1 FROM links WHERE child=? AND owner=?)',body.child,body.child,id).run()
    return reply({ok:true})
  }
  if (action!=='invite') return error(400,'Unknown operation')
  const {project,sender,appId,apiKey}=body.client || {}
  if (![project,sender,appId,apiKey].every(v=>typeof v==='string') || !/^\d+$/.test(sender) ||
    !appId.startsWith('1:'+sender+':android:') || !/^A[\w-]{38}$/.test(apiKey) ||
    project!==JSON.parse(env.FIREBASE_SERVICE_ACCOUNT).project_id) return error(400,'Check Firebase client')
  const count=await q('SELECT count(*) AS n FROM links WHERE owner=?',id).first()
  if (count.n>=8) return error(409,'Device limit')
  const alphabet='ABCDEFGHJKLMNPQRSTUVWXYZ23456789'
  // Legacy 1.5.1 clients omit digits and can only enter eight characters.
  const digits=body.digits===6 ? 6 : 8
  const code=Array.from(crypto.getRandomValues(new Uint8Array(digits)),v=>alphabet[v%32]).join('')
  const profile={client:{project,sender,appId,apiKey},name:String(body.name||'FCM').slice(0,40),icon:String(body.icon||'☁').slice(0,64)}
  await q('DELETE FROM invites WHERE expires<=?',now).run()
  await q('DELETE FROM pair_attempts WHERE minute<?',Math.floor(now/60000)-1).run()
  await q('INSERT INTO invites VALUES(?,?,?,?) ON CONFLICT(owner) DO UPDATE SET hash=excluded.hash,expires=excluded.expires,profile=excluded.profile',id,await digest(code),now+300000,JSON.stringify(profile)).run()
  return reply({code,expires:now+300000})
}

async function sendLinked(env,id,device,body) {
  await ensureSharing(env)
  const phones=(await env.DB.prepare('SELECT devices.id,devices.token FROM links JOIN devices ON devices.id=links.child WHERE owner=? LIMIT 8').bind(id).all()).results
  if (!phones.length) return sendOne(env,id,device,body)
  const [main,...others]=await Promise.all([sendOne(env,id,device,body), ...phones.map(p=>sendOne(env,p.id,p,body))])
  const accepted=others.filter(r=>r.status===202).length
  const result=await main.json()
  return Response.json({...result,linked:{total:phones.length,accepted}}, {status:main.status})
}

async function handle(request, env) {
  const path = new URL(request.url).pathname
  if (path === '/health' && request.method === 'GET') return Response.json({ ok: true, receipts: true, sharing: true })
  if (path === '/api/share') return pairing(request,env)
  if (path === '/api/admin') return admin(request,env)
  const extension = await extra(request,env,path)
  if (extension) return extension
  const receipt = path.match(/^\/api\/receipt\/([^/]+)\/([^/]+)$/)
  if (receipt && uuid.test(receipt[1]) && uuid.test(receipt[2])) {
    const [, device, event] = receipt
    const token = request.headers.get('Authorization')?.match(/^Bearer (\S+)$/)?.[1]
    if (!token) return error(401, 'Unauthorized')
    const read = request.method === 'GET'
    if (read) {
      if (!await authorized(env,token,'receipts',device)) return error(401, 'Unauthorized')
    } else {
      if (request.method !== 'POST') return error(405, 'Method not allowed')
      const row = await env.DB.prepare('SELECT key_hash FROM devices WHERE id=?').bind(device).first()
      if (!row || await digest(token) !== row.key_hash) return error(401, 'Unauthorized')
    }
    await env.DB.prepare('CREATE TABLE IF NOT EXISTS receipts(device TEXT,event TEXT,received INTEGER,opened INTEGER,PRIMARY KEY(device,event))').bind().run()
    if (read) {
      const result = await env.DB.prepare('SELECT received,opened FROM receipts WHERE device=? AND event=? AND received>?')
        .bind(device,event,Date.now()-7*86400000).first()
      return Response.json(result || { received: null, opened: null })
    }
    const state = new URL(request.url).searchParams.get('state')
    if (!['received','opened'].includes(state)) return error(400, 'Invalid receipt')
    const now = Date.now()
    await env.DB.prepare('DELETE FROM receipts WHERE received<?').bind(now-7*86400000).run()
    await env.DB.prepare('INSERT INTO receipts VALUES(?,?,?,?) ON CONFLICT(device,event) DO UPDATE SET opened=coalesce(receipts.opened,excluded.opened)')
      .bind(device,event,now,state === 'opened' ? now : null).run()
    return done()
  }
  const registration = path === '/api/register' && request.method === 'POST'
  const [, type, id] = path.match(/^\/api\/(webhook|device)\/([^/]+)$/) || []
  const send = type === 'webhook' && request.method === 'POST'
  const manage = type === 'device' && ['PUT', 'DELETE'].includes(request.method)
  if (!registration && (!(send || manage) || !uuid.test(id))) return error(404, 'Unknown endpoint')
  const bearer = request.headers.get('Authorization')?.match(/^Bearer (\S+)$/)?.[1]
  const denied = () => error(401, 'Unauthorized')
  if (!bearer) return denied()
  if (send && !await authorized(env,bearer,'send',id)) return denied()
  let device
  if (!registration) {
    device = await env.DB.prepare('SELECT key_hash, token FROM devices WHERE id=?').bind(id).first()
    if (!device) return manage && request.method === 'DELETE' ? done() : error(404, 'Unknown device')
    if (manage && device.key_hash !== await digest(bearer)) return denied()
    if (request.method === 'DELETE') {
      await prepare(env)
      await env.DB.prepare('DELETE FROM subscriptions WHERE device=?').bind(id).run()
      await env.DB.prepare('DELETE FROM monitors WHERE device=?').bind(id).run()
      await ensureSharing(env)
      await env.DB.batch([
        env.DB.prepare('DELETE FROM devices WHERE id IN (SELECT child FROM links WHERE owner=?) AND EXISTS(SELECT 1 FROM devices WHERE id=? AND key_hash=?)').bind(id,id,device.key_hash),
        env.DB.prepare('DELETE FROM devices WHERE id=? AND key_hash=?').bind(id,device.key_hash)
      ])
      return done()
    }
  }
  if (!request.headers.get('Content-Type')?.startsWith('application/json')) return error(415, 'JSON required')
  if (Number(request.headers.get('Content-Length')) > 16384) return error(413, 'Request too large')
  const raw = await request.text()
  if (bytes(raw).length > 16384) return error(413, 'Request too large')
  let body
  try { body = JSON.parse(raw) } catch { return error(400, 'Invalid JSON') }
  if (!body || Array.isArray(body) || typeof body !== 'object') return error(400, 'Expected JSON object')
  if (send) {
    const blocked = await senderGuard(request,env,id)
    if (blocked) { await logDelivery(env,id,blocked.status).catch(()=>{}); return blocked }
    return sendLinked(env,id,device,body)
  }
  if (typeof body.token !== 'string' || !/^\S{1,4096}$/.test(body.token)) return error(400, 'Invalid device token')
  if (registration) {
    if (!uuid.test(body.id) || !uuid.test(body.key)) return error(400, 'Invalid device identity')
    if (!await authorized(env,bearer,'pair','')) return denied()
    const result = await env.DB.prepare(
      'INSERT INTO devices(id,key_hash,token,updated_at) VALUES(?,?,?,?) ON CONFLICT(token) DO UPDATE SET id=excluded.id,key_hash=excluded.key_hash,updated_at=excluded.updated_at'
    ).bind(body.id, await digest(body.key), body.token, Date.now()).run()
    if (!result.success) return error(500, 'Registration failed')
  } else {
    await env.DB.prepare('UPDATE devices SET token=?,updated_at=? WHERE id=? AND key_hash=?')
      .bind(body.token, Date.now(), id, device.key_hash).run()
  }
  return done()
}

export default {
  async scheduled(_event,env) { await checkHeartbeats(env) },
  async fetch(request, env) {
    try { return await handle(request, env) }
    catch { return error(502, 'Check the Worker, database and Firebase configuration') }
  }
}
