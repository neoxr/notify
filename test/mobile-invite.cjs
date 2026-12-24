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
      if(url.pathname==='/preview/audio'){
        // Silent PCM fixture
        const wav=Buffer.alloc(32044)
        Buffer.from('52494646247d000057415645666d74201000000001000100401f0000803e00000200100064617461007d0000','hex').copy(wav)
        return route.fulfill({contentType:'audio/wav',body:wav})
      }
      if(/^\/(thumb|preview|file)\/photo/.test(url.pathname))return route.fulfill({
        contentType:'image/png',body:Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=','base64')
      })
      if(url.pathname==='/action')return route.fulfill({json:{}})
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
    await page.evaluate(()=>{
      $('welcome').hidden=true
      $('room').hidden=false
      stream=new AbortController()
      const photo={id:'photo',file:'photo.png',type:'image/png',sender:'host',at:Date.now(),size:100}
      rows=[photo]
      const item=add($('log'),'article','','mine')
      nodes.set(photo.id,item)
      attachment(add(item,'div',''),photo)
      gestures(item,photo.id)
    })
    const stage=page.locator('#log .stage').first()
    await stage.tap()
    await page.locator('.zoom.photo[open] img').waitFor()
    const close=page.locator('.zoom.photo[open] .closeMedia')
    assert.deepEqual(await close.evaluate(button=>{
      const b=button.getBoundingClientRect(),svg=button.querySelector('svg').getBoundingClientRect()
      return [b.width,b.height,getComputedStyle(button).borderRadius,
        Math.round(svg.x+svg.width/2-b.x),Math.round(svg.y+svg.height/2-b.y)]
    }),[40,40,'50%',20,20])
    const controls=page.locator('.zoom.photo footer button')
    assert.deepEqual(await controls.evaluateAll(buttons=>buttons.map(b=>
      [b.clientWidth,b.clientHeight,getComputedStyle(b).borderRadius,b.querySelectorAll('svg').length]
    )),Array(4).fill([40,40,'50%',1]))
    const image=page.locator('.zoom.photo .imageView img')
    const width=await image.evaluate(el=>el.clientWidth)
    await page.locator('.zoomControl').last().click()
    assert.ok(await image.evaluate(el=>el.clientWidth)>width)
    await page.locator('.zoomControl').first().click()
    assert.equal(await image.evaluate(el=>el.clientWidth),width)
    await close.click()
    await page.locator('.zoom').waitFor({state:'detached'})
    await stage.click()
    await page.locator('.zoom.photo[open] img').waitFor()
    await page.locator('.zoom.photo[open]').evaluate(el=>el.close())
    await page.locator('.zoom').waitFor({state:'detached'})
    await stage.click({delay:650})
    await page.locator('#actions[open]').waitFor()
    assert.equal(await page.locator('.zoom').count(),0)
    await page.locator('#actions').evaluate(el=>el.close())
    console.log('PASS: single tap, single click and long press on photo')

    await page.evaluate(()=>{
      rows=Array.from({length:6},(_,i)=>({id:'photo'+i,file:'photo'+i+'.png',type:'image/png',
        sender:'host',album:'six',size:68,at:Date.now(),download:i!==5}))
      for(const row of rows){
        const item=add($('log'),'article','','mine')
        nodes.set(row.id,item)
        attachment(add(item,'div',''),row)
      }
      groupMedia($('log'),rows)
      return openVisual(nodes.get('photo4').querySelector('.attachment'),rows[4])
    })
    const spinner=await page.evaluate(()=>{
      const row=rows[4],button=document.querySelector('.zoom footer .save')
      savingRows.set(row.id,35)
      downloadStatus(row,35)
      const before=getComputedStyle(button,'::before')
      const result=[getComputedStyle(button.querySelector('svg')).display,before.marginRight,
        before.animationName,button.clientWidth,button.clientHeight,button.disabled,
        document.querySelector('.zoom footer .size').textContent.endsWith(' · 35%')]
      savingRows.delete(row.id)
      downloadStatus(row,null)
      return result
    })
    assert.deepEqual(spinner,['none','0px','rotate',40,40,true,true])
    const [download]=await Promise.all([page.waitForEvent('download'),page.click('.zoom footer .save')])
    assert.equal(download.suggestedFilename(),'photo4.png')
    await page.keyboard.press('ArrowRight')
    await page.locator('.zoom img[alt="photo5.png"]').waitFor()
    assert.equal(await page.locator('.zoom footer .save').count(),0)
    await page.locator('.zoom').evaluate(el=>el.close())
    await page.evaluate(()=>{
      const row={id:'audio',file:'sample.wav',size:32044,type:'audio/wav',sender:'host',at:Date.now()}
      const item=add($('log'),'article','','mine')
      nodes.set(row.id,item)
      attachment(add(item,'div',''),row)
      item.querySelector("audio").loop=true
      savingRows.set(row.id,47)
      downloadStatus(row,47)
    })
    assert.match(await page.locator('.voice .size').innerText(),/ · 47%$/)
    await page.click('.voice button:first-child')
    await page.waitForFunction(()=>activeAudio&&!activeAudio.paused&&$('mini').hidden)
    await page.click('.backgroundAudio')
    await page.waitForFunction(()=>!$('mini').hidden&&!activeAudio.paused)
    assert.equal(await page.evaluate(()=>[...document.querySelectorAll('audio')].filter(a=>!a.paused).length),1)
    await page.click('#miniClose')
    assert.equal(await page.evaluate(()=>document.querySelector('.voice audio').paused),true)
    const uploads=[]
    await page.route('**/file',route=>{
      uploads.push(route.request().headers()['x-quote'])
      return route.fulfill({status:200,body:''})
    })
    const replyId='11111111-1111-4111-8111-111111111111'
    const layout=await page.evaluate(id=>{
      writable=true
      const original={id,file:'music.opus',type:'audio/opus',sender:'host',name:'User',pinned:true,at:Date.now()}
      const group=rows.slice(0,2).map(row=>({...row,quote:id}))
      rows=[original,...group]
      members=[{id:'host',admin:true,name:'User'}]
      refreshPins()
      controls()
      const log=$('log')
      for(const row of group)decorate(nodes.get(row.id),row)
      groupMedia(log,group)
      const album=nodes.get(group[0].id).closest('.album')
      beginReply(original)
      const example=add(log,'article','','mine')
      renderText(example,{text:'example',at:Date.now()},true)
      const bubble=example.querySelector('.bubble')
      return [album.querySelectorAll('blockquote').length,album.querySelector('blockquote span').textContent,
        !!album.querySelector('blockquote svg'),getComputedStyle(bubble).padding,
        getComputedStyle(bubble,'::after').clipPath.startsWith('polygon'),$('pins').clientHeight<=48]
    },replyId)
    assert.deepEqual(layout,[1,'music.opus',true,'10px',true,true])
    for(const [button,name,mime] of [['camera','test.jpg','image/jpeg'],['attach','example.pdf','application/pdf']]){
      await page.evaluate(()=>beginReply(rows[0]))
      const [picker]=await Promise.all([page.waitForEvent('filechooser'),page.click('#'+button)])
      assert.equal(await picker.element().getAttribute('accept'),button==='camera'?'image/*,video/*':null)
      await picker.setFiles({name,mimeType:mime,buffer:Buffer.from('sample')})
      await page.click('#uploadNow')
      await page.waitForFunction(()=>!busy&&!quote)
    }
    assert.deepEqual(uploads,[replyId,replyId])
    console.log('PASS: compact pin, speech tail, SVG, album quote, media and document replies')
    console.log('PASS: overflow download, view-only slide, audio transfer and progress')

    console.log('PASS: Android intent, browser fallback, no duplicate joins and album overflow')
  }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
