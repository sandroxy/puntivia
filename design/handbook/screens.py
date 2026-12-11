"""Render small, composable visual primitives for the offline page atlas."""
from __future__ import annotations

from html import escape


def e(value):
    return escape(str(value), quote=True)


def icon(name):
    return '[icon:' + name + ']'


def target_attrs(target):
    return f' href="#page/{e(target)}" data-open-page="{e(target)}"' if target else ''


def action(item):
    if isinstance(item, str):
        item = {'label': item}
    style = item.get('style', 'secondary')
    tag = 'a' if item.get('target') else 'button'
    attrs = target_attrs(item.get('target')) if tag == 'a' else ' type="button" data-visual-action'
    if item.get('disabled'):
        attrs += ' aria-disabled="true"' + (' disabled' if tag == 'button' else '')
    image = icon(item['icon']) if item.get('icon') else ''
    return f'<{tag}{attrs} class="page-action {e(style)}">{image}<span>{e(item["label"])}</span></{tag}>'


def note(text, tone='muted'):
    return f'<p class="page-note {e(tone)}">{e(text)}</p>'


def sequence_classes(index, count):
    return ' sequence-item' + (' sequence-first' if index == 0 else '') + (' sequence-last' if index == count - 1 else '')


def row(item):
    label = item['label']
    platform = f' data-platform="{e(item["platform"])}"' if item.get('platform') else ''
    mode = item.get('mode', 'read')
    tag = 'a' if item.get('target') and not item.get('actions') else 'div'
    attrs = (target_attrs(item.get('target')) if tag == 'a' else '') + platform
    hint = f'<small>{e(item["hint"])}</small>' if item.get('hint') else ''
    badge = f'<em class="row-badge">{e(item["badge"])}</em>' if item.get('badge') else ''
    if mode == 'switch':
        value = f'<span class="page-switch {"on" if item.get("on") else ""}" role="img" aria-label="{e(label)}：{"开启" if item.get("on") else "关闭"}"></span>'
    else:
        binding = ' data-current-accent' if item.get('valueRole') == 'accent' else ''
        value = f'<span class="row-value {"mono" if item.get("mono") else ""}"{binding}>{e(item.get("value", ""))}</span>'
        if item.get('target') or mode == 'choice':
            value += icon('chevron-down' if mode == 'choice' else 'chevron-right')
    content = f'<{tag}{attrs} class="page-row"><span class="row-label">{e(label)}{badge}{hint}</span><span class="row-end">{value}</span></{tag}>'
    if item.get('actions'):
        content = '<div class="page-row-group">' + content + '<div class="page-actions">' + ''.join(action(x) for x in item['actions']) + '</div></div>'
    return content


