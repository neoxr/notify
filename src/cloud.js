const startup=new URLSearchParams(location.search)
const defaults={theme:'system',accent:'#b8f45b',font:'jakarta',corner:'soft',size:100,
  language:navigator.language.startsWith('id')?'id':'en'}
let cloudConfigured=false
let appearance={...defaults}
try{Object.assign(appearance,JSON.parse(localStorage.getItem('notify.appearance')||'{}'))}catch{}
const systemDark=matchMedia('(prefers-color-scheme: dark)')
function applyLook(){
  const root=document.documentElement
  const {theme,font,corner,size,accent}=appearance
  const dark=theme==='system'?systemDark.matches:['dark','darkBlur','amoled'].includes(theme)
  root.classList.toggle('dark',dark)
  root.classList.toggle('glass',theme.endsWith('Blur'))
  for(const [key,color] of [['--bg','#000'],['--paper','#111']]){
    if(theme==='amoled')root.style.setProperty(key,color)
    else root.style.removeProperty(key)
  }
  root.style.setProperty('--corner',({soft:14,round:24,square:4})[corner]+'px')
  root.style.setProperty('--scale',size/100)
  root.style.setProperty('--action',accent)
  const [r,g,b]=accent.slice(1).match(/../g).map(hex=>{
    const c=parseInt(hex,16)/255
    return c<=.04045?c/12.92:((c+.055)/1.055)**2.4
  })
  root.style.setProperty('--on',.2126*r+.7152*g+.0722*b>.18?'black':'white')
  document.body.style.fontFamily=font==='system'?'system-ui,sans-serif':'Jakarta,system-ui,sans-serif'
  for(const sw of $('swatches').children)sw.setAttribute('aria-pressed',sw.value===accent)
}
systemDark.onchange=applyLook
function settingsUI(){
  const label=tr('Tampilan','Appearance')
  $('openAppearance').textContent=$('lookTitle').textContent=label
  $('openAppearance').onclick=()=>$('look').showModal()
  function choose(id,key,title,options){
    const field=$(id)
    document.querySelector('[for='+id+']').textContent=title
    for(const [k,v] of Object.entries(options))field.add(new Option(v,k))
    field.onchange=()=>{appearance[key]=field.value;applyLook()}
  }
  const sys=tr('Sistem','System')
  choose('lookTheme','theme',tr('Tema','Theme'),{system:sys,light:tr('Terang','Light'),dark:tr('Gelap','Dark'),darkBlur:'Dark Blur',lightBlur:'Light Blur',amoled:'AMOLED'})
  choose('lookFont','font','Font',{jakarta:'Plus Jakarta Sans',system:sys})
  choose('lookCorner','corner',tr('Sudut kartu','Card corners'),{square:tr('Kotak','Square'),soft:'Soft',round:tr('Bulat','Round')})
  choose('lookLanguage','language',tr('Bahasa','Language'),{en:'English',id:'Bahasa Indonesia'})
  $('accentLabel').textContent=tr('Warna aksen','Accent color')
  document.querySelector('.customColor span').textContent=tr('Warna sendiri','Custom color')
  for(const color of ['#b8f45b','#6be9bd','#84d6ff','#c4abff','#ffa6cc','#ff9682','#ffbf78','#ffda60']){
    const sw=button($('swatches'),'',()=>{appearance.accent=$('customAccent').value=color;applyLook()})
    sw.setAttribute('aria-label',color)
    sw.style.setProperty('--swatch',sw.value=color)
  }
  $('customAccent').oninput=e=>{appearance.accent=e.target.value;applyLook()}
  $('lookSize').oninput=()=>{
    appearance.size=+$('lookSize').value
    document.querySelector('[for=lookSize]').textContent=tr('Ukuran teks','Text size')+' · '+appearance.size+'%'
    applyLook()
  }
  const refresh=()=>{
    for(const key of ['theme','font','corner','size','language'])$('look'+key[0].toUpperCase()+key.slice(1)).value=appearance[key]
    $('customAccent').value=appearance.accent
    $('lookSize').oninput()
  }
  refresh()
  let saved={...appearance}
  $('resetLook').textContent=tr('Atur ulang','Reset')
  $('resetLook').onclick=()=>{appearance={...defaults};refresh()}
  $('saveLook').textContent=tr('Simpan','Save')
  $('saveLook').onclick=()=>{
    try{localStorage.setItem('notify.appearance',JSON.stringify(appearance))}catch{return}
    saved={...appearance}
    $('look').close()
    if(appearance.language!==lang)location.reload()
  }
  $('look').onclose=()=>{appearance={...saved};refresh()}
}
async function setupCloud(){
  for(const id of ['look','invitation'])document.body.append($(id))
  settingsUI()
  $('heading').textContent='Cloud Chat'
  document.title=title='Notify · Cloud Chat'
  const intro=document.querySelector('#welcome p')
  intro.textContent=tr('Masukkan kode undangan untuk bergabung.','Enter your invitation code to join.')
  const note=document.querySelector('#welcome p:last-child')
  const drive=document.createElement('button')
  drive.id='drive'
  note.before(drive)
  drive.innerHTML='<svg viewBox="0 0 32 28" aria-hidden="true"><path fill="#0f9d58" d="M0 19L11 0h10L10 19z"/><path fill="#fbbc04" d="M11 0h10l11 19H22z"/><path fill="#4285f4" d="M0 19h32l-5 9H5z"/></svg>'
  drive.append(tr('Hubungkan Google Drive','Connect Google Drive'))
  note.textContent=tr('Khusus pemilik ruang. File disimpan di folder Notify Chat di Drive.','Room owner only. Files are stored in Notify Chat on Drive.')
  if(!cloudConfigured){
    drive.disabled=true
    note.textContent=tr('Pemilik perlu mengatur Google OAuth di Worker.','The owner needs to configure Google OAuth on this Worker.')
  }
  drive.onclick=async()=>{
    drive.disabled=true
    try{
      sessionStorage.setItem('ownerName',$('name').value.trim()||'Host')
      const auth=await post('connect',{})
      location.assign(auth.url)
    }catch(e){drive.disabled=false;roomNotice(failure(e))}
  }
  if(startup.has('denied'))roomNotice(tr('Gunakan akun pemilik dan izinkan Drive.','Use the owner account and grant Drive access.'))
  if(startup.has('failed'))roomNotice(tr('Google Drive belum terhubung. Coba lagi.','Drive connection failed. Please retry.'))
}
async function signInOwner(){
  if(!startup.has('connected'))return false
  try{
    const owner=await post('host',{name:sessionStorage.getItem('ownerName')})
    enterSession(owner)
    return true
  }catch(e){roomNotice(tr('Sesi Google kedaluwarsa. Hubungkan ulang.','Google session expired. Connect again.'));return false}
}
let inviteTimer
function closeInvite(){clearTimeout(inviteTimer);$('invitation').close()}
async function inviteGuest(){
  try{
    const {code,until}=await post('invite',{})
    const link=location.origin+'/#'+code
    const qr=qrcode(0,'M')
    qr.addData(link)
    qr.make()
    $('qr').innerHTML=qr.createSvgTag({scalable:true})
    $('invitePin').textContent=code
    document.querySelector('#invitation strong').textContent=tr('Undang peserta','Invite participant')
    document.querySelector('#invitation p').textContent=tr('Sekali pakai · Berlaku 5 menit','One use · Valid for 5 minutes')
    $('copyInvite').textContent=tr('Salin tautan','Copy link')
    $('copyInvite').onclick=async()=>{
      try{await navigator.clipboard.writeText(link);$('copyInvite').textContent=tr('Disalin','Copied')}
      catch{prompt(tr('Salin tautan','Copy link'),link)}
    }
    $('closeInvite').textContent=tr('Tutup','Close')
    $('closeInvite').onclick=closeInvite
    $('settings').close()
    $('invitation').showModal()
    clearTimeout(inviteTimer)
    inviteTimer=setTimeout(closeInvite,Math.max(0,until-Date.now()))
  }catch(e){$('settings').close();toast(failure(e))}
}
function cloudControls(){
  const tools=$('cloudTools')
  tools.replaceChildren()
  if(user.id==='host'){
    $('leave').textContent=tr('Keluar','Sign out')
    button(tools,tr('Undang','Invite'),inviteGuest)
    button(tools,tr('Batas file','File limit'),()=>{
      const n=prompt(tr('Ukuran maksimal dalam MiB (1–5120)','Maximum file size in MiB (1–5120)'),limit)
      if(n!==null&&Number.isInteger(+n)&&+n>0&&+n<=5120)action('limit',String(+n))
    })
    button(tools,tr('Hapus untuk semua','Clear for everyone'),async()=>{
      if(!confirm(tr('Hapus semua pesan dan file ruang dari Drive?','Delete all room messages and shared files from Drive?')))return
      try{await post('clear',{all:true});$('settings').close()}catch(e){toast(failure(e))}
    })
    button(tools,tr('Hubungkan ulang Drive','Reconnect Drive'),()=>$('drive').click())
  }else $('leave').textContent=tr('Keluar','Leave')
  button(tools,tr('Tampilan','Appearance'),()=>{$('settings').close();$('look').showModal()})
}
async function liveChat(signal,ready){
  const {key}=await post('socket',{})
  if(signal.aborted)return
  const url=new URL('/live',location.origin)
  url.protocol=location.protocol==='https:'?'wss:':'ws:'
  url.searchParams.set('key',key)
  await new Promise(resolve=>{
    const socket=new WebSocket(url)
    const cancel=()=>socket.close()
    const timeout=setTimeout(cancel,12000)
    signal.addEventListener('abort',cancel,{once:true})
    socket.onmessage=e=>{
      if(signal.aborted)return
      clearTimeout(timeout)
      ready()
      display(JSON.parse(e.data))
    }
    socket.onclose=()=>{
      clearTimeout(timeout)
      signal.removeEventListener('abort',cancel)
      resolve()
    }
  })
}
