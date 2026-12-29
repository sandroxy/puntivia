"""Validate and render authored page references; native code remains the functional source."""
from __future__ import annotations

import hashlib
import json
import re
from collections import Counter
from html import escape

import screens

GROUPS = {
    'map': '地图与覆盖层', 'tools': '工具首页', 'configuration': '定位与地图配置',
    'coordinates': '地址与坐标', 'places': '地点与分类', 'routes': '路线规划',
    'objects': '绘制与星标', 'monitoring': '定位与监测', 'offline': '离线底图',
    'history': '历史与证据', 'recordings': '主动轨迹记录', 'tracks': '轨迹回看与分析', 'settings': '设置与权限', 'samples': '能力样例',
    'host': '宿主检查器',
}


def load(root):
    pages = []
    adaptation = json.loads((root / 'pages/adaptations.json').read_text())
    for group in GROUPS:
        members = json.loads((root / 'pages' / (group + '.json')).read_text())
        if any(page.get('group') != group for page in members):
            raise ValueError('Page declared in the wrong group file: ' + group)
        pages.extend(members)
    for page in pages:
        policy = page.get('adaptation')
        if policy:
            if policy not in adaptation:
                raise ValueError(f"Unknown adaptation for {page['id']}: {policy}")
            page['flex'] = [*adaptation[policy], *page.get('flex', [])]
    by_id = {p['id']: p for p in pages}
    drawing = by_id['map-draw']['variants']
    states = {s['id']:s for s in drawing}
    for block in walk(by_id['drawing-vertices']):
        if block.get('type') != 'vertices':
            continue
        for choice in screens.objects.draft_variants(block):
            current = states.get(choice['id'])
            if current is None:
                drawing.append(choice)
                states[choice['id']] = choice
            elif current['replace'] != choice['replace']:
                raise ValueError('Mismatched drawing neighbours: ' + choice['id'])
    return pages


def shared_sources(root):
    """Watch controls, resources, and actual assets rendered into the reference."""
    native = root.parent / 'native'
    ios = native / 'ios/Sources/PuntiviaInspector'
    android = native / 'android/puntivia-inspector/src'
    common = android / 'main'
    files = [*ios.glob('Resources/*.lproj/Localizable.strings'),
             *ios.glob('Resources/Type/*.ttf'),
             *common.glob('res/values*/strings.xml'),
             *common.glob('res/values*/inspector_*.xml'),
             *common.glob('res/values*/compass.xml'),
             *common.glob('res/drawable/pv_*.xml'),
             *android.glob('*/java/**/InspectorGlassOwner.java')]
    for family, folder, suffix in [
        ('InspectorActionButton InspectorDisplay InspectorDock InspectorExchange InspectorMapSheet '
         'InspectorNavigationBar InspectorOptics InspectorPalette InspectorStyle InspectorToolComponents '
         'InspectorBearingFace InspectorMapActions InspectorMapReadings InspectorAddressHeading',
         ios, '.swift'),
        ('InspectorActionButton InspectorDisplay InspectorDock InspectorExchange InspectorToolLayout InspectorPalette '
         'InspectorToolSurface InspectorToolbarActions InspectorOptics InspectorAddressLines '
         'InspectorAddressHeading InspectorMapActions InspectorMapReadings',
         common / 'java/com/sandrox/puntivia/inspector', '.java')
    ]:
        files.extend(folder / (name + suffix) for name in family.split())
    return {str(file.relative_to(root.parent)) for file in files}


def accept_source_review(pages, root):
    """Record sources only after the maintainer has reviewed their functional changes."""
    files = sorted({path for page in pages for path in page['sources']} | shared_sources(root))
    path = root / 'pages/source-contract.json'
    contract = json.loads(path.read_text())
    contract['files'] = {name: hashlib.sha256((root.parent / name).read_bytes()).hexdigest() for name in files}
    path.write_text(json.dumps(contract, ensure_ascii=False, indent=2) + '\n')
    print(f'Recorded reviewed functional sources: {len(files)} files.')


def walk(value):
    if isinstance(value, dict):
        yield value
        for child in value.values():
            yield from walk(child)
    elif isinstance(value, list):
        for child in value:
            yield from walk(child)


