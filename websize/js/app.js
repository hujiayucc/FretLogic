(function(){
var cv=document.getElementById('fb'),ctx=cv.getContext('2d'),out=document.getElementById('tab');
var R=document.documentElement,mq=matchMedia('(prefers-color-scheme: dark)');
var CH={C:[-1,3,2,0,1,0],Am:[-1,0,2,2,1,0],G:[3,2,0,0,0,3],F:[1,3,3,2,1,1],Em:[0,2,2,0,0,0],D:[-1,-1,0,2,3,2]};
var OPEN=[0,5,10,15,19,24],reduce=matchMedia('(prefers-reduced-motion: reduce)').matches;
var W,H,cur='Am',AC,flash=[0,0,0,0,0,0],X0=70,PAD=34,dots=[],amb=[];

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
function size(){var r=cv.getBoundingClientRect(),d=window.devicePixelRatio||1;W=r.width;H=r.height;cv.width=W*d;cv.height=H*d;ctx.setTransform(d,0,0,d,0,0);aim(true)}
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
function loop(t){draw(t);requestAnimationFrame(loop)}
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
    setTimeout(function(){flash[i]=1},Math.round((.025+n*dt)*1000));n++;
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
    aim(false);strum();
  });
});
cv.addEventListener('click',strum);
window.addEventListener('resize',size);size();requestAnimationFrame(loop);
})();

