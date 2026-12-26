/* The local illustrations use fixed two-second samples and authored vertex sets.
   They do not infer positions, filter records or run the native processing engine. */
(() => {
  'use strict';
  const find = (panel, selector) => panel.querySelector(selector);
  let playing;
  function display(panel, time) {
    const active = playing?.panel === panel;
    const range = find(panel,'.play-ruler input');
    range.value = time;
    const ms = Number(range.value);
    const pad = (value,n=2) => String(value).padStart(n,'0');
    const sampleTime = ms + 1720;
    const estimated = ms % 2000 !== 0;
    find(panel,'.review-time').innerHTML = '14:20:'+pad(Math.floor(sampleTime/1000))+'<small>.'+pad(sampleTime%1000,3)+'</small>';
    find(panel,'.clock-title b').textContent = estimated ? '估算位置' : '采样点';
    find(panel,'.review-scale span').textContent = '00:'+pad(Math.floor(ms/1000));
    find(panel,'.play-ruler').style.setProperty('--progress',(100*ms/range.max)+'%');
    const toggle = find(panel,'.toggle');
    toggle.classList.toggle('playing',active);
    toggle.setAttribute('aria-label',active ? '暂停' : '播放');
    find(panel,'[data-review-action=previous]').disabled = ms===0;
    find(panel,'[data-review-action=next]').disabled = ms===Number(range.max);
    find(panel,'[data-open-page=track-details]').dataset.openState = estimated ? 'estimated' : 'default';
    const map = panel.closest('.review-map');
    if (!map) return;
    const route = find(map,'.future').points;
    const pos = ms*(route.numberOfItems-1)/range.max;
    const index = Math.min(route.numberOfItems-2,Math.floor(pos));
    const p = route.getItem(index), q = route.getItem(index+1);
    const x = p.x+(q.x-p.x)*(pos-index), y = p.y+(q.y-p.y)*(pos-index);
    const angle = Math.atan2(q.y-p.y,q.x-p.x)*180/Math.PI;
    find(map,'.cursor').setAttribute('transform','translate('+x+' '+y+') rotate('+angle+')');
    const reached = Array.from(route).slice(0,index+1).map(v=>v.x+','+v.y);
    find(map,'.played').setAttribute('points',reached.join(' ')+' '+x+','+y);
    for (const [sel,pt] of [['.start',route.getItem(0)],['.end',route.getItem(route.numberOfItems-1)]]) {
      find(map,sel).style.opacity = Math.max(0, Math.min(1, (Math.hypot(x-pt.x,y-pt.y)-10)/14));
    }
  }
  function stop() {
    if (!playing) return;
    const current = playing;
    playing = null;
    cancelAnimationFrame(current.frame);
    if (current.panel.isConnected) display(current.panel,current.time);
  }
  function tick(now) {
    const current = playing;
    if (!current || !current.panel.isConnected || current.panel.closest('[hidden]')) return stop();
    const panel = current.panel;
    current.time += Math.max(0,now-current.when)*parseInt(find(panel,'[data-review-action=rate]').textContent,10);
    current.when = now;
    if (current.time >= Number(find(panel,'.play-ruler input').max)) return stop();
    display(panel,current.time);
    current.frame = requestAnimationFrame(tick);
  }
  const values=[0,1,2,5,10,20,50];
  function tolerance(panel,index) {
    const input=find(panel,'.tolerance-slider input');
    const sets=JSON.parse(panel.dataset.levels);
    const ids=sets[index];
    const level=values[index]+' m';
    panel.dataset.tolerance=index;
    if (input) {
      input.value=index;
      input.style.setProperty('--level',index/6*100+'%');
      input.setAttribute('aria-valuetext',level);
      find(panel,'.tolerance b').textContent=level;
    } else {
      const original=sets[0];
      const spans=ids.slice(1).filter((end,i)=>original.indexOf(end)-original.indexOf(ids[i])>1);
      const omitted=original.indexOf(ids[1])-1;
      const action=find(panel,'.review-buttons .metric-stat');
      action.textContent='容差  '+level;
      const next=action.nextElementSibling;
      next.textContent='找变化  '+spans.length;
      next.setAttribute('aria-disabled',String(!spans.length));
      find(panel,'.review-decision b').textContent=omitted ? '省略 '+omitted+' 点' : '保留顶点';
      find(panel,'.review-decision span').textContent=omitted ? '点 2' : '1 → 2';
    }
    find(panel,'.comparison-values span:last-child').textContent = ids.length;
    find(panel,'.result-caption').textContent = '顶点减少  '+(100*(1-ids.length/sets[0].length)).toFixed(1)+'%';
    const target = panel.closest('.review-map') || panel;
    const points = new Map();
    for (const node of target.querySelectorAll('.vertex')) {
      const i = Number(node.dataset.index);
      const full=panel.dataset.view.startsWith('full') && node.closest('.track-path');
      node.classList.toggle('omitted',!full && !ids.includes(i));
      if (node.closest('.track-path')) points.set(i,node.getAttribute('cx')+','+node.getAttribute('cy'));
    }
    const line=panel.dataset.view.startsWith('full') ? sets[0] : ids;
    find(target,'.result-line')?.setAttribute('points',line.map(i=>points.get(i)).join(' '));
  }
  document.addEventListener('input',event=>{
    const input=event.target;
    if (input.matches('.tolerance-slider input')) {
      const panel=input.closest('.review-panel');
      tolerance(panel,input.valueAsNumber);
      if (panel.closest('#screen-mount')) remember(panel);
    }
    if (!input.matches('.play-ruler input')) return;
    const ms=input.valueAsNumber;
    stop();
    display(input.closest('.review-panel'),ms);
  });
  document.addEventListener('pointerdown',event=>{ if (event.target.matches('.play-ruler input')) stop(); });
  document.addEventListener('click',event=>{
    const el=event.target.closest('[data-review-action],[data-reset-line]');
    if (!el) return;
    const panel=el.closest('.review-panel');
    if (el.hasAttribute('data-reset-line')) {
      event.preventDefault();
      event.stopPropagation();
      tolerance(panel,0);
      if (panel.closest('#screen-mount')) remember(panel);
      return;
    }
    const operation=el.dataset.reviewAction;
    if (operation==='rate') {
      el.textContent=({'1×':'2×','2×':'4×','4×':'1×'})[el.textContent];
      return;
    }
    const input=find(panel,'.play-ruler input');
    const paused=playing?.panel!==panel;
    stop();
    if (operation==='toggle' && paused) {
      playing={panel,time:input.value===input.max ? 0 : input.valueAsNumber,when:performance.now()};
      playing.frame=requestAnimationFrame(tick);
    } else if (operation==='previous') display(panel,(Math.ceil(input.valueAsNumber/2000)-1)*2000);
    else if (operation==='next') display(panel,(Math.floor(input.valueAsNumber/2000)+1)*2000);
  },true);
  // Associate a scale with its own history entry. A new catalogue example has no prior scale.
  function remember(panel) {
    const level=Number(panel.dataset.tolerance);
    const sets=JSON.parse(panel.dataset.levels);
    const lineSample={level,base:sets[0],vertices:sets[level]};
    history.replaceState({...history.state,lineSample},'');
  }
  let pending;
  document.addEventListener('click',event=>{
    const link=event.target.closest('[data-open-page]');
    if (!link || event.ctrlKey || event.metaKey || event.shiftKey || link.getAttribute('aria-disabled')==='true') return;
    const target=link.dataset.openPage;
    const line=history.state?.lineSample;
    if (!line || !['track-process','track-vertices','track-reports','track-report'].includes(target)) return;
    if (link.hasAttribute('data-context-back') || link.closest('[data-levels],.review-sheet')) pending=line;
  },true);
  function vertexDetails(screen,{level,base,vertices}) {
    const last=vertices[1]+1;
    const rank=base.indexOf(vertices[1]);
    const groups=screen.querySelectorAll('.track-facts');
    const counts=groups[1].querySelectorAll('dd');
    counts[0].textContent=values[level]+' m';
    counts[1].textContent=base.length+' → '+vertices.length;
    groups[0].querySelector('strong').textContent=rank>1?'点 2  ·  未作为绘线顶点':'点 2  ·  保留顶点';
    groups[0].querySelector('dl div:last-child dd').textContent='1 → '+last+'  ·  省略 '+(rank-1)+' 点';
    const reports=find(screen,'.review-sheet [data-open-page=track-reports]');
    reports.dataset.openState=last===4?'start':'start-'+last;
    reports.querySelector('span').textContent='查看回包  ·  '+(last>=9?last+2:last)+' 条';
  }
  document.addEventListener('handbook:render',()=>{
    stop();
    const requested=pending || history.state?.lineSample;
    pending=null;
    const screen=document.querySelector('#screen-mount .screen[data-group=tracks]');
    if (!screen || document.body.dataset.view!=='atlas') return;
    const panel=find(screen,'.layout-review .review-panel[data-levels]');
    if (panel) {
      const input=find(panel,'.tolerance-slider input');
      tolerance(panel,requested?.level ?? input?.valueAsNumber ?? 3);
      remember(panel);
    } else if (requested && screen.classList.contains('layout-sheet')) {
      if (screen.dataset.page==='track-vertices') vertexDetails(screen,requested);
      const background=find(screen,'.scene-underlay .review-panel[data-levels]');
      if (background) tolerance(background,requested.level);
      history.replaceState({...history.state,lineSample:requested},'');
    }
  });
  document.addEventListener('visibilitychange',()=>{if(document.hidden)stop();});
})();
