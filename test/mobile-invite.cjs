const {chromium}=require('playwright')
const assert=require('node:assert/strict')
const path=require('node:path')

// Simulate the browser retaining a permanent link. No requests reach a live room.
;(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROME_PATH||undefined})
  try{
    const page=await browser.newPage({userAgent:'Mozilla/5.0 (Linux; Android 15) Chrome/130 Mobile',
      viewport:{width:390,height:820},isMobile:true,hasTouch:true})
    const key='a'.repeat(32)
    const joins=[]
    await page.route('**/*',route=>{
      const req=route.request(),url=new URL(req.url())
      if(url.origin!=='https://chat.neoxr.eu')return route.abort()
      if(url.pathname==='/style')return route.fulfill({json:{configured:true}})
      if(url.pathname==='/join'){
        joins.push(req.postDataJSON().link)
        return route.fulfill({status:401,json:{}})
      }
      const file=url.pathname.startsWith('/r/')?'index.html':url.pathname.slice(1)
      return route.fulfill({path:path.join('public',file)})
    })
    const url='https://chat.neoxr.eu/r/'+key
    await page.goto(url)
    const open=page.locator('#handoff a')
    const intent=await open.getAttribute('href')
    assert(intent.startsWith('intent://chat.neoxr.eu/r/'+key+'#Intent;scheme=https;package=com.neoxr.notify;'))
    assert(intent.includes(encodeURIComponent(url+'?browser=1')))
    assert.equal(joins.length,0)
    await page.click('#handoff button')
    await page.locator('#roomNotice:not([hidden])').waitFor()
    await page.goto(url+'?browser=1')
    await page.locator('#roomNotice:not([hidden])').waitFor()
    assert.deepEqual(joins,[key,key])
    assert.equal(await page.locator('#handoff').count(),0)
    const album=await page.evaluate(()=>{
      const log=document.createElement('div')
      user={id:'host'}
      const rows=Array.from({length:7},(_,i)=>({id:String(i),sender:'host',album:'same',type:'image/jpeg'}))
      for(const row of rows){
        const item=add(log,'article','')
        add(item,'div','','stage')
        nodes.set(row.id,item)
      }
      groupMedia(log,rows)
      return [log.querySelectorAll('article:not(.extra)').length,log.querySelectorAll('article')[3].innerText||log.querySelectorAll('article')[3].textContent]
    })
    assert.deepEqual(album,[4,'+3'])
    console.log('PASS: Android intent, browser fallback, no duplicate joins and album overflow')
  }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
