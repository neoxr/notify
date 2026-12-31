import {check,uuid} from './google.js'

export const MB=1048576
export const ROOM_MEMBER_LIMIT=250
export const cleanName=s=>String(s||'').trim().slice(0,32)
export const byToken=(room,token)=>room?.users.find(u=>u.token===token)
export function member(name,color,device='Web'){
  return {id:color?uuid():'host',name,color,device,token:uuid(),ticket:uuid(),exit:uuid(),
    admin:color===0,muted:false,read:0,hidden:[],cutoff:0}
}
export function createRoom(name){
  const owner=member(cleanName(name)||'Host',0)
  return {epoch:uuid(),locked:false,users:[owner],messages:[],seq:0,limit:100,blocked:[],recalled:[]}
}
export const writable=(room,u)=>u.admin||(!room.locked&&!u.muted)
export const visible=(u,m)=>m.seq>u.cutoff&&!u.hidden.includes(m.id)
export function snapshot(room,user,online,typing,full=true){
  const members=room.users.map(({id,name,avatar,admin,muted,device,color,read,token})=>
    ({id,name,avatar,admin,muted,device,color,read,online:online(token)}))
  const view={members,locked:room.locked,limit:room.limit,people:members.filter(m=>m.online).length,
    typing:room.users.find(u=>u!==user&&typing(u.id))?.name||'',invited:room.invite?.until>Date.now()}
  if(full){
    view.messages=room.messages.filter(m=>visible(user,m))
    view.recalled=room.recalled
  }
  return view
}
export function remove(room,ids,store){
  for(const row of room.messages){
    if(!ids.has(row.id)||!row.file)continue
    const file=store.get('file',row.id)
    if(file)store.trash(file)
    store.del('file',row.id)
    room.recalled.push(row.id)
  }
  room.recalled=room.recalled.slice(-500)
  room.messages=room.messages.filter(m=>!ids.has(m.id))
  for(const u of room.users)u.hidden=u.hidden.filter(id=>!ids.has(id))
}
export function append(room,u,fields,store){
  const row={id:uuid(),sender:u.id,name:u.name,admin:u.admin,color:u.color,
    at:Date.now(),seq:++room.seq,...fields}
  room.messages.push(row)
  // Keep snapshots below Android's 3 MiB limit and SQLite's single-row limit.
  const drop=new Set()
  const pins=room.messages.filter(m=>m.pinned)
  let count=pins.length,chars=pins.reduce((sum,m)=>sum+JSON.stringify(m).length,0)
  for(let i=room.messages.length-1;i>=0;i--){
    if(room.messages[i].pinned)continue
    count++
    chars+=JSON.stringify(room.messages[i]).length
    if(chars>260000 || count>500)drop.add(room.messages[i].id)
  }
  if(drop.size)remove(room,drop,store)
  return row
}
export function join(room,data,ip,store){
  check(room,410)
  const installation=typeof data.installation==='string' && /^[a-f0-9-]{32,36}$/.test(data.installation)?data.installation:null
  check(!room.blocked.includes(ip) && !(installation && room.blocked.includes(installation)),403)
  const permanent=typeof room.link==='string' && !!room.link && room.link===data.link
  check(permanent || (room.invite?.until>Date.now() && room.invite.code===data.code),401)
  const name=cleanName(data.name)
  check(name)
  check(!room.users.some(u=>u.name.toLowerCase()===name.toLowerCase()),422)
  check(room.users.length<ROOM_MEMBER_LIMIT,409)
  const counts=new Map([1,2,3,4,5,6].map(c=>[c,0]))
  for(const u of room.users)if(counts.has(u.color))counts.set(u.color,counts.get(u.color)+1)
  const color=[1,2,3,4,5,6].reduce((best,c)=>counts.get(c)<counts.get(best)?c:best,1)
  const u=member(name,color,data.android?'Android':'Web')
  u.ip=ip
  if(installation)u.installation=installation
  room.users.push(u)
  if(!permanent)delete room.invite
  append(room,u,{kind:'join'},store)
  return u
}
export function retire(room,u,store,status=401,kind="leave",actor){
  store.temp('retired',u.ticket,{token:u.token,status,device:u.device},30*86400)
  room.users=room.users.filter(p=>p!==u)
  for(const part of store.list('part'))if(part.owner===u.token)store.discard(part)
  if(status!==410)append(room,u,{kind,actor},store)
}
export function change(room,u,path,data,store){
  const op=data.op,id=data.id,value=data.value===true
  const target=room.users.find(p=>p.id===id)
  const row=room.messages.find(m=>m.id===id)
  if(path==='/message'||path==='/edit'){
    check(writable(room,u),403)
    const text=typeof data.text==='string'?data.text.trim():''
    check(text && text.length<=25000)
    if(path==='/edit'){
      check(row?.sender===u.id&&row.text,403)
      row.text=text
      row.edited=true
    }else{
      const quote=room.messages.find(m=>m.id===data.quote&&visible(u,m))
      append(room,u,quote?{text,quote:quote.id}:{text},store)
    }
    return
  }
  if(path==='/clear'){
    if(data.all===true){
      check(u.admin,403)
      remove(room,new Set(room.messages.map(m=>m.id)),store)
    }else{u.cutoff=room.seq;u.hidden=[]}
    return
  }
  if(path==='/leave'){
    check(u.id!=='host',403)
    return retire(room,u,store)
  }
  check(path==='/action',404)
  switch(op){
    case 'profile':{
      const name=cleanName(data.name),avatar=data.avatar||''
      check(name && !/[\x00-\x1f\x7f]/.test(name))
      check(!room.users.some(other=>other!==u&&other.name.toLowerCase()===name.toLowerCase()),422)
      check(typeof avatar==='string' && avatar.length<=12000 && (!avatar||/^data:image\/jpeg;base64,\/9j\/[A-Za-z0-9+/]+=*$/.test(avatar)))
      u.name=name
      for(const message of room.messages){
        if(message.pinned&&message.sender===u.id)message.name=name
      }
      u.avatar=avatar
      return
    }
    case 'pin':
      check(u.admin,403)
      check(row&&!row.kind,404)
      if(value){
        check(row.pinned||room.messages.filter(m=>m.pinned).length<5,409)
        row.name=room.users.find(member=>member.id===row.sender)?.name??row.name
        row.pinned=true
      }else delete row.pinned
      return
    case 'read':
      if(row)u.read=Math.max(u.read,row.seq)
      return
    case 'lock':
      check(u.admin,403)
      room.locked=value
      return
    case 'limit':
      check(u.id==='host',403)
      check(Number.isInteger(+id)&&+id>=1&&+id<=5120)
      room.limit=+id
      return
    case 'mute':case 'promote':case 'revoke':case 'kick':
      check(u.admin&&target&&target!==u&&id!=='host'&&(u.id==='host'||(!target.admin&&op!=='promote')),403)
      if(op==='mute'){check(!target.admin,403);target.muted=value}
      else if(op==='promote'){target.admin=value;target.muted=false}
      else{
        if(op==='kick'){
          room.blocked.push(target.ip)
          if(target.installation)room.blocked.push(target.installation)
        }
        else delete room.link
        delete room.invite
        retire(room,target,store,401,op,u.name)
      }
      return
    case 'deleteMany':case 'hideMany':case 'delete':case 'hide':{
      const ids=op.endsWith('Many')?data.ids:[id]
      check(Array.isArray(ids)&&ids.length&&ids.length<=500)
      const keys=new Set(ids)
      const selected=room.messages.filter(m=>!m.kind&&keys.has(m.id)&&visible(u,m))
      check(selected.length===keys.size,404)
      if(op.startsWith('hide'))u.hidden=[...new Set([...u.hidden,...ids])]
      else{
        check(u.admin||selected.every(m=>!m.kind&&m.sender===u.id),403)
        remove(room,keys,store)
      }
      return
    }
    default:check(false)
  }
}
export async function proof(token,nonce,status){
  check(typeof nonce==='string'&&nonce.length===36)
  const encode=s=>new TextEncoder().encode(s)
  const key=await crypto.subtle.importKey('raw',encode(token),{name:'HMAC',hash:'SHA-256'},false,['sign'])
  const bytes=await crypto.subtle.sign('HMAC',key,encode('notify-resume:'+nonce+':'+status))
  return {status,proof:btoa(String.fromCharCode(...new Uint8Array(bytes)))}
}
