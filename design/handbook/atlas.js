/* Offline reference navigation and visual states, never product operations. */
(() => {
  'use strict';
  const pages = JSON.parse(document.getElementById('atlas-data').textContent);
  const atlas = document.getElementById('page-atlas');
  const book = document.getElementById('book-layout');
  const glass = document.getElementById('glass-lab');
  const mount = document.getElementById('screen-mount');
  const catalogToggle = document.getElementById('catalog-toggle');
  function expandCatalog(open) {
    catalogToggle.setAttribute('aria-expanded', String(open));
    catalogToggle.querySelector('span').textContent = open ? '收起' : '展开';
  }
  catalogToggle.addEventListener('click', () => expandCatalog(catalogToggle.getAttribute('aria-expanded') !== 'true'));
  const previewToggle = document.getElementById('preview-toggle');
  previewToggle.addEventListener('click', () => {
    const open = previewToggle.getAttribute('aria-expanded') !== 'true';
    previewToggle.setAttribute('aria-expanded', String(open));
    previewToggle.querySelector('b').textContent = open ? '收起' : '调整预览';
  });
  const fields = Object.fromEntries(['state','platform','width','text','appearance','accent'].map(key => [key, document.getElementById('atlas-' + key)]));
  const defaultAccent=fields.accent.value;
  const preferences = {platform:'ios',width:'390',text:'1',appearance:'dark',accent:fields.accent.value};
  const remembered = new Map();
  const trail = [];
  let current = null;
  let pendingNavigation = false;
  const setText = (id, value) => { document.getElementById(id).textContent = value; };
  const list = (id, values) => {
    const target = document.getElementById(id);
    target.replaceChildren(...values.map(value => { const item = document.createElement('li'); item.textContent = value; return item; }));
  };
  function route() {
    const raw = location.hash.slice(1);
    if (!raw.startsWith('page/')) return null;
    const [id, query = ''] = raw.slice(5).split('?');
    return {id, options: Object.fromEntries(new URLSearchParams(query))};
  }
  function updateSize() {
    const shown = Math.round(mount.getBoundingClientRect().width);
    const size = shown && shown < Number(preferences.width) ? shown + ' LU · 适应窗口' : preferences.width + ' LU';
    setText('stage-size', size + ' · ' + fields.platform.selectedOptions[0].textContent);
  }
  new ResizeObserver(updateSize).observe(mount);
  function setHash(id, state, replace = false) {
    const query = new URLSearchParams({...preferences, state});
    const hash = '#page/' + id + '?' + query;
    const stateData = {atlasTrail: [...trail]};
    if (replace || location.hash === hash) history.replaceState(stateData, '', hash);
    else history.pushState(stateData, '', hash);
    render();
  }
  function go(id, {back = false, catalog = false} = {}) {
    if (!pages[id]) return;
    if (catalog) {
      trail.length = 0;
      expandCatalog(false);
    }
    else if (back || trail.at(-1) === id) trail.pop();
    else if (current && current !== id) trail.push(current);
    pendingNavigation = true;
    setHash(id, remembered.get(id) || 'default');
  }
  function render() {
    const parsed = route();
    if (!pendingNavigation) trail.splice(0, trail.length, ...(history.state?.atlasTrail || []));
    const isAtlas = !!parsed;
    const isGlass = location.hash === '#glass';
    const view = isGlass ? 'glass' : isAtlas ? 'atlas' : 'book';
    atlas.hidden = !isAtlas; book.hidden = isAtlas || isGlass; glass.hidden = !isGlass;
    document.body.dataset.view = view;
    document.querySelectorAll('[data-view-link]').forEach(link => {
      if (link.dataset.viewLink === view) link.setAttribute('aria-current', 'page');
      else link.removeAttribute('aria-current');
    });
    if (isGlass) { document.title = 'Puntivia · 液态玻璃样板'; window.scrollTo({top:0, behavior:'instant'}); return; }
    if (!isAtlas) {
      document.title = 'Puntivia · 光学图志视觉规范';
      const anchor = document.getElementById(location.hash.slice(1));
      if (anchor && book.contains(anchor)) requestAnimationFrame(() => anchor.scrollIntoView({block:'start', behavior:'instant'}));
      return;
    }
    if (!pages[parsed.id]) {
      current = null;
      previewToggle.querySelector('span').textContent = '没有可预览的页面';
      setText('atlas-title', '未找到这个页面');
      setText('atlas-review', '');
      setText('atlas-breadcrumb', parsed.id);
      setText('atlas-context', '此链接没有对应的当前页面');
      mount.replaceChildren();
      setText('atlas-intent', '请从左侧选择当前目录中的页面。旧链接可能已经退役。');
      setText('atlas-native', '');
      ['atlas-preserve','atlas-flex','atlas-sources'].forEach(id => list(id, []));
      Object.values(fields).forEach(control => { control.disabled = true; });
      return;
    }
    Object.values(fields).forEach(control => { control.disabled = false; });
    const page = pages[parsed.id];
    const unavailableAccent=parsed.options.accent&&!([...fields.accent.options].some(option=>option.value===parsed.options.accent));
    if(unavailableAccent)preferences.accent=defaultAccent;
    const changedPage = current !== page.id;
    current = page.id;
    for (const key of Object.keys(preferences)) {
      const candidate = parsed.options[key];
      if (candidate && [...fields[key].options].some(o => o.value === candidate)) preferences[key] = candidate;
    }
    if (!page.platforms.includes(preferences.platform)) preferences.platform = page.platforms[0];
    fields.platform.querySelectorAll('option').forEach(option => { option.disabled = !page.platforms.includes(option.value); });
    for (const key of Object.keys(preferences)) fields[key].value = preferences[key];
    const variants = page.variants.filter(s => !s.platform || s.platform === preferences.platform);
    fields.state.replaceChildren(...variants.map(state => new Option(state.label, state.id)));
    const state = variants.find(s => s.id === parsed.options.state) || variants[0];
    fields.state.value = state.id;
    remembered.set(page.id, state.id);
    mount.replaceChildren(document.getElementById('screen-' + page.id).content.cloneNode(true));
    const screen = mount.querySelector('.screen');
    const content = screen.querySelector('.active-content');
    for (const [id, html] of Object.entries(state.replace)) {
      const target = content.querySelector('[data-block="' + id + '"]');
      if (!target) throw new Error('Missing state block ' + page.id + '/' + id);
      const fragment = document.createElement('template'); fragment.innerHTML = html;
      target.replaceWith(fragment.content);
    }
    const plane = screen.querySelector(':scope > .map-plane');
    const geometry = content.querySelector('.geometry-preview svg');
    if (plane && geometry) plane.append(geometry);
    if (Object.hasOwn(state, 'actions')) screen.querySelector(':scope > .page-toolbar [data-header-actions], .sheet-surface > [data-header-actions], .dialog-surface > [data-header-actions]').innerHTML = state.actions;
    // Hidden controls must be excluded from optical capture as well as hit testing.
    if (page.id === 'map' && state.id === 'privacy') {
      screen.querySelectorAll('[data-requires-map]').forEach(el => { el.hidden = true; });
    }
    screen.dataset.state = state.id;
    screen.dataset.appearance = preferences.appearance;
    screen.dataset.device = preferences.platform;
    screen.dataset.accent = preferences.accent;
    screen.style.setProperty('--text-scale', preferences.text);
    screen.querySelectorAll('[data-current-accent]').forEach(el=>{el.textContent=fields.accent.selectedOptions[0].textContent;});
    screen.querySelectorAll('[data-accent-selection] .page-choice').forEach(el=>{el.classList.toggle('selected',el.dataset.choiceAccent===preferences.accent);});
    screen.querySelectorAll('[data-platform]').forEach(el => { el.hidden = el.dataset.platform !== preferences.platform; });
    if (page.id === 'configuration' && state.id === 'locked') {
      screen.querySelectorAll('.active-content a, [data-header-actions] a').forEach(link => {
        link.setAttribute('aria-disabled', 'true');
        link.removeAttribute('href');
        link.removeAttribute('data-open-page');
      });
    }
    const caller = trail.at(-1);
    if (caller && pages[caller]) {
      const shared = ['place-picker','coordinate-source','history-filter','history-record','history-configuration','history-raw','history-extras','request-detail','host-request-picker'].includes(page.id);
      screen.querySelectorAll('[data-context-back]').forEach(link => {
        link.dataset.openPage = caller;
        link.href = '#page/' + caller;
        link.querySelector('span').textContent = pages[caller].title;
      });
      if (shared) screen.querySelectorAll('[data-open-page]').forEach(link => {
        if (link.dataset.openPage === page.parent) { link.dataset.openPage = caller; link.href = '#page/' + caller; link.dataset.contextBack = ''; }
      });
    }
    document.querySelector('.atlas-stage').style.setProperty('--preview-width', preferences.width + 'px');
    previewToggle.querySelector('span').textContent = [state.label, fields.platform.selectedOptions[0].textContent, fields.appearance.selectedOptions[0].textContent].join(' · ');
    updateSize();
    setText('atlas-breadcrumb', page.groupTitle + ' / ' + page.id);
    setText('atlas-title', page.title);
    setText('atlas-review', page.review.replace(' · ', '\n'));
    const stateNote = parsed.options.state && parsed.options.state !== state.id ? ' · 当前平台没有此状态，显示默认示例。' : '';
    const accentNote=unavailableAccent?' · 链接中的主题已不可用，当前显示默认主题。':'';
    setText('atlas-context', page.context+stateNote+accentNote);
    setText('atlas-intent', page.intent);
    list('atlas-preserve', page.preserve); list('atlas-flex', page.flex);
    const native = ['android','ios'].filter(k => page.native[k].length).map(k => (k === 'ios' ? 'iOS' : 'Android') + ' · ' + page.native[k].join(', '));
    setText('atlas-native', native.length ? native.join(' / ') : '现有页面的展开、选择或上下文状态，不新增功能。');
    const designFiles = ['design/' + page.source];
    if (page.adaptation) designFiles.push('design/pages/adaptations.json · ' + page.adaptation);
    list('atlas-sources', [...designFiles, ...page.sources]);
    document.querySelectorAll('[data-catalog-page]').forEach(link => {
      const active = link.dataset.catalogPage === page.id;
      if (active) { link.setAttribute('aria-current', 'page'); link.closest('details').open = true; }
      else link.removeAttribute('aria-current');
    });
    document.title = page.title + ' · Puntivia 光学图志';
    if (changedPage && pendingNavigation) {
      if (matchMedia('(max-width:760px)').matches) window.scrollTo({top:0,behavior:'instant'});
      else document.querySelector('.atlas-workspace').scrollIntoView({block:'start', behavior:'instant'});
    }
    pendingNavigation = false;
    document.dispatchEvent(new Event('handbook:render'));
  }
  document.addEventListener('click', event => {
    const link = event.target.closest('[data-open-page], [data-catalog-page]');
    if (!link || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    if (link.getAttribute('aria-disabled') === 'true') return;
    const id = link.dataset.openPage || link.dataset.catalogPage;
    go(id, {catalog: !!link.dataset.catalogPage || !!link.closest('.page-dock'), back: link.hasAttribute('data-context-back')});
  });
  for (const [key, control] of Object.entries(fields)) {
    control.addEventListener('change', () => {
      if (key !== 'state') preferences[key] = control.value;
      const state = pages[current].variants.find(item => item.id === fields.state.value);
      setHash(current, state.platform && state.platform !== preferences.platform ? 'default' : state.id, true);
    });
  }
  document.getElementById('atlas-search').addEventListener('input', event => {
    const query = event.target.value.trim().toLowerCase();
    let matches = 0;
    document.querySelectorAll('[data-page-group]').forEach(group => {
      let count = 0;
      group.querySelectorAll('[data-catalog-page]').forEach(link => {
        const page = pages[link.dataset.catalogPage];
        const text = [page.title,page.id,page.groupTitle,...page.variants.map(s => s.label),...page.preserve].join(' ').toLowerCase();
        link.hidden = !text.includes(query);
        if (!link.hidden) count++;
      });
      group.hidden = count === 0;
      if (query && count) group.open = true;
      matches += count;
    });
    document.getElementById('catalog-empty').hidden = matches > 0;
  });
  window.addEventListener('hashchange', render);
  window.addEventListener('popstate', render);
  if (!location.hash) history.replaceState(null, '', '#page/tools');
  render();
})();
