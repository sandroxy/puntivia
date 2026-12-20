/* Local handbook previews. No product actions, network calls or persisted user data. */
(() => {
  const scope = document.getElementById('handbook-main');
  const bookBar=document.querySelector('.book-bar');
  const headerSize=new ResizeObserver(()=>document.documentElement.style.setProperty('--book-bar-height',bookBar.getBoundingClientRect().height+'px'));
  headerSize.observe(bookBar);
  const themeButton = document.querySelector('[data-theme-toggle]');
  let light = false;
  themeButton.addEventListener('click', () => {
    light = !light;
    scope.querySelectorAll('.specimen[data-appearance]').forEach(element => element.dataset.appearance = light ? 'light' : 'dark');
    themeButton.textContent = light ? '样例：浅色' : '样例：深色';
    themeButton.setAttribute('aria-pressed', String(light));
    document.dispatchEvent(new Event('handbook:material-change'));
  });
  scope.querySelectorAll('.specimen [data-platform]').forEach(row => {
    row.hidden = row.dataset.platform !== row.closest('.specimen').dataset.device;
  });
})();
