'use strict'
const $=s=>document.querySelector(s), $$=s=>[...document.querySelectorAll(s)]
const root=document.documentElement
const icons={
 globe:'<circle cx="12" cy="12" r="9.5"/><ellipse cx="12" cy="12" rx="4.5" ry="9.5"/><path d="M2.5 12h19"/>',
 sun:'<circle cx="12" cy="12" r="4.2"/><path d="M12 1v3m0 16v3M1 12h3m16 0h3M4 4l2.3 2.3m11.4 11.4L20 20M4 20l2.3-2.3M17.7 6.3 20 4"/>',
 moon:'<path d="M21 13A9.4 9.4 0 0 1 11 3a9.35 9.35 0 1 0 10 10Z"/>',
 down:'<path d="m6 9 6 6 6-6"/>',left:'<path d="m14 6-6 6 6 6"/>',right:'<path d="m10 6 6 6-6 6"/>',menu:'<path d="M3 5h18M3 12h18M3 19h18"/>',
 download:'<path d="M12 2v13m-5-5 5 5 5-5M3 15v4q0 2 2 2h14q2 0 2-2v-4"/>',
 android:'<path d="M1 18a11 11 0 0 1 22 0Z" fill="currentColor" stroke="none"/><path d="m5 4 3 5m11-5-3 5"/><g fill="var(--on-accent)" stroke="none"><circle cx="7.1" cy="13.4" r="1.1"/><circle cx="16.9" cy="13.4" r="1.1"/></g>',
 git:'<path stroke="none" fill="currentColor" d="M12 .8C5.66.8.5 5.96.5 12.3c0 5.08 3.29 9.38 7.87 10.9.58.1.79-.24.79-.55v-2.13c-3.2.69-3.87-1.35-3.87-1.35-.52-1.32-1.28-1.67-1.28-1.67-1.04-.71.08-.7.08-.7 1.16.08 1.76 1.19 1.76 1.19 1.02 1.76 2.69 1.25 3.35.96.11-.74.4-1.25.73-1.54-2.55-.29-5.24-1.28-5.24-5.68 0-1.26.45-2.28 1.18-3.09-.12-.29-.51-1.46.12-3.04 0 0 .96-.31 3.16 1.18a10.86 10.86 0 0 1 5.75 0c2.2-1.49 3.17-1.18 3.17-1.18.63 1.58.23 2.75.11 3.04a4.48 4.48 0 0 1 1.19 3.09c0 4.42-2.69 5.38-5.25 5.67.41.36.78 1.06.78 2.15v3.1c0 .32.21.66.8.55a11.5 11.5 0 0 0-3.7-22.4Z"/>',
 star:'<path fill="currentColor" stroke="none" d="M12 0c1.2 9.5 2.5 10.8 12 12-9.5 1.2-10.8 2.5-12 12C10.8 14.5 9.5 13.2 0 12 9.5 10.8 10.8 9.5 12 0"/>',
 wave:'<path d="M2 10v4m4-8v12m4-15v18m4-13v8m4-11v14m4-9v4"/>',
 pause:'<path d="M8 4v16m8 0V4" stroke-width="5" stroke-linecap="butt"/>',
 play:'<path fill="currentColor" d="M6 4q0-2 2-1l13 8q1 1 0 2L8 21q-2 1-2-1Z"/>',
 volume:'<path d="M2 9h4l6-5v16l-6-5H2Zm14-1a6 6 0 0 1 0 8m3-11a10 10 0 0 1 0 14"/>',
 mute:'<path d="M2 9h4l6-5v16l-6-5H2Zm14 0 6 6m0-6-6 6"/>',
 close:'<path d="m5 5 14 14M5 19 19 5"/>',zoom:'<circle cx="10" cy="10" r="7"/><path d="M16 16l6 6M7 10h6m-3-3v6"/>',
 plus:'<path d="M4 12h16M12 4v16"/>',minus:'<path d="M4 12h16"/>',
 chord:'<rect x="4" y="3" width="16" height="18" rx="1"/><path d="M4 9h16M4 15h16M9 3v18m6-18v18"/><circle fill="currentColor" cx="9" cy="12" r="1.5"/>',
 circle:'<circle cx="12" cy="12" r="9.5"/><circle cx="12" cy="12" r="4.5"/><path d="m12 2.5 0 5m8-1-4 3M4 6.5l4 3m4 7v5m-8-4 4-3m8 0 4 3"/>',
 transpose:'<path d="M3 7h7m4 0h7M3 17h3m5 0h10"/><circle cx="12" cy="7" r="2.3"/><circle cx="8" cy="17" r="2.3"/>',
 practice:'<path d="M9 3h6l6 18H3L9 3Zm-3 12h12m-6 0 7-12m-4 5 3 2"/>',
 tab:'<path d="M2 5h20M2 10h20M2 15h8M2 20h6m11-3V9l3-1"/><ellipse cx="16" cy="18" rx="3" ry="2.4"/>',
 check:'<path d="m4 12 5 5L20 6"/>'
}
function icon(name){return '<svg aria-hidden="true" viewBox="0 0 24 24" data-icon="'+name+'" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">'+icons[name]+'</svg>'}
$$('i[data-icon]').forEach(i=>i.outerHTML=icon(i.dataset.icon))
function persist(k,v){try{localStorage.setItem(k,v)}catch{}}
function preferredLocale(){
 try {
  const saved=localStorage.getItem('fl-lang')
  if(Object.hasOwn(locales,saved))return saved
 } catch {}
 for(const language of navigator.languages?.length ? navigator.languages : [navigator.language]){
  const tag=language.toLowerCase(),code=tag.split('-')[0]
  if(code==='zh')return /^zh-(hant|tw|hk|mo)(-|$)/.test(tag)?'zh-TW':'zh-CN'
  if(Object.hasOwn(locales,code))return code
 }
 return 'en'
}
let locale=preferredLocale(),selected=0
const t=k=>locales[locale][k], theme=()=>root.dataset.theme
const langButton=$('#language'), menuButton=$('#menu'), links=$('#links')
function navToggle(open){links.classList.toggle('open',open);menuButton.setAttribute('aria-expanded',open);menuButton.innerHTML=icon(open?'close':'menu')}
function languages(open){$('#langs').hidden=!open;langButton.setAttribute('aria-expanded',open)}
langButton.onclick=()=>{navToggle(false);languages($('#langs').hidden)}
menuButton.onclick=event=>{
  languages(false)
  const open=!links.classList.contains('open')
  navToggle(open)
  if(open && event.detail===0)links.querySelector('a').focus({preventScroll:true})
}
document.addEventListener('focusin',e=>{
  if(!e.target.closest('.langBox')&&!$('#langs').hidden)languages(false)
  if(!links.contains(e.target)&&e.target!==menuButton&&links.classList.contains('open'))navToggle(false)
})
document.addEventListener('click',e=>{
 if(!e.target.closest('.langBox'))languages(false)
 if(!e.composedPath().includes(menuButton)&&links.classList.contains('open'))navToggle(false)
})
document.addEventListener('keydown',e=>{
 if(e.key==='Escape'){if(!$('#langs').hidden)langButton.focus();if(links.classList.contains('open'))menuButton.focus();languages(false);navToggle(false)}
})
for(const [code,d] of Object.entries(locales)){
 const b=document.createElement('button');b.lang=code;b.textContent=d.lang
 b.onclick=()=>{locale=code;persist('fl-lang',code);languages(false);translate();langButton.focus()}
 $('#langs').append(b)
}
function applyTheme(value){
 if(value===theme())return
 root.dataset.theme=value
 updateVideo()
 show(selected)
}
const systemTheme=matchMedia('(prefers-color-scheme: dark)')
function followTheme(e){applyTheme(e.matches?'dark':'light')}
let followSystem=true
try { followSystem=!['light','dark'].includes(localStorage.getItem('fl-theme')) } catch {}
if(followSystem)systemTheme.addEventListener('change',followTheme)
$('#theme').onclick=()=>{
 systemTheme.removeEventListener('change',followTheme)
 applyTheme(theme()==='dark'?'light':'dark')
 persist('fl-theme',theme())
}
for(let k=0;k<36;k++){
 let b=document.createElement('b'),r=Math.random
 b.style.cssText='--x:'+(r()*100)+'%;--y:'+(8+r()*90)+'%;--s:'+(1+r()*2.4)+'px;--delay:-'+r()*10+'s;--d:'+(2+r()*4)+'s'
 $('.sparks').append(b)
}
const files=['chords','harmony','transpose','progression','tab','transcribe']
const shotPath=i=>'assets/images/'+files[i]+'-'+theme()+'.webp'
const zoom=$('#zoom'),video=$('#video')
const featurePicker=$('#featurePicker')
featurePicker.onchange=()=>show(featurePicker.selectedIndex)
function updateZoom(title){
 const screenshot=zoom.querySelector('img')
 screenshot.src=shotPath(selected)
 screenshot.alt=title
 $('#zoomCaption').textContent=title+'  ·  '+(selected+1)+' / '+files.length
}
function show(i){
 selected=(i+files.length)%files.length
 featurePicker.selectedIndex=selected
 const title=t('s'+(selected+1))
 $('#screen').src=shotPath(selected);$('#screen').alt=title
 if(zoom.open)updateZoom(title)
 $$('#featureList article').forEach((el,n)=>{
 const active=n===selected
 el.querySelector('button').setAttribute('aria-expanded',active)
 el.querySelector('span').innerHTML=icon(active?'minus':'plus')
 el.querySelector('p').hidden=!active
 $$('#dots button')[n].setAttribute('aria-pressed',active)
 })
}
function buildShowcase(){
 $('#featureList').replaceChildren();$('#dots').replaceChildren()
 featurePicker.replaceChildren()
 const glyphs=['chord','circle','transpose','practice','tab','wave']
 files.forEach((_,i)=>{
 featurePicker.add(new Option(t('s'+(i+1)),String(i)))
 const el=document.createElement('article')
 el.innerHTML='<h3><button aria-controls="desc'+i+'">'+icon(glyphs[i])+t('s'+(i+1))+'<span></span></button></h3><p id="desc'+i+'">'+t(i===5?'audio':'k'+(16+i*2))+'</p>'
 el.querySelector('button').onclick=()=>show(i)
 $('#featureList').append(el)
 const dot=document.createElement('button');dot.setAttribute('aria-label',t('s'+(i+1)));dot.onclick=()=>show(i);$('#dots').append(dot)
 })
 show(selected)
}
$$('.prev').forEach(b=>b.onclick=()=>show(selected-1))
$$('.next').forEach(b=>b.onclick=()=>show(selected+1))
$('#shot').onclick=()=>{
 updateZoom($('#screen').alt)
 zoom.showModal()
}
zoom.onkeydown=e=>{if(['ArrowLeft','ArrowRight'].includes(e.key))show(selected+(e.key==='ArrowLeft'?-1:1))}
for(const el of [zoom,$('#shot')]){
 let x,y
 el.addEventListener('touchstart',e=>{x=e.touches[0].clientX;y=e.touches[0].clientY},{passive:true})
 el.addEventListener('touchend',e=>{let dx=e.changedTouches[0].clientX-x;if(Math.abs(dx)>40&&Math.abs(dx)>Math.abs(e.changedTouches[0].clientY-y))show(selected+(dx<0?1:-1))},{passive:true})
}
function updateVideo(){
 const time=video.currentTime,playing=!video.paused
 video.src=$('#direct').href='assets/videos/audio-to-tab-'+theme()+'.mp4'
 video.onloadedmetadata=()=>{if(time)video.currentTime=time;videoProgress();if(playing)video.play().catch(()=>{})}
}
function videoProgress(){
 const duration=video.duration
 $('.videoStatus').hidden=!Number.isFinite(duration)||duration<=0
 if($('.videoStatus').hidden)return
 const stamp=seconds=>Math.floor(seconds/60)+':'+String(Math.floor(seconds%60)).padStart(2,'0')
 const progress=$('#videoProgress')
 progress.max=duration
 progress.value=video.currentTime
 $('#videoTime').textContent=stamp(video.currentTime)+' / '+stamp(duration)
}
video.ontimeupdate=video.ondurationchange=videoProgress
$('#watch').onclick=()=>{video.scrollIntoView({block:'center'});if(video.paused)video.play().catch(()=>{$('#direct').focus()});else video.pause()}
function playbackButton(){
 const active=!video.paused
 $('#watch').innerHTML=icon(active?'pause':'play')+'<span>'+t(active?'pause':'v0')+'</span>'
}
video.onplay=video.onpause=playbackButton
$$('dialog').forEach(el=>{
 el.querySelector('.close').onclick=()=>el.close()
 el.onclick=e=>{if(e.target===el&&(!e.clientX||el===zoom||e.clientX<el.getBoundingClientRect().left||e.clientX>el.getBoundingClientRect().right||e.clientY<el.getBoundingClientRect().top||e.clientY>el.getBoundingClientRect().bottom))el.close()}
})
function translate(){
 root.lang=locale;document.title=t('title')
 $('meta[name=description]').content=t('desc')
 $$('[data-t]').forEach(el=>el.innerHTML=t(el.dataset.t))
 $$('[data-label]').forEach(el=>{const label=t(el.dataset.label);el.setAttribute('aria-label',label);if(el.tagName==='BUTTON')el.title=label})
 $$('#langs button').forEach(b=>b.setAttribute('aria-pressed',b.lang===locale))
 $('#swatches').innerHTML=['var(--accent)','#a96e3d','#00c5ca','#8b909d','#e9a1ab'].map((color,i)=>'<li><b style="--color:'+color+'"></b>'+t('t'+(i+1))+'</li>').join('')
 $('#privacyList').innerHTML=[30,32,34,36].map(n=>'<li>'+icon('check')+'<h3>'+t('k'+n)+'</h3><p>'+t('k'+(n+1))+'</p></li>').join('')
 buildShowcase();playbackButton()
 document.dispatchEvent(new Event('translated'))
}
translate();updateVideo()

