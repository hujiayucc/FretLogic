(function(){
var cv=document.getElementById('fb'),ctx=cv.getContext('2d'),out=document.getElementById('tab');
var R=document.documentElement,mq=matchMedia('(prefers-color-scheme: dark)');
var CH={C:[-1,3,2,0,1,0],Am:[-1,0,2,2,1,0],G:[3,2,0,0,0,3],F:[1,3,3,2,1,1],Em:[0,2,2,0,0,0],D:[-1,-1,0,2,3,2]};
var OPEN=[0,5,10,15,19,24],rmq=matchMedia('(prefers-reduced-motion: reduce)'),reduce=rmq.matches;
var W,H,cur='Am',AC,flash=[0,0,0,0,0,0],X0=70,PAD=34,dots=[],amb=[],rafId=0,visible=true;

/* FretLogicTheme.kt 流萤 (LIQUID_GLASS) fretboard palettes */
var PAL={
  light:{
    wire:'rgba(0,0,0,.28)',
    nut:'rgba(98,87,127,.62)',
    inlay:'rgba(0,0,0,.14)',
    str:[96,107,121],       /* #606B79 */
    strFlash:[118,101,159], /* #76659F */
    text:'rgba(47,48,66,.84)', /* #2F3042 */
    mute:'rgba(130,118,158,.9)', /* #82769E */
    dotCore:[118,101,159],  /* #76659F */
    dotCenter:[255,255,255],
    dotHalo:[192,172,219],  /* #C0ACDB */
    ambCols:[[162,216,209],[181,206,240],[192,172,219],[226,180,200]]
  },
  dark:{
    wire:'rgba(255,255,255,.28)',
    nut:'rgba(229,221,246,.62)',
    inlay:'rgba(255,255,255,.14)',
    str:[184,199,212],      /* #B8C7D4 */
    strFlash:[192,178,232], /* #C0B2E8 */
    text:'rgba(234,233,245,.86)', /* #EAE9F5 */
    mute:'rgba(194,183,222,.9)',  /* #C2B7DE */
    dotCore:[192,178,232],  /* #C0B2E8 */
    dotCenter:[229,221,246],/* #E5DDF6 */
    dotHalo:[192,178,232],
    ambCols:[[162,216,209],[181,206,240],[192,178,232],[226,180,200]]
  }
};
function isDark(){var dt=R.getAttribute('data-theme');return dt?dt==='dark':mq.matches}
function rgb(c,a){return 'rgba('+c[0]+','+c[1]+','+c[2]+','+a+')'}
function mix(a,b,t){return [Math.round(a[0]+(b[0]-a[0])*t),Math.round(a[1]+(b[1]-a[1])*t),Math.round(a[2]+(b[2]-a[2])*t)]}

function sy(i){return H-PAD-i*(H-2*PAD)/5}
function fx(n){var fw=(W-X0-26)/5;return X0+(n-.5)*fw}
function size(){var r=cv.getBoundingClientRect(),d=window.devicePixelRatio||1;W=r.width;H=r.height;cv.width=W*d;cv.height=H*d;ctx.setTransform(d,0,0,d,0,0);aim(true);renderOnce();schedule()}
function aim(snap){
  var c=CH[cur];
  for(var i=0;i<6;i++){
    var f=c[i],o=dots[i]||(dots[i]={x:X0-20,y:sy(i),a:0,ph:i*1.3});
    o.ty=sy(i);o.tx=f>0?fx(f):X0-20;o.ta=f<0?0:(f===0?.68:1);
    if(snap||!dots[i].init){o.x=o.tx;o.y=o.ty;o.a=o.ta;o.init=1}
  }
  out.textContent=cur+'　'+c.map(function(f){return f<0?'x':f}).join(' ');
}
for(var k=0;k<26;k++)amb.push({x:Math.random(),y:Math.random(),s:.2+Math.random()*.8,p:Math.random()*9,r:1+Math.random()*1.6,ci:k%4});

function glow(x,y,r,col,a){
  var g=ctx.createRadialGradient(x,y,0,x,y,r);
  g.addColorStop(0,rgb(col,a));
  g.addColorStop(.32,rgb(col,a*.48));
  g.addColorStop(1,rgb(col,0));
  ctx.fillStyle=g;ctx.beginPath();ctx.arc(x,y,r,0,7);ctx.fill();
}

function draw(t){
  ctx.clearRect(0,0,W,H);
  var dark=isDark(),P=dark?PAL.dark:PAL.light;
  var i,fw=(W-X0-26)/5;

  /* Inlay dots at frets 3 and 5 */
  ctx.fillStyle=P.inlay;
  [3,5].forEach(function(n){ctx.beginPath();ctx.arc(fx(n),H/2,5.5,0,7);ctx.fill()});

  /* Fret wires & nut */
  for(i=0;i<=5;i++){
    var x=X0+i*fw;
    ctx.strokeStyle=i?P.wire:P.nut;
    ctx.lineWidth=i?1:3;
    ctx.beginPath();ctx.moveTo(x,sy(5)-8);ctx.lineTo(x,sy(0)+8);ctx.stroke();
  }

  /* Strings */
  for(i=0;i<6;i++){
    var y=sy(i),fl=flash[i],w=fl*(reduce?0:Math.sin(t/38)*1.4);
    var sc=mix(P.str,P.strFlash,fl);
    ctx.strokeStyle=rgb(sc,dark?(.52+fl*.44):(.58+fl*.38));
    ctx.lineWidth=.9+(5-i)*.28;
    ctx.beginPath();ctx.moveTo(X0,y);ctx.lineTo(W-18,y+w);ctx.stroke();
    flash[i]=Math.max(0,fl-.02);
  }

  /* Fret numbers */
  ctx.fillStyle=P.text;ctx.font='12px sans-serif';ctx.textAlign='center';
  [3,5].forEach(function(n){ctx.fillText(n,fx(n),H-8)});

  /* Ambient firefly particles */
  amb.forEach(function(a){
    var m=reduce?0:1;
    var px=((a.x+Math.sin(t/4000*a.s+a.p)*.04*m)%1)*W;
    var py=(a.y+Math.cos(t/5200*a.s+a.p)*.05*m)*H;
    var b=reduce?.5:.5+.5*Math.sin(t/900*a.s+a.p);
    glow(px,py,11*a.r,P.ambCols[a.ci],(dark?.52:.62)*b*b);
  });

  /* Chord fingering firefly dots */
  dots.forEach(function(o,i){
    var e=reduce?1:.14;
    o.x+=(o.tx-o.x)*e;o.y+=(o.ty-o.y)*e;o.a+=(o.ta-o.a)*e;
    if(o.a<.02)return;
    var p=reduce?1:.86+.14*Math.sin(t/420+o.ph);
    var r=(26+flash[i]*18)*p;
    glow(o.x,o.y,r,P.dotHalo,o.a*(dark?.85:.78));
    ctx.fillStyle=rgb(P.dotCore,o.a);
    ctx.beginPath();ctx.arc(o.x,o.y,o.ta===1?6.2:4.6,0,7);ctx.fill();
    ctx.fillStyle=rgb(P.dotCenter,o.a*.92);
    ctx.beginPath();ctx.arc(o.x,o.y,o.ta===1?2.5:1.9,0,7);ctx.fill();
  });

  /* Muted string marks */
  if(CH[cur].some(function(f){return f<0})){
    ctx.fillStyle=P.mute;ctx.font='14px sans-serif';
    CH[cur].forEach(function(f,i){if(f<0)ctx.fillText('×',X0-20,sy(i)+5)});
  }
}
function isActive(){return visible&&!document.hidden}
function needsFrame(){return !reduce||flash.some(function(v){return v>0})}
function renderOnce(){if(W>0&&H>0)draw(performance.now())}
function stop(){if(rafId){cancelAnimationFrame(rafId);rafId=0}}
function schedule(){if(!rafId&&isActive()&&needsFrame())rafId=requestAnimationFrame(loop)}
function loop(t){
  rafId=0;
  if(!isActive())return;
  draw(t);
  if(needsFrame())rafId=requestAnimationFrame(loop);
}
var OUT,WAVE,CHORD_G;
function audioOut(){
  if(OUT)return OUT;
  /* Acoustic guitar harmonic spectrum (smooth PeriodicWave, zero noise/grain) */
  var H=14,re=new Float32Array(H),im=new Float32Array(H);
  var w=[0,1,.62,.42,.26,.09,.15,.10,.07,.045,.03,.022,.015,.01];
  for(var k=1;k<H;k++)im[k]=w[k];
  WAVE=AC.createPeriodicWave(re,im);
  var body=AC.createBiquadFilter();body.type='lowshelf';body.frequency.value=185;body.gain.value=3.2;
  var warm=AC.createBiquadFilter();warm.type='lowpass';warm.frequency.value=3800;warm.Q.value=.5;
  var comp=AC.createDynamicsCompressor();comp.threshold.value=-18;comp.ratio.value=3.5;comp.attack.value=.006;comp.release.value=.18;
  var g=AC.createGain();g.gain.value=.34;
  body.connect(warm);warm.connect(comp);comp.connect(g);g.connect(AC.destination);
  OUT=body;return OUT;
}
function playChord(){
  var dest=audioOut(),now=AC.currentTime+.025;
  if(CHORD_G){
    try{CHORD_G.gain.cancelScheduledValues(now);CHORD_G.gain.setValueAtTime(Math.max(.0001,CHORD_G.gain.value),now);CHORD_G.gain.linearRampToValueAtTime(.0001,now+.05)}catch(e){}
  }
  var cg=AC.createGain();cg.gain.setValueAtTime(1,now);cg.connect(dest);CHORD_G=cg;
  var n=0,dt=.016;
  CH[cur].forEach(function(f,i){
    if(f<0)return;
    var t0=now+n*dt,freq=82.4069*Math.pow(2,(OPEN[i]+f)/12);
    var osc=AC.createOscillator(),flt=AC.createBiquadFilter(),env=AC.createGain();
    osc.setPeriodicWave(WAVE);osc.frequency.setValueAtTime(freq,t0);
    flt.type='lowpass';flt.Q.value=.7;
    flt.frequency.setValueAtTime(Math.min(5200,freq*8.5),t0);
    flt.frequency.exponentialRampToValueAtTime(Math.max(320,freq*1.7),t0+.65);
    var peak=.28-i*.015,dur=2.35-i*.12;
    env.gain.setValueAtTime(.0001,t0);
    env.gain.linearRampToValueAtTime(peak,t0+.008);
    env.gain.exponentialRampToValueAtTime(peak*.42,t0+.28);
    env.gain.exponentialRampToValueAtTime(.0004,t0+dur);
    osc.connect(flt);flt.connect(env);env.connect(cg);
    osc.start(t0);osc.stop(t0+dur+.05);
    setTimeout(function(){flash[i]=1;if(isActive())schedule();else renderOnce()},Math.round((.025+n*dt)*1000));n++;
  });
}
function strum(){
  var C=window.AudioContext||window.webkitAudioContext;if(!C)return;
  AC=AC||new C();
  if(AC.state==='suspended'&&AC.resume){AC.resume().then(playChord).catch(function(){})}
  else playChord();
}
document.querySelectorAll('.chords button').forEach(function(b){
  b.addEventListener('click',function(){
    cur=b.dataset.c;
    document.querySelectorAll('.chords button').forEach(function(x){x.setAttribute('aria-pressed',x===b)});
    aim(false);strum();renderOnce();schedule();
  });
});
cv.addEventListener('click',function(){strum();schedule()});
document.addEventListener('visibilitychange',function(){if(document.hidden)stop();else{renderOnce();schedule()}});
if(window.IntersectionObserver){
  new IntersectionObserver(function(entries){
    visible=entries[0].isIntersecting;
    if(visible){renderOnce();schedule()}else stop();
  },{threshold:.01}).observe(cv);
}
if(window.MutationObserver){
  new MutationObserver(function(){if(!rafId)renderOnce()}).observe(R,{attributes:true,attributeFilter:['data-theme']});
}
function onMotionChange(){reduce=rmq.matches;if(reduce){stop();renderOnce()}else schedule()}
(rmq.addEventListener?rmq.addEventListener('change',onMotionChange):rmq.addListener(onMotionChange));
(mq.addEventListener?mq.addEventListener('change',function(){if(!rafId)renderOnce()}):mq.addListener(function(){if(!rafId)renderOnce()}));
window.addEventListener('resize',size);size();
})();

