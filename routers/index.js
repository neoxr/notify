import {isIP} from 'node:net'
import {Readable} from 'node:stream'
import {pipeline} from 'node:stream/promises'
import chat from '../src/index.js'

export const routes = {
   category:'main',path:'/',method:'get',restrict:true,
   execution:async (req,res)=>{
      const headers=new Headers(req.headers)
      const peer=process.env.TRUST_PROXY==='1' && req.headers['x-real-ip']
      headers.set('CF-Connecting-IP',peer && isIP(peer)?peer:req.socket.remoteAddress)
      const request=new Request(req.publicOrigin+req.url,{
         headers,method:req.method,body:req.method==='POST'?Readable.toWeb(req):undefined,duplex:'half'
      })
      const response=await chat.fetch(request,req.chat)
      for(const [key,value] of response.headers)if(key!=='set-cookie')res.setHeader(key,value)
      const cookies=response.headers.getSetCookie()
      if(cookies.length)res.setHeader('Set-Cookie',cookies)
      res.statusCode=response.status
      if(response.body)await pipeline(Readable.fromWeb(response.body),res)
      else res.end()
   }
}
