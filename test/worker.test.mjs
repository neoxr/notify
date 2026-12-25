import test from 'node:test'
import assert from 'node:assert/strict'
import {createHmac} from 'node:crypto'
import {runtime} from './runtime.mjs'
test('Google owner, private room, Android resume, upload, moderation and dissolution', async t=>{
  const {mf,calls}=runtime()
  t.after(()=>mf.dispose())
  const origin='https://chat.example.org'
  const req=(path,opts={})=>mf.dispatchFetch(origin+path,{redirect:'manual',...opts})
  const post=(path,data={},user,extra={})=>req('/'+path,{method:'POST',headers:{Origin:origin,
    'Content-Type':'application/json',...(user?{Authorization:'Bearer '+user.token}:{}),...extra},body:JSON.stringify(data)})
  const ok=async res=>{const r=await res;assert.equal(r.status,200);return r.json()}
  const cookie=r=>r.headers.getSetCookie().map(c=>c.split(';')[0]).join('; ')
  const login=async code=>{
    const res=await post('connect')
    const url=new URL((await ok(res)).url)
    assert.equal(url.searchParams.get('code_challenge_method'),'S256')
    const path='/oauth/callback?code='+code+'&state='+url.searchParams.get('state')
    const forged=await req(path)
    assert.equal(forged.headers.get('Location'),'/?failed=cookie')
    return req(path,{headers:{Cookie:cookie(res)}})
  }
  assert.equal((await post('host')).status,401)
  assert.equal((await post('connect',{},null,{Origin:'https://evil.example'})).status,403)
  assert.equal((await login('guest')).headers.get('Location'),'/?denied')
  const signed=await login('owner')
  assert.equal(signed.headers.get('Location'),'/?connected')
  const owner=await ok(post('host',{name:'A'},null,{Cookie:cookie(signed)}))
  assert.equal(owner.id,'host')
  assert.equal((await post('host',{},null,{Cookie:cookie(signed)})).status,401)
  const invite=await ok(post('invite',{},owner))
  assert.match(invite.code,/^[A-HJ-NP-Z2-9]{6}$/)
  const phone=await ok(post('join',{name:'B',code:invite.code,android:true}))
  assert.equal((await post("action",{op:"profile",name:"A"},phone)).status,422)
  assert.equal((await post("action",{op:"profile",name:"C",avatar:"bad"},phone)).status,400)
  await ok(post("action",{op:"profile",name:"NewGuest",avatar:"data:image/jpeg;base64,/9j/AA=="},phone))
  assert.equal((await post('join',{name:'C',code:invite.code})).status,401)
  const nonce=crypto.randomUUID()
  const resume=()=>ok(post('resume',{ticket:phone.ticket,nonce}))
  const expected=status=>createHmac('sha256',phone.token).update('notify-resume:'+nonce+':'+status).digest('base64')
  assert.equal((await resume()).proof,expected(200))
  assert.equal((await post('resume',{ticket:phone.ticket})).status,400)
  assert.equal((await post('invite',{},phone)).status,403)
  const msg=()=>post('message',{text:'Halo 👋'},phone)
  const action=(op,id='',value=false,user=owner)=>post('action',{op,id,value},user)
  await ok(msg())
  const state=()=>ok(post('sync',{},owner))
  const data=await state()
  assert.equal(data.members.find(m=>m.id===phone.id).name,"NewGuest")
  assert.equal(data.messages.at(-1).text,'Halo 👋')
  assert(!JSON.stringify(data).includes(phone.token))
  await ok(action('mute',phone.id,true))
  assert.equal((await msg()).status,403)
  await ok(action('mute',phone.id,false))
  await ok(action('lock','',true))
  assert.equal((await msg()).status,403)
  await ok(action('lock','',false))
  const key='a'.repeat(32)
  const chunk=(offset,length,id=key)=>req('/file',{method:'POST',body:new Uint8Array(length),headers:{
    Authorization:'Bearer '+phone.token,'X-Upload':id,'X-Offset':String(offset),'X-Size':'524293',
    'X-Quote':data.messages.at(-1).id,'X-File-Name':'note.mp3','Content-Type':'audio/mpeg','X-Download':'0','X-Defer':'1'}})
  assert.equal((await chunk(0,524288)).status,200)
  assert.equal((await chunk(0,524288)).status,200)
  assert.equal((await chunk(524288,5)).status,202)
  assert.equal(calls.filter(c=>c[1]==='/session').length,2)
  assert(!(await state()).messages.some(m=>m.file))
  assert.equal((await action('finishUpload',key)).status,403)
  await ok(action('finishUpload',key,false,phone))
  const row=(await state()).messages.at(-1)
  assert.equal(row.file,'note.mp3')
  assert.equal(row.quote,data.messages.at(-1).id)
  assert.equal(row.ext,'mp3')
  assert(!JSON.stringify(row).includes('google-private-id'))
  assert.equal((await req('/preview/'+row.id)).status,401)
  assert.equal((await post('ticket',{id:row.id,preview:false},owner)).status,403)
  const {url}=await ok(post('ticket',{id:row.id,preview:true},owner))
  assert.equal(await (await req(url)).text(),'hello')
  await ok(action('delete',row.id))
  assert.equal((await req(url)).status,404)
  const other='b'.repeat(32)
  await chunk(0,524288,other)
  await ok(action('cancelUpload',other,false,phone))
  assert.equal((await chunk(524288,5,other)).status,409)
  await ok(action('revoke',phone.id))
  assert.equal((await resume()).proof,expected(401))
  assert.equal((await msg()).status,401)
  const code2=(await ok(post('invite',{},owner))).code
  const guest=await ok(post('join',{code:code2,name:'Reader'}))
  const entry=await ok(post('resume',{ticket:guest.ticket}))
  assert.equal(entry.token,guest.token)
  assert.equal((await post('permanent',{op:'create'},guest)).status,403)
  assert.equal((await action('end','',false,guest)).status,403)
  const create=async user=>(await ok(post('permanent',{op:'create'},user))).link
  const link=await create(owner)
  assert.match(link,/^[0-9a-f]{32}$/)
  assert.equal(await create(owner),link)
  assert(!JSON.stringify(await ok(post('sync',{},guest))).includes(link))
  const joinLink=(link,name)=>post('join',{link,name})
  const peer=await ok(joinLink(link,'Peer'))
  await ok(post('permanent',{op:'revoke'},owner))
  assert.equal((await joinLink(link,'Expired')).status,401)
  const fresh=await create(owner)
  assert.notEqual(fresh,link)
  await ok(action('kick',peer.id))
  await ok(post('leave',{},owner))
  assert.equal((await post('sync',{},owner)).status,401)
  await ok(post('message',{text:'Still here'},guest))
  const reconnected=await login('owner')
  const newOwner=await ok(post('host',{},null,{Cookie:cookie(reconnected)}))
  assert.equal((await ok(post('sync',{},newOwner))).messages.at(-1).text,'Still here')
  assert.equal((await joinLink(fresh,'Blocked')).status,403)
  await ok(post('action',{op:'promote',id:guest.id,value:true},newOwner))
  assert.equal(await create(guest),fresh)
  await ok(action('end','',false,guest))
  assert.equal((await post('resume',{ticket:guest.ticket})).status,410)
  assert.equal((await post('resume',{ticket:newOwner.ticket})).status,410)
  const next=await ok(post('host',{},null,{Cookie:cookie(await login('owner'))}))
  assert.deepEqual((await ok(post('sync',{},next))).messages,[])
  const nextKey=await create(next)
  assert.notEqual(nextKey,fresh)
  await ok(joinLink(nextKey,'Peer'))
})