(function(){
var D = {
  "zh-CN": {
    "title": "FretLogic｜离线吉他工作台",
    "desc": "FretLogic 是离线优先的 Android 吉他工作台：和弦指法、和声分析、移调与变调夹、进行练习、六线谱编辑。",
    "t1": "流萤",
    "k1": "主导航",
    "k2": "功能",
    "k3": "外观",
    "k4": "隐私",
    "k5": "下载",
    "k6": "把每个和弦，点成一盏灯",
    "k7": "FretLogic 是离线优先的 Android 吉他工作台：查指法、看和声、算移调与变调夹、练和弦进行，还能直接在六线谱上记谱。",
    "k8": "下载 APK",
    "k9": "查看源码",
    "k10": "需要 Android 8.0 及以上。免费开源，遵循 GPL-3.0。",
    "k11": "选择和弦",
    "k12": "点一个和弦，或点按指板试听。演示音色由浏览器合成，仅供示意。",
    "k13": "练琴所需，全在手边",
    "k14": "从找到一个指法，到写完一首谱子，不用切换应用，也不用联网。",
    "k15": "和弦指法",
    "k16": "按标准、替代和自定义调弦<b>实时生成并排序指法</b>，支持变调夹（保持指型或保持音高）。15 品指板可叠加音阶，也能在指板上点按，<b>反查和弦与音程</b>。",
    "k17": "和声与五度圈",
    "k18": "点按或拖动五度圈切换调式：大调、自然小调、和声小调、多利亚、混合利底亚。查看三和弦与七和弦、功能（T / S / D）、副属、借用和弦与三全音替代，并分析<b>转调的枢纽和弦</b>。",
    "k19": "移调与变调夹",
    "k20": "把原调和目标调的进行并排对比，配上紧凑的和弦图。<b>按空弦数量和横按减少程度排序</b>变调夹位置，一键套用。",
    "k21": "进行与练习",
    "k22": "用和弦名或罗马数字（ii7、V7、Imaj7）编排小节，保存自己的进行。<b>声部连接优化</b>会给出逐步报告；练习时可调 BPM、节奏型、循环、节拍器与预备拍。",
    "k23": "谱面与六线谱编辑",
    "k24": "六线谱、简谱（1=调号）与和弦谱模式，支持段落循环提速练习与自动保存曲谱项目。可从图片（端侧 OCR）、文本或 ChordPro、JSON 导入，点弦输入品位并多小节编辑，导出 <b>WAV / RF64、MP3、MIDI、MusicXML 或 JSON</b>。",
    "k25": "端侧吉他音色",
    "k26": "钢弦木吉他、尼龙古典、电吉他清音、电吉他失真、指弹贝斯，全部在手机上合成。支持最高 <b>768 kHz / 32 位 PCM 与浮点</b>（或自动）、独占 <b>USB DAC</b> 输出以及本机无损（<b>WAV / FLAC / DSD</b>）播放。",
    "k27": "五套主题，左右手都顺手",
    "k28": "浅色、深色或跟随系统；导航可固定、悬浮或紧凑；指板与和弦图支持左手镜像。",
    "k29": "像萤火一样，只在你需要时亮起",
    "k30": "没有账号",
    "k31": "打开就能用。",
    "k32": "没有广告",
    "k33": "界面里只有琴和谱。",
    "k34": "没有统计",
    "k35": "不收集使用数据。",
    "k36": "没有云同步",
    "k37": "偏好、收藏和自定义乐理数据只存在本机。",
    "k38": "AI 转写与修复是可选功能：只有在你主动提交时，请求才会发往你自己配置的接口。",
    "k39": "获取 FretLogic",
    "k40": "在 GitHub Releases 下载最新的 APK，安装后即可离线使用。",
    "k41": "前往下载",
    "k42": "反馈问题",
    "k43": "源代码",
    "k44": "© 2026 HUJIAYUCC，以 GNU GPL v3.0 授权发布。",
    "lang_l": "语言",
    "th_l": "切换深色或浅色模式",
    "fbl": "吉他指板演示：点选和弦，指法会像萤火一样飞到对应品位",
    "t2": "经典木吉他",
    "t3": "赛博霓虹",
    "t4": "极简工业",
    "t5": "动态莫奈",
    "s0": "应用界面一览",
    "s_sub": "流萤主题实机截图，随页面明暗模式自动切换；左右滑动浏览，点击可放大查看。",
    "s1": "和弦指法",
    "s2": "和声与五度圈",
    "s3": "移调与变调夹",
    "s4": "进行与练习",
    "s5": "六线谱与简谱",
    "s6": "离线听音转谱",
    "v0": "实机试听演示",
    "v_sub": "离线听音转谱与简谱同步试听，本机吉他合成音色，随页面明暗模式自动切换。",
    "lb_l": "放大查看截图",
    "lb_c": "关闭",
    "lb_p": "上一张",
    "lb_n": "下一张",
    "dm_t": "下载 FretLogic",
    "dm_rec": "推荐 · 绝大多数 Android 手机",
    "dm_oss": "阿里云高速下载",
    "dm_gh": "GitHub 官方下载",
    "dm_more": "其他架构与通用版",
    "dm_cert": "签名指纹",
    "dm_all": "全部版本",
    "dm_copy": "复制",
    "dm_copied": "已复制",
    "a_arm64": "主流 64 位 Android 手机（体积最小）",
    "a_uni": "全架构通用兼容包",
    "a_arm32": "旧款 32 位 Android 设备",
    "a_x64": "64 位模拟器与 x86_64 平板",
    "a_x86": "32 位 x86 模拟器"
  },
  "zh-TW": {
    "title": "FretLogic｜離線吉他工作台",
    "desc": "FretLogic 是離線優先的 Android 吉他工作台：和弦指法、和聲分析、移調與變調夾、進行練習、六線譜編輯。",
    "t1": "流螢",
    "k1": "主導航",
    "k2": "功能",
    "k3": "外觀",
    "k4": "隱私",
    "k5": "下載",
    "k6": "把每個和弦，點成一盞燈",
    "k7": "FretLogic 是離線優先的 Android 吉他工作台：查指法、看和聲、算移調與變調夾、練和弦進行，還能直接在六線譜上記譜。",
    "k8": "下載 APK",
    "k9": "檢視原始碼",
    "k10": "需要 Android 8.0 及以上。免費開源，遵循 GPL-3.0。",
    "k11": "選擇和弦",
    "k12": "點一個和弦，或點按指板試聽。演示音色由瀏覽器合成，僅供示意。",
    "k13": "練琴所需，全在手邊",
    "k14": "從找到一個指法，到寫完一首譜子，不用切換應用，也不用聯網。",
    "k15": "和弦指法",
    "k16": "按標準、替代和自訂調弦<b>即時生成並排序指法</b>，支援變調夾（保持指型或保持音高）。15 品指板可疊加音階，也能在指板上點按，<b>反查和弦與音程</b>。",
    "k17": "和聲與五度圈",
    "k18": "點按或拖動五度圈切換調式：大調、自然小調、和聲小調、多利亞、混合利底亞。檢視三和弦與七和弦、功能（T / S / D）、副屬、借用和弦與三全音替代，並分析<b>轉調的樞紐和弦</b>。",
    "k19": "移調與變調夾",
    "k20": "把原調和目標調的進行並排對比，配上緊湊的和弦圖。<b>按空弦數量和橫按減少程度排序</b>變調夾位置，一鍵套用。",
    "k21": "進行與練習",
    "k22": "用和弦名或羅馬數字（ii7、V7、Imaj7）編排小節，儲存自己的進行。<b>聲部連接最佳化</b>會給出逐步報告；練習時可調 BPM、節奏型、循環、節拍器與預備拍。",
    "k23": "譜面與六線譜編輯",
    "k24": "六線譜、簡譜（1=調號）與和弦譜模式，支援段落循環提速練習與自動儲存曲譜專案。可從圖片（裝置端 OCR）、文字或 ChordPro、JSON 匯入，點弦輸入品位並多小節編輯，匯出 <b>WAV / RF64、MP3、MIDI、MusicXML 或 JSON</b>。",
    "k25": "裝置端吉他音色",
    "k26": "鋼弦木吉他、尼龍古典、電吉他清音、電吉他失真、指彈貝斯，全部在手機上合成。支援最高 <b>768 kHz / 32 位元 PCM 與浮點</b>（或自動）、獨佔 <b>USB DAC</b> 輸出以及本機無損（<b>WAV / FLAC / DSD</b>）播放。",
    "k27": "五套主題，左右手都順手",
    "k28": "淺色、深色或跟隨系統；導航可固定、懸浮或緊湊；指板與和弦圖支援左手鏡像。",
    "k29": "像螢火一樣，只在你需要時亮起",
    "k30": "沒有帳號",
    "k31": "開啟就能用。",
    "k32": "沒有廣告",
    "k33": "介面裡只有琴和譜。",
    "k34": "沒有統計",
    "k35": "不收集使用資料。",
    "k36": "沒有雲端同步",
    "k37": "偏好、收藏和自訂樂理資料只存在本機。",
    "k38": "AI 轉寫與修復是可選功能：只有在你主動提交時，請求才會發送至你自行設定的端點。",
    "k39": "獲取 FretLogic",
    "k40": "在 GitHub Releases 下載最新的 APK，安裝後即可離線使用。",
    "k41": "前往下載",
    "k42": "回報問題",
    "k43": "原始碼",
    "k44": "© 2026 HUJIAYUCC，以 GNU GPL v3.0 授權釋出。",
    "lang_l": "語言",
    "th_l": "切換深色或淺色模式",
    "fbl": "吉他指板演示：點選和弦，指法會像螢火一樣飛到對應品位",
    "t2": "經典木吉他",
    "t3": "賽博霓虹",
    "t4": "極簡工業",
    "t5": "動態莫奈",
    "s0": "應用介面一覽",
    "s_sub": "流螢主題實機截圖，隨頁面明暗模式自動切換；左右滑動瀏覽，點擊可放大檢視。",
    "s1": "和弦指法",
    "s2": "和聲與五度圈",
    "s3": "移調與變調夾",
    "s4": "進行與練習",
    "s5": "六線譜與簡譜",
    "s6": "離線聽音轉譜",
    "v0": "實機試聽演示",
    "v_sub": "離線聽音轉譜與簡譜同步試聽，本機吉他合成音色，隨頁面明暗模式自動切換。",
    "lb_l": "放大檢視截圖",
    "lb_c": "關閉",
    "lb_p": "上一張",
    "lb_n": "下一張",
    "dm_t": "下載 FretLogic",
    "dm_rec": "推薦 · 絕大多數 Android 手機",
    "dm_oss": "阿里雲高速下載",
    "dm_gh": "GitHub 官方下載",
    "dm_more": "其他架構與通用版",
    "dm_cert": "簽名指紋",
    "dm_all": "全部版本",
    "dm_copy": "複製",
    "dm_copied": "已複製",
    "a_arm64": "主流 64 位元 Android 手機（體積最小）",
    "a_uni": "全架構通用相容包",
    "a_arm32": "舊款 32 位元 Android 裝置",
    "a_x64": "64 位元模擬器與 x86_64 平板",
    "a_x86": "32 位元 x86 模擬器"
  },
  "en": {
    "title": "FretLogic | Offline guitar workbench",
    "desc": "FretLogic is an offline-first Android guitar workbench: chord fingerings, harmony analysis, transposition and capo, progression practice, and tab editing.",
    "t1": "Fireflies",
    "lang_l": "Language",
    "th_l": "Switch between dark and light mode",
    "fbl": "Fretboard demo: pick a chord and the fingering flies to its frets like fireflies",
    "k1": "Main navigation",
    "k2": "Features",
    "k3": "Look",
    "k4": "Privacy",
    "k5": "Download",
    "k6": "Light up every chord",
    "k7": "FretLogic is an offline-first Android guitar workbench. Look up fingerings, explore harmony, work out transposition and capo, practice progressions, and write tab right on the fretboard grid.",
    "k8": "Download APK",
    "k9": "View source",
    "k10": "Requires Android 8.0 or later. Free and open source under GPL-3.0.",
    "k11": "Choose a chord",
    "k12": "Pick a chord, or tap the fretboard to listen. The demo sound is synthesized in your browser and is only a preview.",
    "k13": "Everything you need while you practice",
    "k14": "From finding one fingering to finishing a whole chart, with no app switching and no connection needed.",
    "k15": "Chord fingerings",
    "k16": "<b>Generate and rank fingerings in real time</b> for standard, alternate, and custom tunings, with capo support (keep the shape or keep the pitch). Overlay scales on a 15-fret fretboard, or tap frets to <b>identify chords and intervals in reverse</b>.",
    "k17": "Harmony and Circle of Fifths",
    "k18": "Tap or drag the circle to switch keys and modes: major, natural minor, harmonic minor, Dorian, Mixolydian. See triads and seventh chords, functions (T / S / D), secondary dominants, borrowed chords, and tritone substitutions, and analyze <b>pivot chords for modulation</b>.",
    "k19": "Transposition and capo",
    "k20": "Compare a progression in its original and target keys side by side, with compact chord diagrams. <b>Capo positions are ranked by open strings and fewer barres</b>, and one tap applies your pick.",
    "k21": "Progressions and practice",
    "k22": "Build bars from chord names or Roman numerals (ii7, V7, Imaj7) and save your own progressions. <b>Voice-leading optimization</b> gives a step-by-step report; practice with adjustable BPM, rhythm patterns, loop, metronome, and count-in.",
    "k23": "Scores and tab editor",
    "k24": "Six-line tab, numbered notation (1=Key), and chord-sheet modes, with section loop-ramp practice and autosaved score projects. Import from images (on-device OCR), text or ChordPro, or JSON; tap strings to edit frets across measures, and export <b>WAV / RF64, MP3, MIDI, MusicXML, or JSON</b>.",
    "k25": "On-device guitar sounds",
    "k26": "Steel acoustic, nylon classical, clean electric, overdriven electric, and fingerstyle bass, all synthesized on your phone. Supports up to <b>768 kHz / 32-bit PCM &amp; float</b> (or auto), exclusive <b>USB DAC</b> output, and local lossless (<b>WAV / FLAC / DSD</b>) playback.",
    "k27": "Five themes, right- or left-handed",
    "k28": "Light, dark, or follow the system. Choose fixed, floating, or compact navigation. Fretboard and chord diagrams can be mirrored for left-handed players.",
    "k29": "Like a firefly, it only glows when you need it",
    "k30": "No account",
    "k31": "Open it and play.",
    "k32": "No ads",
    "k33": "Just the guitar and the chart.",
    "k34": "No analytics",
    "k35": "No usage data is collected.",
    "k36": "No cloud sync",
    "k37": "Preferences, favorites, and custom theory data stay on your device.",
    "k38": "AI transcription and repair are optional: requests are sent to the endpoint you configure only when you submit them.",
    "k39": "Get FretLogic",
    "k40": "Download the latest APK from GitHub Releases. Once installed, it works offline.",
    "k41": "Go to downloads",
    "k42": "Report an issue",
    "k43": "Source code",
    "k44": "© 2026 HUJIAYUCC. Released under the GNU GPL v3.0.",
    "t2": "Classic Studio",
    "t3": "Cyber Neon",
    "t4": "Industrial Mono",
    "t5": "Material You",
    "s0": "App screenshots",
    "s_sub": "Real screens in the Fireflies theme, synced with light and dark mode. Swipe to browse, or tap to zoom.",
    "s1": "Chord fingerings",
    "s2": "Harmony & Circle",
    "s3": "Transpose & capo",
    "s4": "Progressions",
    "s5": "TAB & numbered",
    "s6": "Audio-to-TAB",
    "v0": "Live playback demo",
    "v_sub": "Dual-track Audio-to-TAB and numbered-notation playback with on-device guitar synth, synced with light and dark mode.",
    "lb_l": "Zoomed screenshot",
    "lb_c": "Close",
    "lb_p": "Previous",
    "lb_n": "Next",
    "dm_t": "Download FretLogic",
    "dm_rec": "Recommended · Most Android phones",
    "dm_oss": "Aliyun OSS Mirror",
    "dm_gh": "GitHub Release",
    "dm_more": "Other architectures & universal",
    "dm_cert": "Signing cert",
    "dm_all": "All releases",
    "dm_copy": "Copy",
    "dm_copied": "Copied",
    "a_arm64": "Modern 64-bit phones (smallest)",
    "a_uni": "Universal APK (all ABIs)",
    "a_arm32": "Older 32-bit ARM devices",
    "a_x64": "64-bit emulators & tablets",
    "a_x86": "32-bit x86 emulators"
  },
  "ja": {
    "title": "FretLogic｜オフライン ギターワークベンチ",
    "desc": "FretLogic はオフライン優先の Android ギターワークベンチ：コード押弦、和声分析、移調とカポ、進行練習、タブ譜編集。",
    "t1": "ホタル",
    "lang_l": "言語",
    "th_l": "ダーク / ライトモードを切り替え",
    "fbl": "ギター指板デモ：コードを選ぶと、押弦位置へホタルのように光が飛びます",
    "k1": "メインナビゲーション",
    "k2": "機能",
    "k3": "外観",
    "k4": "プライバシー",
    "k5": "ダウンロード",
    "k6": "すべてのコードに、灯りを",
    "k7": "FretLogic はオフライン優先の Android ギターワークベンチです。押弦の検索、和声の可視化、移調とカポ計算、進行練習、そしてタブ譜の直接編集までこれひとつで。",
    "k8": "APK をダウンロード",
    "k9": "ソースコード",
    "k10": "Android 8.0 以上に対応。無料・オープンソース（GPL-3.0）。",
    "k11": "コードを選択",
    "k12": "コードを選ぶか指板をタップして試聴できます。デモ音色はブラウザ上で合成されたプレビューです。",
    "k13": "練習に必要なすべてを、手元に",
    "k14": "コードひとつの確認から一曲分のタブ譜作成まで。アプリ切り替えもネット接続も不要です。",
    "k15": "コード押弦",
    "k16": "スタンダード、変則、カスタムチューニングで<b>リアルタイムに押弦を生成・ランキング</b>し、カポ（フォーム維持／実音維持）にも対応。15フレット指板へのスケール重ね表示や、タップによる<b>コード・度数の逆引き</b>も可能です。",
    "k17": "和声と五度圏",
    "k18": "五度圏をタップまたはドラッグして調と旋法（メジャー、ナチュラルマイナー、ハーモニックマイナー、ドリアン、ミクソリディアン）を切替。三和音・七和音、機能（T / S / D）、セカンダリードミナント、借用和音、裏コードを確認でき、<b>転調のピボットコード</b>も分析できます。",
    "k19": "移調とカポ提案",
    "k20": "元のキーと移調先キーの進行をコンパクトなコード図で並べて比較。<b>開放弦の多さとセーハの少なさ順</b>にカポ位置を提案し、ワンタップで適用できます。",
    "k21": "進行と練習",
    "k22": "コード名やローマ数字（ii7、V7、Imaj7）で小節を組み、自分の進行を保存。<b>ボイスリーディング最適化</b>が段階ごとのレポートを提示し、BPM・リズムパターン・ループ・メトロノーム・カウントインで練習できます。",
    "k23": "スコアとタブ譜編集",
    "k24": "6線タブ譜・数字譜（1=キー）・コード譜モードに加え、区間ループ加速練習と自動保存スコアプロジェクトに対応。画像（端末内 OCR）・テキスト／ChordPro・JSON から取り込み、弦タップで多小節編集し、<b>WAV / RF64・MP3・MIDI・MusicXML・JSON</b> として書き出せます。",
    "k25": "端末内合成のギター音色",
    "k26": "スチール弦アコースティック、ナイロン弦クラシック、クリーンエレキ、オーバードライブ、フィンガーベースまでスマートフォン内で合成。最大 <b>768 kHz / 32-bit PCM・Float</b>（または自動）、排他 <b>USB DAC</b> 出力、ローカルロスレス（<b>WAV / FLAC / DSD</b>）再生に対応します。",
    "k27": "5つのテーマ、レフティ表示も自在",
    "k28": "ライト、ダーク、システム連動に対応。固定・フローティング・コンパクトのナビゲーション形式を選べ、指板とコード図は左利き向けにミラー表示できます。",
    "k29": "ホタルのように、必要なときだけ静かに灯る",
    "k30": "アカウント不要",
    "k31": "開いてすぐ弾ける。",
    "k32": "広告ゼロ",
    "k33": "あるのはギターと譜面だけ。",
    "k34": "解析・追跡なし",
    "k35": "利用データは一切収集しません。",
    "k36": "クラウド同期なし",
    "k37": "設定、お気に入り、カスタム楽理データは端末内だけに保存されます。",
    "k38": "AI 文字起こし・修復は任意機能です：ユーザーが明示的に送信したときのみ、設定したエンドポイントへ通信します。",
    "k39": "FretLogic を入手",
    "k40": "最新の APK をダウンロードしてインストールすれば、あとは完全オフラインで動作します。",
    "k41": "ダウンロードへ",
    "k42": "不具合を報告",
    "k43": "ソースコード",
    "k44": "© 2026 HUJIAYUCC. GNU GPL v3.0 ライセンスの下で公開。",
    "t2": "クラシックスタジオ",
    "t3": "サイバーネオン",
    "t4": "インダストリアル",
    "t5": "Material You",
    "s0": "アプリ画面ギャラリー",
    "s_sub": "ホタルテーマの実機スクリーンショット。ページの明暗モードと自動連動し、左右スワイプやタップ拡大でご覧いただけます。",
    "s1": "コード押弦",
    "s2": "和声と五度圏",
    "s3": "移調とカポ",
    "s4": "進行と練習",
    "s5": "タブ譜と数字譜",
    "s6": "音声からタブ譜化",
    "v0": "実機試聴デモ",
    "v_sub": "音声からのタブ譜化と数字譜の同期試聴（ギター音色）。ページの明暗モードと自動連動します。",
    "lb_l": "拡大スクリーンショット",
    "lb_c": "閉じる",
    "lb_p": "前へ",
    "lb_n": "次へ",
    "dm_t": "FretLogic をダウンロード",
    "dm_rec": "おすすめ · ほとんどの Android 端末",
    "dm_oss": "Aliyun OSS ミラー",
    "dm_gh": "GitHub Release",
    "dm_more": "その他のアーキテクチャ・汎用版",
    "dm_cert": "署名フィンガープリント",
    "dm_all": "すべてのリリース",
    "dm_copy": "コピー",
    "dm_copied": "コピー済み",
    "a_arm64": "最新の 64-bit 端末向け（最小サイズ）",
    "a_uni": "全 ABI 対応ユニバーサル APK",
    "a_arm32": "旧型 32-bit ARM 端末向け",
    "a_x64": "64-bit エミュレータ・x86_64 タブレット向け",
    "a_x86": "32-bit x86 エミュレータ向け"
  },
  "es": {
    "title": "FretLogic | Taller de guitarra sin conexión",
    "desc": "FretLogic es un taller de guitarra Android offline-first: digitaciones de acordes, análisis armónico, transposición y capo, práctica de progresiones y edición de tablatura.",
    "t1": "Luciérnagas",
    "lang_l": "Idioma",
    "th_l": "Cambiar entre modo oscuro y claro",
    "fbl": "Demostración del mástil: elige un acorde y las posiciones brillan en sus trastes como luciérnagas",
    "k1": "Navegación principal",
    "k2": "Funciones",
    "k3": "Aspecto",
    "k4": "Privacidad",
    "k5": "Descargar",
    "k6": "Ilumina cada acorde",
    "k7": "FretLogic es un taller de guitarra sin conexión para Android. Consulta digitaciones, explora la armonía, calcula transposiciones y capo, practica progresiones y edita tablaturas directamente en la cuadrícula.",
    "k8": "Descargar APK",
    "k9": "Ver código fuente",
    "k10": "Requiere Android 8.0 o superior. Gratuito y de código abierto bajo GPL-3.0.",
    "k11": "Elegir un acorde",
    "k12": "Elige un acorde o toca el mástil para escucharlo. El sonido de demostración se sintetiza en tu navegador a modo de vista previa.",
    "k13": "Todo lo que necesitas al practicar",
    "k14": "Desde encontrar una postura hasta terminar toda una partitura, sin cambiar de aplicación ni necesitar internet.",
    "k15": "Digitaciones de acordes",
    "k16": "<b>Genera y ordena posturas en tiempo real</b> para afinaciones estándar, alternativas y personalizadas, con soporte de capo (mantener forma o altura real). Superpón escalas en un mástil de 15 trastes o toca trastes para <b>identificar acordes e intervalos</b>.",
    "k17": "Armonía y círculo de quintas",
    "k18": "Toca o arrastra el círculo para cambiar de tonalidad y modo: mayor, menor natural, menor armónica, dórico y mixolidio. Explora tríadas, séptimas, funciones (T / S / D), dominantes secundarias, intercambio modal y sustitución tritonal, y analiza <b>acordes pivote para modular</b>.",
    "k19": "Transposición y capo",
    "k20": "Compara una progresión en su tono original y en el tono destino lado a lado con diagramas compactos. <b>Las posiciones de capo se ordenan por cuerdas al aire y menos cejillas</b>, y se aplican con un toque.",
    "k21": "Progresiones y práctica",
    "k22": "Arma compases con nombres de acorde o grados romanos (ii7, V7, Imaj7) y guarda tus progresiones. La <b>optimización de conducción de voces</b> entrega un informe paso a paso; practica con BPM ajustable, ritmos, bucle, metrónomo y cuenta previa.",
    "k23": "Partituras y editor TAB",
    "k24": "Modos de tablatura de 6 líneas, notación numérica (1=Tonalidad) y hoja de acordes, con práctica en bucle con aceleración por secciones y proyectos autoguardados. Importa desde imágenes (OCR en el dispositivo), texto/ChordPro o JSON, edita trastes en lote y exporta <b>WAV / RF64, MP3, MIDI, MusicXML o JSON</b>.",
    "k25": "Sonidos de guitarra en el dispositivo",
    "k26": "Acústica de acero, clásica de nailon, eléctrica limpia, eléctrica con distorsión y bajo fingerstyle, todo sintetizado en tu teléfono. Admite hasta <b>768 kHz / 32 bits PCM y flotante</b> (o automático), salida exclusiva <b>USB DAC</b> y reproducción local sin pérdida (<b>WAV / FLAC / DSD</b>).",
    "k27": "Cinco temas, para diestros y zurdos",
    "k28": "Claro, oscuro o según el sistema. Elige barra fija, flotante o compacta. El mástil y los diagramas pueden invertirse para guitarristas zurdos.",
    "k29": "Como una luciérnaga, solo brilla cuando la necesitas",
    "k30": "Sin cuentas",
    "k31": "Ábrela y toca.",
    "k32": "Sin anuncios",
    "k33": "Solo la guitarra y la partitura.",
    "k34": "Sin analíticas",
    "k35": "No se recopilan datos de uso.",
    "k36": "Sin nube",
    "k37": "Preferencias, favoritos y datos teóricos propios permanecen en tu dispositivo.",
    "k38": "La transcripción y reparación con IA son opcionales: las solicitudes se envían al endpoint que tú configures solo cuando las envías expresamente.",
    "k39": "Obtén FretLogic",
    "k40": "Descarga la última APK desde GitHub Releases o el espejo oficial e instálala para usarla sin conexión.",
    "k41": "Ir a descargas",
    "k42": "Reportar un problema",
    "k43": "Código fuente",
    "k44": "© 2026 HUJIAYUCC. Publicado bajo GNU GPL v3.0.",
    "t2": "Estudio clásico",
    "t3": "Neón ciber",
    "t4": "Industrial mono",
    "t5": "Material You",
    "s0": "Capturas de la app",
    "s_sub": "Pantallas reales con el tema Luciérnagas, sincronizadas con modo claro y oscuro. Desliza para explorar o toca para ampliar.",
    "s1": "Digitaciones",
    "s2": "Armonía y quintas",
    "s3": "Transponer y capo",
    "s4": "Progresiones",
    "s5": "TAB y cifrado",
    "s6": "Audio a TAB",
    "v0": "Demo en dispositivo",
    "v_sub": "Reproducción sincronizada de Audio-to-TAB y notación numérica con sonido de guitarra local, adaptada al modo claro y oscuro.",
    "lb_l": "Captura ampliada",
    "lb_c": "Cerrar",
    "lb_p": "Anterior",
    "lb_n": "Siguiente",
    "dm_t": "Descargar FretLogic",
    "dm_rec": "Recomendado · La mayoría de teléfonos Android",
    "dm_oss": "Espejo Aliyun OSS",
    "dm_gh": "GitHub Release",
    "dm_more": "Otras arquitecturas y versión universal",
    "dm_cert": "Firma SHA-256",
    "dm_all": "Todas las versiones",
    "dm_copy": "Copiar",
    "dm_copied": "Copiado",
    "a_arm64": "Teléfonos 64-bit modernos (menor tamaño)",
    "a_uni": "APK universal (todas las ABI)",
    "a_arm32": "Dispositivos ARM 32-bit antiguos",
    "a_x64": "Emuladores y tablets 64-bit",
    "a_x86": "Emuladores x86 32-bit"
  },
  "ko": {
    "title": "FretLogic | 오프라인 기타 워크벤치",
    "desc": "FretLogic은 오프라인 우선 Android 기타 워크벤치입니다. 코드 운지, 화성 분석, 이조 및 카포, 진행 연습, 타브 악보 편집을 지원합니다.",
    "t1": "반딧불이",
    "lang_l": "언어",
    "th_l": "다크 / 라이트 모드 전환",
    "fbl": "지판 데모: 코드를 고르면 운지 위치로 반딧불이처럼 불빛이 이동합니다",
    "k1": "기본 내비게이션",
    "k2": "기능",
    "k3": "디자인",
    "k4": "개인정보",
    "k5": "다운로드",
    "k6": "모든 코드에 불을 밝히다",
    "k7": "FretLogic은 오프라인 우선 Android 기타 워크벤치입니다. 코드 운지 탐색, 화성 분석, 이조와 카포 계산, 코드 진행 연습, 타브 악보 직접 편집까지 한 곳에서 해결하세요.",
    "k8": "APK 다운로드",
    "k9": "소스 코드",
    "k10": "Android 8.0 이상 지원. GPL-3.0 무료 오픈소스.",
    "k11": "코드 선택",
    "k12": "코드를 선택하거나 지판을 탭해 소리를 들어보세요. 데모 사운드는 브라우저에서 합성된 미리듣기입니다.",
    "k13": "연주 연습에 필요한 모든 것",
    "k14": "하나의 운지를 찾는 것부터 한 곡의 악보를 완성하기까지, 앱 전환도 인터넷 연결도 필요 없습니다.",
    "k15": "코드 운지",
    "k16": "스탠다드·변칙·사용자 튜닝에서 카포(폼 유지/실음 유지)까지 반영해 <b>실시간으로 운지를 생성하고 순위</b>를 매깁니다. 15프렛 지판에 스케일을 겹쳐 보거나 프렛을 탭해 <b>코드와 음정을 역검색</b>할 수 있습니다.",
    "k17": "화성과 5도권",
    "k18": "5도권을 탭하거나 드래그해 조성과 선법(메이저, 내추럴 마이너, 하모닉 마이너, 도리안, 믹솔리디안)을 전환하세요. 3화음·7화음, 기능(T / S / D), 세컨더리 도미넌트, 모달 인터체인지, 트라이톤 대리를 확인하고 <b>전조 피벗 코드</b>를 분석할 수 있습니다.",
    "k19": "이조와 카포 추천",
    "k20": "원래 키와 목표 키의 진행을 간결한 코드 다이어그램으로 나란히 비교하세요. <b>개방현 수와 바레 감소 기준으로 카포 위치를 추천</b>하며 탭 한 번으로 적용됩니다.",
    "k21": "코드 진행과 연습",
    "k22": "코드명이나 로마 숫자(ii7, V7, Imaj7)로 마디를 구성하고 나만의 진행을 저장하세요. <b>성부 진행 최적화</b>가 단계별 분석 리포트를 제공하며 BPM, 리듬 패턴, 반복, 메트로놈, 카운트 인으로 연습할 수 있습니다.",
    "k23": "악보 및 타브 편집기",
    "k24": "6선 타브·숫자보(1=조성)·코드 악보 모드와 구간 반복 가속 연습, 자동 저장 악보 프로젝트를 지원합니다. 이미지(온디바이스 OCR)·텍스트/ChordPro·JSON에서 불러와 줄 탭으로 여러 마디를 편집하고 <b>WAV / RF64, MP3, MIDI, MusicXML 또는 JSON</b>으로 내보내세요.",
    "k25": "기기 내 기타 사운드 합성",
    "k26": "스틸 어쿠스틱, 나일론 클래식, 클린 일렉, 오버드라이브, 핑거스타일 베이스를 스마트폰에서 직접 합성합니다. 최대 <b>768 kHz / 32비트 PCM·부동소수점</b>(또는 자동), 단독 <b>USB DAC</b> 출력 및 로컬 무손실(<b>WAV / FLAC / DSD</b>) 재생을 지원합니다.",
    "k27": "다섯 가지 테마, 오른손·왼손 모두 편하게",
    "k28": "라이트, 다크, 시스템 연동을 지원하며 고정·플로팅·컴팩트 하단 바를 선택할 수 있습니다. 왼손잡이 연주자를 위한 지판·다이어그램 미러링도 제공합니다.",
    "k29": "반딧불이처럼 필요할 때만 은은하게",
    "k30": "계정 불필요",
    "k31": "열자마자 바로 연주.",
    "k32": "광고 없음",
    "k33": "오직 기타와 악보만.",
    "k34": "통계 수집 없음",
    "k35": "사용 기록을 모으지 않습니다.",
    "k36": "클라우드 동기화 없음",
    "k37": "설정, 즐겨찾기, 사용자 화성 데이터는 기기 안에만 남습니다.",
    "k38": "AI 전사 및 보정은 선택 기능이며 사용자가 직접 전송을 눌렀을 때만 설정한 엔드포인트로 통신합니다.",
    "k39": "FretLogic 받기",
    "k40": "최신 APK를 내려받아 설치하면 이후 완전히 오프라인으로 동작합니다.",
    "k41": "다운로드로 이동",
    "k42": "문제 제보",
    "k43": "소스 코드",
    "k44": "© 2026 HUJIAYUCC. GNU GPL v3.0 라이선스로 배포됩니다.",
    "t2": "클래식 스튜디오",
    "t3": "사이버 네온",
    "t4": "인더스트리얼 모노",
    "t5": "Material You",
    "s0": "앱 화면 둘러보기",
    "s_sub": "반딧불이 테마 실기기 스크린샷입니다. 페이지의 다크/라이트 모드에 맞춰 자동 전환되며 좌우 스와이프나 탭으로 확대할 수 있습니다.",
    "s1": "코드 운지",
    "s2": "화성 및 5도권",
    "s3": "이조 및 카포",
    "s4": "진행 연습",
    "s5": "타브 및 숫자보",
    "s6": "오디오 타브 변환",
    "v0": "실기기 연주 데모",
    "v_sub": "오디오 타브 변환 및 숫자보 연주와 기타 음색을 확인하세요. 다크/라이트 모드에 맞춰 자동 전환됩니다.",
    "lb_l": "확대 스크린샷",
    "lb_c": "닫기",
    "lb_p": "이전",
    "lb_n": "다음",
    "dm_t": "FretLogic 다운로드",
    "dm_rec": "권장 · 대부분의 Android 스마트폰",
    "dm_oss": "Aliyun OSS 미러",
    "dm_gh": "GitHub Release",
    "dm_more": "기타 아키텍처 및 통합 APK",
    "dm_cert": "서명 지문",
    "dm_all": "전체 릴리스",
    "dm_copy": "복사",
    "dm_copied": "복사됨",
    "a_arm64": "최신 64비트 스마트폰 (가장 작은 용량)",
    "a_uni": "모든 ABI 호환 통합 APK",
    "a_arm32": "구형 32비트 ARM 기기",
    "a_x64": "64비트 에뮬레이터 및 태블릿",
    "a_x86": "32비트 x86 에뮬레이터"
  }
};
var R=document.documentElement,mq=matchMedia('(prefers-color-scheme: dark)'),langBox=document.getElementById('langBox'),langBtn=document.getElementById('langBtn'),langMenu=document.getElementById('langMenu'),langOpts=langMenu.querySelectorAll('[data-lang]'),th=document.getElementById('th'),lang,$=function(s){return document.querySelectorAll(s)};
var LANG_META={'zh-CN':{name:'简体中文',tag:'简',size:13,weight:600,y:15.4},'zh-TW':{name:'繁體中文',tag:'繁',size:13,weight:600,y:15.4},en:{name:'English',tag:'En',size:12,weight:700,y:15.6},ja:{name:'日本語',tag:'あ',size:13,weight:600,y:15.4},es:{name:'Español',tag:'Es',size:12,weight:700,y:15.6},ko:{name:'한국어',tag:'한',size:13,weight:600,y:15.4}};
function langIcon(l){
  var m=LANG_META[l]||LANG_META.en;
  return '<svg class="lang-ico" viewBox="0 0 24 24" aria-hidden="true">'
    +'<g fill="none" stroke="currentColor" stroke-width="1.25" opacity=".76">'
    +'<circle cx="5" cy="5" r="3.4"/>'
    +'<ellipse cx="5" cy="5" rx="1.45" ry="3.4"/>'
    +'<line x1="1.6" y1="5" x2="8.4" y2="5"/>'
    +'</g>'
    +'<text x="15.2" y="'+m.y+'" text-anchor="middle" dominant-baseline="central" fill="currentColor" font-family="var(--sans)" font-size="'+m.size+'" font-weight="'+m.weight+'">'+m.tag+'</text>'
    +'</svg>';
}
function closeMenu(refocus){if(!langMenu.hidden){langMenu.hidden=true;langBtn.setAttribute('aria-expanded','false');if(refocus)langBtn.focus()}}
function ld(k){try{return localStorage.getItem(k)}catch(e){return null}}function sv(k,v){try{localStorage.setItem(k,v)}catch(e){}}
function guess(){var n=(navigator.language||'').toLowerCase();return /^ja\b/.test(n)?'ja':/^ko\b/.test(n)?'ko':/^es\b/.test(n)?'es':/^zh-(tw|hk|mo|hant)/.test(n)?'zh-TW':n.indexOf('zh')==0?'zh-CN':'en'}
var onLangChange=null;
function setLang(l,save){if(!D[l])l='en';lang=l;var d=D[l],meta=LANG_META[l];R.lang=l;
 $('[data-i]').forEach(function(e){var v=d[e.dataset.i];if(typeof v==='string'&&v.indexOf('<')>=0)e.innerHTML=v;else e.textContent=v});
 $('[data-ia]').forEach(function(e){e.setAttribute('aria-label',e.dataset.ia=='x'?d.lang_l:d[e.dataset.ia])});
 document.getElementById('fb').setAttribute('aria-label',d.fbl);th.setAttribute('aria-label',d.th_l);th.title=d.th_l;
 langBtn.innerHTML=langIcon(l);langBtn.setAttribute('aria-label',d.lang_l+': '+meta.name);langBtn.title=d.lang_l+' ('+meta.name+')';
 langOpts.forEach(function(o){o.setAttribute('aria-checked',o.dataset.lang===l?'true':'false')});
 document.title=d.title;document.querySelector('meta[name=description]').content=d.desc;if(save)sv('fl-lang',l);if(onLangChange)onLangChange()}
function eff(){return R.getAttribute('data-theme')||(mq.matches?'dark':'light')}
function paint(){th.textContent=eff()=='dark'?'☀︎':'☾'}
var t=ld('fl-theme');if(t=='light'||t=='dark')R.setAttribute('data-theme',t);paint();
th.addEventListener('click',function(){closeMenu(false);var n=eff()=='dark'?'light':'dark';R.setAttribute('data-theme',n);sv('fl-theme',n);paint()});
(mq.addEventListener?mq.addEventListener('change',paint):mq.addListener(paint));
langBtn.addEventListener('click',function(e){e.stopPropagation();var open=langMenu.hidden;langMenu.hidden=!open;langBtn.setAttribute('aria-expanded',open?'true':'false')});
langOpts.forEach(function(o){o.addEventListener('click',function(){setLang(o.dataset.lang,true);closeMenu(true)})});
document.addEventListener('click',function(e){if(!langBox.contains(e.target))closeMenu(false)});
document.addEventListener('keydown',function(e){if(!langMenu.hidden&&e.key==='Escape')closeMenu(true)});

(function(){
  var RELEASE={
    version:"1.0.0",
    versionCode:1,
    tag:"1-1.0.0",
    publishedAt:"2026-12-07T19:54:36Z",
    certSha256:"303829fde3deec84679c1fbf8c91e7806c7a2986dbc43b33d5a132316087a91e",
    githubBase:"https://github.com/hujiayucc/FretLogic/releases/download/1-1.0.0/",
    ossBase:"https://hujiayucc1.oss-cn-shenzhen.aliyuncs.com/fretlogic/releases/1-1.0.0/",
    files:[
      {arch:"arm64-v8a",file:"app-release-arm64-v8a.apk",size:21877328,sha256:"783993834003f0f2fe395c408531aa940a86ddaa338579f5fc046ecc7fd0f222",recommended:true},
      {arch:"universal",file:"app-release-universal.apk",size:51963666,sha256:"1fab7e63a89a27819152001578f9a6293ba8a3c9ef7336a36b2a7ee7d3f847ad",recommended:false},
      {arch:"armeabi-v7a",file:"app-release-armeabi-v7a.apk",size:17594730,sha256:"d94064a6dfa4a3e7a6e01eca902b4e6c6554ade07ab2b4afc4e6599ba4e1543a",recommended:false},
      {arch:"x86_64",file:"app-release-x86_64.apk",size:22438903,sha256:"110b28bb707164930b428d6fd5f6be6b8b9fe4ac5a31acceddc5039ae74a662f",recommended:false},
      {arch:"x86",file:"app-release-x86.apk",size:22373814,sha256:"af89529d9a736d310dffd34073b8af058abe3e3d5570aace04901b1801218c3f",recommended:false}
    ]
  };
  var ARCH_KEY={"arm64-v8a":"a_arm64",universal:"a_uni","armeabi-v7a":"a_arm32",x86_64:"a_x64",x86:"a_x86"};
  var modal=document.getElementById('dlModal'),dlClose=document.getElementById('dlClose'),dlVer=document.getElementById('dlVer'),dlBody=document.getElementById('dlBody'),dlFoot=document.getElementById('dlFoot'),lastFocus=null;
  if(!modal)return;
  function esc(s){return String(s).replace(/[&<>"']/g,function(c){return {'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]})}
  function safeUrl(u){return /^https?:\/\//i.test(String(u))?String(u):'#'}
  function fmtBytes(n){return (n/(1024*1024)).toFixed(1)+' MB'}
  function curDict(){return D[lang]||D.en}
  function dlButtons(f,d){
    var out='';
    if(RELEASE.ossBase){
      out+='<a class="btn main" href="'+esc(safeUrl(RELEASE.ossBase+f.file))+'" download>'+esc(d.dm_oss)+'</a>';
      out+='<a class="btn" href="'+esc(safeUrl(RELEASE.githubBase+f.file))+'">'+esc(d.dm_gh)+'</a>';
    }else{
      out+='<a class="btn main" href="'+esc(safeUrl(RELEASE.githubBase+f.file))+'">'+esc(d.dm_gh)+'</a>';
    }
    return out;
  }
  function hashBtn(sha){
    return '<button type="button" class="dlm-hash" data-copy="'+esc(sha)+'" title="SHA-256: '+esc(sha)+'">SHA-256 '+esc(sha.slice(0,10))+'…</button>';
  }
  function render(){
    var d=curDict(),files=RELEASE.files||[];
    var primary=files.filter(function(f){return f.recommended})[0]||files[0];
    var others=files.filter(function(f){return f!==primary});
    dlVer.textContent='v'+RELEASE.version;
    var html='';
    if(primary){
      var pk=ARCH_KEY[primary.arch];
      html+='<div class="dlm-rec">'
        +'<div class="dlm-badge">'+esc(d.dm_rec)+'</div>'
        +'<div class="dlm-name">'+esc(primary.arch)+' · '+esc(fmtBytes(primary.size))+'</div>'
        +'<div class="dlm-sub">'+esc(primary.file)+(pk?' · '+esc(d[pk]||''):'')+'</div>'
        +'<div class="dlm-actions">'+dlButtons(primary,d)+hashBtn(primary.sha256)+'</div>'
        +'</div>';
    }
    if(others.length){
      html+='<details class="dlm-more"><summary>'+esc(d.dm_more)+'</summary><div class="dlm-list">';
      others.forEach(function(f){
        var ak=ARCH_KEY[f.arch];
        html+='<div class="dlm-item">'
          +'<div class="dlm-item-top"><span class="dlm-arch">'+esc(f.arch)+'</span><span class="dlm-size">'+esc(fmtBytes(f.size))+'</span></div>'
          +'<div class="dlm-item-desc">'+esc(f.file)+(ak?' · '+esc(d[ak]||''):'')+'</div>'
          +'<div class="dlm-actions">'+dlButtons(f,d)+hashBtn(f.sha256)+'</div>'
          +'</div>';
      });
      html+='</div></details>';
    }
    dlBody.innerHTML=html;
    var sumsUrl=RELEASE.ossBase?RELEASE.ossBase+'SHA256SUMS.txt':'https://github.com/hujiayucc/FretLogic/releases/tag/'+encodeURIComponent(RELEASE.tag);
    dlFoot.innerHTML='<span>'+esc(d.dm_cert)+': <button type="button" class="dlm-hash" data-copy="'+esc(RELEASE.certSha256)+'">'+esc(RELEASE.certSha256.slice(0,12))+'…</button></span>'
      +'<span><a href="'+esc(safeUrl(sumsUrl))+'">SHA256SUMS</a> · <a href="https://github.com/hujiayucc/FretLogic/releases">'+esc(d.dm_all)+'</a></span>';
  }
  function copyText(val,btn){
    var d=curDict();
    if(!btn.dataset.origLabel)btn.dataset.origLabel=btn.textContent;
    var orig=btn.dataset.origLabel;
    function done(){
      if(btn._copyTimer)clearTimeout(btn._copyTimer);
      btn.textContent=d.dm_copied;
      btn._copyTimer=setTimeout(function(){btn.textContent=orig;btn._copyTimer=0},1500);
    }
    if(navigator.clipboard&&navigator.clipboard.writeText){
      navigator.clipboard.writeText(val).then(done,fallback);
    }else fallback();
    function fallback(){
      try{var ta=document.createElement('textarea');ta.value=val;ta.style.position='fixed';ta.style.opacity='0';document.body.appendChild(ta);ta.select();document.execCommand('copy');document.body.removeChild(ta);done()}catch(e){}
    }
  }
  function openModal(trigger){
    closeMenu(false);
    lastFocus=trigger||document.activeElement;
    render();
    modal.hidden=false;document.body.style.overflow='hidden';
    dlClose.focus();
  }
  function closeModal(){
    modal.hidden=true;document.body.style.overflow='';
    var t=lastFocus;lastFocus=null;if(t&&t.focus)t.focus();
  }
  document.querySelectorAll('[data-dl]').forEach(function(a){
    a.addEventListener('click',function(e){e.preventDefault();openModal(a)});
  });
  dlClose.addEventListener('click',closeModal);
  modal.addEventListener('click',function(e){
    if(e.target===modal)return closeModal();
    var cp=e.target.closest&&e.target.closest('[data-copy]');
    if(cp)copyText(cp.getAttribute('data-copy'),cp);
  });
  document.addEventListener('keydown',function(e){
    if(modal.hidden)return;
    if(e.key==='Escape')closeModal();
    else if(e.key==='Tab'){
      var els=Array.prototype.slice.call(modal.querySelectorAll('button,a[href],summary')).filter(function(el){return !el.disabled&&el.offsetParent!==null});
      if(!els.length)return;
      var i=els.indexOf(document.activeElement);
      var next=e.shiftKey?(i<=0?els.length-1:i-1):(i<0||i>=els.length-1?0:i+1);
      e.preventDefault();els[next].focus();
    }
  });
  onLangChange=function(){if(!modal.hidden)render()};
  if(window.fetch&&(typeof location==='undefined'||location.protocol!=='file:')){
    fetch('latest.json',{cache:'no-cache'}).then(function(r){return r.ok?r.json():null}).then(function(data){
      if(data&&data.version&&Array.isArray(data.files)&&data.files.length){
        RELEASE=data;
        if(!modal.hidden)render();
      }
    }).catch(function(){});
  }
})();

setLang(ld('fl-lang')||guess(),false);
})();

(function(){
  var R=document.documentElement,mq=matchMedia('(prefers-color-scheme: dark)');
  var LIGHT=["images/chords-light.webp", "images/harmony-light.webp", "images/transpose-light.webp", "images/progression-light.webp", "images/tab-light.webp", "images/transcribe-light.webp"];
  var DARK=["images/chords-dark.webp", "images/harmony-dark.webp", "images/transpose-dark.webp", "images/progression-dark.webp", "images/tab-dark.webp", "images/transcribe-dark.webp"];
  var VLIGHT="videos/audio-to-tab-light.mp4",VDARK="videos/audio-to-tab-dark.mp4",vid=document.getElementById('demoVideo');
  var rail=document.getElementById('shotsRail'),shots=Array.prototype.slice.call(rail.querySelectorAll('.shot'));
  var lb=document.getElementById('lb'),lbImg=document.getElementById('lbImg'),lbCap=document.getElementById('lbCap'),lbIdx=document.getElementById('lbIdx');
  var lbClose=document.getElementById('lbClose'),lbPrev=document.getElementById('lbPrev'),lbNext=document.getElementById('lbNext');
  var lbFocus=[lbClose,lbPrev,lbNext],curIdx=0,tx=0,lastFocus=null;
  function isDark(){var dt=R.getAttribute('data-theme');return dt?dt==='dark':mq.matches}
  function syncShots(){
    var dark=isDark(),arr=dark?DARK:LIGHT;
    shots.forEach(function(b,i){var im=b.querySelector('img');if(im.getAttribute('src')!==arr[i])im.setAttribute('src',arr[i])});
    if(!lb.hidden&&lbImg.getAttribute('src')!==arr[curIdx])lbImg.setAttribute('src',arr[curIdx]);
    if(vid){
      var vsrc=dark?VDARK:VLIGHT;
      if(vid.getAttribute('src')!==vsrc){
        var t=vid.currentTime||0,wasPlaying=!vid.paused&&!vid.ended;
        vid.setAttribute('src',vsrc);
        if(t>0){
          vid.addEventListener('loadedmetadata',function restore(){
            vid.removeEventListener('loadedmetadata',restore);
            try{vid.currentTime=Math.min(t,vid.duration||t)}catch(e){}
            if(wasPlaying)vid.play().catch(function(){});
          });
        }
      }
    }
  }
  function show(i){
    curIdx=(i+shots.length)%shots.length;
    var btn=shots[curIdx],sp=btn.querySelector('span'),arr=isDark()?DARK:LIGHT;
    lbImg.setAttribute('src',arr[curIdx]);lbImg.alt=sp.textContent;lbCap.textContent=sp.textContent;
    lbIdx.textContent=(curIdx+1)+' / '+shots.length;
  }
  function open(i){lastFocus=document.activeElement;show(i);lb.hidden=false;document.body.style.overflow='hidden';lbClose.focus()}
  function close(){lb.hidden=true;document.body.style.overflow='';var target=lastFocus||shots[curIdx];lastFocus=null;if(target&&target.focus)target.focus()}
  shots.forEach(function(b,i){b.addEventListener('click',function(){open(i)})});
  lbClose.addEventListener('click',close);
  lbPrev.addEventListener('click',function(e){e.stopPropagation();show(curIdx-1)});
  lbNext.addEventListener('click',function(e){e.stopPropagation();show(curIdx+1)});
  lb.addEventListener('click',function(e){if(e.target===lb)close()});
  lb.addEventListener('touchstart',function(e){tx=e.changedTouches[0].clientX},{passive:true});
  lb.addEventListener('touchend',function(e){
    var dx=e.changedTouches[0].clientX-tx;
    if(Math.abs(dx)>42)show(curIdx+(dx<0?1:-1));
  },{passive:true});
  document.addEventListener('keydown',function(e){
    if(lb.hidden)return;
    if(e.key==='Escape')close();
    else if(e.key==='ArrowLeft')show(curIdx-1);
    else if(e.key==='ArrowRight')show(curIdx+1);
    else if(e.key==='Tab'){
      var idx=lbFocus.indexOf(document.activeElement);
      var next=e.shiftKey?(idx<=0?lbFocus.length-1:idx-1):(idx<0||idx>=lbFocus.length-1?0:idx+1);
      e.preventDefault();lbFocus[next].focus();
    }
  });
  var rp=document.getElementById('railPrev'),rn=document.getElementById('railNext');
  if(rp)rp.addEventListener('click',function(){rail.scrollBy({left:-260,behavior:'smooth'})});
  if(rn)rn.addEventListener('click',function(){rail.scrollBy({left:260,behavior:'smooth'})});
  new MutationObserver(syncShots).observe(R,{attributes:true,attributeFilter:['data-theme']});
  (mq.addEventListener?mq.addEventListener('change',syncShots):mq.addListener(syncShots));
  syncShots();
})();
