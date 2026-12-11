/* Only handbook-owned DOM is sampled. No persistent image or remote capture service. */
(() => {
  'use strict';
  let queue=Promise.resolve();
  class StaleBackdrop extends Error {}
  function capture(root,valid) {
    const work=async()=>{
      if(!valid())throw new StaleBackdrop();
      await document.fonts.ready;
      if(!valid())throw new StaleBackdrop();
      const bounds=root.getBoundingClientRect(),width=bounds.width,height=bounds.height;
      if(width<=0||height<=0)throw new StaleBackdrop();
      const scale=Math.min(devicePixelRatio||1,2,Math.sqrt(1500000/(width*height)),4096/height,4096/width);
      let clonedFrame=null;
      try {
        const canvas=await html2canvas(root,{
          scale,width,height,backgroundColor:null,logging:false,foreignObjectRendering:false,
          removeContainer:true,imageTimeout:5000,
          ignoreElements:element=>element.hidden||element.tagName==='TEMPLATE'||element.tagName==='SCRIPT'||element.classList.contains('optical-canvas'),
          onclone:(doc,element)=>{
            clonedFrame=doc.defaultView?.frameElement;
            // Preserve flow geometry. Omitting a dock during cloning would move
            // the page beneath it; hiding only its paint keeps that page intact.
            element.querySelectorAll('[data-optical]').forEach(control=>{if(!control.closest('[inert],[hidden]'))control.style.setProperty('visibility','hidden','important');});
          }
        });
        if(!valid()){canvas.width=canvas.height=1;throw new StaleBackdrop();}
        return {canvas,width,height};
      } finally {
        // Also clean up an incomplete third-party capture, not just a successful one.
        if(clonedFrame?.isConnected)clonedFrame.remove();
      }
    };
    const result=queue.then(work);
    // Keep the scheduler usable after failure; callers still receive the rejection.
    queue=result.then(()=>undefined,()=>undefined);
    return result;
  }
  window.GlassBackdrop=Object.freeze({capture,StaleBackdrop});
})();
