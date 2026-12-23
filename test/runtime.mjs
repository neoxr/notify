import {start} from '../lib/server.js'
import middleware from '../lib/system/middleware.js'
import {routes} from '../routers/index.js'

export function runtime(fault={}){
  const calls=[]
  const native=global.fetch
  const mock=async req=>{
      const {pathname,search,host}=new URL(req.url)
      calls.push([host,pathname,req.method,req.headers.get('Content-Range')])
      if(host==='oauth2.googleapis.com'){
        const fields=new URLSearchParams(await req.text())
        if(req.headers.get('Content-Type')!=='application/x-www-form-urlencoded')return new Response(null,{status:400})
        if(fault.token)return Response.json({error:fault.token,error_description:'never expose this'},{status:400})
        if(fields.get('client_secret')!=='secret')return new Response(null,{status:403})
        return Response.json({access_token:fields.get('code')||'owner',refresh_token:'private-refresh',
          scope:'openid email https://www.googleapis.com/auth/drive.file',expires_in:3600})
      }
      if(host==='openidconnect.googleapis.com')return Response.json({email_verified:true,sub:'123',
        email:req.headers.get('Authorization')==='Bearer owner'?'owner@example.org':'other@example.org'})
      if(host!=='www.googleapis.com')return new Response(null,{status:403})
      if(pathname==='/drive/v3/files'&&fault.folder)return Response.json({error:{message:'never expose this',
        errors:[{reason:fault.folder}],details:[{reason:fault.folder}]}},{status:403})
      if(pathname==='/drive/v3/files')return Response.json({id:'folder'})
      if(pathname==='/upload/drive/v3/files')return new Response(null,{headers:{Location:'https://www.googleapis.com/session'}})
      if(pathname==='/session'){
        const [,start,last,size]=req.headers.get('Content-Range').match(/bytes (\d+)-(\d+)\/(\d+)/)
        if((await req.arrayBuffer()).byteLength!==last-start+1)return new Response(null,{status:400})
        if(+last+1<+size)return new Response(null,{status:308,headers:{Range:'bytes=0-'+last}})
        return Response.json({id:'google-private-id',size})
      }
      if(req.method==='DELETE')return new Response(null,{status:204})
      if(search==='?alt=media')return new Response('hello')
      return new Response(null,{status:404})
    }

  global.fetch=(url,opts)=>mock(new Request(url,opts))
  const ready=start({routes,middleware,port:0,database:':memory:',env:{
    OWNER_EMAIL:'owner@example.org',GOOGLE_CLIENT_ID:'client',GOOGLE_CLIENT_SECRET:'secret'
  }})
  const mf={ready,async dispatchFetch(url,opts={}){
    const {origin}=await ready
    const headers=new Headers(opts.headers)
    if(headers.get('Origin')==='https://chat.example.org')headers.set('Origin',origin)
    return native(url.replace('https://chat.example.org',origin),{redirect:'manual',...opts,headers})
  },async dispose(){global.fetch=native;await (await ready).close()}}
  return {mf,calls}
}
