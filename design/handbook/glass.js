/* Live, bounded material study. Its selectors do not perform product navigation. */
(() => {
  'use strict';
  const {recipe,Spring,Renderer,clamp}=window.GlassOptics;
  const root=document.getElementById('glass-lab');
  root.style.setProperty('--liquid-height',recipe.body.height+'px');
  root.style.setProperty('--liquid-inset',recipe.body.inset+'px');
  const background=document.getElementById('glass-background'), offset=document.getElementById('glass-offset');
  const solid=document.getElementById('glass-solid'), sweepButton=document.getElementById('glass-sweep');
  const reduced=matchMedia('(prefers-reduced-motion: reduce)'), reducedTransparency=matchMedia('(prefers-reduced-transparency: reduce)');
  const names=['地图','工具','历史','设置'];
  const motion=Object.fromEntries(Object.entries(recipe.springs).map(([name,parameters])=>[name,new Spring(['position','scaleX','scaleY'].includes(name)?1:0,parameters)]));
  const panels=[...root.querySelectorAll('.glass-example')].map(node=>({node,view:node.querySelector('.glass-viewport'),scene:node.querySelector('.glass-scene'),canvas:node.querySelector('.glass-render'),dock:node.querySelector('.liquid-dock'),status:node.querySelector('.glass-render-status'),dark:node.dataset.glassTheme==='dark',visible:false,dirty:true,renderer:null,failure:null,frames:0}));
  let selected=1, held=false, releasing=false, gesture=null, frame=0, lastTime=0, sweep=null, lastSweepTime=0, ignoreClickUntil=0;
  const active=()=>location.hash==='#glass'&&!document.hidden;
  const canPaint=()=>active()&&panels.some(p=>p.visible);
  const status=(panel,state,message)=>{panel.node.dataset.renderState=state;if(panel.status.textContent!==message) panel.status.textContent=message;};
  function wake() { if(!frame&&canPaint()) frame=requestAnimationFrame(tick); }
  function dirty() { panels.forEach(p=>{p.dirty=true;});wake(); }
  function stopMotion() {
    motion.position.snap(selected); ['press','speed','panel','glow'].forEach(k=>motion[k].snap(0));
    motion.scaleX.snap(1); motion.scaleY.snap(1); held=false; releasing=false;
  }
  function pressShape() {
    if(reduced.matches) return;
    motion.press.target=1;
    motion.scaleX.target=motion.scaleY.target=(recipe.body.height+14)/(recipe.body.height-8);
    motion.speed.target=0;
  }
  function releaseShape() { motion.press.target=0;motion.scaleX.target=motion.scaleY.target=1;motion.speed.target=0; }
  function syncSelection() {
    panels.forEach(p=>p.dock.querySelectorAll('button').forEach((button,i)=>{button.setAttribute('aria-checked',String(i===selected));button.tabIndex=i===selected?0:-1;}));
    document.getElementById('glass-selection').textContent=names[selected];
  }
  function settle(index,commit=true) {
    if(commit){selected=clamp(index,0,3);syncSelection();}
    held=false;motion.position.target=selected;motion.panel.target=0;motion.glow.target=0;
    if(reduced.matches){stopMotion();}else{pressShape();releasing=true;}
    wake();
  }
  function dispose(panel,clearScene=false) {
    if(panel.renderer){panel.renderer.dispose();panel.renderer=null;}
    panel.canvas.width=panel.canvas.height=1;panel.canvas.hidden=true;panel.dirty=true;
    if(clearScene){panel.scene.width=panel.scene.height=1;}
  }
  function fail(panel,error) {
    panel.failure=error instanceof Error?error.message:String(error);
    dispose(panel);status(panel,'unavailable',panel.failure);
  }
  function updateOffset(value) {offset.value=String(value);document.getElementById('glass-offset-value').textContent=offset.value+'%';dirty();}
  function stopSweep() {sweep=null;lastSweepTime=0;sweepButton.innerHTML=originalSweep;sweepButton.setAttribute('aria-pressed','false');}
  const originalSweep=sweepButton.innerHTML;
  function reconcile() {
    if(!active()) {
      if(frame) cancelAnimationFrame(frame);frame=0;lastTime=0;stopSweep();cancelGesture();stopMotion();
      panels.forEach(p=>{dispose(p,true);p.node.dataset.renderState='idle';});
      return;
    }
    panels.forEach(p=>{const r=p.view.getBoundingClientRect();p.visible=r.bottom>0&&r.top<innerHeight;});
    dirty();
  }

  function roundRect(ctx,x,y,w,h,r) {
    ctx.beginPath();ctx.moveTo(x+r,y);ctx.arcTo(x+w,y,x+w,y+h,r);ctx.arcTo(x+w,y+h,x,y+h,r);ctx.arcTo(x,y+h,x,y,r);ctx.arcTo(x,y,x+w,y,r);ctx.closePath();
  }
  function scene(panel,w,h,dpr) {
    const canvas=panel.scene, physicalW=Math.round(w*dpr), physicalH=Math.round(h*dpr);
    if(canvas.width!==physicalW||canvas.height!==physicalH){canvas.width=physicalW;canvas.height=physicalH;}
    const c=canvas.getContext('2d');if(!c) throw new Error('背景画布不可用，当前仅显示实底控件。');
    c.setTransform(physicalW/w,0,0,physicalH/h,0,0);c.clearRect(0,0,w,h);
    const dark=panel.dark, phase=Number(offset.value)/100;
    const style=getComputedStyle(panel.node),color=name=>style.getPropertyValue('--'+name).trim();
    const ink=color('ink'),secondary=color('secondary'),line=color('line'),accent=color('action');
    const base=c.createLinearGradient(0,0,w,h);base.addColorStop(0,color('environmentTop'));base.addColorStop(.54,color('canvas'));base.addColorStop(1,color('environmentBottom'));c.fillStyle=base;c.fillRect(0,0,w,h);
    function text(value,x,y,size,color=ink,font='system-ui',align='left'){c.fillStyle=color;c.font=size+'px '+font;c.textAlign=align;c.fillText(value,x,y);c.textAlign='left';}
    function rule(x1,y1,x2,y2,color=line,width=.7){c.strokeStyle=color;c.lineWidth=width;c.beginPath();c.moveTo(x1,y1);c.lineTo(x2,y2);c.stroke();}
    c.save();
    if(background.value==='workspace') {
      c.translate(0,(.38-phase)*180);
      text('Tools',24,133,65,ink,'"Instrument Serif",serif');text('工 具',26,158,12,secondary);
      const cx=w-76,cy=128,r=42;
      c.strokeStyle=line;c.lineWidth=.8;c.beginPath();c.arc(cx,cy,r,0,Math.PI*2);c.stroke();
      c.beginPath();c.arc(cx,cy,31,0,Math.PI*2);c.stroke();
      for(let i=0;i<24;i++){const a=i*Math.PI/12;rule(cx+Math.cos(a)*r,cy+Math.sin(a)*r,cx+Math.cos(a)*(r-(i%3===0?7:3)),cy+Math.sin(a)*(r-(i%3===0?7:3)),line);}
      rule(cx-4,cy+25,cx+4,cy-25,accent,1.2);text('N',cx,cy-r-8,8,secondary,'ui-monospace,monospace','center');
      rule(24,190,w-24,190);text('01  /  定位配置',24,214,12,secondary);text('高精度',24,250,24);text('2.0 s',w-24,250,31,ink,'"Instrument Serif",serif','right');text('已应用 · 连续定位',24,272,10,secondary);text('示例间隔',w-24,272,10,secondary,'system-ui','right');
      c.fillStyle=dark?'#304b3d':'#c8d8c0';c.fillRect(0,301,w,218);
      text('02  /  绘制与收藏',24,330,12,dark?'#c6d0bc':'#3d5b46');
      text('A place to keep.',24,375,36,dark?'#d6c9ad':'#506445','"Instrument Serif",serif');
      for(let i=0;i<5;i++){const x=28+i*(w-56)/4;rule(x,396,x,500,dark?'#839174':'#8ca181',.8);}
      for(let i=0;i<4;i++)rule(24,402+i*24,w-24,402+i*24,dark?'#677e65':'#9eb28f',.65);
      c.strokeStyle=accent;c.lineWidth=2;c.beginPath();c.moveTo(24,461);c.bezierCurveTo(w*.22,373,w*.56,482,w-22,392);c.stroke();
      text('点',38,425,11,secondary);text('线',w*.35,425,11,secondary);text('多边形',w*.6,425,11,secondary);
    } else if(background.value==='ruler') {
      text('Read between',24,112,43,ink,'"Instrument Serif",serif');text('the lines.',24,154,43,ink,'"Instrument Serif",serif');text('移动刻度，观察边缘如何弯折。',24,185,11,secondary);
      const shift=phase*100;
      for(let i=-3;i<24;i++){const x=i*24+shift;rule(x,214,x,h+20,line,i%4===0?1:.45);text(String(i+10).padStart(2,'0'),x+4,245,10,secondary,'ui-monospace,monospace');}
      for(let i=0;i<12;i++){const y=230+i*24-(shift%24);rule(0,y,w,y,line,i%4===0?1:.45);}
      const cx=w*.45+shift*.6,cy=h-60;
      for(let r=34;r<140;r+=28){c.strokeStyle=accent;c.lineWidth=1;c.beginPath();c.arc(cx,cy,r,0,Math.PI*2);c.stroke();}
      rule(0,h-84,w,h-84,accent,2);text('120.16312',24,295,36,ink,'"Instrument Serif",serif');
    } else {
      text('Colour,',24,115,56,ink,'"Instrument Serif",serif');text('held in light.',24,166,48,ink,'"Instrument Serif",serif');text('色块用于观察透光，不代表地图。',24,194,11,secondary);
      const colors=dark?['#365b4b','#735842','#345761','#243e36']:['#b5cbb2','#e2be95','#b1cdd0','#c6d9bd'];
      c.save();c.translate(w*.5+(phase-.38)*100,h*.83);c.rotate(-.43);
      for(let i=0;i<4;i++){c.fillStyle=colors[i];roundRect(c,-w*.8+i*w*.37,-150,w*.32,420,w*.16);c.fill();}
      c.restore();c.strokeStyle=dark?'#b99c7670':'#f7f8e8cc';c.lineWidth=1.1;
      c.beginPath();c.ellipse(w*.58+(phase-.38)*75,h*.86,115,87,-.5,0,Math.PI*2);c.stroke();
    }
    c.restore();
  }
  function paint(panel) {
    if(!panel.visible) return;
    if(panel.dirty) {
      const bounds=panel.view.getBoundingClientRect(), dock=panel.dock.getBoundingClientRect();
      // The dock itself has no transform: measured geometry and optical geometry share an origin.
      panel.width=bounds.width;panel.height=bounds.height;
      panel.bar=[dock.left-bounds.left,dock.top-bounds.top,dock.width,dock.height];
      try {scene(panel,panel.width,panel.height,Math.min(devicePixelRatio||1,2));}
      catch(error){fail(panel,error);panel.dirty=false;return;}
    }
    if(solid.checked||panel.failure) {
      if(panel.renderer)dispose(panel);
      panel.canvas.hidden=true;panel.dirty=false;
      if(panel.failure&&!solid.checked)status(panel,'unavailable',panel.failure);
      else status(panel,'solid',reducedTransparency.matches?'已降低透明度 · 实底对照':'实底对照 · 无背景折射');
    } else {
      try {
        if(!panel.renderer){panel.renderer=new Renderer(panel.canvas,panel.dark);panel.dirty=true;}
        if(panel.dirty)panel.renderer.update(panel.scene,panel.width,panel.height,panel.bar);
        panel.renderer.draw(motion);
        if(panel.dirty)panel.renderer.check();
        panel.dirty=false;panel.canvas.hidden=false;
        status(panel,'optical',reduced.matches?'实时折射 · 已降低动态效果':'实时折射 · 点击或拖动底栏');
      } catch(error){fail(panel,error);panel.dirty=false;}
    }
    const p=solid.checked||panel.failure?0:clamp(motion.press.value,0,1);
    panel.dock.querySelectorAll('button').forEach((button,i)=>{
      const weight=1-clamp(Math.abs(i-motion.position.value),0,1);
      button.firstElementChild.style.transform='scale('+(1+.2*p*weight)+')';
      button.style.color=weight>.5?'var(--dock-selected)':'var(--dock-ink)';
    });
    panel.node.dataset.frames=String(++panel.frames);
  }
  function tick(now) {
    frame=0;if(!canPaint()){lastTime=0;return;}
    const seconds=lastTime?(now-lastTime)/1000:1/60;lastTime=now;
    if(sweep&&now-lastSweepTime>=33) {
      lastSweepTime=now;const t=clamp((now-sweep.start)/3000,0,1), ease=t*t*(3-2*t);
      updateOffset(Math.round(100*ease));if(t===1)stopSweep();
    }
    motion.position.step(seconds);
    if(held)motion.speed.target=motion.position.velocity/3;
    ['speed','panel','glow'].forEach(k=>motion[k].step(seconds));
    if(releasing&&Math.abs(motion.position.value-motion.position.target)<.075){releasing=false;releaseShape();}
    ['press','scaleX','scaleY'].forEach(k=>motion[k].step(seconds));
    panels.forEach(paint);
    if(sweep||releasing||Object.values(motion).some(s=>s.running()))wake();else lastTime=0;
  }

  function cancelGesture() {
    if(!gesture)return;
    const {panel,id}=gesture;gesture=null;
    if(panel.dock.hasPointerCapture(id))panel.dock.releasePointerCapture(id);
    settle(selected,false);ignoreClickUntil=performance.now()+400;
  }
  panels.forEach(panel=>{
    panel.canvas.addEventListener('webglcontextlost',event=>{event.preventDefault();fail(panel,new Error('图形上下文暂时中断，当前显示实底；恢复后会重新加载。'));});
    panel.canvas.addEventListener('webglcontextrestored',()=>{panel.failure=null;panel.dirty=true;wake();});
    panel.dock.addEventListener('pointerdown',event=>{
      if(!event.isPrimary||event.button!==0||gesture)return;
      stopSweep();const rect=panel.dock.getBoundingClientRect(), slot=(rect.width-recipe.body.inset*2)/4;
      const target=clamp(Math.round((event.clientX-rect.left-recipe.body.inset)/slot-.5),0,3);
      gesture={panel,id:event.pointerId,startX:event.clientX,startY:event.clientY,lastX:event.clientX,startPosition:target,slot};
      held=true;releasing=false;motion.position.target=target;motion.glow.target=reduced.matches?0:1;pressShape();
      if(reduced.matches)motion.position.snap(target);wake();
    });
    panel.dock.addEventListener('pointermove',event=>{
      if(!gesture||gesture.id!==event.pointerId)return;
      const dx=event.clientX-gesture.startX,dy=event.clientY-gesture.startY;
      if(Math.abs(dy)>Math.abs(dx)&&Math.abs(dy)>8){cancelGesture();return;}
      if(Math.abs(dx)>6&&!panel.dock.hasPointerCapture(event.pointerId))panel.dock.setPointerCapture(event.pointerId);
      motion.position.target=clamp(gesture.startPosition+dx/gesture.slot,0,3);
      motion.panel.snap(motion.panel.value+event.clientX-gesture.lastX);gesture.lastX=event.clientX;
      if(reduced.matches){motion.position.snap(motion.position.target);motion.panel.snap(0);}wake();
    });
    panel.dock.addEventListener('pointerup',event=>{
      if(!gesture||gesture.id!==event.pointerId)return;
      const target=Math.round(motion.position.target);gesture=null;
      if(panel.dock.hasPointerCapture(event.pointerId))panel.dock.releasePointerCapture(event.pointerId);
      settle(target);
      if(event.pointerType==='mouse')panel.dock.querySelectorAll('button')[selected].focus({preventScroll:true});
      ignoreClickUntil=performance.now()+400;
    });
    panel.dock.addEventListener('pointercancel',cancelGesture);
    panel.dock.addEventListener('lostpointercapture',event=>{
      // Touch starts with implicit capture on the button. Its bubbled loss when
      // capture moves to the dock is a transfer, not cancellation of the gesture.
      if(event.target===panel.dock&&gesture?.id===event.pointerId&&!panel.dock.hasPointerCapture(event.pointerId))cancelGesture();
    });
    panel.dock.addEventListener('pointerleave',event=>{if(gesture&&event.pointerType==='mouse'&&!panel.dock.hasPointerCapture(event.pointerId))cancelGesture();});
    panel.dock.addEventListener('click',event=>{
      const button=event.target.closest('button');if(!button||(event.detail>0&&performance.now()<ignoreClickUntil))return;
      settle(Number(button.dataset.index));
    });
    panel.dock.addEventListener('keydown',event=>{
      let index=selected;
      if(event.key==='Escape'){cancelGesture();return;}
      if(['ArrowLeft','ArrowUp'].includes(event.key))index=(selected+3)%4;
      else if(['ArrowRight','ArrowDown'].includes(event.key))index=(selected+1)%4;
      else if(event.key==='Home')index=0;else if(event.key==='End')index=3;else return;
      event.preventDefault();settle(index);panel.dock.querySelectorAll('button')[selected].focus({preventScroll:true});
    });
  });
  const observer=new IntersectionObserver(entries=>{entries.forEach(entry=>{const p=panels.find(panel=>panel.view===entry.target);p.visible=entry.isIntersecting;if(p.visible)p.dirty=true;});wake();},{threshold:0});
  panels.forEach(p=>observer.observe(p.view));
  const resize=new ResizeObserver(()=>dirty());panels.forEach(p=>resize.observe(p.view));
  background.addEventListener('change',dirty);
  offset.addEventListener('input',()=>{stopSweep();updateOffset(Number(offset.value));});
  solid.checked=reducedTransparency.matches;
  solid.addEventListener('change',()=>{stopMotion();dirty();});
  sweepButton.addEventListener('click',()=>{if(sweep){stopSweep();return;}sweep={start:performance.now()};sweepButton.textContent='停止移动';sweepButton.setAttribute('aria-pressed','true');updateOffset(0);});
  function motionPreference(){sweepButton.disabled=reduced.matches;if(reduced.matches){stopSweep();stopMotion();}dirty();}
  reduced.addEventListener('change',motionPreference);
  reducedTransparency.addEventListener('change',()=>{solid.checked=reducedTransparency.matches;stopMotion();dirty();});
  addEventListener('hashchange',reconcile);document.addEventListener('visibilitychange',reconcile);
  addEventListener('pagehide',()=>{if(frame)cancelAnimationFrame(frame);frame=0;lastTime=0;stopSweep();stopMotion();panels.forEach(p=>dispose(p,true));});
  addEventListener('pageshow',reconcile);
  document.fonts.ready.then(dirty);
  motionPreference();reconcile();
})();
