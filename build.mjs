// Reuse the shipped web chat, without adding Google or cloud controls to LAN builds.
import {readFileSync,writeFileSync,cpSync,mkdirSync} from 'node:fs'
process.chdir(import.meta.dirname)
const read=file=>readFileSync(file,'utf8')
const web='web/'
mkdirSync('public',{recursive:true})
for(const [src,dst] of [
  [web+'plyr','plyr'],[web+'plusjakartasans-OFL.txt','OFL.txt'],
  [web+'jakarta_regular.ttf','regular.ttf'],[web+'jakarta_bold.ttf','bold.ttf'],
  ['node_modules/qrcode-generator/dist/qrcode.js','qr.js'],['src/cloud.css','cloud.css']
])cpSync(src,'public/'+dst,{recursive:true})
let html=read(web+'chat.html')
function replace(marker,text){
  if(html.split(marker).length!==2)throw Error('Check web chat integration: '+marker)
  html=html.replace(marker,()=>text)
}
function between(start,end,value){
  const i=html.indexOf(start),j=html.indexOf(end,i)
  if(i<0||j<i)throw Error('Missing web chat integration point '+start)
  html=html.slice(0,i)+value+html.slice(j)
}
replace('<section id="people">','<div id="cloudTools"></div><section id="people">')
if(process.argv[2]==='--local'){
  replace('</style>',read('src/cloud.css')+'</style>')
  replace('<h1>Gabung LTC Chat',read('src/panels.html').split('<dialog id="invitation">')[0]+'<h1>Gabung LTC Chat')
  replace('const roomKey=',read('src/cloud.js').split('function connectionError')[0]+'\nconst roomKey=')
  replace("lang=style.lang||'id'",`Object.assign(defaults,{
      theme:style.amoled?'amoled':(style.dark?'dark':'light')+(style.glass?'Blur':''),
      accent:style.accent||defaults.accent,font:style.system?'system':'jakarta',language:style.lang||'id'
    })
    try{appearance={...defaults,...JSON.parse(localStorage.getItem('notify.appearance')||'{}')}}catch{}
    lang=appearance.language`)
  replace("  document.querySelector('header .logo')",`  document.body.append($('look'))
  settingsUI()
  button($('cloudTools'),tr('Tampilan','Appearance'),()=>{$('settings').close();$('look').showModal()})
  document.querySelector('header .logo')`)
  new Function(html.split('<script>')[1].split('</script>')[0])
  writeFileSync(process.argv[3],html)
  process.exit(0)
}
replace('</style>','</style><link rel="stylesheet" href="/cloud.css">')
replace('<script src="/plyr/plyr.min.js">','<script src="/qr.js"></script><script src="/plyr/plyr.min.js">')
replace('<h1>Gabung LTC Chat',read('src/panels.html')+'<h1>Gabung LTC Chat')
replace('const roomKey=', read('src/cloud.js')+'\nconst roomKey=')
replace("lang=style.lang||'id'","cloudConfigured=style.configured;lang=appearance.language")
between("  if(location.protocol==='https:')document.querySelector", "  document.querySelector('header .logo')", "  await setupCloud()\n")
replace('  await completeDeparture()', '  if(startup.has("failed")||startup.has("denied")||await signInOwner())return\n  await chooseAndroidClient()\n  await completeDeparture()')
replace('  user=session','  user=session\n  cloudControls()')
replace('  members=data.members','  members=data.members\n  if(!data.invited)closeInvite()')
replace('  forgetTicket(user.ticket)','  closeInvite()\n  forgetTicket(user.ticket)')
replace("    if(me()?.admin)button(box,locked?",`    if(me()?.admin)button(box,tr('Tautan undangan permanen','Permanent invite link'),manageLink)
    if(me()?.admin)button(box,locked?`)
replace('  if(inviteCode){','  if(inviteCode || permanentKey){')
replace("    enterSession(await post('join',{code:$('code').value,name}))",`    const link=permanentKey
    permanentKey=''
    enterSession(await post('join',{code:$('code').value,name,link,installation:installationId()}))`)
replace('  closeInvite()\n  forgetTicket(user.ticket)',"  $('permanent').close()\n  closeInvite()\n  forgetTicket(user.ticket)")
replace("if(me()?.admin&&!p.admin){","if(me()?.admin && p.id!=='host' && (!p.admin||user.id==='host')){")
replace("        control(p.muted?",`        if(user.id==='host')control(p.admin?'demote':'promote',p.admin?tr('Turunkan','Demote'):tr('Jadikan admin','Promote'),()=>action('promote',p.id,!p.admin))
        if(!p.admin)control(p.muted?`)
replace("      if(location.protocol==='https:'){",`      if('WebSocket' in window && failures<2){
        clearTimeout(watchdog)
        await liveChat(attempt.signal,()=>{offline=false;failures=0})
        throw Error('Disconnected')
      }
      {`)
between("      const res=await fetch('/events'",'    }catch{}finally{','')
replace("if(res.status===401&&!user.ticket){denied=401;break}", "if(res.status===401){offline=true;throw Error()}")
replace("if(attempt===2&&res?.status===500)", "if(res?.status===502)throw Error(tr('Periksa koneksi Google Drive pemilik','Check the owner’s Google Drive connection'))\n        if(attempt===2&&res?.status===500)")
html=html
  .replace('Host device storage full','Google Drive storage full')
  .replace('Penyimpanan perangkat admin penuh','Penyimpanan Google Drive penuh')
  .replace('Host could not write the file','Could not save the file to Google Drive')
  .replace('Perangkat admin gagal menyimpan file','Gagal menyimpan file di Google Drive')
const code=html.split('<script>')[1].split('</script>')[0]
new Function(code)
writeFileSync('public/cloud.js',code)
writeFileSync('public/index.html',html.replace('<script>'+code+'</script>','<script src="/cloud.js"></script>'))