test('request isolation, session reuse, private downloads and room cleanup', async t=>{
  const {mf,calls}=runtime()
  t.after(()=>mf.dispose())
  const origin='https://chat.example.org'
  const post=async(path,data={},session={},cookie='')=>mf.dispatchFetch(origin+'/'+path,{method:'POST',
    headers:{Origin:origin,'Content-Type':'application/json',Authorization:'Bearer '+session.token,Cookie:cookie},
    body:JSON.stringify(data)})
  const google=await post('connect')
  const state=new URL((await google.json()).url).searchParams.get('state')
  const consent=await mf.dispatchFetch(origin+'/oauth/callback?code=owner&state='+state,{
    headers:{Cookie:google.headers.get('Set-Cookie').split(';')[0]},redirect:'manual'})
  const owner=await (await post('host',{},{},consent.headers.get('Set-Cookie').split(';')[0])).json()
  const invite=await (await post('invite',{},owner)).json()
  const guest=await (await post('join',{name:'Reader',code:invite.code})).json()
  assert(guest.token)
  const key='f'.repeat(32)
  const chunk=await mf.dispatchFetch(origin+'/file',{method:'POST',headers:{Authorization:'Bearer '+owner.token,
    'X-File-Name':'test.txt','X-Upload':key,'X-Offset':'0','X-Size':'5','Content-Type':'text/plain'},body:'hello'})
  assert.equal(chunk.status,202)
  assert.equal((await post('action',{op:'finishUpload',id:key},owner)).status,200)
  const view=await (await post('sync',{},guest)).json()
  const row=view.messages.at(-1)
  const download=()=>mf.dispatchFetch(origin+'/file/'+row.id,{headers:{Authorization:'Bearer '+guest.token}})
  const file=await download()
  assert.match(file.headers.get('Content-Disposition'),/^attachment/)
  assert.equal(await file.text(),'hello')
  assert.equal((await post('clear',{all:true},guest)).status,403)
  assert.equal((await post('clear',{all:false},guest)).status,200)
  assert.equal((await download()).status,404)
  assert.equal((await post('action',{op:'end'},owner)).status,200)
  await new Promise(resolve=>setTimeout(resolve,3200))
  assert(calls.some(([,path,method])=>path==='/drive/v3/files/google-private-id'&&method==='DELETE'))
})

