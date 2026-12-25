import {GoogleFailure,check,uuid,configured,readCookie,loginCookie,startGoogle,finishGoogle,redirect,Drive} from './google.js'
import {ROOM_MEMBER_LIMIT,createRoom,join,byToken,change,snapshot,retire,remove,proof,visible,writable,append} from './room.js'
import {Store} from './storage.js'
import {upload,finish} from './media.js'

function json(body={},status=200,headers={}){
  const bytes=new TextEncoder().encode(JSON.stringify(body))
  return new Response(bytes,{status,headers:{'Content-Type':'application/json','Cache-Control':'no-store',
    'X-Notify-Length':String(bytes.length),...headers}})
}
const session=({id,token,ticket,exit})=>({id,token,ticket,...(id==='host'?{}:{exit})})
function botBuffer(value){
  if(typeof value==='string'){
    const raw=value.replace(/^data:[^,]+;base64,/,'')
    check(raw.length>0&&raw.length<=33554432&&/^[A-Za-z0-9+/]*={0,2}$/.test(raw),400)
    const binary=atob(raw)
    return Uint8Array.from(binary,c=>c.charCodeAt(0))
  }
  check(value&&typeof value==='object',400)
  const data=value.type==='Buffer'?value.data:value.data
  check(Array.isArray(data)&&data.length>0&&data.length<=25165824&&data.every(n=>Number.isInteger(n)&&n>=0&&n<=255),400)
  return Uint8Array.from(data)
}
async function botMedia(server,req,user,data){
  check(writable(server.room,user),403)
  const bytes=botBuffer(data.buffer)
  check(bytes.byteLength>0&&bytes.byteLength<=25165824,413)
  const file=typeof data.fileName==='string'?data.fileName.trim():''
  const type=typeof data.mimetype==='string'?data.mimetype:'application/octet-stream'
  check(file.length>0&&file.length<=180&&!file.includes('/')&&!file.includes('\\')&&!/[\x00-\x1f]/.test(file),400)
  const quote=typeof (data.quoted??data.quote)==='string'?(data.quoted??data.quote):''
  const uploadId=uuid().replaceAll('-','')
  for(let offset=0;offset<bytes.length;){
    const chunk=bytes.slice(offset,Math.min(offset+524288,bytes.length))
    const headers=new Headers({
      'X-Upload':uploadId,'X-Offset':String(offset),'X-Size':String(bytes.length),
      'X-File-Name':encodeURIComponent(file),'Content-Type':type,'X-Download':'1'
    })
    if(offset+chunk.length===bytes.length){
      if(quote)headers.set('X-Quote',quote)
      if(typeof data.caption==='string')headers.set('X-Caption',encodeURIComponent(data.caption.slice(0,512)))
      if(typeof data.album==='string')headers.set('X-Album',data.album)
    }
    await upload(server,{headers},user.token,chunk)
    offset+=chunk.length
  }
  finish(server.room,user,uploadId,server.store,false)
  return {sent:true,upload:uploadId}
}
async function botKey(token){
  const bytes=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(token))
  return Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,'0')).join('')
}

function notifyButtons(){return [{id:'start',label:'Mulai'},{id:'help',label:'Bantuan'},{id:'about',label:'Tentang Notify'}]}
function notifyReply(action='start'){
  if(action==='help')return {text:'Pilih tombol di bawah untuk melihat panduan. Notify Bot adalah chat bantuan bawaan aplikasi.',buttons:notifyButtons()}
  if(action==='about')return {text:'Notify Bot berjalan di backend Notify. Percakapan ini pribadi dan terpisah dari daftar anggota room.',buttons:notifyButtons()}
  return {text:'Halo! Saya Notify Bot. Saya bisa membantu menjelajahi fitur Notify.',buttons:notifyButtons()}
}

