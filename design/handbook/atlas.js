/* Offline reference navigation and visual states, never product operations. */
(() => {
  'use strict';
  const pages = JSON.parse(document.getElementById('atlas-data').textContent);
  const atlas = document.getElementById('page-atlas');
  const book = document.getElementById('book-layout');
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
    const size = mount.querySelector('.review-map.landscape') ? shown + ' LU · 横向构图'
      : shown && shown < Number(preferences.width) ? shown + ' LU · 适应窗口' : preferences.width + ' LU';
    setText('stage-size', size + ' · ' + fields.platform.selectedOptions[0].textContent);
  }
  function fitHeader(bar) {
    bar.classList.remove('folded');
    const title = bar.querySelector('h2');
    bar.classList.toggle('folded', title.scrollWidth > title.clientWidth + 1 || bar.scrollWidth > bar.clientWidth + 1);
  }
  function fitSearch() {
    const text = mount.querySelector('.search-map span');
    if (!text) return;
    text.textContent = '搜索地点或地址';
    if (text.scrollWidth > text.clientWidth + 1) text.textContent = '搜索';
  }
  let lastWidth;
  new ResizeObserver(() => {
    updateSize();
    if (mount.clientWidth === lastWidth) return;
    lastWidth = mount.clientWidth;
    fitSearch();
    const bar = mount.querySelector('.page-toolbar');
    if (bar) fitHeader(bar);
  }).observe(mount);
  function setHash(id, state, replace = false, subject = history.state?.subject) {
    const query = new URLSearchParams({...preferences, state});
    const hash = '#page/' + id + '?' + query;
    const stateData = {atlasTrail: [...trail], subject};
    if (replace || location.hash === hash) history.replaceState(stateData, '', hash);
    else history.pushState(stateData, '', hash);
    render();
  }
  function go(id, {back = false, catalog = false, state = null, subject = null} = {}) {
    if (!pages[id]) return;
    // Reconcile a task opened from its shortcut. Browsing an archive must leave that shortcut alone.
    // Stay inside the original task when expanding its time scale or returning from the report sheet.
    if (current === 'current-tasks' && !back && ['recording','background'].includes(id)) {
      current = trail.pop() || 'tools';
    }
    if (back && current === 'recording' && ['map','tools','recording-library'].includes(id)) {
      const face = remembered.get(current);
      if (face === 'continuing' && id !== 'recording-library')
        state = remembered.get(id) === 'paired' ? 'paired' : id === 'map' ? 'recording-live' : 'active';
      else if (['live','overview','near-limit','landscape'].includes(face))
        state = id === 'map' ? 'recording-live' : 'active';
      else if (['paused','background'].includes(face))
        state = id === 'map' ? 'recording-paused' : 'paused';
      else if (['saved','default','limit','embedded'].includes(face))
        state = 'default';
    }
    if (pages[id].group === 'tracks' && (catalog || pages[current]?.group !== 'tracks')) {
      for (const key of remembered.keys()) if (pages[key].group === 'tracks') remembered.delete(key);
    }
    if (catalog) {
      trail.length = 0;
      expandCatalog(false);
    }
    else if (pages[current]?.group === 'recordings' && ['recording','recording-library'].includes(id) && trail.includes(id)) {
      trail.length = trail.lastIndexOf(id);
      if (!state) state = remembered.get(id);
    }
    else if (pages[current]?.group === 'tracks' && pages[id].group === 'tracks' && pages[id].layout === 'review') {
      // Modes share a map. Choosing a metric or locating an observation dismisses its sheets.
      if (!state && pages[current].layout === 'review') state = remembered.get(id);
      while (pages[trail.at(-1)]?.group === 'tracks') trail.pop();
      if (pages[current].layout === 'sheet' && !trail.length) trail.push('request-detail');
    }
    else if (back || trail.at(-1) === id) trail.pop();
    else if (['offline-remove','object-delete','object-rename'].includes(current) && trail.includes(id))
      trail.length = trail.lastIndexOf(id);
    else if (current && current !== id) trail.push(current);
    pendingNavigation = true;
    setHash(id, state || (back && remembered.get(id)) || 'default', false, subject);
  }
  function applyBlocks(content, state, pageId) {
    for (const [id, html] of Object.entries(state.replace)) {
      const target = content.querySelector('[data-block="' + id + '"]');
      if (!target) throw new Error('Missing state block ' + pageId + '/' + id);
      const fragment = document.createElement('template'); fragment.innerHTML = html;
      target.replaceWith(fragment.content);
    }
  }
  function render() {
    const parsed = route();
    if (!pendingNavigation) trail.splice(0, trail.length, ...(history.state?.atlasTrail || []).filter(key => pages[key]));
    const isAtlas = !!parsed;
    const view = isAtlas ? 'atlas' : 'book';
    atlas.hidden = !isAtlas; book.hidden = isAtlas;
    document.body.dataset.view = view;
    document.querySelectorAll('[data-view-link]').forEach(link => {
      if (link.dataset.viewLink === view) link.setAttribute('aria-current', 'page');
      else link.removeAttribute('aria-current');
    });
    if (!isAtlas) {
      current = null;
      trail.length = 0;
      document.title = 'Puntivia · 光学图志视觉规范';
      const anchor = document.getElementById(location.hash.slice(1));
      if (anchor && book.contains(anchor)) requestAnimationFrame(() => anchor.scrollIntoView({block:'start', behavior:'instant'}));
      return;
    }
    if (!pages[parsed.id]) {
      current = null;
      previewToggle.querySelector('span').textContent = '没有可预览的页面';
      document.getElementById('atlas-parent').hidden = true;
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
    const content = screen.querySelector('.active-content:not(.scene-underlay *)');
    applyBlocks(content, state, page.id);
    if (page.id === 'background-detail' && state.id.startsWith('period-') && ['ended','past'].includes(history.state?.subject)) {
      const parentState = history.state.subject;
      const parent = page.variants.find(v => v.id === parentState);
      const fragment = document.createElement('template');
      fragment.innerHTML = parent.replace.body;
      content.querySelector('.bg-status').replaceWith(fragment.content.querySelector('.bg-status'));
      content.querySelector('.bg-captured')?.remove();
      content.querySelector('.bg-scope a').dataset.openState = parentState;
    }
    if (page.id === 'tools' && ['active','paused','paired'].includes(state.id)) {
      const entry = content.querySelector('.recording-tool');
      entry.dataset.openState = {active:'live',paused:'paused',paired:'continuing'}[state.id];
    }
    if (page.id === 'recording-library' && state.id === 'embedded') {
      screen.querySelector('[data-open-page="recording-storage"]').dataset.openState = state.id;
    }
    if (Object.hasOwn(state, 'actions')) screen.querySelector(':scope > .page-toolbar [data-header-actions], .sheet-surface > [data-header-actions], .dialog-surface > [data-header-actions]').innerHTML = state.actions;
    // Hidden controls must be excluded from optical capture as well as hit testing.
    if (page.id === 'map' && state.id === 'privacy') {
      screen.querySelectorAll('[data-requires-map]').forEach(el => { el.hidden = true; });
    }
    const subject = history.state?.subject;
    if (subject) {
      const label = {
        'offline-city': '.sheet-title h2',
        'object-menu': '.sheet-title h2',
        'object-rename': '.active-content [data-block="name"] .field-value',
        'offline-remove': '.active-content [data-block="subject"] .page-note',
      }[page.id];
      if (label) screen.querySelector(label).textContent = subject;
    }
    screen.dataset.state = state.id;
    screen.dataset.appearance = preferences.appearance;
    screen.dataset.device = preferences.platform;
    screen.dataset.accent = preferences.accent;
    screen.style.setProperty('--text-scale', preferences.text);
    screen.querySelectorAll('[data-inherited-appearance]').forEach(el => { el.textContent = preferences.appearance === 'dark' ? '深色' : '浅色'; });
    screen.querySelectorAll('[data-current-accent]').forEach(el=>{el.textContent=fields.accent.selectedOptions[0].textContent;});
    screen.querySelectorAll('[data-accent-selection] .page-choice').forEach(el=>{el.classList.toggle('selected',el.dataset.choiceAccent===preferences.accent);});
    screen.querySelectorAll('[data-platform]').forEach(el => { el.hidden = el.dataset.platform !== preferences.platform; });
    if (preferences.platform === 'ios') {
      screen.querySelectorAll('[data-ios-state]').forEach(el => { el.dataset.openState = el.dataset.iosState; });
    }
    if (page.id === 'configuration' && state.id === 'locked') {
      screen.querySelectorAll('.active-content a, [data-header-actions] a').forEach(link => {
        link.setAttribute('aria-disabled', 'true');
        link.removeAttribute('href');
        link.removeAttribute('data-open-page');
      });
    }
    for (const scene of screen.querySelectorAll('.map-scene')) {
      const display = scene.querySelector('.map-display');
      if (display) scene.prepend(display);
    }
    fitSearch();
    document.fonts.ready.then(() => { if (screen.isConnected) fitSearch(); });
    screen.querySelectorAll('[data-optical-selector="state"] .page-choice').forEach(item => {
      item.tabIndex = 0;
      item.setAttribute('role', 'button');
      item.setAttribute('aria-pressed', String(item.classList.contains('selected')));
    });
    const caller = trail.at(-1);
    const parent = pages[caller] ? caller : page.parent;
    // A direct reference to a notice should show the corresponding recording behind it.
    if (!caller && page.id === 'recording-notices' && state.id !== 'default') {
      const match = pages.recording.variants.find(v => v.id === state.id);
      if (match) applyBlocks(screen.querySelector('.scene-underlay'), match, 'recording');
    }
    const backLink = document.getElementById('atlas-parent');
    backLink.hidden = !parent;
    if (parent) {
      backLink.textContent = '← 返回' + pages[parent].title;
      backLink.dataset.openPage = parent;
      backLink.href = '#page/' + parent;
    }
    if (caller && pages[caller]) {
      const underlay = screen.querySelector('.scene-underlay');
      const origin = (['tracks','recordings'].includes(page.group) || page.id === 'background-reports') && underlay
        ? pages[trail.slice().reverse().find(id => !['sheet','dialog'].includes(pages[id]?.layout)) || caller]
        : pages[caller];
      if (underlay && !['sheet','dialog'].includes(origin.layout)) {
        const template = document.getElementById('screen-' + origin.id).content.cloneNode(true);
        const variant = origin.variants.find(v => v.id === remembered.get(origin.id));
        if (variant) applyBlocks(template.querySelector('.active-content'), variant, origin.id);
        const scene = template.querySelector('.map-scene');
        const content = template.querySelector('.active-content');
        if (scene) {
          scene.querySelector('.page-dock')?.remove();
          underlay.replaceChildren(scene);
        } else {
          const heading = document.createElement('div');
          heading.className = 'parent-caption';
          heading.textContent = origin.displayTitle || origin.title;
          underlay.replaceChildren(heading, ...Array.from(content.children).slice(0, 3));
        }
        underlay.querySelectorAll('[data-optical]').forEach(node => node.removeAttribute('data-optical'));
        underlay.querySelectorAll('[data-platform]').forEach(node => { node.hidden = node.dataset.platform !== preferences.platform; });
        for (const display of underlay.querySelectorAll('.map-display')) display.closest('.map-scene').prepend(display);
      }
      const shared = ['history-menu','object-layers','place-picker','coordinate-source','history-filter','history-record','request-detail','host-request-picker'].includes(page.id);
      screen.querySelectorAll('[data-context-back]:not(.scene-underlay *)').forEach(link => {
        link.dataset.openPage = caller;
        link.href = '#page/' + caller;
        const label = pages[caller].navTitle || pages[caller].title;
        link.setAttribute('aria-label', '返回' + label);
        const caption = screen.querySelector('[data-parent-name]');
        if (caption) caption.textContent = label;
      });
      if (shared) screen.querySelectorAll('[data-open-page]:not(.scene-underlay *)').forEach(link => {
        if (link.dataset.openPage === page.parent) { link.dataset.openPage = caller; link.href = '#page/' + caller; link.dataset.contextBack = ''; }
      });
    }
    document.querySelector('.atlas-stage').style.setProperty('--preview-width', preferences.width + 'px');
    previewToggle.querySelector('span').textContent = [state.label, fields.platform.selectedOptions[0].textContent, fields.appearance.selectedOptions[0].textContent].join(' · ');
    updateSize();
    // The fixed header has two independent groups. Move the whole command group
    // onto the next line if the translated title and the actions cannot coexist.
    const bar = screen.querySelector(':scope > .page-toolbar');
    if (bar) {
      fitHeader(bar);
      document.fonts.ready.then(() => { if (bar.isConnected) fitHeader(bar); });
    }
    setText('atlas-breadcrumb', page.groupTitle + ' / ' + page.id);
    setText('atlas-title', page.title);
    setText('atlas-review', page.review.replace(' · ', '\n'));
    const stateNote = parsed.options.state && parsed.options.state !== state.id ? ' · 当前平台没有此状态，显示默认示例。' : '';
    const accentNote=unavailableAccent?' · 链接中的主题已不可用，当前显示默认主题。':'';
    setText('atlas-context', [page.context, state.note, stateNote, accentNote].filter(Boolean).join(' · '));
    setText('atlas-intent', page.intent);
    list('atlas-preserve', page.preserve); list('atlas-flex', page.flex);
    const native = ['android','ios'].filter(k => page.native[k].length).map(k => (k === 'ios' ? 'iOS' : 'Android') + ' · ' + page.native[k].join(', '));
    setText('atlas-native', native.length ? native.join(' / ') : '由所在页面承载的上下文或操作状态。');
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
  const selections = {
    'place-picker':['default','stars','coordinates'],
    search:['default','city'],
    routes:['walk','bike','drive','default'],
  };
  mount.addEventListener('handbook:select', event => {
    const next = selections[current]?.[event.detail];
    if (!next || event.target.closest('.scene-underlay')) return;
    const keyboard = event.target.contains(document.activeElement);
    setHash(current, next, true);
    if (keyboard) mount.querySelector('.segment-control .selected')?.focus({preventScroll:true});
  });
  document.addEventListener('click', event => {
    const fold = event.target.closest('[data-fold-card]');
    if (fold) {
      event.preventDefault();
      const detail = fold.closest('.map-card, .map-reading-surface')?.querySelector('.map-details');
      if (detail) {
        detail.hidden = !detail.hidden;
        fold.firstChild.textContent = detail.hidden ? '详情' : '收起';
        fold.setAttribute('aria-expanded', String(!detail.hidden));
      }
      return;
    }
    const accent = event.target.closest('[data-choice-accent]');
    if (accent && current==='preference-accent') {
      preferences.accent = accent.dataset.choiceAccent;
      go('preferences', {back:true});
      return;
    }
    const link = event.target.closest('[data-open-page], [data-catalog-page]');
    if (!link || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    if (link.getAttribute('aria-disabled') === 'true') return;
    const id = link.dataset.openPage || link.dataset.catalogPage;
    const session = current === 'background-detail' ? remembered.get(current) : null;
    const inherit = (current === 'object-menu' && id === 'object-rename')
      || (current === 'offline-city' && id === 'offline-remove');
    const timeSelection = ['background-detail','background-reports'].includes(current)
      && ['background-detail','background-reports'].includes(id);
    const subject = link.dataset.subject || (timeSelection && ['ended','past'].includes(session) ? session : null)
      || (inherit || timeSelection ? history.state?.subject : null)
      || (current === 'map-draw' && id === 'object-rename' ? mount.querySelector('.draft-title strong')?.textContent : null);
    go(id, {subject, state:link.dataset.openState, catalog: !!link.dataset.catalogPage || !!link.closest('.page-dock'), back: link.hasAttribute('data-context-back')});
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
