export default (req,res,next)=>{
  if(!['GET','POST'].includes(req.method)||!/^\/(?!\/)/.test(req.url)||req.url.includes('\\')||
    (req.headers.origin && req.headers.origin!==req.publicOrigin))return res.writeHead(403).end()
  if(req.method==='POST'){
    const max=req.url==='/file'?524288:24576
    const length=Number(req.headers['content-length'])
    if(!(length>0&&length<=max))return res.writeHead(413).end()
  }
  return next()
}