export default {
  async fetch(req,env){
    const url=new URL(req.url)
    if(req.method==='GET' && url.pathname==='/.well-known/assetlinks.json')
      return json([{relation:['delegate_permission/common.handle_all_urls'],target:{
        namespace:'android_app',package_name:'com.neoxr.notify',
        sha256_cert_fingerprints:['49:64:59:34:D8:83:5A:C4:6D:1D:BA:8E:22:E7:FC:62:C1:4F:2C:D4:D9:3E:85:E2:CB:B9:3C:E5:76:AA:EF:84']
      }}])
    if(req.method==='GET' && /^[/]r[/][a-f0-9]{32}$/.test(url.pathname)){
      url.pathname='/'
      req=new Request(url.origin+'/')
    }
    if(url.pathname==='/favicon.ico')return new Response(null,{status:204})
    if(req.method==='GET' && (/^\/(?:index.html|regular.ttf|bold.ttf|OFL.txt|cloud.js|cloud.css|qr.js)?$/.test(url.pathname)||url.pathname.startsWith('/plyr/'))){
      const res=await env.ASSETS.fetch(req)
      const headers=new Headers(res.headers)
      headers.set('Referrer-Policy','no-referrer')
      headers.set('X-Content-Type-Options','nosniff')
      headers.set('Content-Security-Policy',"default-src 'self'; connect-src 'self' "+(url.protocol==='https:'?'wss://':'ws://')+url.host+"; img-src 'self' blob: data:; media-src 'self' blob:; script-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'")
      return new Response(res.body,{status:res.status,headers})
    }
    const origin=req.headers.get('Origin')
    if(origin&&origin!==url.origin)return json({},403)
    const room=env.ROOM.get(env.ROOM.idFromName('notify'))
    return room.fetch(req)
  }
}