test('OAuth failures return only safe actionable codes and independent browser states',async t=>{
  const fault={}
  const {mf}=runtime(fault)
  t.after(()=>mf.dispose())
  const origin='https://chat.example.org'
  async function start(){
    const r=await mf.dispatchFetch(origin+'/connect',{method:'POST',headers:{Origin:origin,'Content-Type':'application/json'},body:'{}'})
    const state=new URL((await r.json()).url).searchParams.get('state')
    return {state,cookie:r.headers.get('Set-Cookie').split(';')[0]}
  }
  async function callback(entry,expected,query='code=owner'){
    const res=await mf.dispatchFetch(origin+'/oauth/callback?state='+entry.state+'&'+query,
      {redirect:'manual',headers:{Cookie:entry.cookie}})
    assert.equal(res.headers.get('Location'),'/?failed='+expected)
    assert.equal(res.headers.get('Set-Cookie'),null)
  }
  const a=await start(),b=await start()
  assert.notEqual(a.cookie.split('=')[0],b.cookie.split('=')[0])
  await callback({...a,cookie:b.cookie},'cookie')
  await callback(a,'consent','error=access_denied')
  fault.token='invalid_client'
  await callback(b,'client')
  await callback(b,'expired')
  fault.token='invalid_grant'
  await callback(await start(),'grant')
  delete fault.token
  for(const [error,expected] of [['SERVICE_DISABLED','drive_api'],['accessNotConfigured','drive_api'],
      ['storageQuotaExceeded','quota'],['insufficientPermissions','permission'],['other','folder']]){
    fault.folder=error
    await callback(await start(),expected)
  }
})

