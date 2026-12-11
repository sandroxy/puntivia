/* Apply the shared optical material to authored handbook controls, never native UI. */
(() => {
  'use strict';
  const {recipe,Spring,Renderer,clamp}=window.GlassOptics;
  const {capture,StaleBackdrop}=window.GlassBackdrop;
  const reduced=matchMedia('(prefers-reduced-motion: reduce)'),solid=matchMedia('(prefers-reduced-transparency: reduce)');
  const roots=new Map();
  const controlsIn=element=>[...element.querySelectorAll('[data-optical]')].filter(control=>!control.closest('[inert],[hidden]'));
  let frame=0,lastTime=0,ghost=null;
  function wake(){if(!frame&&!document.hidden)frame=requestAnimationFrame(tick);}
  function tick(now){
    frame=0;const seconds=lastTime?(now-lastTime)/1000:1/60;lastTime=now;let moving=false;
    for(const root of roots.values())if(root.visible){root.step(seconds);root.draw();moving=root.running()||moving;}
    if(moving)wake();else lastTime=0;
  }
  class Motion {
    constructor(count,selected){
      this.count=count;this.selected=selected;this.held=false;this.releasing=false;
      Object.entries(recipe.springs).forEach(([key,parameters])=>{this[key]=new Spring(['scaleX','scaleY'].includes(key)?1:key==='position'?selected:0,parameters);});
    }
    pressShape(height){if(reduced.matches)return;this.press.target=1;this.scaleX.target=this.scaleY.target=(height+14)/(height-8);this.speed.target=0;}
    hold(position,height){this.held=true;this.releasing=false;this.position.target=position;this.glow.target=reduced.matches?0:1;this.pressShape(height);if(reduced.matches)this.position.snap(position);}
    release(index,height){this.held=false;this.position.target=index;this.panel.target=0;this.glow.target=0;if(reduced.matches){this.stop();return;}this.pressShape(height);this.releasing=true;}
    step(seconds){
      this.position.step(seconds);if(this.held)this.speed.target=this.position.velocity/Math.max(1,this.count-1);
      ['speed','panel','glow'].forEach(k=>this[k].step(seconds));
      if(this.releasing&&Math.abs(this.position.value-this.position.target)<Math.max(1,this.count-1)*.025){this.releasing=false;this.press.target=0;this.scaleX.target=this.scaleY.target=1;this.speed.target=0;}
      ['press','scaleX','scaleY'].forEach(k=>this[k].step(seconds));
    }
    running(){return this.releasing||Object.keys(recipe.springs).some(k=>this[k].running());}
    stop(){this.position.snap(this.selected);['press','panel','glow','speed'].forEach(k=>this[k].snap(0));this.scaleX.snap(1);this.scaleY.snap(1);this.held=this.releasing=false;}
  }
  class Control {
    constructor(element,owner){
      this.element=element;this.owner=owner;this.abort=new AbortController();this.gesture=null;
      this.items=element.hasAttribute('data-optical-selector')?[...element.querySelectorAll(':scope > a,:scope > button,:scope > .page-choice')]:[];
      const selected=Math.max(0,this.items.findIndex(el=>el.classList.contains('active')||el.classList.contains('selected')||el.getAttribute('aria-checked')==='true'));
      this.motion=new Motion(this.items.length,selected);
      this.mode=element.dataset.opticalSelector||'surface';
      this.bind();
    }
    on(name,handler){this.element.addEventListener(name,handler,{signal:this.abort.signal});}
    index(x){const box=this.element.getBoundingClientRect();return this.items.length?clamp(Math.round((x-box.left-recipe.body.inset)/((box.width-recipe.body.inset*2)/this.items.length)-.5),0,this.items.length-1):0;}
    cancel(){
      const gesture=this.gesture;if(!gesture)return;this.gesture=null;
      if(this.element.hasPointerCapture(gesture.id))this.element.releasePointerCapture(gesture.id);
      this.motion.release(this.motion.selected,this.element.getBoundingClientRect().height);wake();
    }
    commit(index){
      if(this.mode==='navigate')this.items[index].click();
      else if(this.mode==='demo'){
        this.motion.selected=index;this.items.forEach((el,i)=>{el.classList.toggle('active',i===index);el.setAttribute('aria-checked',String(i===index));el.tabIndex=i===index?0:-1;});
      }
      // Atlas parameter/route choices are state illustrations. Their authoritative
      // business state is selected in the atlas toolbar, not changed by this lens.
    }
    bind(){
      this.on('pointerdown',event=>{
        if(!event.isPrimary||event.button!==0||this.gesture||this.element.getAttribute('aria-disabled')==='true')return;
        const box=this.element.getBoundingClientRect(),index=this.index(event.clientX);
        this.gesture={id:event.pointerId,x:event.clientX,y:event.clientY,lastX:event.clientX,index,slot:(box.width-recipe.body.inset*2)/Math.max(1,this.items.length),moved:false};
        this.motion.hold(index,box.height);wake();
      });
      this.on('pointermove',event=>{
        const g=this.gesture;if(!g||g.id!==event.pointerId)return;
        const dx=event.clientX-g.x,dy=event.clientY-g.y;
        if(Math.abs(dy)>Math.abs(dx)&&Math.abs(dy)>8){this.cancel();return;}
        if(Math.abs(dx)>6){g.moved=true;if(!this.element.hasPointerCapture(event.pointerId))this.element.setPointerCapture(event.pointerId);}
        if(this.items.length){this.motion.position.target=clamp(g.index+dx/g.slot,0,this.items.length-1);if(reduced.matches)this.motion.position.snap(this.motion.position.target);}
        if(!reduced.matches)this.motion.panel.snap(this.motion.panel.value+event.clientX-g.lastX);g.lastX=event.clientX;wake();
      });
      this.on('pointerup',event=>{
        const g=this.gesture;if(!g||g.id!==event.pointerId)return;this.gesture=null;
        if(this.element.hasPointerCapture(event.pointerId))this.element.releasePointerCapture(event.pointerId);
        const next=Math.round(this.motion.position.target);
        if(this.items.length&&['navigate','demo'].includes(this.mode)){
          ghost={x:event.clientX,y:event.clientY,until:performance.now()+500};event.preventDefault();this.commit(next);
        }
        this.motion.release(this.motion.selected,this.element.getBoundingClientRect().height||recipe.body.height);wake();
      });
      this.on('pointercancel',()=>this.cancel());
      this.on('lostpointercapture',event=>{if(event.target===this.element&&this.gesture?.id===event.pointerId&&!this.element.hasPointerCapture(event.pointerId))this.cancel();});
      this.on('pointerleave',event=>{if(event.pointerType==='mouse'&&this.gesture&&!this.element.hasPointerCapture(event.pointerId))this.cancel();});
      this.on('keydown',event=>{
        if(event.key==='Escape'){this.cancel();return;}
        if(this.mode==='demo'&&['ArrowLeft','ArrowRight','Home','End'].includes(event.key)){
          event.preventDefault();const n=this.items.length;
          const next=event.key==='Home'?0:event.key==='End'?n-1:(this.motion.selected+(event.key==='ArrowLeft'?n-1:1))%n;
          this.commit(next);this.motion.release(next,this.element.getBoundingClientRect().height);this.items[next].focus({preventScroll:true});wake();
        }
      });
      this.on('click',event=>{
        if(this.mode!=='demo'||event.detail!==0)return;
        const index=this.items.indexOf(event.target.closest('button'));if(index<0)return;
        this.commit(index);this.motion.release(index,this.element.getBoundingClientRect().height);wake();
      });
    }
    geometry(bounds,top){
      const r=this.element.getBoundingClientRect(),style=getComputedStyle(this.element);
      const radius=this.element.dataset.optical==='roundrect'?parseFloat(style.borderTopLeftRadius):Math.min(r.width,r.height)/2;
      return {bar:[r.left-bounds.left,r.top-bounds.top-top,r.width,r.height],count:this.items.length,radius,lumaRange:this.lumaRange};
    }
    updateContrast(dark){
      const luminances=[this.element,...this.items].map(element=>{
        const color=getComputedStyle(element).color.match(/[\d.]+/g).slice(0,3).map(value=>Number(value)/255);
        const linear=color.map(c=>c<=.04045?c/12.92:((c+.055)/1.055)**2.4);
        return linear[0]*.2126+linear[1]*.7152+linear[2]*.0722;
      });
      const ratio=recipe.browser.overlayTextContrast;
      this.lumaRange=dark?[0,clamp((Math.min(...luminances)+.05)/ratio-.05,0,1)]:[clamp((Math.max(...luminances)+.05)*ratio-.05,0,1),1];
    }
    ink(){
      const progress=this.element.dataset.opticalState==='ready'?clamp(this.motion.press.value,0,1):0;
      const fraction=clamp(this.motion.panel.value/Math.max(1,this.element.clientWidth),-1,1),shift=4*Math.sign(fraction)*(1-(1-Math.abs(fraction))**3);
      this.items.forEach((item,i)=>{
        const child=item.querySelector('.optical-ink'),weight=1-clamp(Math.abs(i-this.motion.position.value),0,1);
        if(child)child.style.transform='translateX('+shift+'px) scale('+(1+.2*progress*weight)+')';
      });
    }
    dispose(){this.abort.abort();this.motion.stop();this.element.removeAttribute('data-optical-state');this.items.forEach(item=>{const ink=item.querySelector('.optical-ink');if(ink)ink.style.removeProperty('transform');});}
  }
  class SurfaceRoot {
    constructor(element){
      this.element=element;this.controls=controlsIn(element).map(el=>new Control(el,this));
      this.visible=false;this.disposed=false;this.dirty=true;this.ready=false;this.revision=0;this.pending=false;this.failure=null;
      this.canvas=document.createElement('canvas');this.canvas.className='optical-canvas';this.canvas.setAttribute('aria-hidden','true');this.canvas.hidden=true;element.append(this.canvas);
      const adjacent=element.nextElementSibling;
      this.output=adjacent?.classList.contains('optical-status')?adjacent:document.getElementById('atlas-material-status');
      this.resize=new ResizeObserver(()=>this.invalidate());this.resize.observe(element);
      this.attributes=new MutationObserver(()=>this.invalidate());this.attributes.observe(element,{attributes:true,attributeFilter:['data-appearance','data-accent','style']});
      this.canvas.addEventListener('webglcontextlost',event=>{event.preventDefault();this.fail(new Error('图形上下文暂时中断，当前使用实底。'));});
      this.canvas.addEventListener('webglcontextrestored',()=>{this.failure=null;this.invalidate();});
      this.visibility=new IntersectionObserver(entries=>{this.visible=entries[0].isIntersecting;if(this.visible)wake();},{threshold:0});this.visibility.observe(element);
    }
    status(state,text){
      this.element.dataset.opticalState=state;this.controls.forEach(c=>c.element.dataset.opticalState=state);
      if(this.output&&this.output.textContent!==text)this.output.textContent=text;
    }
    invalidate(){this.revision++;this.dirty=true;this.failure=null;this.ready=false;this.canvas.hidden=true;this.status('loading','正在更新当前页面的玻璃背景…');wake();}
    suspend(){
      this.revision++;if(this.renderer)this.renderer.dispose();this.renderer=null;this.ready=false;this.dirty=true;this.canvas.width=this.canvas.height=1;this.canvas.hidden=true;this.controls.forEach(c=>{c.cancel();c.motion.stop();});
    }
    fail(error){this.suspend();this.failure=error.message;this.status('unavailable','液态材质不可用，已使用实底：'+error.message);}
    view(){
      const bounds=this.element.getBoundingClientRect(),top=clamp(-bounds.top-40,0,Math.max(0,bounds.height-1));
      const height=Math.max(1,Math.min(bounds.height-top,innerHeight+80));
      return {bounds,top,width:bounds.width,height,dpr:Math.min(devicePixelRatio||1,2)};
    }
    async prepare(){
      if(this.pending||this.failure||this.disposed||!this.visible||document.hidden)return;
      this.pending=true;const revision=this.revision;
      this.status('loading','正在更新当前页面的玻璃背景…');
      try {
        const sampled=await capture(this.element,()=>!this.disposed&&revision===this.revision&&!document.hidden&&!solid.matches);
        try {
          const dark=this.element.dataset.appearance!=='light';
          this.controls.forEach(control=>control.updateContrast(dark));
          if(this.renderer&&this.renderer.dark!==dark){this.renderer.dispose();this.renderer=null;}
          if(!this.renderer)this.renderer=new Renderer(this.canvas,dark,{overlay:true});
          const view=this.view();this.renderer.update(sampled.canvas,sampled.width,sampled.height,null,{x:0,y:view.top,...view});
          this.ready=true;this.dirty=false;this.status('ready','液态玻璃 · 当前页面采样；阅读面保持稳定衬底。');
        } finally {sampled.canvas.width=sampled.canvas.height=1;}
      } catch(error){if(!(error instanceof StaleBackdrop))this.fail(error instanceof Error?error:new Error(String(error)));}
      finally{this.pending=false;if(!this.disposed)wake();}
    }
    step(seconds){this.controls.forEach(c=>c.motion.step(seconds));}
    running(){return this.controls.some(c=>c.motion.running());}
    draw(){
      if(!this.visible||this.disposed||document.hidden)return;
      if(solid.matches){if(this.renderer)this.suspend();this.status('solid','已降低透明度：液态操作层使用实底。');return;}
      if(this.dirty&&!this.failure)this.prepare();
      if(!this.ready||!this.renderer)return;
      try {
        const view=this.view();
        this.canvas.style.left=-this.element.clientLeft+'px';this.canvas.style.top=(view.top-this.element.clientTop)+'px';this.canvas.style.width=view.width+'px';this.canvas.style.height=view.height+'px';
        this.renderer.setView({x:0,y:view.top,...view});this.renderer.beginFrame();
        this.controls.forEach(control=>{
          const geometry=control.geometry(view.bounds,view.top),bar=geometry.bar;
          if(bar[1]+bar[3]<-40||bar[1]>view.height+40)return;
          this.renderer.draw(control.motion,{...geometry,clear:false});control.ink();
        });
        this.renderer.check();this.canvas.hidden=false;
      }catch(error){this.fail(error);}
    }
    dispose(){this.disposed=true;this.suspend();this.resize.disconnect();this.attributes.disconnect();this.visibility.disconnect();this.controls.forEach(c=>c.dispose());this.canvas.remove();this.element.removeAttribute('data-optical-state');}
  }
  function reconcile(){
    const view=document.body.dataset.view;
    const desired=new Set(view==='atlas'?[...document.querySelectorAll('#screen-mount [data-optical-root]')]:view==='book'?[...document.querySelectorAll('#handbook-main [data-optical-root]')]:[]);
    for(const [element,root] of roots)if(!desired.has(element)){root.dispose();roots.delete(element);}
    for(const element of desired)if(!roots.has(element)&&controlsIn(element).length)roots.set(element,new SurfaceRoot(element));
    const status=document.getElementById('atlas-material-status');
    if(view==='atlas'&&roots.size===0&&status)status.textContent='稳定阅读面 · 此页面不额外叠加液态玻璃。';
    wake();
  }
  document.addEventListener('pointerdown',()=>{ghost=null;},true);
  document.addEventListener('click',event=>{
    if(ghost&&event.isTrusted&&event.detail>0&&performance.now()<ghost.until&&Math.hypot(event.clientX-ghost.x,event.clientY-ghost.y)<12){event.preventDefault();event.stopImmediatePropagation();ghost=null;}
  },true);
  document.addEventListener('handbook:render',reconcile);
  document.addEventListener('handbook:material-change',()=>{for(const root of roots.values())root.invalidate();});
  addEventListener('hashchange',reconcile);addEventListener('scroll',wake,{passive:true});addEventListener('resize',wake,{passive:true});
  document.addEventListener('visibilitychange',()=>{if(document.hidden){if(frame)cancelAnimationFrame(frame);frame=0;lastTime=0;roots.forEach(root=>root.suspend());}else wake();});
  addEventListener('pagehide',()=>{if(frame)cancelAnimationFrame(frame);frame=0;roots.forEach(root=>root.suspend());});
  addEventListener('pageshow',wake);
  solid.addEventListener('change',()=>{roots.forEach(root=>root.invalidate());wake();});
  reduced.addEventListener('change',()=>{roots.forEach(root=>root.controls.forEach(c=>c.motion.stop()));wake();});
  document.fonts.ready.then(()=>roots.forEach(root=>root.invalidate()));
  reconcile();
})();
