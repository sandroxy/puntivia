/* Offline reproduction of InspectorExchange's surface reflection.
   Swapping example values cannot recalculate a route. Hide its stale result. */
(() => {
  const smooth = value => {
    const x = Math.min(1, Math.max(0, value));
    return x * x * (3 - 2 * x);
  };
  const motion = matchMedia('(prefers-reduced-motion: reduce)');
  const active = new WeakMap();
  function reflect(panel, button) {
    const glyph = button.querySelector('.icon');
    glyph.getAnimations().forEach(animation => animation.cancel());
    cancelAnimationFrame(active.get(panel));
    panel.style.removeProperty('--reflection-wave');
    if (motion.matches) return;
    const style = getComputedStyle(panel);
    const duration = parseFloat(style.getPropertyValue('--duration-exchange')) / 1000;
    glyph.animate([{transform:'rotate(0deg)'}, {transform:'rotate(180deg)'}],
      {duration:parseFloat(style.getPropertyValue('--duration-turn')),easing:'cubic-bezier(.33,0,.67,1)'});
    const box = panel.getBoundingClientRect(), key = button.getBoundingClientRect();
    const x = key.left - box.left + key.width / 2, y = key.top - box.top + key.height / 2;
    const reach = 460 * Math.max(1, box.width / 400);
    const dark = panel.closest('[data-appearance]').dataset.appearance === 'dark';
    const start = performance.now();
    function frame(now) {
      const t = (now - start) / 1000;
      if (!panel.isConnected || t >= duration || motion.matches) {
        panel.style.removeProperty('--reflection-wave');
        active.delete(panel);
        return;
      }
      const fade = smooth((duration - t) / .09) * (dark ? .20 : .83);
      const colors = Array.from({length:64}, (_,i) => {
        const f = i / 63, age = t - .125 - 460 * f / 1020;
        const alpha = smooth(age / .118) * smooth((.345 - age) / .252) * (1 - smooth(f) * .45) * fade;
        return 'rgb(' + (dark ? '255 247 230' : '255 255 255') + ' / ' + alpha.toFixed(4) + ')';
      });
      panel.style.setProperty('--reflection-wave', 'radial-gradient(circle ' + reach + 'px at ' + x + 'px ' + y + 'px,' + colors.join(',') + ')');
      active.set(panel, requestAnimationFrame(frame));
    }
    active.set(panel, requestAnimationFrame(frame));
  }
  document.addEventListener('click', event => {
    const button = event.target.closest('.endpoint-pair > button:not(:disabled)');
    if (!button) return;
    const panel = button.parentElement, screen = panel.closest('.screen');
    const [a,b] = panel.querySelectorAll('.row-value');
    [a.textContent,b.textContent] = [b.textContent,a.textContent];
    if (screen.dataset.page === 'routes') {
      for (const item of screen.querySelectorAll('[data-block="results"], [data-block="route-footer"], [data-block="nav-link"]')) item.hidden = true;
    }
    reflect(panel,button);
  });
})();