def block(b):
    kind = b['type']
    name = b.get('id', '')
    attrs = f' data-block="{e(name)}"' if name else ''
    if b.get('bindAccent'):
        attrs += ' data-accent-selection'
    if b.get('platform'):
        attrs += f' data-platform="{e(b["platform"])}"'
    classes = 'page-block ' + e(kind) + ' ' + e(b.get('material', ''))
    title = f'<div class="page-section-title"><h3>{e(b["title"])}</h3><span>{e(b.get("aside", ""))}</span></div>' if b.get('title') else ''
    body = ''
    if kind == 'rows':
        body = ''.join(row(x) for x in b['items'])
    elif kind == 'field':
        body = f'<label class="page-field"><span>{e(b["label"])}</span><span class="field-value {"mono" if b.get("mono") else ""} {"invalid" if b.get("error") else ""}">{e(b.get("value", ""))}<small>{e(b.get("unit", ""))}</small></span></label>'
        if b.get('hint') or b.get('error'):
            body += note(b.get('error') or b['hint'], 'danger' if b.get('error') else 'muted')
    elif kind in ('choices', 'segments'):
        items = []
        for item in b['items']:
            if isinstance(item, str):
                item = {'label': item}
            selected = item['label'] == b.get('selected') or item.get('selected')
            control = '<span class="choice-mark"></span>' if kind == 'choices' else ''
            hint = f'<small>{e(item["hint"])}</small>' if item.get('hint') else ''
            ink = f'<span class="optical-ink">{e(item["label"])}</span>' if b.get('material') == 'liquid' else f'<span>{e(item["label"])}</span>'
            choice = f' data-choice-accent="{e(item["accent"])}"' if item.get('accent') else ''
            chip = f'<i class="accent-chip" style="--choice-dark:var(--color-accent-{e(item["accent"])}-dark-action);--choice-light:var(--color-accent-{e(item["accent"])}-light-action)" aria-hidden="true"></i>' if item.get('accent') else ''
            items.append(f'<div class="page-choice {"selected" if selected else ""}"{choice}>{control}{chip}{ink}{hint}</div>')
        body = ''.join(items)
        if kind == 'segments' and b.get('material') == 'liquid':
            classes += ' glass-segments'
            body = '<div class="segment-control" data-optical="capsule" data-optical-selector="state">' + body + '</div>'
    elif kind == 'readout':
        values = b.get('values', [b.get('value', '')])
        textual = any(any('\u4e00' <= c <= '\u9fff' for c in str(v)) for v in values)
        body = '<div class="instrument-reading ' + ('technical ' if b.get('technical') else '') + ('textual' if textual else '') + '">'
        body += ''.join(f'<div>{e(v)}<sup>{e(b.get("units", [b.get("unit", "")]*len(values))[i])}</sup></div>' for i,v in enumerate(values))
        body += '</div>'
        if b.get('scale'):
            body += '<div class="instrument-scale"><span>0</span><span>25</span><span>50 m</span></div>'
        if b.get('detail'):
            body += note(b['detail'])
        if b.get('actions'):
            body += '<div class="page-actions">' + ''.join(action(x) for x in b['actions']) + '</div>'
    elif kind == 'notice':
        body = f'<div class="page-notice {e(b.get("tone", "info"))}">{icon(b.get("icon", "info"))}<div><strong>{e(b["text"])}</strong>{note(b["detail"]) if b.get("detail") else ""}</div></div>'
    elif kind == 'text':
        body = note(b['text'])
    elif kind == 'actions':
        body = '<div class="page-actions">' + ''.join(action(x) for x in b['items']) + '</div>'
    elif kind == 'stats':
        body = '<div class="page-stats">' + ''.join(f'<div><small>{e(x["label"])}</small><strong>{e(x["value"])}</strong><span>{e(x.get("unit", ""))}</span></div>' for x in b['items']) + '</div>'
    elif kind in ('results', 'journal'):
        for i, item in enumerate(b['items']):
            tag = 'a' if item.get('target') else 'div'
            stamp = f'<span class="entry-stamp">{e(item["stamp"])}</span>' if item.get('stamp') else ''
            value = f'<span class="entry-value">{e(item["value"])}</span>' if item.get('value') else ''
            tone = item.get('tone', '')
            sequence = sequence_classes(i, len(b['items'])) if kind == 'journal' else ''
            if sequence and item.get('stamp'):
                sequence += ' sequence-stamped'
            details = ''.join(f'<p data-platform="{e(key)}">{e(value)}</p>' for key,value in item['details'].items()) if item.get('details') else f'<p>{e(item.get("detail", ""))}</p>'
            body += f'<{tag}{target_attrs(item.get("target"))} class="page-entry {e(tone)}{sequence}">{stamp}<div><strong>{e(item["label"])}</strong>{details}</div>{value}{icon("chevron-right") if item.get("target") else ""}</{tag}>'
    elif kind == 'timeline':
        for i, item in enumerate(b['items']):
            body += f'<div class="timeline-event {e(item.get("tone", ""))}{sequence_classes(i, len(b["items"]))}"><time>{e(item["time"])}</time><div><strong>{e(item["label"])}</strong><p>{e(item.get("detail", ""))}</p></div></div>'
    elif kind == 'progress':
        for item in b['items']:
            value = item.get('value')
            bar = f'<div class="download-track"><span style="width:{float(value)}%"></span></div>' if value is not None else ''
            body += f'<div class="download-item"><div class="download-heading"><strong>{e(item["label"])}</strong><span>{e(item["status"])}</span></div>{bar}{note(item.get("detail", ""))}<div class="page-actions">'+''.join(action(x) for x in item.get('actions', []))+'</div></div>'
    elif kind == 'route':
        for i,item in enumerate(b['items']):
            body += f'<a{target_attrs(item.get("target", "route-detail"))} class="route-option {"selected" if i == 0 else ""}"><div><span>方案 {i+1:02}</span><strong>{e(item["duration"])}</strong><small>{e(item["detail"])}</small></div><div class="route-line">'+''.join(f'<span class="route-badge">{e(x)}</span>' for x in item['legs'])+f'</div><p>{e(item.get("note", ""))}</p></a>'
    elif kind == 'tools':
        body = '<div class="tools-directory">'
        for i,section in enumerate(b['groups']):
            body += f'<section class="tool-band band-{i}{" jade" if i == 0 else ""}"><div class="tool-band-label">{i+1:02} / {e(section["label"])}</div>'
            if section.get('headline'):
                body += f'<h3>{e(section["headline"])}</h3>'
            body += '<div class="tool-band-links">'+''.join(f'<a{target_attrs(x["target"])}><span>{e(x["label"])}</span>{icon(x.get("icon", "arrow-up-right"))}</a>' for x in section['items'])+'</div></section>'
        body += '</div>'
    elif kind == 'geometry':
        shape = b.get('shape', 'polygon')
        shapes = {
            'point':'<circle cx="160" cy="90" r="7"/>',
            'circle':'<circle cx="160" cy="90" r="61"/>',
            'line':'<path d="M40 130L105 60L180 110L270 45" fill="none"/>',
            'polygon':'<path d="M62 135L90 43L210 35L268 127L180 155Z"/>',
            'cluster':'<circle cx="95" cy="75" r="22"/><circle cx="220" cy="105" r="30"/>',
            'heat':'<circle cx="130" cy="100" r="65" opacity=".2"/><circle cx="160" cy="90" r="42" opacity=".4"/>',
        }
        if shape not in shapes:
            raise ValueError('Unknown geometry: '+shape)
        body = f'<div class="geometry-preview"><svg viewBox="0 0 320 180" role="img" aria-label="{e(b.get("caption", "对象轮廓示意"))}">{shapes[shape]}<circle class="shape-anchor" cx="160" cy="90" r="3"/></svg><span>{e(b.get("caption", "对象轮廓示意"))}</span></div>'
    elif kind == 'pagination':
        body = f'<div class="page-pagination"><span>上一页</span><span>{e(b.get("value", "1 / 8"))}</span><span>下一页</span></div>'
    elif kind == 'empty':
        body = f'<div class="page-empty">{icon(b.get("icon", "compass"))}<h3>{e(b["text"])}</h3>{note(b.get("detail", ""))}'+''.join(action(x) for x in b.get('actions', []))+'</div>'
    else:
        raise ValueError('Unknown block type: '+kind)
    return f'<section class="{classes}"{attrs}>{title}{body}</section>'