export class ChatRoom {
  constructor(ctx,env){
    this.ctx=ctx
    this.env=env
    this.store=new Store(ctx.storage)
    this.drive=new Drive(env,this.store)
    this.room=this.store.get('private','room')
    this.active=new Set()
    this.waiters=new Set()
    this.presence=new Map()
    this.typing=new Map()
    this.version=uuid()
    this.content=this.version
    this.rates=new Map()
  }
  rate(key,max){
    const now=Date.now()
    if(this.rates.size>1024)for(const [k,v] of this.rates)if(v.until<=now)this.rates.delete(k)
    let bucket=this.rates.get(key)
    if(!bucket||bucket.until<now){
      check(this.rates.size<2048,429)
      bucket={until:now+60000,n:0}
      this.rates.set(key,bucket)
    }
    check(++bucket.n<=max,429)
  }
  sockets(){return this.ctx.getWebSockets()}
  view(u,full){
    const online=new Set(this.sockets().map(ws=>ws.deserializeAttachment()))
    return snapshot(this.room,u,t=>online.has(t)||this.presence.get(t)>Date.now(),id=>this.typing.get(id)>Date.now(),full)
  }
  broadcast(full=false){
    this.version=uuid()
    if(full)this.content=this.version
    for(const wake of this.waiters)wake()
    for(const ws of this.sockets()){
      const u=byToken(this.room,ws.deserializeAttachment())
      try{
        if(u)ws.send(JSON.stringify(this.view(u,full)))
        else ws.close(4001,'Session ended')
      }catch{ws.close(1011,'Reconnect')}
    }
  }
  save(full=true){
    this.store.set('private','room',this.room)
    this.broadcast(full)
  }
  async sync(token,cursor){
    const connected=this.presence.get(token)>Date.now()
    const expiry=Date.now()+38000
    this.presence.set(token,expiry)
    setTimeout(()=>{
      if(this.presence.get(token)===expiry){
        this.presence.delete(token)
        this.broadcast()
      }
    },38000).unref()
    if(!connected)this.broadcast()
    if(cursor===this.version+'/'+this.content){
      check(this.waiters.size<ROOM_MEMBER_LIMIT+16,429)
      await new Promise(resolve=>{
        const wake=()=>{clearTimeout(timer);this.waiters.delete(wake);resolve()}
        const timer=setTimeout(wake,15000)
        this.waiters.add(wake)
      })
    }
    const u=byToken(this.room,token)
    check(u,401)
    return json({...this.view(u,!String(cursor).endsWith('/'+this.content)),cursor:this.version+'/'+this.content})
  }
  webSocketClose(ws,code){ws.close(code===1000?1000:1001);this.broadcast()}
  webSocketError(ws){ws.close(1011,'Reconnect');this.broadcast()}
  webSocketMessage(ws){ws.close(1008,'Receive only')}
  async alarm(){
    this.store.expire()
    for(const id of this.store.list('trash').slice(0,10)){
      try{await this.drive.remove(id);this.store.del('trash',id)}catch{break}
    }
    if(this.store.list('trash').length||this.store.list('part').length)
      await this.ctx.storage.setAlarm(Date.now()+60000)
  }
  async fetch(req){
    try{return await this.route(req)}
    catch(e){
      if(e instanceof GoogleFailure)return json({},502)
      if(e instanceof Response)return e
      if(e instanceof SyntaxError)return json({},400)
      return json({},500)
    }
  }
  async route(req){
    const url=new URL(req.url),path=url.pathname,store=this.store
    const ip=req.headers.get('CF-Connecting-IP')||'local'
    if(req.method==='GET'){
      if(path==='/style')return json({lang:'en',configured:configured(this.env),active:!!this.room})
      if(path==='/oauth/callback'){
        try{
          const result=await finishGoogle(req,this.env,store)
          this.drive=new Drive(this.env,store)
          return result
        }catch(e){
          if(e instanceof Response && e.status===403)return redirect('/?denied')
          const reason=e instanceof GoogleFailure?e.reason:'worker'
          return redirect('/?failed='+reason)
        }
      }
      if(path==='/api/bot/events'){
        const token=req.headers.get('Authorization')?.replace(/^Bearer\s+/i,'')
        const key=await botKey(token||'')
        const actor=this.room?.users.find(member=>member.id===store.get('bot',key))
        check(actor?.device==='Bot',401)
        this.rate('bot:'+actor.id,120)
        const after=Math.max(0,Number(url.searchParams.get('after'))||0)
        if(!this.room.messages.some(message=>message.seq>after)){
          check(this.waiters.size<ROOM_MEMBER_LIMIT+32,429)
          await new Promise(resolve=>{
            const wake=()=>{clearTimeout(timer);this.waiters.delete(wake);resolve()}
            const timer=setTimeout(wake,20000)
            this.waiters.add(wake)
          })
        }
        const pending=this.room?.messages.filter(message=>message.seq>after)||[]
        const messages=pending.slice(0,100)
        const cursor=messages.length?messages[messages.length-1].seq:(this.room?.seq||after)
        return json({events:messages.map(message=>({type:'message.new',message})),cursor})
      }
      
      if(path==='/api/notify/messages'){
        const token=req.headers.get('Authorization')?.replace(/^Bearer\\s+/i,'')||''
        const key=await botKey(token),user=store.get('notify-user',key)
        check(user,401)
        return json({messages:user.messages||[],bot:{name:'Notify Bot',kind:'builtin'}})
      }

      const match=path.match(/^\/(file|preview|thumb|stream)\/([a-f0-9-]{36})$/)
      check(match,404)
      let [,mode,id]=match
      let token=req.headers.get('Authorization')?.replace(/^Bearer\s+/i,'')
      if(mode==='stream'){
        const ticket=store.get('stream',id)
        check(ticket,401)
        mode=ticket.mode
      id=ticket.id
      token=ticket.token
      }
      const botId=store.get('bot',await botKey(token||''))
      const u=byToken(this.room,token)||this.room?.users.find(member=>member.id===botId)
      check(u,401)
      const row=this.attachment(u,id,mode)
      return this.drive.media(store.get('file',id),row,mode,req.headers.get('Range'))
    }
    check(req.method==='POST',405)
    const len=Number(req.headers.get('Content-Length'))
    check(len>0&&len<=(path==='/file'?524288:path==='/api/bot/media'?104857600:24576),413)
    if(path==='/file'){
      const bearer=req.headers.get('Authorization')?.replace(/^Bearer\s+/i,'')
      const key=await botKey(bearer||'')
      const owner=byToken(this.room,bearer)?.token||this.room?.users.find(member=>member.id===store.get('bot',key))?.token
      check(owner,401)
      const bytes=await req.arrayBuffer()
      return json({},await upload(this,req,owner,bytes))
    }
    check(req.headers.get('Content-Type')?.startsWith('application/json'),415)
    const data=await req.json()
    check(data&&typeof data==='object')
    if(!this.cleanupAt||Date.now()>=this.cleanupAt){
      store.expire()
      this.cleanupAt=Date.now()+60000
    }
    
    if(path==='/api/notify/session'){
      this.rate('notify-session:'+ip,12)
      const secret=uuid()+uuid().replaceAll('-',''),key=await botKey(secret),reply=notifyReply('start'),now=Date.now()
      store.set('notify-user',key,{created:now,messages:[{id:uuid(),sender:'notify',text:reply.text,at:now,buttons:reply.buttons}]})
      return json({token:secret,bot:{name:'Notify Bot',kind:'builtin'}},201)
    }
    if(path==='/api/notify/send'||path==='/api/notify/action'){
      const bearer=req.headers.get('Authorization')?.replace(/^Bearer\\s+/i,'')||''
      const key=await botKey(bearer),user=store.get('notify-user',key)
      check(user,401)
      this.rate('notify:'+key,60)
      let text='',action=''
      if(path==='/api/notify/action'){
        action=typeof data.action==='string'?data.action:''
        check(['start','help','about'].includes(action),400)
        text=action
      }else{
        text=typeof data.text==='string'?data.text.trim():''
        check(text.length>0&&text.length<=2000,400)
        action=text.toLowerCase();if(action.startsWith('/'))action=action.slice(1)
        if(!['start','help','about'].includes(action))action='help'
      }
      const reply=notifyReply(action),now=Date.now(),messages=user.messages||[]
      messages.push({id:uuid(),sender:'me',text,at:now},{id:uuid(),sender:'notify',text:reply.text,at:now+1,buttons:reply.buttons})
      user.messages=messages.slice(-200)
      store.set('notify-user',key,user)
      return json({messages:user.messages},201)
    }

    const room=this.room
    if(path==='/connect'){
      check(req.headers.get('Origin')===url.origin,403)
      this.rate('oauth:'+ip,10)
      return startGoogle(req,this.env,store)
    }
    if(path==='/host'){
      check(req.headers.get('Origin')===url.origin,403)
      const login=readCookie(req,'login')
      check(store.get('login',login),401)
      store.del('login',login)
      if(!room)this.room=createRoom(data.name)
      else{
        const old=room.users[0]
        for(const p of store.list('part'))if(p.owner===old.token)store.discard(p)
        Object.assign(old,{token:uuid(),ticket:uuid()})
      }
      this.save()
      return json(session(this.room.users[0]),200,{'Set-Cookie':loginCookie('',0)})
    }
    if(path==='/join'){
      this.rate('join:'+ip,8)
      this.rate('join',ROOM_MEMBER_LIMIT*2)
      const u=join(room,data,ip,store)
      this.save()
      return json(session(u))
    }
    if(path==='/resume'){
      this.rate('resume:'+ip,120)
      check(typeof data.ticket==='string')
      const u=room?.users.find(m=>m.ticket===data.ticket)||store.get('retired',data.ticket)
      check(u,404)
      if(u.device==='Android')return json(await proof(u.token,data.nonce,u.status||200))
      if(u.status)return json({},u.status)
      return json(session(u))
    }
    if(path==='/depart'){
      const u=room?.users.find(m=>m.exit===data.exit&&m.id!=='host')
      if(u){retire(room,u,store);this.save()}
      return json()
    }
    const token=req.headers.get('Authorization')?.replace(/^Bearer\s+/i,'')||req.headers.get('Authorization')?.slice(7)
    const key=await botKey(token||'')
    const u=byToken(room,token)||room?.users.find(member=>member.id===store.get('bot',key))
    check(u,401)
    if(u.device==='Bot')check(['/api/bot/messages','/api/bot/edit','/api/bot/typing','/api/bot/media/finish','/api/bot/media','/action'].includes(path),403)
    if(path==='/bots'){
      check(u.id==='host',403)
      check(typeof data.name==='string'&&data.name.trim().length>0&&data.name.trim().length<=32,400)
      const secret=uuid()+uuid().replaceAll('-','')
      const id='bot-'+uuid()
      check(room.users.length<ROOM_MEMBER_LIMIT,409)
      check(room.users.filter(member=>member.device==='Bot').length<10,429)
      const actor={id,name:data.name.trim(),device:'Bot',color:6,admin:false,muted:false,read:0,hidden:[],cutoff:0,token:uuid(),ticket:uuid(),exit:uuid()}
      room.users.push(actor)
      store.set('bot',await botKey(secret),id)
      this.save()
      return json({id,token:secret,name:actor.name},201)
    }
    if(path==='/bots/revoke'){
      check(u.id==='host',403)
      check(typeof data.token==='string',400)
      const key=await botKey(data.token),id=store.get('bot',key)
      check(id,404)
      store.del('bot',key)
      room.users=room.users.filter(member=>member.id!==id)
      this.save()
      return json({revoked:true})
    }
    if(path==='/api/bot/media'){
      check(u.device==='Bot',403)
      const result=await botMedia(this,req,u,data)
      this.typing.delete(u.id)
      this.save()
      return json(result,201)
    }
    if(path==='/api/bot/messages'){
      check(u.device==='Bot'&&writable(room,u),403)
      const text=typeof data.text==='string'?data.text.trim():''
      check(text.length>0&&text.length<=4000,400)
      const quote=typeof (data.quoted??data.quote)==='string'?(data.quoted??data.quote):''
      const quoted=quote&&room.messages.some(message=>message.id===quote&&!message.kind&&visible(u,message))?quote:undefined
      const row=append(room,u,{text,...(quoted?{quote:quoted}:{})},store)
      this.typing.delete(u.id)
      this.save()
      return json({message:row},201)
    }
    if(path==='/api/bot/edit'){
      check(u.device==='Bot'&&writable(room,u),403)
      change(room,u,'/edit',data,store)
      this.save()
      return json({edited:true})
    }
    if(path==='/api/bot/typing'){
      check(u.device==='Bot'&&writable(room,u),403)
      const until=data.active===false?0:Date.now()+3500
      this.typing.set(u.id,until)
      this.broadcast()
      if(until)setTimeout(()=>{if(this.typing.get(u.id)===until){this.typing.delete(u.id);this.broadcast()}},3500)
      return json({active:!!until})
    }
    if(path==='/api/bot/media/finish'){
      check(u.device==='Bot',403)
      finish(room,u,data.upload,store,false)
      this.save()
      return json({sent:true})
    }
    if(path==='/leave' && u.id==='host'){
      // Signing out closes the browser session but never dissolves the room.
      for(const p of store.list('part'))if(p.owner===token)store.discard(p)
      Object.assign(u,{token:uuid(),ticket:uuid()})
      delete room.invite
      this.save(false)
      return json()
    }
    if(path==='/sync')return this.sync(token,data.cursor)
    this.rate('write:'+token,600)
    if(path==='/socket'){
      this.rate('socket:'+token,30)
      const key=uuid()
      store.temp('websocket',key,token,30)
      return json({key})
    }
    if(path==='/permanent'){
      check(u.admin,403)
      check(data.op==='create'||data.op==='revoke')
      if(data.op==='revoke')delete room.link
      else room.link??=uuid().replaceAll('-','')
      store.set('private','room',room)
      return json({link:room.link||''})
    }
    if(path==='/invite'){
      check(u.id==='host',403)
      const alphabet='ABCDEFGHJKLMNPQRSTUVWXYZ23456789'
      const code=Array.from(crypto.getRandomValues(new Uint8Array(6)),n=>alphabet[n%32]).join('')
      room.invite={code,until:Date.now()+300000}
      this.save(false)
      return json(room.invite)
    }
    if(path==='/ticket'){
      const mode=data.preview?'preview':'file'
      this.attachment(u,data.id,mode)
      const key=uuid()
      store.temp('stream',key,{token,id:data.id,mode},data.preview?1800:120)
      return json({url:'/stream/'+key})
    }
    if(path==='/typing'){
      check(writable(room,u),403)
      const until=data.active?Date.now()+3500:0
      this.typing.set(u.id,until)
      this.broadcast()
      if(until)setTimeout(()=>{if(this.typing.get(u.id)===until){this.typing.delete(u.id);this.broadcast()}},3500)
      return json()
    }
    if(path==='/action'){
      if(data.op==='ping')return json()
      if(data.op==='lock')this.typing.clear()
      if(data.op==='mute')this.typing.delete(data.id)
      if(['finishUpload','cancelUpload'].includes(data.op)){
        finish(room,u,data.id,store,data.op==='cancelUpload')
        this.save()
        return json()
      }
      if(data.op==='end'){
        check(u.admin,403)
        remove(room,new Set(room.messages.map(m=>m.id)),store)
        for(const p of room.users)retire(room,p,store,410)
        // Also drain abandoned transfers and orphaned file mappings. Drive retries
        // and signed retirement proofs must survive deletion of the room.
        for(const part of store.list('part'))store.discard(part)
        for(const id of store.list('file'))store.trash(id)
        store.clearRoomData()
        this.presence.clear()
        this.typing.clear()
        store.del('private','room')
        this.room=null
        this.broadcast()
        return json()
      }
    }
    change(room,u,path,data,store)
    this.typing.delete(u.id)
    this.save(!(path==='/action'&&['ping','read','lock','mute','promote','limit'].includes(data.op)))
    return json()
  }
  attachment(u,id,mode){
    const row=this.room.messages.find(m=>m.id===id&&m.file&&visible(u,m))
    check(row,404)
    check(mode==='file'?row.download:row.type!=='application/octet-stream',403)
    return row
  }
}
