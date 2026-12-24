import {check} from './google.js'
import {byToken,writable,MB,append,visible} from './room.js'

const audio={mp3:'mpeg',m4a:'mp4',ogg:'ogg',opus:'opus',wav:'wav',aac:'aac',
  flac:'flac',amr:'amr',weba:'webm',oga:'ogg',mid:'midi',aiff:'aiff'}
const media=/^(image\/(jpeg|png|gif|webp|avif)|audio\/(mpeg|mp4|ogg|opus|aac|wav|x-wav|flac|webm|x-m4a|amr|midi|aiff)|video\/(mp4|webm|quicktime|3gpp))$/
function decode(s,max){
  try{return decodeURIComponent((s||'').replaceAll('+',' ')).replace(/[\x00-\x1f]/g,'').slice(0,max)}
  catch{check(false)}
}
export async function upload(server,req,owner,bytes){
  const {store,drive}=server
  const h=name=>req.headers.get(name)
  const key=h('X-Upload'),offset=Number(h('X-Offset')),size=Number(h('X-Size'))
  const end=offset+bytes.byteLength
  check(/^[a-f0-9]{32}$/.test(key)&&Number.isSafeInteger(offset)&&offset>=0&&end<=size&&
    Number.isSafeInteger(size)&&bytes.byteLength>0&&bytes.byteLength<=524288)
  check(end===size||bytes.byteLength%262144===0)
  const allowed=()=>{
    const r=server.room,u=byToken(r,owner)
    check(u&&writable(r,u),403)
    check(size<=r.limit*MB,413)
    check(!store.get('cancel',key),409)
  }
  allowed()
  check(!server.active.has(key),503)
  server.active.add(key)
  try{
    let part=store.get('part',key)
    if(!part){
      check(offset===0,409)
      check(store.list('part').filter(p=>p.owner===owner).length<8,429)
      const file=decode(h('X-File-Name'),180).replace(/[\\/]/g,'_')
      check(file)
      const raw=(h('Content-Type')||'').split(';')[0].toLowerCase()
      const suffix=file.match(/\.([a-z0-9]{1,16})$/i)?.[1].toLowerCase()
      const type=media.test(raw)?raw:Object.hasOwn(audio,suffix)?'audio/'+audio[suffix]:'application/octet-stream'
      const ext=suffix||Object.keys(audio).find(k=>type==='audio/'+audio[k])||''
      const download=h('X-Download')!=='0'
      check(download||type!=='application/octet-stream',415)
      part={key,owner,file,ext,type,download,size,offset:0}
      part.url=await drive.begin(part)
      allowed()
      part.until=Date.now()+3600000
      store.set('part',key,part)
      await server.ctx.storage.setAlarm(Date.now()+60000)
    }
    check(part.owner===owner&&part.size===size,403)
    if(end<=part.offset)return part.driveId?202:200
    check(offset===part.offset,409)
    if(end===size){
      const quote=h('X-Quote')
      if(/^[a-f0-9-]{36}$/.test(quote))part.quote=quote
      part.caption=decode(h('X-Caption'),512)
      if(/^[a-f0-9-]{32,36}$/.test(h('X-Album')))part.album=h('X-Album')
    }
    const id=await drive.chunk(part,bytes)
    try{allowed();check(store.get('part',key),409)}
    catch(e){if(id)store.trash(id);throw e}
    part.offset=end
    part.driveId=id
    part.until=Date.now()+3600000
    store.set('part',key,part)
    return id?202:200
  }finally{server.active.delete(key)}
}
export function finish(room,user,key,store,cancel){
  check(/^[a-f0-9]{32}$/.test(key))
  const part=store.get('part',key)
  if(!part&&store.get('done',key)===user.token)return
  check(!part||part.owner===user.token,403)
  if(cancel){
    store.temp('cancel',key,true,3600)
    if(part)store.discard(part)
    return
  }
  check(writable(room,user),403)
  check(part?.driveId&&part.offset===part.size,409)
  const {file,size,type,ext,caption,album,download}=part
  check(part.size<=room.limit*MB,413)
  check(room.messages.reduce((n,m)=>n+(m.size||0),part.size)<=10240*MB,412)
  const fields={file,size,type,ext,caption,album,download}
  if(part.quote&&room.messages.some(m=>m.id===part.quote&&!m.kind&&visible(user,m)))fields.quote=part.quote
  const row=append(room,user,fields,store)
  store.set('file',row.id,part.driveId)
  store.temp('done',key,user.token,3600)
  store.del('part',key)
}