def validate(pages, root, actual, coverage):
    ids = [p['id'] for p in pages]
    if len(ids) != len(set(ids)):
        raise ValueError('Duplicate page concept IDs')
    known = set(ids)
    source_paths = shared_sources(root)
    for page in pages:
        prefix = page['id'] + ': '
        if not re.fullmatch(r'[a-z][a-z0-9-]+', page['id']):
            raise ValueError(prefix + 'Invalid page ID')
        if not page['platforms'] or not set(page['platforms']) <= {'android', 'ios'}:
            raise ValueError(prefix + 'Unknown platform')
        if page['parent'] and page['parent'] not in known:
            raise ValueError(prefix + 'Unknown parent')
        if not all(page.get(key) for key in ('sources','preserve','intent','blocks','flex')):
            raise ValueError(prefix + 'Missing design or functional source')
        for path in page['sources']:
            if not (root.parent / path).is_file():
                raise ValueError(prefix + 'Missing source: ' + path)
            source_paths.add(path)
        block_ids = [b['id'] for b in page['blocks'] if b.get('id')]
        if len(block_ids) != len(set(block_ids)):
            raise ValueError(prefix + 'Duplicate base block IDs')
        states = page['variants']
        if not states or states[0]['id'] != 'default' or 'platform' in states[0] or len({s['id'] for s in states}) != len(states):
            raise ValueError(prefix + 'Invalid state IDs')
        for state in states:
            if 'platform' in state and state['platform'] not in page['platforms']:
                raise ValueError(prefix + 'Variant on unsupported platform: ' + state['id'])
            if not set(state['replace']).issubset(block_ids):
                raise ValueError(prefix + 'State references an absent block: ' + state['id'])
            result = [x for b in page['blocks'] for x in state['replace'].get(b.get('id'), [b])]
            counts = Counter(b['id'] for b in result if b.get('id'))
            if any(count > 1 for count in counts.values()):
                raise ValueError(prefix + 'State has duplicate block IDs: ' + state['id'])
        for item in walk(page):
            if item.get('type') == 'field' and item.get('unit') and str(item.get('value', '')).endswith(item['unit']):
                raise ValueError(prefix + 'Keep the unit separate from the field value')
            if item.get('type') == 'comparison' and (len(item['columns']) != 2 or not item['items']):
                raise ValueError(prefix + 'A comparison needs two columns and at least one change')
            if 'target' in item and item.get('state') and not any(
                    x['id'] == item['state'] for dest in pages if dest['id'] == item['target'] for x in dest['variants']):
                raise ValueError(prefix + 'Missing target state: ' + item['state'])
            if 'target' in item and item['target'] not in known:
                raise ValueError(prefix + 'Unknown link: ' + item['target'])
    for platform, required in zip(('android', 'ios'), actual):
        mapped = [x for p in pages for x in p['native'][platform]]
        if set(mapped) != required or len(mapped) != len(set(mapped)):
            raise ValueError(f'Atlas {platform} mapping mismatch: missing={required-set(mapped)}, extra={set(mapped)-required}, duplicates={[k for k,v in Counter(mapped).items() if v>1]}')
    expected = {row['id'] for row in coverage['pages']}
    if {p['coverage'] for p in pages} != expected:
        raise ValueError('Atlas semantic group coverage mismatch')
    contract = json.loads((root / 'pages/source-contract.json').read_text())
    if set(contract['files']) != source_paths:
        raise ValueError('Page source contract needs review after source references changed')
    for path, digest in contract['files'].items():
        if hashlib.sha256((root.parent / path).read_bytes()).hexdigest() != digest:
            raise ValueError('Native source changed; review page references and refresh the source contract: ' + path)
    print(f'Validated {len(pages)} page references and {sum(len(p["variants"]) for p in pages)} states; source contract covers {len(source_paths)} files.')


