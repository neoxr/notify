const tokenURL = 'https://oauth2.googleapis.com/token'
const files = 'https://www.googleapis.com/drive/v3/files'
const uploadURL = 'https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id,size'
const scope = 'https://www.googleapis.com/auth/drive.file'
export const uuid = () => crypto.randomUUID()
export function check(ok, status = 400) {
  if (!ok) throw new Response('{}', {status, headers:{'Cache-Control':'no-store'}})
}
const cookie = (name, value, age) =>
  '__Host-'+name+'='+value+'; Path=/; Secure; HttpOnly; SameSite=Lax; Max-Age='+age
export const readCookie = (req, name) => (req.headers.get('Cookie') || '').split(/; */)
  .find(s => s.startsWith('__Host-'+name+'='))?.split('=')[1]
export const loginCookie = (value, age=60) => cookie('login',value,age)
export function redirect(path, ...cookies) {
  const headers = new Headers({Location:path,'Cache-Control':'no-store','Referrer-Policy':'no-referrer'})
  for (const item of cookies) headers.append('Set-Cookie',item)
  return new Response(null,{status:303,headers})
}
// Only internal, fixed reason codes may be sent to the browser. Never forward
// Google's error body, callback parameters, email or tokens.
export class GoogleFailure extends Error {
  constructor(reason){super(reason);this.reason=reason}
}
function fail(reason){throw new GoogleFailure(reason)}
async function googleJSON(stage,url,options) {
  let res
  try{res=await fetch(url,{...options,redirect:'manual'})}catch{fail(stage)}
  const data=await res.json().catch(()=>null)
  if(res.ok && data)return data
  const error=data?.error
  if(stage==='token'){
    if(error==='invalid_client'||error==='unauthorized_client'||res.status===401)fail('client')
    if(error==='invalid_grant')fail('grant')
    if(error==='redirect_uri_mismatch')fail('redirect')
  }
  if(stage==='folder'){
    const reasons=[...(error?.errors||[]),...(error?.details||[])].map(item=>item.reason)
    if(reasons.includes('SERVICE_DISABLED')||reasons.includes('accessNotConfigured'))fail('drive_api')
    if(reasons.includes('storageQuotaExceeded'))fail('quota')
    if(reasons.includes('insufficientPermissions')||reasons.includes('ACCESS_TOKEN_SCOPE_INSUFFICIENT'))fail('permission')
  }
  fail(stage)
}
export function configured(env) {
  return [env.GOOGLE_CLIENT_ID,env.GOOGLE_CLIENT_SECRET,env.OWNER_EMAIL].every(v=>typeof v==='string' && v.trim())
}
async function token(env, params) {
  const body=new URLSearchParams({
    client_id:env.GOOGLE_CLIENT_ID.trim(),client_secret:env.GOOGLE_CLIENT_SECRET.trim(),...params
  })
  const data=await googleJSON('token',tokenURL,{method:'POST',
    headers:{'Content-Type':'application/x-www-form-urlencoded'},body:body.toString()})
  if(!data.access_token)fail('token')
  return data
}
export async function startGoogle(req, env, store) {
  check(configured(env),503)
  const state=uuid(), browser=uuid(), verifier=uuid()+uuid()
  const hash=await crypto.subtle.digest('SHA-256',new TextEncoder().encode(verifier))
  const challenge=btoa(String.fromCharCode(...new Uint8Array(hash))).replaceAll('+','-').replaceAll('/','_').replace(/=+$/,'')
  const redirect_uri=new URL('/oauth/callback',req.url).href
  store.temp('oauth',state,{browser,verifier,redirect_uri},600)
  const query = new URLSearchParams({client_id:env.GOOGLE_CLIENT_ID.trim(),redirect_uri,response_type:'code',
    scope:'openid email '+scope,state,access_type:'offline',prompt:'consent',
    code_challenge:challenge,code_challenge_method:'S256'})
  return Response.json({url:'https://accounts.google.com/o/oauth2/v2/auth?'+query},{headers:{'Set-Cookie':cookie('state-'+state,browser,600),'Cache-Control':'no-store'}})
}
export async function finishGoogle(req, env, store) {
  const params=new URL(req.url).searchParams
  const state=params.get('state'), entry=store.get('oauth',state)
  if(!entry)fail('expired')
  const cookieName='state-'+state
  if(entry.browser!==readCookie(req,cookieName))fail('cookie')
  if(params.has('error')||!params.get('code'))fail('consent')
  store.del('oauth',state)
  const result=await token(env,{code:params.get('code'),code_verifier:entry.verifier,
    redirect_uri:entry.redirect_uri,grant_type:'authorization_code'})
  const info=await googleJSON('identity','https://openidconnect.googleapis.com/v1/userinfo',
    {headers:{Authorization:'Bearer '+result.access_token}})
  if(!info.sub||!info.email)fail('identity')
  check(info.email_verified===true && info.email?.toLowerCase()===env.OWNER_EMAIL.trim().toLowerCase(),403)
  const old=store.get('private','drive')
  check(!old || old.sub===info.sub,403)
  if(!result.scope?.split(' ').includes(scope))fail('permission')
  if(!result.refresh_token&&!old?.refresh)fail('offline')
  let folder=old?.folder
  if(!folder){
    const created=await googleJSON('folder',files+'?fields=id',{method:'POST',headers:{Authorization:'Bearer '+result.access_token,
      'Content-Type':'application/json'},body:JSON.stringify({name:'Notify Chat',mimeType:'application/vnd.google-apps.folder'})})
    folder=created.id
    if(!folder)fail('folder')
  }
  store.set('private','drive',{sub:info.sub,refresh:result.refresh_token||old.refresh,folder})
  const login=uuid()
  store.temp('login',login,true,60)
  return redirect('/?connected',loginCookie(login),cookie(cookieName,'',0))
}