const archLabels = {
  'arm64-v8a': 'a_arm64', 'armeabi-v7a': 'a_arm32',
  universal: 'a_uni', x86_64: 'a_x64', x86: 'a_x86'
}

function downloadBase(value) {
  if (typeof value !== 'string' || !value.startsWith('https://')) return ''
  try {
    const url = new URL(value)
    if (url.username || url.password || /[?#]/.test(url.href)) return ''
    return url.href.endsWith('/') ? url.href : url.href + '/'
  } catch {
    return ''
  }
}

function parseRelease(data) {
  const isDigest = value => typeof value === 'string' && /^[0-9a-f]{64}$/i.test(value)
  if (!data || typeof data.version !== 'string' || !/^\d+\.\d+\.\d+$/.test(data.version)) return null
  if (!Number.isSafeInteger(data.versionCode) || data.versionCode < 1 ||
      data.tag !== data.versionCode + '-' + data.version) return null
  const githubBase = downloadBase(data.githubBase)
  if (!/^https:\/\/github\.com\/[\w.-]+\/[\w.-]+\/releases\/download\//.test(githubBase) ||
      !githubBase.endsWith('/releases/download/' + data.tag + '/')) return null
  if (data.certSha256 != null && !isDigest(data.certSha256)) return null
  if (!Array.isArray(data.files) || !data.files.length) return null
  const seen = new Set()
  for (const file of data.files) {
    if (!file || typeof file.arch !== 'string' || !Object.hasOwn(archLabels, file.arch) ||
        seen.has(file.arch) || file.file !== 'app-release-' + file.arch + '.apk' ||
        !Number.isSafeInteger(file.size) || file.size < 1 || !isDigest(file.sha256) ||
        (file.recommended != null && typeof file.recommended !== 'boolean')) return null
    seen.add(file.arch)
  }
  const ossBase = downloadBase(data.ossBase)
  return { ...data, githubBase, ossBase: ossBase === githubBase ? '' : ossBase }
}

async function loadRelease() {
  let timeout
  try {
    const controller = new AbortController()
    timeout = setTimeout(() => controller.abort(), 5000)
    const response = await fetch('latest.json', {cache: 'no-cache', signal: controller.signal})
    return response.ok ? parseRelease(await response.json()) : null
  } catch {
    return null
  } finally {
    clearTimeout(timeout)
  }
}

function element(tag, text, className) {
  const node = document.createElement(tag)
  if (text) node.textContent = text
  if (className) node.className = className
  return node
}

function downloadLink(url, text, className) {
  const link = element('a', text, className)
  link.href = url
  return link
}

function digestDetails(label, value) {
  const details = element('details')
  const row = element('div', '', 'digest')
  const code = element('code', value)
  const copy = element('button', t('dm_copy'))
  copy.setAttribute('aria-label', t('dm_copy') + ' ' + label)
  const status = element('span', '', 'copy-status')
  status.setAttribute('role', 'status')
  let timer
  copy.onclick = async () => {
    clearTimeout(timer)
    try {
      await navigator.clipboard.writeText(value)
      status.textContent = t('dm_copied')
    } catch {
      // Leave the exact value selected if the browser denies clipboard access.
      const range = document.createRange()
      range.selectNodeContents(code)
      const selection = window.getSelection()
      selection.removeAllRanges()
      selection.addRange(range)
      status.textContent = t('dm_manual')
    }
    timer = setTimeout(() => { status.textContent = '' }, 2500)
  }
  row.append(code, copy)
  details.append(element('summary', label), row, status)
  return details
}

function renderDownloads(release) {
  function build(file) {
    const section = element('section')
    if (file.recommended) section.classList.add('recommended')
    const heading = element('h3', file.arch)
    heading.append(element('small', ' · ' + (file.size / 1048576).toFixed(1) + ' MiB'))
    const options = element('div', '', 'options')
    if (release.ossBase) {
      options.append(downloadLink(release.ossBase + file.file, t('dm_oss'), 'btn primary'))
    }
    options.append(downloadLink(release.githubBase + file.file, t('dm_gh'),
      release.ossBase ? 'btn secondary' : 'btn primary'))
    section.append(heading, element('p', t(file.recommended ? 'dm_rec' : archLabels[file.arch])),
      options, digestDetails('SHA-256', file.sha256))
    return section
  }

  const wrap = $('#builds')
  const main = release.files.find(file => file.recommended) || release.files[0]
  wrap.replaceChildren(element('div', 'v' + release.version + ' · Android 8.0+', 'version'), build(main))
  if (release.files.length > 1) {
    const extra = element('details')
    extra.append(element('summary', t('dm_more')))
    for (const file of release.files) if (file !== main) extra.append(build(file))
    wrap.append(extra)
  }
  if (release.certSha256) wrap.append(digestDetails(t('dm_cert'), release.certSha256))
  const sums = element('div', '', 'checksums')
  sums.append(downloadLink(release.githubBase + 'SHA256SUMS.txt', 'SHA256SUMS.txt (GitHub)'))
  if (release.ossBase) {
    sums.append(downloadLink(release.ossBase + 'SHA256SUMS.txt', 'SHA256SUMS.txt (OSS)'))
  }
  wrap.append(sums)
}

const downloadDialog = $('#downloads')
const downloadStatus = $('#downloadStatus')
const downloadFallback = $('#downloadFallback')
let release
function updateDownloadDialog() {
  downloadFallback.hidden = release !== null
  if (release) {
    downloadStatus.textContent = ''
    renderDownloads(release)
  } else {
    $('#builds').replaceChildren()
    downloadStatus.textContent = t(release === undefined ? 'dm_loading' : 'dm_unavailable')
  }
}

async function refreshDownloads() {
  release = undefined
  if (downloadDialog.open) updateDownloadDialog()
  release = await loadRelease()
  if (downloadDialog.open) updateDownloadDialog()
}
$('#retryDownload').onclick = () => {
  if (release !== null) return
  downloadDialog.querySelector('.close').focus({preventScroll: true})
  refreshDownloads()
}
refreshDownloads()

$$('[data-download]').forEach(link => {
  link.onclick = event => {
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
    if (!downloadDialog.showModal) return
    event.preventDefault()
    if (downloadDialog.open) return
    updateDownloadDialog()
    downloadDialog.showModal()
    downloadDialog.scrollTop = 0
  }
})