test('kick follows an installation across IP changes until dissolution',async()=>{
  const {createRoom,join,change}=await import('../src/room.js')
  const store={temp(){},list(){return []}}
  const room=createRoom('Host')
  const data={name:'Peer',link:'a'.repeat(32),installation:'b'.repeat(32)}
  room.link=data.link
  const peer=join(room,data,'192.0.2.1',store)
  change(room,room.users[0],'/action',{op:'kick',id:peer.id},store)
  assert.throws(()=>join(room,data,'192.0.2.2',store),e=>e.status===403)
  const next=createRoom('Host')
  next.link='c'.repeat(32)
  assert.equal(join(next,{...data,link:next.link},'192.0.2.2',store).name,'Peer')
})

test('admin pins survive eviction, respect visibility and follow deletion',async()=>{
  const {createRoom,join,change,snapshot,append}=await import('../src/room.js')
  const store={temp(){},list(){return []}}
  const room=createRoom('Ayu'),owner=room.users[0]
  room.link='a'.repeat(32)
  const guest=join(room,{name:'Rio',link:room.link},'local',store)
  const act=(u,op,id,value=true)=>change(room,u,'/action',{op,id,value},store)
  const rows=Array.from({length:6},(_,i)=>append(room,owner,{text:'text '+i},store))
  assert.throws(()=>act(guest,'pin',rows[0].id),e=>e.status===403)
  rows.slice(0,5).forEach(m=>act(owner,'pin',m.id))
  assert.throws(()=>act(owner,'pin',rows[5].id),e=>e.status===409)
  act(owner,'delete',rows[1].id)
  act(owner,'pin',rows[5].id)
  act(owner,'pin',rows[2].id,false)
  act(guest,'hide',rows[0].id)
  const pins=u=>snapshot(room,u,()=>true,()=>false).messages.filter(m=>m.pinned)
  assert.equal(pins(guest).length,3)
  for(let i=0;i<505;i++)append(room,owner,{text:'more'},store)
  assert.equal(room.messages.length,500)
  assert.equal(pins(owner).length,4)
  change(room,owner,'/action',{op:'profile',name:'Mira'},store)
  assert(pins(guest).every(m=>m.name==='Mira'))
  act(owner,'revoke',guest.id)
  assert.equal(room.messages.at(-1).actor,'Mira')
  assert.equal(room.messages.at(-1).kind,'revoke')
  assert.equal(room.messages.at(-1).name,'Rio')
})

test('built-in Notify Bot session, history, send and action endpoints work',async t=>{
  const {mf}=runtime()
  t.after(()=>mf.dispose())
  const origin='https://chat.example.org'
  const call=(path,opts={})=>mf.dispatchFetch(origin+path,opts)
  const created=await call('/api/notify/session',{method:'POST',headers:{Origin:origin,'Content-Type':'application/json'},body:'{}'})
  assert.equal(created.status,201)
  const {token,bot}=await created.json()
  assert(token)
  assert.equal(bot.kind,'builtin')
  assert.equal((await call('/api/notify/messages')).status,401)
  assert.equal((await call('/api/notify/messages',{headers:{Authorization:'Bearer wrong'}})).status,401)
  const auth={Authorization:'Bearer '+token}
  const initial=await call('/api/notify/messages',{headers:auth})
  assert.equal(initial.status,200)
  assert.equal((await initial.json()).messages.length,1)
  const sent=await call('/api/notify/send',{method:'POST',headers:{...auth,Origin:origin,'Content-Type':'application/json'},body:JSON.stringify({text:'/help'})})
  assert.equal(sent.status,201)
  const sentBody=await sent.json()
  assert.equal(sentBody.messages.length,3)
  assert.equal(sentBody.messages[1].sender,'me')
  assert.equal(sentBody.messages[1].text,'/help')
  assert.equal(sentBody.messages[2].sender,'notify')
  const acted=await call('/api/notify/action',{method:'POST',headers:{...auth,Origin:origin,'Content-Type':'application/json'},body:JSON.stringify({action:'about'})})
  assert.equal(acted.status,201)
  assert.equal((await acted.json()).messages.length,5)
})