// The only place that handles Google credentials and resumable session URLs.
// Clients see Notify message IDs and never receive a Google capability URL.
export class Drive {
  constructor(env,store){this.env=env;this.store=store}
  async access(){
    if(this.expiry>Date.now())return this.bearer
    const account=this.store.get('private','drive')
    check(account,503)
    const data=await token(this.env,{grant_type:'refresh_token',refresh_token:account.refresh})
    this.expiry=Date.now()+(data.expires_in-90)*1000
    return this.bearer='Bearer '+data.access_token
  }
  async request(url,opts={}){
    const res=await fetch(url,{...opts,redirect:'manual',headers:{...opts.headers,Authorization:await this.access()}})
    if(res.status===401)this.expiry=0
    if(res.status===403){
      const err=await res.json().catch(()=>null)
      check(false,err?.error?.errors?.[0]?.reason==='storageQuotaExceeded'?507:502)
    }
    return res
  }
  async begin(file){
    const folder=this.store.get('private','drive')?.folder
    check(folder,503)
    const res=await this.request(uploadURL,{method:'POST',headers:{'Content-Type':'application/json',
      'X-Upload-Content-Type':file.type,'X-Upload-Content-Length':String(file.size)},
      body:JSON.stringify({name:file.file,parents:[folder],mimeType:file.type})})
    const url=res.headers.get('Location')
    check(res.ok && url && new URL(url).origin==='https://www.googleapis.com',502)
    return url
  }
  async chunk(part,bytes){
    const end=part.offset+bytes.byteLength
    const res=await this.request(part.url,{method:'PUT',headers:{'Content-Type':part.type,
      'Content-Range':'bytes '+part.offset+'-'+(end-1)+'/'+part.size},body:bytes})
    if(end<part.size){
      check(res.status===308 && res.headers.get('Range')==='bytes=0-'+(end-1),503)
      return null
    }
    check(res.ok,503)
    const data=await res.json()
    check(data.id && Number(data.size)===part.size,502)
    return data.id
  }
  async remove(id){
    const res=await this.request(files+'/'+encodeURIComponent(id),{method:'DELETE'})
    check(res.ok || res.status===404,502)
  }
  async media(id,row,mode,range){
    const url=files+'/'+encodeURIComponent(id)
    const thumb=mode==='thumb'
    let res
    if(thumb){
      const meta=await this.request(url+'?fields=thumbnailLink')
      check(meta.ok,404)
      const link=(await meta.json()).thumbnailLink
      check(link && /^https:\/\/[a-z0-9.-]+\.googleusercontent\.com\//i.test(link),404)
      res=await this.request(link)
      check(res.ok && /^image\/(jpeg|png|webp)$/i.test(res.headers.get('Content-Type')||'') &&
        Number(res.headers.get('Content-Length'))<=1048576,404)
    }else{
      check(!range || /^bytes=\d*-\d*$/.test(range),416)
      res=await this.request(url+'?alt=media',{headers:range?{Range:range}:{}})
      check(res.ok,res.status===416?416:404)
    }
    const headers=new Headers({'Cache-Control':'private, no-store','X-Content-Type-Options':'nosniff',
      'Content-Security-Policy':"default-src 'none'; sandbox",'Accept-Ranges':'bytes',
      'Content-Type':thumb?res.headers.get('Content-Type'):row.type,
      'Content-Disposition':mode==='file'?"attachment; filename*=UTF-8''"+encodeURIComponent(row.file):'inline'})
    const count=res.headers.get('Content-Length')||(!thumb && res.status===200?String(row.size):null)
    if(count) headers.set('X-Notify-Length',count)
    if(res.headers.has('Content-Range'))headers.set('Content-Range',res.headers.get('Content-Range'))
    return new Response(res.body,{status:res.status,headers})
  }
}