def render(pages, icons, accents, default_accent):
    index = {p['id']: p for p in pages}
    templates, data, navigation = [], {}, []
    for group, label in GROUPS.items():
        members = [p for p in pages if p['group'] == group]
        # Put the main task before its editors, even when a source file declares editors first.
        members.sort(key=lambda p: p['layout'] in ('sheet','dialog'))
        links = ''.join(
            f'<a href="#page/{p["id"]}" data-catalog-page="{p["id"]}"><span>{escape(p["title"])}</span><small>{("iOS" if p["platforms"][0]=="ios" else "Android") if len(p["platforms"]) == 1 else "子状态" if p["layout"] in ("sheet", "dialog") else ""}</small></a>'
            for p in members
        )
        navigation.append(f'<details data-page-group="{group}" open><summary>{label}<span>{len(members)}</span></summary>{links}</details>')
    for page in pages:
        templates.append(f'<template id="screen-{page["id"]}">{icons(screens.screen(page, index))}</template>')
        metadata = {k: v for k, v in page.items() if k not in ('blocks', 'actions', 'variants')}
        metadata['source'] = 'pages/' + page['group'] + '.json'
        metadata['groupTitle'] = GROUPS[page['group']]
        metadata['variants'] = []
        for state in page['variants']:
            rendered = {'id': state['id'], 'label': state['label'], 'replace': {key: icons(screens.blocks(value)) for key, value in state['replace'].items()}}
            if state.get('note'):
                rendered['note'] = state['note']
            if 'platform' in state:
                rendered['platform'] = state['platform']
            if 'actions' in state:
                rendered['actions'] = icons(''.join(screens.action(x) for x in state['actions']))
            metadata['variants'].append(rendered)
        data[page['id']] = metadata
    count = len(pages)
    state_count = sum(len(p['variants']) for p in pages)
    accent_options=''.join(f'<option value="{escape(a["id"])}"'+(' selected' if a['id']==default_accent else '')+f'>{escape(a["name"])}</option>' for a in accents)
    shell = f'''<div id="page-atlas" hidden>
      <aside class="atlas-catalog" aria-label="页面目录">
        <div class="atlas-name"><span>OPTICAL ATLAS</span><h1>光学图志</h1><p>{count} 个页面与子状态 · {state_count} 个状态视图</p></div>
        <button type="button" id="catalog-toggle" aria-expanded="false" aria-controls="catalog-panel">页面目录 · {count} <span>展开</span></button>
        <div id="catalog-panel"><label class="catalog-search"><span class="sr-only">搜索页面</span><input id="atlas-search" type="search" placeholder="搜索页面、状态或能力" autocomplete="off"></label>
        <nav>{''.join(navigation)}</nav><p id="catalog-empty" hidden>没有匹配项。</p></div>
      </aside>
      <div class="atlas-workspace">
        <header class="atlas-heading"><div><p id="atlas-breadcrumb"></p><h2 id="atlas-title"></h2></div><span class="review-stamp" id="atlas-review"></span></header>
        <button type="button" id="preview-toggle" aria-expanded="false" aria-controls="preview-controls"><span></span><b>调整预览</b></button>
        <div class="atlas-controls" id="preview-controls" aria-label="效果预览控制">
          <label class="state-control">状态<select id="atlas-state"></select></label>
          <label>平台<select id="atlas-platform"><option value="ios">iOS</option><option value="android">Android</option></select></label>
          <label>宽度<select id="atlas-width"><option value="390">390</option><option value="320">320</option><option value="430">430</option></select></label>
          <label>文字<select id="atlas-text"><option value="1">100%</option><option value="1.3">130%</option></select></label>
          <label>外观<select id="atlas-appearance"><option value="dark">深色</option><option value="light">浅色</option></select></label>
          <label id="atlas-accent-control">主题色<select id="atlas-accent">{accent_options}</select></label><a class="atlas-accent-link" href="#accents">配色说明 →</a>
        </div>
        <div class="atlas-composition"><div class="atlas-stage"><div class="stage-caption"><span>原生布局 · 长内容展开</span><span id="stage-size">390 LU</span></div><div id="screen-mount"></div><p class="optical-status" id="atlas-material-status" role="status"></p><p class="stage-note">数据与底图均为示意 · 从上方切换状态<br>点击入口可查看关联页面，操作不会发起业务请求。</p></div>
          <aside class="atlas-notes" aria-label="设计与实现边界"><a id="atlas-parent" data-context-back hidden></a><p id="atlas-context"></p><section><h3>构图理由</h3><p id="atlas-intent"></p></section><section><h3>必须保持</h3><ul id="atlas-preserve"></ul></section><section><h3>允许适配</h3><ul id="atlas-flex"></ul></section><section class="atlas-source"><h3>功能依据</h3><p id="atlas-native"></p><details><summary>查看真实代码与设计源</summary><ul id="atlas-sources"></ul></details></section><a href="#validation" class="atlas-rule-link">阅读更新与偏移判定规则 →</a></aside>
        </div>
      </div>
    </div>'''
    payload = json.dumps(data, ensure_ascii=False, separators=(',', ':')).replace('<', '\\u003c')
    return shell + ''.join(templates) + f'<script type="application/json" id="atlas-data">{payload}</script>'
