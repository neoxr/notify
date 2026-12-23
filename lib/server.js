import {createServer} from 'node:http'
import {DatabaseSync} from 'node:sqlite'
import {resolve,extname} from 'node:path'
import {readFile,mkdir} from 'node:fs/promises'
import {WebSocketServer} from 'ws'
import {ChatRoom} from '../src/index.js'
import {byToken} from '../src/room.js'

function assets(root){
  return {async fetch(request){
    const name=new URL(request.url).pathname.slice(1)||'index.html'
    const path=resolve(root,name)
    if(!path.startsWith(resolve(root)+'/'))return new Response(null,{status:404})
    const mime={'.html':'text/html; charset=utf-8','.css':'text/css','.js':'text/javascript','.ttf':'font/ttf','.svg':'image/svg+xml'}
    try{return new Response(await readFile(path),{headers:{'Content-Type':mime[extname(name)]||'text/plain','Cache-Control':'no-cache'}})}
    catch{return new Response(null,{status:404})}
  }}
}

export async function start({port,origin,env,staticPath='public',routes,middleware,database='data/chat.sqlite'}){
  if(database!==':memory:')await mkdir(resolve(database,'..'),{recursive:true,mode:0o700})
  const db=new DatabaseSync(database)
  const sockets=new WebSocketServer({noServer:true,maxPayload:1024})
  let alarm
  const storage={
    sql:{exec(query,...args){
      const rows=db.prepare(query).all(...args)
      return {toArray:()=>rows}
    }},
    setAlarm(at){
      clearTimeout(alarm)
      alarm=setTimeout(()=>room.alarm().catch(()=>storage.setAlarm(Date.now()+60000)),Math.max(0,at-Date.now()))
      alarm.unref()
    }
  }
  const room=new ChatRoom({storage,getWebSockets:()=>[...sockets.clients].filter(ws=>ws.readyState===1)},env)
  const chat={ASSETS:assets(staticPath),ROOM:{idFromName:x=>x,get:()=>room}}
  storage.setAlarm(Date.now()+1000)
  const chain=[...middleware(routes),routes.execution]
  const server=createServer(async(req,res)=>{
    req.publicOrigin=origin
    req.chat=chat
    let i=0
    const next=()=>chain[i++](req,res,next)
    try{await next()}catch{
      if(!res.headersSent)res.writeHead(500)
      res.end()
    }
  })
  server.on('upgrade',(req,socket,head)=>{
    try{
      const url=new URL(req.url,origin)
      if(url.origin!==origin||url.pathname!=='/live'||req.headers.origin!==origin)throw Error()
      const key=url.searchParams.get('key')
      const token=room.store.get('websocket',key)
      if(!byToken(room.room,token)||room.sockets().filter(ws=>ws.deserializeAttachment()===token).length>=6)throw Error()
      room.store.del('websocket',key)
      sockets.handleUpgrade(req,socket,head,ws=>{
        ws.deserializeAttachment=()=>token
        ws.on('message',()=>room.webSocketMessage(ws))
        ws.on('close',()=>room.broadcast())
        ws.on('error',()=>ws.terminate())
        ws.on('pong',()=>ws.alive=true)
        room.broadcast(true)
      })
    }catch{socket.destroy()}
  })
  const heartbeat=setInterval(()=>{
    for(const ws of sockets.clients){
      if(ws.alive===false)ws.terminate()
      else {ws.alive=false;ws.ping()}
    }
  },20000)
  heartbeat.unref()
  if(origin){
    const u=new URL(origin)
    if(u.origin!==origin||!(u.protocol==='https:'||['localhost','127.0.0.1'].includes(u.hostname)))throw Error('Invalid PUBLIC_ORIGIN')
  }else if(port!==0)throw Error('Missing PUBLIC_ORIGIN')
  await new Promise((ok,fail)=>server.once('error',fail).listen(port,'127.0.0.1',ok))
  origin||='http://127.0.0.1:'+server.address().port
  return {server,room,origin,async close(){
    clearTimeout(alarm)
    clearInterval(heartbeat)
    for(const ws of sockets.clients)ws.terminate()
    server.closeAllConnections()
    await new Promise(ok=>server.close(ok))
    db.close()
  }}
}