def blocks(items):
    return ''.join(block(x) for x in items)


def dock(active):
    return '<nav class="page-dock" data-optical="capsule" data-optical-selector="navigate" aria-label="页面底栏">'+''.join(f'<a{target_attrs(key)} class="{"active" if active == key else ""}"'+(' aria-current="page"' if active == key else '')+f'><span class="optical-ink">{icon(symbol)}<span>{label}</span></span></a>' for key,symbol,label in [('map','map','地图'),('tools','compass','工具'),('history','history','历史'),('settings','sliders-horizontal','设置')])+'</nav>'


def header(page, compact=False):
    back = f'<a{target_attrs(page["parent"])} data-context-back class="page-back" aria-label="查看上级页面">{icon("chevron-right")}</a>' if page.get('parent') else '<span class="page-brand">puntivia.</span>'
    commands = ''.join(action(x) for x in page.get('actions', []))
    return f'<div class="page-toolbar">{back}<span>{e(page.get("navTitle", page["title"]) if page.get("parent") else "")}</span><div data-header-actions>{commands}</div></div>'


def screen(page, pages):
    layout = page.get('layout', 'editorial')
    content = blocks(page['blocks'])
    heading = '' if layout in ('map', 'sheet', 'dialog') else f'<header class="page-heading"><span>{e(page.get("eyebrow", "PUNTIVIA / FIELDWORK"))}</span><h2>{e(page.get("displayTitle", page["title"]))}</h2>{note(page["intro"]) if page.get("intro") else ""}</header>'
    phone = '<div class="screen-status"><span>14:32</span><span aria-hidden="true">'+icon('signal')+icon('wifi')+icon('battery-full')+'</span></div>'
    if layout in ('sheet', 'dialog'):
        parent = pages[page['parent']]
        underlay = header(parent) + f'<div class="underlay-heading">{e(parent["title"])}</div>' + blocks(parent['blocks'][:3])
        surface = 'dialog-surface' if layout == 'dialog' else 'sheet-surface'
        phone += f'<div class="scene-underlay" aria-hidden="true" inert>{underlay}</div><div class="scene-scrim"></div><div class="{surface}"><span class="sheet-handle"></span><div class="sheet-title"><h2>{e(page["title"])}</h2></div><div class="active-content">{content}</div><div class="sheet-actions" data-header-actions>'+''.join(action(x) for x in page.get('actions', []))+'</div></div>'
    elif layout == 'map':
        phone += '<div class="map-plane"><div class="map-neutral-label">SDK 底图区域</div><div class="map-reticle"><span></span></div></div>'
        phone += f'<a{target_attrs("search")} class="map-search-bar" data-optical="capsule">'+icon('search')+'<span>搜索地点、坐标或地址</span></a>'
        phone += '<div class="map-tool-rail" data-optical="capsule"><button type="button" data-visual-action aria-label="放大地图">'+icon('plus')+'</button><button type="button" data-visual-action aria-label="缩小地图">'+icon('minus')+f'</button><a{target_attrs("map-settings")} aria-label="地图配置">{icon("layers-2")}</a></div>'
        phone += '<button type="button" class="map-north" data-optical="capsule" data-visual-action aria-label="恢复朝北">'+icon('compass')+'</button>'
        phone += '<div class="map-top-action"><button type="button" data-optical="capsule" data-visual-action aria-label="回到设备位置">'+icon('locate-fixed')+'</button></div>'
        phone += f'<div class="map-reading-surface jade"><div class="active-content">{content}</div></div><div class="map-attribution"><span>比例尺位置</span><span>SDK 归属标识位置</span></div>'+dock('map')
    else:
        phone += header(page) + f'<div class="screen-page-content">{heading}<div class="active-content">{content}</div></div>'
        if page.get('tab'):
            phone += dock(page['tab'])
    dock_class = ' has-dock' if page.get('tab') or layout == 'map' else ''
    scheme = f' data-color-scheme="{e(page["colorScheme"])}"' if page.get('colorScheme') else ''
    return f'<div class="screen layout-{e(layout)}{dock_class}" data-optical-root data-appearance="dark" data-device="ios"{scheme}>{phone}</div>'
