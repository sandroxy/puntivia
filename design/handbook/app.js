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
    scope.querySelectorAll('.specimen[data-appearance]:not([data-fixed-appearance])').forEach(element => element.dataset.appearance = light ? 'light' : 'dark');
    themeButton.textContent = light ? '样例：浅色' : '样例：深色';
    themeButton.setAttribute('aria-pressed', String(light));
    document.dispatchEvent(new Event('handbook:material-change'));
  });
  scope.querySelectorAll('[data-accent-comparison]').forEach(comparison=>{
    comparison.querySelectorAll('[data-accent-choice]').forEach(button=>button.addEventListener('click',()=>{
      const accent=button.dataset.accentChoice;
      comparison.querySelectorAll('[data-accent-choice]').forEach(item=>item.setAttribute('aria-pressed',String(item===button)));
      comparison.querySelectorAll('.accent-example').forEach(example=>{example.dataset.accent=accent;});
      comparison.querySelector('[data-accent-description]').textContent=button.dataset.description;
      comparison.querySelectorAll('[data-accent-page-link]').forEach(link=>{
        const appearance=link.closest('.accent-column').querySelector('[data-appearance]').dataset.appearance;
        link.href='#page/tools?appearance='+appearance+'&accent='+accent;
      });
    }));
    comparison.querySelectorAll('[data-accent-option]').forEach(button=>button.addEventListener('click',()=>{
      button.parentElement.querySelectorAll('button').forEach(item=>item.setAttribute('aria-pressed',String(item===button)));
      document.dispatchEvent(new Event('handbook:material-change'));
    }));
    comparison.querySelectorAll('.toggle input').forEach(input=>input.addEventListener('change',()=>document.dispatchEvent(new Event('handbook:material-change'))));
  });
  scope.querySelectorAll('.ui-field').forEach((field, index) => {
    const help = field.querySelector('[data-field-help]');
    if (help) { help.id = 'handbook-field-help-' + index; field.querySelector('input').setAttribute('aria-describedby', help.id); }
  });
  scope.querySelectorAll('[data-background]').forEach(select => {
    select.addEventListener('change', () => {
      select.closest('.specimen').querySelector('[data-background-mode]').dataset.backgroundMode = select.value;
      document.dispatchEvent(new Event('handbook:material-change'));
    });
  });
  scope.querySelectorAll('[data-action-state]').forEach(select => {
    select.addEventListener('change', () => {
      const specimen = select.closest('.specimen');
      specimen.querySelectorAll('[data-demo-action]').forEach(button => {
        button.disabled = select.value === 'disabled';
        button.classList.toggle('is-pressed', select.value === 'pressed');
        button.classList.toggle('is-loading', select.value === 'loading');
        button.setAttribute('aria-busy', String(select.value === 'loading'));
      });
      specimen.querySelector('[data-action-caption]').textContent = '当前演示：' + select.selectedOptions[0].textContent + '。按钮不执行产品操作。';
    });
  });
  scope.querySelectorAll('[data-input-toggle]').forEach(button => {
    button.addEventListener('click', () => {
      const field = button.closest('.specimen').querySelector('.ui-field');
      const error = field.classList.toggle('has-error');
      field.querySelector('input').setAttribute('aria-invalid', String(error));
      field.querySelector('[data-field-help]').textContent = error ? '请输入有效的正数半径。错误紧邻字段，保留原输入。' : '输入有效的米制半径；此处仅演示字段样式。';
    });
  });
  scope.querySelectorAll('[data-motion-play]').forEach(button => {
    button.addEventListener('click', () => {
      const specimen = button.closest('.specimen');
      const panel = specimen.querySelector('.motion-panel');
      const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
      panel.getAnimations().forEach(animation => animation.cancel());
      const values = getComputedStyle(panel);
      if (!reduced) panel.animate([{transform:'translateY(60px)',opacity:0},{transform:'translateY(0)',opacity:1}], {duration:parseFloat(values.getPropertyValue('--duration-sheet')),easing:values.getPropertyValue('--ease-enter').trim()});
      specimen.querySelector('[data-motion-status]').textContent = reduced ? '已按降低动态效果显示终态。' : '已播放一次展开示例。';
    });
  });
})();
