const $ = (s) => document.querySelector(s);
const all = (s) => [...document.querySelectorAll(s)];
const dock = $('#dock');
const tabs = all('[data-tab]');
const page = $('#page');
const root = document.documentElement;
const reducedMotion = matchMedia('(prefers-reduced-motion: reduce)');
const clamp = (n, a, b) => Math.max(a, Math.min(b, n));
let index = 0, press = null, suppress = false;
function slide(i, x) {
  const lane = tabs[i].offsetWidth;
  dock.style.setProperty('--drop-x', `${x === undefined ? lane*i : clamp(x-5-lane/2,0,lane*3)}px`);
  tabs.forEach((tab,j)=>tab.classList.toggle('previewing', x !== undefined && i===j));
}
function show(i, update = true) {
  const previous=index;
  index=i;
  for (const [j, tab] of tabs.entries()) {
    if (j===i) tab.setAttribute('aria-current','page'); else tab.removeAttribute('aria-current');
    document.getElementById(tab.getAttribute('aria-controls')).hidden=j!==i;
  }
  page.scrollTop=0;
  slide(i);
  if (update) history.replaceState(null,'','#'+tabs[i].dataset.tab);
  if (previous!==i && !reducedMotion.matches) {
    const panel=document.getElementById(tabs[i].getAttribute('aria-controls'));
    panel.getAnimations().forEach(animation=>animation.cancel());
    panel.animate([{opacity:.62,transform:`translateX(${i>previous?8:-8}px)`},{opacity:1,transform:'none'}],
      {duration:175,easing:'cubic-bezier(.2,.7,.3,1)'});
  }
}
function fromHash(){show(Math.max(0,tabs.findIndex(tab=>`#${tab.dataset.tab}`===location.hash)),false)}
addEventListener('hashchange',fromHash);
new ResizeObserver(()=>slide(index)).observe(dock);
fromHash();
tabs.forEach((tab,i)=>tab.addEventListener('click',e=>{if (!suppress || e.detail===0) show(i)}));
all('[data-go]').forEach(button=>button.addEventListener('click',()=>{show(tabs.findIndex(tab=>tab.dataset.tab===button.dataset.go));page.focus()}));
dock.addEventListener('pointerdown',e=>{
  if (!e.isPrimary || e.button!==0) return;
  suppress=false;
  const bounds=dock.getBoundingClientRect();
  const start=e.clientX-bounds.left;
  const current={id:e.pointerId,bounds,x:start,start,held:false};
  current.timer=setTimeout(()=>{
    if (press!==current) return;
    current.held=true;
    dock.setPointerCapture(current.id);
    dock.classList.add('dragging');
    updateDrag(current);
  },340);
  press=current;
});
function updateDrag(p){const next=clamp(Math.floor((p.x-5)/tabs[0].offsetWidth),0,3);slide(next,p.x);return next}
dock.addEventListener('pointermove',e=>{
  const r=press?.bounds ?? dock.getBoundingClientRect();
  const x=e.clientX-r.left;
  dock.style.setProperty('--px',`${clamp(x/r.width,0,1)*100}%`);
  dock.style.setProperty('--py',`${clamp((e.clientY-r.top)/r.height,0,1)*100}%`);
  if (!press || e.pointerId!==press.id) return;
  const delta=x-press.x;
  press.x=x;
  if (!press.held && Math.abs(x-press.start)>12) { clearTimeout(press.timer); suppress=true; }
  if (press.held){updateDrag(press);dock.style.setProperty('--pull',`${clamp(delta*.27,-7,7)}deg`)}
});
function finish(e,cancel){
  if (!press || e.pointerId!==press.id) return;
  clearTimeout(press.timer);
  const p=press;press=null;
  dock.classList.remove('dragging');dock.style.removeProperty('--pull');
  suppress=suppress || p.held || cancel;
  if (p.held && !cancel) show(clamp(Math.floor((p.x-5)/tabs[0].offsetWidth),0,3));
  else slide(index);
}
dock.addEventListener('pointerup',e=>finish(e,false));
dock.addEventListener('pointercancel',e=>finish(e,true));
dock.addEventListener('lostpointercapture',e=>finish(e,true));
dock.addEventListener('pointerleave',e=>{if (press && !press.held) finish(e,true)});
document.addEventListener('keydown',e=>{if(e.key==='Escape' && press)finish({pointerId:press.id},true)});

