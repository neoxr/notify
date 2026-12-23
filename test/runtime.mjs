import {Miniflare,Response,convertV4MiniflareOptions} from 'miniflare'
import {readFileSync} from 'node:fs'
import {extname,resolve} from 'node:path'

export function runtime(fault={}){
  const calls=[]
  const mf=new Miniflare(convertV4MiniflareOptions({
    modules:['index','storage','room','media','google'].map(name=>({type:'ESModule',path:'src/'+name+'.js'})),
    compatibilityDate:'2026-01-01',
    durableObjects:{ROOM:{className:'ChatRoom',useSQLite:true}},
    bindings:{OWNER_EMAIL:'owner@example.org',GOOGLE_CLIENT_ID:'client',GOOGLE_CLIENT_SECRET:'secret'},
    serviceBindings:{ASSETS:req=>{
      const file=new URL(req.url).pathname.slice(1)||'index.html'
      const path=resolve('public',file)
      if(!path.startsWith(resolve('public')+'/'))return new Response(null,{status:404})
      try{return new Response(readFileSync(path),{headers:{'Content-Type':({'.html':'text/html; charset=utf-8','.css':'text/css','.js':'text/javascript','.ttf':'font/ttf','.svg':'image/svg+xml'})[extname(file)]||'text/plain'}})}
      catch{return new Response(null,{status:404})}
    }},
    outboundService:async req=>{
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
  }))
  return {mf,calls}
}