(function(){
var D={"zh-CN": {"title": "FretLogic｜离线吉他工作台", "desc": "FretLogic 是离线优先的 Android 吉他工作台：和弦指法、和声分析、移调与变调夹、进行练习、六线谱编辑。", "t1": "流萤", "k1": "主导航", "k2": "功能", "k3": "外观", "k4": "隐私", "k5": "下载", "k6": "把每个和弦，点成一盏灯", "k7": "FretLogic 是离线优先的 Android 吉他工作台：查指法、看和声、算移调与变调夹、练和弦进行，还能直接在六线谱上记谱。", "k8": "下载 APK", "k9": "查看源码", "k10": "需要 Android 8.0 及以上。免费开源，遵循 GPL-3.0。", "k11": "选择和弦", "k12": "点一个和弦，或点按指板试听。演示音色由浏览器合成，仅供示意。", "k13": "练琴所需，全在手边", "k14": "从找到一个指法，到写完一首谱子，不用切换应用，也不用联网。", "k15": "和弦指法", "k16": "按标准、替代和自定义调弦<b>实时生成并排序指法<\/b>，支持变调夹（保持指型或保持音高）。15 品指板可叠加音阶，也能在指板上点按，<b>反查和弦与音程<\/b>。", "k17": "和声与五度圈", "k18": "点按或拖动五度圈切换调式：大调、自然小调、和声小调、多利亚、混合利底亚。查看三和弦与七和弦、功能（T / S / D）、副属、借用和弦与三全音替代，并分析<b>转调的枢纽和弦<\/b>。", "k19": "移调与变调夹", "k20": "把原调和目标调的进行并排对比，配上紧凑的和弦图。<b>按空弦数量和横按减少程度排序<\/b>变调夹位置，一键套用。", "k21": "进行与练习", "k22": "用和弦名或罗马数字（ii7、V7、Imaj7）编排小节，保存自己的进行。<b>声部连接优化<\/b>会给出逐步报告；练习时可调 BPM、节奏型、循环、节拍器与预备拍。", "k23": "谱面与六线谱编辑", "k24": "六线谱与和弦谱两种模式。可从图片（端侧 OCR）、文本或 ChordPro、JSON 导入；点弦直接输入品位，多小节复制、剪切、撤销。完成后导出 <b>16 位立体声 WAV<\/b> 或 JSON 谱面。", "k25": "端侧吉他音色", "k26": "钢弦木吉他、尼龙古典、电吉他清音、电吉他失真、指弹贝斯，全部在手机上合成。音质可选 22.05 / 44.1 / 96 kHz 或自动。", "k27": "五套主题，左右手都顺手", "k28": "浅色、深色或跟随系统；导航可固定、悬浮或紧凑；指板与和弦图支持左手镜像。", "k29": "像萤火一样，只在你需要时亮起", "k30": "没有账号", "k31": "打开就能用。", "k32": "没有广告", "k33": "界面里只有琴和谱。", "k34": "没有统计", "k35": "不收集使用数据。", "k36": "没有云同步", "k37": "偏好、收藏和自定义乐理数据只存在本机。", "k38": "AI 转写与修复是可选功能：只有在你主动提交时，请求才会发往你自己配置的接口。", "k39": "获取 FretLogic", "k40": "在 GitHub Releases 下载最新的 APK，安装后即可离线使用。", "k41": "前往下载", "k42": "反馈问题", "k43": "源代码", "k44": "© 2026 HUJIAYUCC，以 GNU GPL v3.0 授权发布。", "lang_l": "语言", "th_l": "切换深色或浅色模式", "fbl": "吉他指板演示：点选和弦，指法会像萤火一样飞到对应品位", "t2": "经典木吉他", "t3": "赛博霓虹", "t4": "极简工业", "t5": "动态莫奈", "s0": "应用界面一览", "s_sub": "流萤主题实机截图，随页面明暗模式自动切换；左右滑动浏览，点击可放大查看。", "s1": "和弦指法", "s2": "和声与五度圈", "s3": "移调与变调夹", "s4": "进行与练习", "s5": "六线谱编辑", "lb_l": "放大查看截图", "lb_c": "关闭", "lb_p": "上一张", "lb_n": "下一张", "s6": "外观与设置", "dm_t": "下载 FretLogic", "dm_rec": "推荐 · 绝大多数 Android 手机", "dm_oss": "阿里云高速下载", "dm_gh": "GitHub 官方下载", "dm_more": "其他架构与通用版", "dm_cert": "签名指纹", "dm_all": "全部版本", "dm_copy": "复制", "dm_copied": "已复制", "a_arm64": "主流 64 位 Android 手机（体积最小）", "a_uni": "全架构通用兼容包", "a_arm32": "旧款 32 位 Android 设备", "a_x64": "64 位模拟器与 x86_64 平板", "a_x86": "32 位 x86 模拟器"}, "zh-TW": {"title": "FretLogic｜離線吉他工作台", "desc": "FretLogic 是離線優先的 Android 吉他工作台：和弦指法、和聲分析、移調與變調夾、進行練習、六線譜編輯。", "t1": "流螢", "k1": "主導航", "k2": "功能", "k3": "外觀", "k4": "隱私", "k5": "下載", "k6": "把每個和弦，點成一盞燈", "k7": "FretLogic 是離線優先的 Android 吉他工作台：查指法、看和聲、算移調與變調夾、練和弦進行，還能直接在六線譜上記譜。", "k8": "下載 APK", "k9": "檢視原始碼", "k10": "需要 Android 8.0 及以上。免費開源，遵循 GPL-3.0。", "k11": "選擇和弦", "k12": "點一個和弦，或點按指板試聽。演示音色由瀏覽器合成，僅供示意。", "k13": "練琴所需，全在手邊", "k14": "從找到一個指法，到寫完一首譜子，不用切換應用，也不用聯網。", "k15": "和弦指法", "k16": "按標準、替代和自訂調弦<b>即時生成並排序指法<\/b>，支援變調夾（保持指型或保持音高）。15 品指板可疊加音階，也能在指板上點按，<b>反查和弦與音程<\/b>。", "k17": "和聲與五度圈", "k18": "點按或拖動五度圈切換調式：大調、自然小調、和聲小調、多利亞、混合利底亞。檢視三和弦與七和弦、功能（T / S / D）、副屬、借用和弦與三全音替代，並分析<b>轉調的樞紐和弦<\/b>。", "k19": "移調與變調夾", "k20": "把原調和目標調的進行並排對比，配上緊湊的和弦圖。<b>按空弦數量和橫按減少程度排序<\/b>變調夾位置，一鍵套用。", "k21": "進行與練習", "k22": "用和弦名或羅馬數字（ii7、V7、Imaj7）編排小節，儲存自己的進行。<b>聲部連接最佳化<\/b>會給出逐步報告；練習時可調 BPM、節奏型、循環、節拍器與預備拍。", "k23": "譜面與六線譜編輯", "k24": "六線譜與和弦譜兩種模式。可從圖片（裝置端 OCR）、文字或 ChordPro、JSON 匯入；點弦直接輸入品位，多小節複製、剪下、撤銷。完成後匯出 <b>16 位元立體聲 WAV<\/b> 或 JSON 譜面。", "k25": "裝置端吉他音色", "k26": "鋼弦木吉他、尼龍古典、電吉他清音、電吉他失真、指彈貝斯，全部在手機上合成。音質可選 22.05 / 44.1 / 96 kHz 或自動。", "k27": "五套主題，左右手都順手", "k28": "淺色、深色或跟隨系統；導航可固定、懸浮或緊湊；指板與和弦圖支援左手鏡像。", "k29": "像螢火一樣，只在你需要時亮起", "k30": "沒有帳號", "k31": "開啟就能用。", "k32": "沒有廣告", "k33": "介面裡只有琴和譜。", "k34": "沒有統計", "k35": "不收集使用資料。", "k36": "沒有雲端同步", "k37": "偏好、收藏和自訂樂理資料只存在本機。", "k38": "AI 轉寫與修復是可選功能：只有在你主動提交時，請求才會發送至你自行設定的端點。", "k39": "獲取 FretLogic", "k40": "在 GitHub Releases 下載最新的 APK，安裝後即可離線使用。", "k41": "前往下載", "k42": "回報問題", "k43": "原始碼", "k44": "© 2026 HUJIAYUCC，以 GNU GPL v3.0 授權釋出。", "lang_l": "語言", "th_l": "切換深色或淺色模式", "fbl": "吉他指板演示：點選和弦，指法會像螢火一樣飛到對應品位", "t2": "經典木吉他", "t3": "賽博霓虹", "t4": "極簡工業", "t5": "動態莫奈", "s0": "應用介面一覽", "s_sub": "流螢主題實機截圖，隨頁面明暗模式自動切換；左右滑動瀏覽，點擊可放大檢視。", "s1": "和弦指法", "s2": "和聲與五度圈", "s3": "移調與變調夾", "s4": "進行與練習", "s5": "六線譜編輯", "lb_l": "放大檢視截圖", "lb_c": "關閉", "lb_p": "上一張", "lb_n": "下一張", "s6": "外觀與設定", "dm_t": "下載 FretLogic", "dm_rec": "推薦 · 絕大多數 Android 手機", "dm_oss": "阿里雲高速下載", "dm_gh": "GitHub 官方下載", "dm_more": "其他架構與通用版", "dm_cert": "簽名指紋", "dm_all": "全部版本", "dm_copy": "複製", "dm_copied": "已複製", "a_arm64": "主流 64 位元 Android 手機（體積最小）", "a_uni": "全架構通用相容包", "a_arm32": "舊款 32 位元 Android 裝置", "a_x64": "64 位元模擬器與 x86_64 平板", "a_x86": "32 位元 x86 模擬器"}, "en": {"title": "FretLogic | Offline guitar workbench", "desc": "FretLogic is an offline-first Android guitar workbench: chord fingerings, harmony analysis, transposition and capo, progression practice, and tab editing.", "t1": "Fireflies", "lang_l": "Language", "th_l": "Switch between dark and light mode", "fbl": "Fretboard demo: pick a chord and the fingering flies to its frets like fireflies", "k1": "Main navigation", "k2": "Features", "k3": "Look", "k4": "Privacy", "k5": "Download", "k6": "Light up every chord", "k7": "FretLogic is an offline-first Android guitar workbench. Look up fingerings, explore harmony, work out transposition and capo, practice progressions, and write tab right on the fretboard grid.", "k8": "Download APK", "k9": "View source", "k10": "Requires Android 8.0 or later. Free and open source under GPL-3.0.", "k11": "Choose a chord", "k12": "Pick a chord, or tap the fretboard to listen. The demo sound is synthesized in your browser and is only a preview.", "k13": "Everything you need while you practice", "k14": "From finding one fingering to finishing a whole chart, with no app switching and no connection needed.", "k15": "Chord fingerings", "k16": "<b>Generate and rank fingerings in real time<\/b> for standard, alternate, and custom tunings, with capo support (keep the shape or keep the pitch). Overlay scales on a 15-fret fretboard, or tap frets to <b>identify chords and intervals in reverse<\/b>.", "k17": "Harmony and Circle of Fifths", "k18": "Tap or drag the circle to switch keys and modes: major, natural minor, harmonic minor, Dorian, Mixolydian. See triads and seventh chords, functions (T / S / D), secondary dominants, borrowed chords, and tritone substitutions, and analyze <b>pivot chords for modulation<\/b>.", "k19": "Transposition and capo", "k20": "Compare a progression in its original and target keys side by side, with compact chord diagrams. <b>Capo positions are ranked by open strings and fewer barres<\/b>, and one tap applies your pick.", "k21": "Progressions and practice", "k22": "Build bars from chord names or Roman numerals (ii7, V7, Imaj7) and save your own progressions. <b>Voice-leading optimization<\/b> gives a step-by-step report; practice with adjustable BPM, rhythm patterns, loop, metronome, and count-in.", "k23": "Scores and tab editor", "k24": "Six-line tab and chord-sheet modes. Import from images (on-device OCR), text or ChordPro, or JSON; tap a string to type a fret, and copy, cut, or undo across measures. Export <b>16-bit stereo WAV<\/b> or a JSON score.", "k25": "On-device guitar sounds", "k26": "Steel acoustic, nylon classical, clean electric, overdriven electric, and fingerstyle bass, all synthesized on your phone. Audio quality: 22.05 / 44.1 / 96 kHz, or auto.", "k27": "Five themes, right- or left-handed", "k28": "Light, dark, or follow the system. Choose fixed, floating, or compact navigation. Fretboard and chord diagrams can be mirrored for left-handed players.", "k29": "Like a firefly, it only glows when you need it", "k30": "No account", "k31": "Open it and play.", "k32": "No ads", "k33": "Just the guitar and the chart.", "k34": "No analytics", "k35": "No usage data is collected.", "k36": "No cloud sync", "k37": "Preferences, favorites, and custom theory data stay on your device.", "k38": "AI transcription and repair are optional: requests are sent to the endpoint you configure only when you submit them.", "k39": "Get FretLogic", "k40": "Download the latest APK from GitHub Releases. Once installed, it works offline.", "k41": "Go to downloads", "k42": "Report an issue", "k43": "Source code", "k44": "© 2026 HUJIAYUCC. Released under the GNU GPL v3.0.", "t2": "Classic Studio", "t3": "Cyber Neon", "t4": "Industrial Mono", "t5": "Material You", "s0": "App screenshots", "s_sub": "Real screens in the Fireflies theme, synced with light and dark mode. Swipe to browse, or tap to zoom.", "s1": "Chord fingerings", "s2": "Harmony & Circle", "s3": "Transpose & capo", "s4": "Progressions", "s5": "Tab editor", "lb_l": "Zoomed screenshot", "lb_c": "Close", "lb_p": "Previous", "lb_n": "Next", "s6": "Appearance & settings", "dm_t": "Download FretLogic", "dm_rec": "Recommended · Most Android phones", "dm_oss": "Aliyun OSS Mirror", "dm_gh": "GitHub Release", "dm_more": "Other architectures & universal", "dm_cert": "Signing cert", "dm_all": "All releases", "dm_copy": "Copy", "dm_copied": "Copied", "a_arm64": "Modern 64-bit phones (smallest)", "a_uni": "Universal APK (all ABIs)", "a_arm32": "Older 32-bit ARM devices", "a_x64": "64-bit emulators & tablets", "a_x86": "32-bit x86 emulators"}},R=document.documentElement,mq=matchMedia('(prefers-color-scheme: dark)'),langBox=document.getElementById('langBox'),langBtn=document.getElementById('langBtn'),langMenu=document.getElementById('langMenu'),langOpts=langMenu.querySelectorAll('[data-lang]'),th=document.getElementById('th'),lang,$=function(s){return document.querySelectorAll(s)};
var LANG_META={'zh-CN':{name:'简体中文',tag:'简',size:13,weight:600,y:15.4},'zh-TW':{name:'繁體中文',tag:'繁',size:13,weight:600,y:15.4},en:{name:'English',tag:'En',size:12,weight:700,y:15.6}};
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
function guess(){var n=(navigator.language||'').toLowerCase();return /^zh-(tw|hk|mo|hant)/.test(n)?'zh-TW':n.indexOf('zh')==0?'zh-CN':'en'}
var onLangChange=null;
function setLang(l,save){if(!D[l])l='en';lang=l;var d=D[l],meta=LANG_META[l];R.lang=l;
 $('[data-i]').forEach(function(e){e.innerHTML=d[e.dataset.i]});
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
    tag:"1-1.0.0",
    certSha256:"303829fde3deec84679c1fbf8c91e7806c7a2986dbc43b33d5a132316087a91e",
    githubBase:"https://github.com/hujiayucc/FretLogic/releases/download/1-1.0.0/",
    ossBase:"",
    files:[
      {arch:"arm64-v8a",file:"app-release-arm64-v8a.apk",size:21743368,sha256:"d373ff2e63efe269f54f57b87ed6329d968049973c4e3048c845ee1f295bd2a5",recommended:true},
      {arch:"universal",file:"app-release-universal.apk",size:51829706,sha256:"c644c7475ea2f7fce1d30e4b6ed8d63a8ee344015841a001e6ab6d2895bd0bee",recommended:false},
      {arch:"armeabi-v7a",file:"app-release-armeabi-v7a.apk",size:17460770,sha256:"ef36b70f04b2c5c4209602e2771d06ed41526a3a75882ec10458458e21d70560",recommended:false},
      {arch:"x86_64",file:"app-release-x86_64.apk",size:22304943,sha256:"4ea8d64eec8acb88b6f9d740b1efab9c40ee833e4d6f5d6d4dbf972d8eb285dd",recommended:false},
      {arch:"x86",file:"app-release-x86.apk",size:22239854,sha256:"1834c1f8e9a669a29989d8fc8689f2bb8a7d5107088ab67095741aa0d5e5d8b4",recommended:false}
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
    var orig=btn.textContent,d=curDict();
    function done(){btn.textContent=d.dm_copied;setTimeout(function(){btn.textContent=orig},1500)}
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
  var LIGHT=["images/chords-light.webp", "images/harmony-light.webp", "images/transpose-light.webp", "images/progression-light.webp", "images/tab-light.webp", "images/settings-light.webp"];
  var DARK=["images/chords-dark.webp", "images/harmony-dark.webp", "images/transpose-dark.webp", "images/progression-dark.webp", "images/tab-dark.webp", "images/settings-dark.webp"];
  var rail=document.getElementById('shotsRail'),shots=Array.prototype.slice.call(rail.querySelectorAll('.shot'));
  var lb=document.getElementById('lb'),lbImg=document.getElementById('lbImg'),lbCap=document.getElementById('lbCap'),lbIdx=document.getElementById('lbIdx');
  var lbClose=document.getElementById('lbClose'),lbPrev=document.getElementById('lbPrev'),lbNext=document.getElementById('lbNext');
  var lbFocus=[lbClose,lbPrev,lbNext],curIdx=0,tx=0,lastFocus=null;
  function isDark(){var dt=R.getAttribute('data-theme');return dt?dt==='dark':mq.matches}
  function syncShots(){
    var arr=isDark()?DARK:LIGHT;
    shots.forEach(function(b,i){var im=b.querySelector('img');if(im.getAttribute('src')!==arr[i])im.setAttribute('src',arr[i])});
    if(!lb.hidden&&lbImg.getAttribute('src')!==arr[curIdx])lbImg.setAttribute('src',arr[curIdx]);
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
