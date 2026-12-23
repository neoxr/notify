const {chromium}=require('playwright')
const assert=require('node:assert/strict')
;(async()=>{
 const {runtime}=await import('./runtime.mjs')
 const {mf}=runtime()
 let browser
 try{
  const {origin}=await mf.ready
  browser=await chromium.launch({executablePath:process.env.CHROME_PATH||undefined})
  const errors=[],sockets=[]
  async function tab(mobile){
   const ctx=await browser.newContext({viewport:mobile?{width:375,height:780}:{width:1280,height:900}})
   const page=await ctx.newPage()
   page.setDefaultTimeout(6000)
   page.on('websocket',ws=>ws.on('framereceived',event=>sockets.push(event.payload)))
   page.on('pageerror',e=>errors.push(e.message))
   page.on('console',m=>{if(m.type()==='error') console.log(m.text().slice(0,130))})
   return page
  }
  const host=await tab(false),guest=await tab(true)
  // Simulate Google's consent redirect, never navigate to a real Google account.
  await host.route('**/connect',async route=>{
   const response=await route.fetch()
   const auth=new URL((await response.json()).url)
   await route.fulfill({response,json:{url:origin+'/oauth/callback?code=owner&state='+auth.searchParams.get('state')}})
  })
  await host.goto(origin+'/?failed=drive_api')
  await host.getByText(/Enable Google Drive API/).waitFor()
  await host.goto(origin)
  await host.locator('#drive').waitFor()
  await host.evaluate(()=>document.fonts.ready)
  if(process.env.PREVIEW_DIR)await host.screenshot({path:process.env.PREVIEW_DIR+'/welcome.png'})
  await host.fill('#name','Raka')
  await host.click('#drive')
  await host.click('#options')
  await host.locator('#cloudTools button').first().click()
  await host.locator('#invitation[open]').waitFor()
  if(process.env.PREVIEW_DIR){
    await host.waitForTimeout(320)
    await host.screenshot({path:process.env.PREVIEW_DIR+'/invite.png'})
  }
  const code=await host.locator('#invitePin').innerText()
  assert.match(code,/^[A-HJ-NP-Z2-9]{6}$/)
  await guest.goto(origin+'/#'+code)
  await guest.fill('#message','Halo dari web 👋')
  await guest.click('#send')
  await host.getByText('Halo dari web 👋').waitFor()
  assert(await host.locator('#invitation').isHidden())
  assert(sockets.some(v=>v.includes('Halo dari web')))
  await guest.setInputFiles('#pick',{name:'sample.txt',mimeType:'text/plain',buffer:Buffer.from('hello')})
  await guest.click('#uploadNow')
  await host.getByText('sample.txt',{exact:false}).first().waitFor()
  await guest.click('#options')
  await guest.locator('#cloudTools button').last().click()
  await guest.selectOption('#lookTheme','dark')
  await guest.click('#swatches button:nth-child(3)')
  if(process.env.PREVIEW_DIR)await guest.waitForTimeout(320)
  if(process.env.PREVIEW_DIR)await guest.screenshot({path:process.env.PREVIEW_DIR+'/appearance.png'})
  await guest.click('#saveLook')
  await guest.reload()
  await guest.getByText('Halo dari web 👋').waitFor()
  assert(await guest.locator('html').evaluate(e=>e.classList.contains('dark')&&e.style.getPropertyValue('--action')==='#84d6ff'))
  assert(await guest.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
  if(process.env.PREVIEW_DIR){
    await host.click('#options')
    await host.waitForTimeout(320)
    await host.screenshot({path:process.env.PREVIEW_DIR+'/room.png'})
  }
  await host.close()
  await guest.fill('#message','Owner offline')
  await guest.click('#send')
  await guest.getByText('Owner offline').waitFor()
  assert.deepEqual(errors,[])
  console.log('PASS: host OAuth redirect, invitation, desktop and mobile chat, owner offline, appearance and resume')
 }finally{await browser?.close();await mf.dispose()}
})().catch(e=>{console.error(e);process.exitCode=1})
