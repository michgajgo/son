const $ = (s) => document.querySelector(s);
const all = (s) => [...document.querySelectorAll(s)];
const dock = $('#dock');
const tabs = all('[data-tab]');
const page = $('#page');
const root = document.documentElement;
const clamp = (n, a, b) => Math.max(a, Math.min(b, n));
let index = 0, press = null, suppress = false;
function slide(i, x) {
  const lane = tabs[i].offsetWidth;
  dock.style.setProperty('--drop-x', `${x === undefined ? lane*i : clamp(x-5-lane/2,0,lane*3)}px`);
  tabs.forEach((tab,j)=>tab.classList.toggle('previewing', x !== undefined && i===j));
}
function show(i, update = true) {
  index=i;
  for (const [j, tab] of tabs.entries()) {
    if (j===i) tab.setAttribute('aria-current','page'); else tab.removeAttribute('aria-current');
    document.getElementById(tab.getAttribute('aria-controls')).hidden=j!==i;
  }
  page.scrollTop=0;
  slide(i);
  if (update) history.replaceState(null,'','#'+tabs[i].dataset.tab);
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

let enabled=true,sample='idle',expanded=false,swipe=null,skipClick=false;
const toggle=$('#switch'), island=$('#island');
const samples={music:['♫','음악','음악 재생 중이에요. 알약을 누르면 펼쳐져요.'],call:['☎','통화','통화 타이머를 표시해요.'],torch:['✦','손전등','켜진 손전등을 표시해요.'],card:['♫','음악','알약을 다시 누르거나 접기 버튼을 눌러 보세요.']};
function render(){
  const content=enabled && samples[sample], live=Boolean(content||enabled&&!$('#idle-pref').checked);
  toggle.setAttribute('aria-checked',String(enabled));
  island.classList.toggle('live',live);island.disabled=!content;
  island.setAttribute('aria-expanded',String(Boolean(content&&expanded)));
  $('#expanded').hidden=!(content&&expanded);
  $('#glyph').textContent=content?.[0] || '';$('#activity-name').textContent=content?.[1]||'';
  $('#wave').textContent=content ? (sample==='call'?'01:24':sample==='torch'?'켬':'▂▅▇▃') : '';
  $('#tag').textContent=!enabled?'꺼짐':content?'활동 표시':live?'빈 알약':'펀치홀 대기';
  $('#state-title').textContent=!enabled?'꺼져 있어요':content?'활동 중이에요':'대기 중이에요';
  $('#state-note').textContent=!enabled?'스위치를 켜면 활동을 표시해요.':content?'활동이 끝나면 대기 상태로 돌아와요.':'활동이 시작되면 알약이 나타나요.';
  $('#sample-note').textContent=!enabled?'스위치가 꺼져 있어요.':content?.[2] || (live?'대기 중에도 빈 알약을 표시해요.':'활동이 없으면 순정 펀치홀만 남아요.');
  all('[data-sample]').forEach(b=>b.setAttribute('aria-pressed',String(b.dataset.sample===sample)));
}
all('[data-sample]').forEach(b=>b.addEventListener('click',()=>{sample=b.dataset.sample;expanded=sample==='card';render()}));
island.addEventListener('click',()=>{expanded=!expanded;render()});
$('#fold').addEventListener('click',()=>{expanded=false;render();island.focus()});
$('#idle-pref').addEventListener('change',render);
let screen='normal';
function renderScreen(){
  const hidden=screen==='protected'||(screen==='fullscreen'&&$('#fullscreen-pref').checked)||(screen==='feed'&&$('#insta-pref').checked);
  $('#screen-note').textContent=hidden?'이 화면에서는 알약만 숨기고 활동 연결은 유지해요.':'이 화면에서는 활동 중인 알약을 표시해요.';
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
function setDark(on){root.toggleAttribute('data-dark',on);theme.setAttribute('aria-pressed',String(on));theme.textContent=on?'밝은 화면':'어두운 화면';$('meta[name="theme-color"]').content=on?'#121b29':'#f1f4f8'}
setDark(dark.matches);theme.addEventListener('click',()=>setDark(!root.hasAttribute('data-dark')));
const x=$('#x'),y=$('#y'),grid=$('.grid');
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