let enabled=true,sample='idle',expanded=null,swipe=null,skipClick=false;
const toggle=$('#switch'), island=$('#island'), bubble=$('#timer-bubble'), card=$('#expanded');
const wave=$('#wave'), pause=$('#timer-pause');
const samples={
  music:['♫','음악','알약을 누르면 음악 카드가 펼쳐져요.'],
  timer:['◷','타이머','남은 시간이 줄어요. 알약을 눌러 일시정지할 수 있어요.'],
  pair:['♫','음악','두 활동이 동시에 표시돼요. 오른쪽 타이머를 눌러 보세요.'],
  call:['☎','통화','통화 시간을 표시해요.'],
  torch:['✦','손전등','알약을 펼치고 밝기를 위아래로 움직여 보세요.'],
  card:['♫','음악','알약을 다시 누르거나 접기 버튼을 눌러 보세요.'],
};
let remaining=222000, deadline=0, tick;
const timerSample=()=>sample==='timer'||sample==='pair';
const timerActive=()=>enabled && timerSample();
const timerLeft=()=>deadline ? Math.max(0,deadline-performance.now()) : remaining;
function renderTime() {
  clearTimeout(tick);
  if (!timerActive()) return;
  const left=timerLeft(), secs=Math.ceil(left/1000);
  const text=`${Math.floor(secs/60).toString().padStart(2,'0')}:${(secs%60).toString().padStart(2,'0')}`;
  if (sample==='timer') {
    wave.textContent=text;
    island.setAttribute('aria-label',`타이머 ${text} ${expanded?'접기':'펼치기'}`);
  }
  $('#bubble-time').textContent=text;
  bubble.setAttribute('aria-label',`분리 타이머 ${text} ${expanded==='timer'?'접기':'펼치기'}`);
  const timerText=$('#expanded-time');
  timerText.textContent=text;
  timerText.setAttribute('aria-label',`남은 시간 ${text}`);
  pause.disabled=secs===0;
  pause.textContent=deadline?'일시정지':'계속';
  if (deadline && secs===0) finishTimer();
  else if (deadline) tick=setTimeout(renderTime,Math.max(20,left-(secs-1)*1000));
}
function finishTimer(moveFocus=false){
  sample=sample==='pair'?'music':'idle';
  expanded=null;
  remaining=222000;
  deadline=0;
  render();
  if (moveFocus) $(`[data-sample="${sample}"]`).focus();
}
function render(){
  const content=enabled && samples[sample], live=Boolean(content||enabled&&!$('#idle-pref').checked);
  const opened=Boolean(content && expanded), pair=sample==='pair'&&enabled;
  toggle.setAttribute('aria-checked',String(enabled));
  island.classList.toggle('live',live);island.disabled=!content;
  island.classList.toggle('paired',pair);
  island.classList.toggle('timed',sample==='timer');
  island.setAttribute('aria-expanded',String(opened && (expanded!=='timer'||sample==='timer')));
  island.setAttribute('aria-label',content ? `${content[1]} 카드 ${island.getAttribute('aria-expanded')==='true'?'접기':'열기'}` : '활동 카드 열기');
  bubble.hidden=!pair;
  bubble.setAttribute('aria-expanded',String(pair && expanded==='timer'));
  const opening=opened && card.hidden;
  card.hidden=!opened;
  $('#timer-controls').hidden=expanded!=='timer';
  $('#torch-controls').hidden=expanded!=='torch';
  $('#glyph').textContent=content?.[0] || '';
  $('#activity-name').textContent=expanded==='timer'?'타이머':content?.[1]||'';
  $('#activity-hint').textContent=expanded==='torch'?'기기 밝기는 바뀌지 않아요.':'활동 예시';
  wave.textContent=content ? (sample==='call'?'01:24':sample==='torch'?'켬':'▂▅▇▃') : '';
  if (opening && !reducedMotion.matches) {
    card.getAnimations().forEach(animation=>animation.cancel());
    card.animate([{opacity:.25,transform:'translateY(-9px) scale(.48,.38)'},
      {opacity:1,transform:'translateY(0) scale(1.015,1)',offset:.8},{opacity:1,transform:'none'}],
      {duration:Number($('#open-ms').value),easing:getComputedStyle(root).getPropertyValue('--open-flow').trim() || 'ease-out'});
  }
  $('#tag').textContent=!enabled?'꺼짐':content?'활동 표시':live?'빈 알약':'펀치홀 대기';
  $('#state-title').textContent=!enabled?'꺼져 있어요':content?'활동 중이에요':'대기 중이에요';
  $('#state-note').textContent=!enabled?'스위치를 켜면 활동을 표시해요.':content?'활동이 끝나면 대기 상태로 돌아와요.':'활동이 시작되면 알약이 나타나요.';
  $('#sample-note').textContent=!enabled?'스위치가 꺼져 있어요.':content?.[2] || (live?'대기 중에도 빈 알약을 표시해요.':'활동이 없으면 순정 펀치홀만 남아요.');
  all('[data-sample]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.sample===sample)));
  renderTime();
}
all('[data-sample]').forEach(b=>b.addEventListener('click',()=>{
  if (sample!==b.dataset.sample || !timerLeft()) { remaining=222000; deadline=0; }
  sample=b.dataset.sample;
  if (timerSample()&&!deadline&&remaining===222000) deadline=performance.now()+remaining;
  expanded=sample==='card'?'music':null;
  render();
}));
const toggleCard=kind=>{expanded=expanded===kind?null:kind;render()};
island.addEventListener('click',()=>toggleCard(sample==='pair'||sample==='card'?'music':sample));
bubble.addEventListener('click',()=>toggleCard('timer'));
$('#fold').addEventListener('click',()=>{const trigger=sample==='pair'&&expanded==='timer'?bubble:island;expanded=null;render();trigger.focus()});
$('#timer-stop').addEventListener('click',()=>finishTimer(true));
pause.addEventListener('click',()=>{
  if (deadline) { remaining=timerLeft(); deadline=0; }
  else deadline=performance.now()+remaining;
  renderTime();
});
const torchLevel=$('#torch-level');
function renderTorch() {
  $('#torch-controls').style.setProperty('--beam',String(Number(torchLevel.value)/5));
  $('#torch-value').textContent=`${torchLevel.value} / 5`;
}
torchLevel.addEventListener('input',renderTorch);
renderTorch();
const glassLevel=$('#glass-level');
try { glassLevel.value=localStorage.getItem('samson.preview.dockTransparency') ?? '55'; } catch { /* no storage in this browser */ }
function renderGlass() {
  const percent=Number(glassLevel.value);
  dock.style.setProperty('--transmission',String(percent/100));
  dock.toggleAttribute('data-opaque',percent===0);
  $('#glass-value').textContent=`${percent}%`;
}
glassLevel.addEventListener('input',()=>{
  renderGlass();
  try { localStorage.setItem('samson.preview.dockTransparency',glassLevel.value); } catch { /* still changes live */ }
});
renderGlass();
$('#idle-pref').addEventListener('change',render);
let screen='normal';
function renderScreen(){
  const hidden=screen==='protected'||(screen==='fullscreen'&&$('#fullscreen-pref').checked)||(screen==='feed'&&$('#insta-pref').checked);
  $('#screen-note').textContent=screen==='brief'?'Now Brief는 샘손 아일랜드의 활동에 추가하지 않아요. 음악과 타이머는 그대로예요.':
    hidden?'이 화면에서는 알약만 숨기고 활동 연결은 유지해요.':'이 화면에서는 활동 중인 알약을 표시해요.';
  all('[data-screen]').forEach(b=>b.setAttribute('aria-pressed',String(screen===b.dataset.screen)));
}
all('[data-screen]').forEach(b=>b.addEventListener('click',()=>{screen=b.dataset.screen;renderScreen()}));
for(const id of ['#fullscreen-pref','#insta-pref']) $(id).addEventListener('change',renderScreen);
renderScreen();
toggle.addEventListener('click',e=>{if(!skipClick||e.detail===0){enabled=!enabled;render()} skipClick=false});
toggle.addEventListener('pointerdown',e=>{if(e.button===0&&e.isPrimary){swipe={id:e.pointerId,x:e.clientX};skipClick=false;toggle.setPointerCapture(e.pointerId)}});
toggle.addEventListener('pointermove',e=>{if(e.pointerId!==swipe?.id)return;const dx=e.clientX-swipe.x;if(Math.abs(dx)<5)return;toggle.classList.add('moving');toggle.style.setProperty('--slide',`${clamp((enabled?28:0)+dx,0,28)}px`);toggle.style.setProperty('--stretch','1.16')});
function endSwipe(e,cancel){if(e.pointerId!==swipe?.id)return;const dx=e.clientX-swipe.x;swipe=null;skipClick=cancel||Math.abs(dx)>9;if(!cancel&&Math.abs(dx)>9)enabled=dx>0;toggle.classList.remove('moving');toggle.style.removeProperty('--slide');toggle.style.removeProperty('--stretch');render()}
toggle.addEventListener('pointerup',e=>endSwipe(e,false));toggle.addEventListener('pointercancel',e=>endSwipe(e,true));
const theme=$('#theme'), dark=matchMedia('(prefers-color-scheme:dark)');
function setDark(on){root.toggleAttribute('data-dark',on);theme.setAttribute('aria-pressed',String(on));theme.textContent=on?'밝은 화면':'어두운 화면';$('meta[name="theme-color"]').content=on?'#0c0c0e':'#f3f3f5'}
setDark(dark.matches);theme.addEventListener('click',()=>setDark(!root.hasAttribute('data-dark')));
const x=$('#x'),y=$('#y'),grid=$('.grid');
const profiles={normal:['clamp(100px,45%,170px)',84],pro17:['clamp(110px,49%,184px)',92],pro18:['clamp(82px,37%,139px)',70]};
const flows={smooth:['.22,.63,.3,1','.32,0,.22,1'],even:['.36,.1,.64,.9','.36,.1,.64,.9'],spring:['.24,.68,.34,1.1','.26,.36,.24,1']};
const lensX=$('#lens-x'),lensY=$('#lens-y'),openMs=$('#open-ms'),closeMs=$('#close-ms');
let tuning={profile:'normal',flow:'smooth',x:0,y:0,open:360,close:420};
try {
  const saved=JSON.parse(localStorage.getItem('samson.preview.motion') || 'null');
  if (saved && Object.hasOwn(profiles,saved.profile) && Object.hasOwn(flows,saved.flow)) tuning={...tuning,...saved};
} catch { /* no browser storage */ }
lensX.value=tuning.x;lensY.value=tuning.y;openMs.value=tuning.open;closeMs.value=tuning.close;
function tune(){
  tuning.x=clamp(Number(lensX.value)||0,-24,24);tuning.y=clamp(Number(lensY.value)||0,-24,24);
  tuning.open=Number(openMs.value);tuning.close=Number(closeMs.value);
  const [width,gridWidth]=profiles[tuning.profile];
  root.style.setProperty('--profile-width',width);root.style.setProperty('--grid-width',`${gridWidth}px`);
  root.style.setProperty('--lens-x',`${tuning.x}px`);root.style.setProperty('--lens-y',`${tuning.y}px`);
  for(const part of ['open','close']) {
    root.style.setProperty(`--${part}-ms`,`${tuning[part]}ms`);
    $(`#${part}-output`).textContent=`${tuning[part]} ms`;
  }
  root.style.setProperty('--open-flow',`cubic-bezier(${flows[tuning.flow][0]})`);
  root.style.setProperty('--close-flow',`cubic-bezier(${flows[tuning.flow][1]})`);
  for(const key of ['profile','flow']) all(`[data-${key}]`).forEach(b=>b.setAttribute('aria-pressed',String(b.dataset[key]===tuning[key])));
  try { localStorage.setItem('samson.preview.motion',JSON.stringify(tuning)); } catch { /* still changes live */ }
}
for(const key of ['profile','flow']) all(`[data-${key}]`).forEach(b=>b.addEventListener('click',()=>{tuning[key]=b.dataset[key];tune()}));
for(const input of [lensX,lensY,openMs,closeMs]) input.addEventListener('input',tune);
for(const [input,key] of [[lensX,'x'],[lensY,'y']]) input.addEventListener('change',()=>{input.value=tuning[key];tune()});
$('#lens-reset').addEventListener('click',()=>{lensX.value=0;lensY.value=0;tune()});
for(const id of ['#motion-test','#lens-test']) $(id).addEventListener('click',e=>{
  const button=e.currentTarget,on=button.previousElementSibling.classList.toggle('live');
  button.setAttribute('aria-pressed',String(on));button.textContent=on?'수축 보기':'펼치기 보기';
});
tune();
function position(){grid.style.setProperty('--x',`${clamp(Number(x.value)||0,-80,80)}px`);grid.style.setProperty('--y',`${clamp(Number(y.value)||0,0,120)*.84}px`)}
const dpad=$('.dpad'); let point=null, skipDirection=false;
function step(dx,dy){x.value=clamp(Number(x.value)+dx,-80,80);y.value=clamp(Number(y.value)+dy,0,120);position();const b=$(`[data-step="${dx},${dy}"]`);b.classList.add('flash');setTimeout(()=>b.classList.remove('flash'),190)}
all('[data-step]').forEach(b=>b.addEventListener('click',e=>{if(!skipDirection||e.detail===0)step(...b.dataset.step.split(',').map(Number));skipDirection=false}));
dpad.addEventListener('pointerdown',e=>{if(e.isPrimary&&e.button===0){point={x:e.clientX,y:e.clientY,id:e.pointerId};skipDirection=false}});
dpad.addEventListener('pointermove',e=>{if(e.pointerId===point?.id&&Math.hypot(e.clientX-point.x,e.clientY-point.y)>12&&!dpad.hasPointerCapture(e.pointerId))dpad.setPointerCapture(e.pointerId)});
dpad.addEventListener('pointerup',e=>{if(e.pointerId!==point?.id)return;const dx=e.clientX-point.x,dy=e.clientY-point.y;point=null;if(Math.hypot(dx,dy)<12)return;skipDirection=true;if(Math.abs(dx)>Math.abs(dy))step(Math.sign(dx),0);else step(0,Math.sign(dy))});
dpad.addEventListener('pointercancel',()=>{point=null;skipDirection=true});
for(const input of [x,y]){input.addEventListener('input',position);input.addEventListener('change',()=>{input.value=clamp(Number(input.value)||0,Number(input.min),Number(input.max));position()})}
$('#reset').addEventListener('click',()=>{x.value=0;y.value=28;position()});position();
let faceFrame;
all('[data-face]').forEach(b=>b.addEventListener('click',()=>{const face=$('#face');const ok=b.dataset.face==='ok';face.className='face';face.querySelector('use').setAttribute('href',ok?'#access':'#failed');cancelAnimationFrame(faceFrame);faceFrame=requestAnimationFrame(()=>{faceFrame=requestAnimationFrame(()=>face.classList.add(b.dataset.face))});$('#face-note').textContent=ok?'미리보기 · 인증 성공':'미리보기 · 인증 실패'}));
render();
