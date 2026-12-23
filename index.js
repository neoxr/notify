// Open-API entry point. Use Node HTTP to preserve binary Drive chunks and
// upgrade the same listener to the native WebSocket protocol used by Chat.
import {start} from './lib/server.js'
import middleware from './lib/system/middleware.js'
import {routes} from './routers/index.js'

const port=Number(process.env.PORT||3000)
const app=await start({
   name:'Notify Chat',
   staticPath:'public',
   routes,
   middleware,
   port,
   origin:process.env.PUBLIC_ORIGIN||'http://localhost:'+port,
   env:process.env
})
console.log('Notify Chat listening on loopback port',app.server.address().port)
