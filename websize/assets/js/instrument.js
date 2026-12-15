'use strict'
;(()=>{
// Fret and finger pairs in standard tuning, bass to treble.
const shapes={
 Am:['x02210','002310'],C:['x32010','032010'],G:['320003','210003'],
 F:['133211','134211'],Em:['022000','023000'],D:['xx0232','000132']
}
const midi=[40,45,50,55,59,64],tuning=['E','A','D','G','B','e']
let chord='Am',audio,master,sound=true
const count=5,rows=[],pending=new Set()
function startAudio(){
 if(!sound||!(window.AudioContext||window.webkitAudioContext))return
 if(!audio){
 audio=new (window.AudioContext||window.webkitAudioContext)()
 master=audio.createGain();master.gain.value=.68
 const eq=audio.createBiquadFilter();eq.type='peaking';eq.frequency.value=235;eq.Q.value=1.1;eq.gain.value=2.5
 const limiter=audio.createDynamicsCompressor()
 master.connect(eq).connect(limiter).connect(audio.destination)
 }
 if(audio.state==='suspended')audio.resume().catch(()=>{})
}
// Fractional-delay plucked string with a short attack and damped high partials.
function pick(note){
 if(!sound||!audio)return
 const hz=440*2**((note-69)/12),sr=audio.sampleRate
 const delay=sr/hz-.5,period=Math.floor(delay),mix=delay-period
 const buffer=audio.createBuffer(1,Math.floor(sr*3.4),sr),data=buffer.getChannelData(0)
 const position=.17+Math.random()*.09
 for(let h=1;h<=Math.min(35,Math.floor(10000/hz));h++){
 const amp=.35*Math.sin(Math.PI*h*position)/h**1.15,phase=Math.random()*.3
 for(let i=0;i<period+2;i++)data[i]+=amp*Math.sin(2*Math.PI*h*hz*i/sr+phase)
 }
 const loss=Math.pow(.115,1/hz)
 for(let i=period+2;i<data.length;i++){
 const j=i-period
 data[i]=.5*loss*((1-mix)*data[j]+data[j-1]+mix*data[j-2])
 }
 for(let i=0;i<sr*.002;i++)data[i]*=i/(sr*.002)
 const src=audio.createBufferSource();src.buffer=buffer;src.connect(master);src.start()
}
function pluck(n,f){
 const row=rows[n]
 row.classList.remove('ring');void row.offsetWidth;row.classList.add('ring')
 const key=row.children[f]
 key.classList.add('plucked');clearTimeout(key.timer);key.timer=setTimeout(()=>key.classList.remove('plucked'),350)
 pick(midi[n]+f)
}
function strum(){
 startAudio();pending.forEach(clearTimeout);pending.clear()
 let delay=0
 Array.from(shapes[chord][0]).forEach((v,n)=>{
 if(v==='x')return
 const id=setTimeout(()=>{pending.delete(id);pluck(n,Number(v))},delay)
 pending.add(id);delay+=45
 })
}
function draw(){
 const [frets,fingers]=shapes[chord]
 $$('#chords button').forEach(b=>b.setAttribute('aria-pressed',b.textContent===chord))
 rows.forEach((row,n)=>{
 const f=Number(frets[n]),dot=row.querySelector('.finger')
 row.querySelector('em').textContent=f===0?'○':isNaN(f)?'×':''
 dot.textContent=f>0?fingers[n]:''
 dot.style.opacity=f>0?1:0
 if(f>0)dot.style.setProperty('--pos',((f-.5)/count*100)+'%')
 })
 $('#shape').textContent=chord+'   '+[...frets].join('  ')
}
for(const name of Object.keys(shapes)){
 const b=document.createElement('button')
 b.textContent=name;b.onclick=()=>{chord=name;draw();strum()}
 $('#chords').append(b)
}
for(let f=1;f<=count;f++)$('#frets').insertAdjacentHTML('beforeend','<span><small>'+f+'</small>'+([3,5].includes(f)?icon('star'):'')+'</span>')
for(let n=5;n>=0;n--){
 const row=document.createElement('div');row.className='string'
 row.style.cssText='--y:'+((5-n)*20)+'%;--h:'+(n===5?1:1.2+(5-n)*.4)+'px'
 for(let f=0;f<=count;f++){
 const b=document.createElement('button')
 if(f===0)b.innerHTML=tuning[n]+'<em></em>'
 b.tabIndex=n===5&&f===0?0:-1
 b.onfocus=()=>{
 const last=$('#strings button[tabindex="0"]')
 if(last!==b){if(last)last.tabIndex=-1;b.tabIndex=0}
 }
 b.onkeydown=e=>{
 if(e.altKey||e.ctrlKey||e.metaKey)return
 const moves={ArrowLeft:[n,f-1],ArrowRight:[n,f+1],ArrowUp:[n+1,f],ArrowDown:[n-1,f],Home:[n,0],End:[n,count]}
 if(!Object.hasOwn(moves,e.key))return
 e.preventDefault()
 const [string,fret]=moves[e.key]
 if(fret>=0&&fret<=count)rows[string]?.children[fret].focus()
 }
 b.onclick=()=>{startAudio();pluck(n,f)}
 row.append(b)
 }
 row.insertAdjacentHTML('beforeend','<span class="finger" aria-hidden="true"></span>')
 rows[n]=row;$('#strings').append(row)
}
function label(){
 rows.forEach((row,n)=>[...row.querySelectorAll('button')].forEach((b,f)=>b.setAttribute('aria-label',(6-n)+' · '+tuning[n]+' · '+t('fnum')+' '+f)))
}
document.addEventListener('translated',label);label();draw()
$('#strum').onclick=()=>{if(!sound)toggleSound();strum()}
function toggleSound(){
 sound=!sound;$('#volume').setAttribute('aria-pressed',sound)
 if(audio)master.gain.setTargetAtTime(sound?.68:0,audio.currentTime,.01)
}
$('#volume').onclick=toggleSound
})()
