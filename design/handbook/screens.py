"""Render small, composable visual primitives for the offline page atlas."""
from __future__ import annotations

from html import escape
from pathlib import Path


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


def outline(shape):
    # These glyphs identify tools, without implying a surveyed map or scale.
    paths = {
        'point': '<circle cx="22" cy="22" r="4" fill="currentColor"/><path d="M22 3v10m0 18v10M3 22h10m18 0h10"/>',
        'circle': '<circle cx="22" cy="22" r="16"/><path d="M22 22l11-11"/><circle cx="22" cy="22" r="1.5"/>',
        'line': '<path d="M4 32l10-17 12 10 13-16"/><circle cx="14" cy="15" r="2"/><circle cx="26" cy="25" r="2"/>',
        'polygon': '<path d="M4 27 12 8l19 2 8 21-17 5Z" fill="currentColor" fill-opacity=".08"/><path d="m12 8 10 28 9-26" opacity=".5" stroke-dasharray="2 3"/>',
    }
    return f'<svg class="object-outline" aria-hidden="true" viewBox="0 0 44 44" stroke="currentColor" fill="none" stroke-width="1.25">{paths[shape]}</svg>'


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
        if b.get('swap'):
            body = f'<div class="endpoint-pair jade"><div class="endpoint-fields">{body}</div>{action(b["swap"])}</div>'
    elif kind == 'coordinate-readings':
        for item in b['items']:
            tag = 'a' if item.get('target') else 'div'
            ink = ' input-value' if item.get('original') else ''
            label = f'<small>{e(item["label"])}</small>' if item.get('label') else ''
            text = e(item['value']).replace(',', ', ') if item.get('mono') else e(item['value'])
            value = f'<span class="{"mono" if item.get("mono") else ""}">{text}</span>'
            copy = action({'label': '复制坐标' if item.get('mono') else '复制地址', 'icon': 'copy'})
            body += (f'<div class="coordinate-reading{ink}"><{tag}{target_attrs(item.get("target"))}>'
                     f'{label}{value}</{tag}>{copy}</div>')
    elif kind == 'record-controls':
        refresh = action({'label': '刷新', 'icon': 'refresh'})
        summary = f'<p>{e(b["summary"])}</p>' if b.get('summary') else ''
        body = (f'<div class="record-count"><strong>{e(b["count"])}</strong><small>{e(b["status"])}</small></div>'
                + action(b['filter']) + refresh + summary)
    elif kind == 'playback':
        elapsed, duration = b['elapsed'], b['duration']
        if not 0 <= elapsed <= duration or duration <= 0:
            raise ValueError('Playback cursor must be in the playable duration')
        controls = ''.join(action(item) for item in b['actions'])
        body = (
            note(b["detail"])
            + f'<strong class="playback-distance">{e(b["distance"])}</strong>'
            + f'<span class="mono">{elapsed:.2f} / {duration:.2f} s</span>'
            + f'<div class="playback-observation mono">{e(b["position"])}<br>{e(b["stamp"])}</div>'
            + f'<div class="playback-scrub" style="--progress:{elapsed / duration:.6%}" aria-hidden="true"></div>'
            + f'<div class="page-actions">{controls}</div>'
            + note(b["hint"])
        )
    elif kind == 'comparison':
        before, after = map(e, b['columns'])
        body = f'<table><thead><tr><th scope="col">参数</th><th scope="col">{before}</th><th scope="col">{after}</th></tr></thead><tbody>'
        for change in b['items']:
            body += f'<tr><th scope="row">{e(change["label"])}</th><td>{e(change["before"])}</td><td>{e(change["after"])}</td></tr>'
        body += '</tbody></table>'
    elif kind == 'field':
        search = name in ('search', 'city-search', 'keyword')
        if search:
            classes += ' search-field'
        value = e(b.get('value', ''))
        if not value and b.get('placeholder'):
            value = f'<span class="placeholder">{e(b["placeholder"])}</span>'
        if search:
            value = icon('search') + value
        body = f'<label class="page-field"><span>{e(b["label"])}</span><span class="field-value {"mono" if b.get("mono") else ""} {"invalid" if b.get("error") else ""}">{value}<small>{e(b.get("unit", ""))}</small></span></label>'
        if b.get('hint') or b.get('error'):
            body += note(b.get('error') or b['hint'], 'danger' if b.get('error') else 'muted')
        if b.get('engraving'):
            mark = {'radius': radius_engraving, 'city': city_engraving}[b['engraving']]
            body = f'<div class="query-origin"><div>{body}</div>{mark()}</div>'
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
        if b.get('disclosure'):
            choice = e(b['selected'])
            body = (f'<details name="history-condition"><summary>{e(b["title"])}<small>{choice}</small>'
                    + icon('chevron-down') + '</summary>' + body + '</details>')
            title = ''
        if kind == 'segments' and b.get('material') == 'liquid':
            classes += ' glass-segments'
            body = '<div class="segment-control" data-optical="capsule" data-optical-selector="state">' + body + '</div>'
    elif kind == 'readout':
        values = b.get('values', [b.get('value', '')])
        textual = any(any('\u4e00' <= c <= '\u9fff' for c in str(v)) for v in values)
        body = '<div class="instrument-reading ' + ('technical ' if b.get('technical') else '') + ('textual' if textual else '') + '">'
        body += ''.join(f'<div>{e(v)}<sup>{e(b.get("units", [b.get("unit", "")]*len(values))[i])}</sup></div>' for i,v in enumerate(values))
        body += '</div>'
        if name == 'coordinate':
            body += graticule()
        if b.get('scale'):
            maximum, reading = b['scale']['max'], b['scale']['reading']
            if not 0 <= reading <= maximum or maximum <= 0:
                raise ValueError('Scale outside calibrated range')
            body += f'<div class="instrument-scale" style="--reading:{reading / maximum:.6%}"><span>0</span><span>{maximum/2:g}</span><span>{maximum:g} {e(b["unit"])}</span></div>'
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
            if item.get("shape"):
                stamp = f'<span class="entry-stamp">{outline(item["shape"])}<span class="sr-only">{e(item.get("stamp",""))}</span></span>'
            tone = item.get('tone', '')
            sequence = sequence_classes(i, len(b['items'])) if kind == 'journal' else ''
            if sequence and item.get('stamp'):
                sequence += ' sequence-stamped'
            details = ''.join(f'<p data-platform="{e(key)}">{e(value)}</p>' for key,value in item['details'].items()) if item.get('details') else f'<p>{e(item.get("detail", ""))}</p>'
            if b.get('readings'):
                sequence += ' record-reading'
                stamp = ''
                if item.get('details'):
                    details = ''.join(f'<p data-platform="{e(key)}">{e(item["label"])} · {e(line)}</p>'
                                      for key, line in item['details'].items())
                else:
                    detail = ' · '.join(part for part in (item['label'], item.get('detail')) if part)
                    details = f'<p>{e(detail)}</p>'
                title_text = item['stamp']
            else:
                title_text = item['label']
            body += f'<{tag}{target_attrs(item.get("target"))} class="page-entry {e(tone)}{sequence}">{stamp}<div><strong>{e(title_text)}</strong>{details}</div>{value}{icon("chevron-right") if item.get("target") else ""}</{tag}>'
    elif kind == 'timeline':
        for i, item in enumerate(b['items']):
            body += f'<div class="timeline-event {e(item.get("tone", ""))}{sequence_classes(i, len(b["items"]))}"><time>{e(item["time"])}</time><div><strong>{e(item["label"])}</strong><p>{e(item.get("detail", ""))}</p></div></div>'
    elif kind == 'progress':
        for item in b['items']:
            value = item.get('value')
            if value is not None and not 0 <= value <= 100:
                raise ValueError('Download percentage outside 0 to 100')
            bar = f'<div class="download-track" style="--download:{float(value)}%"><span></span></div>' if value is not None else ''
            body += f'<div class="download-item"><div class="download-heading"><strong>{e(item["label"])}</strong><span>{e(item["status"])}</span></div>{bar}{note(item.get("detail", ""))}<div class="page-actions">'+''.join(action(x) for x in item.get('actions', []))+'</div></div>'
    elif kind == 'route':
        for i,item in enumerate(b['items']):
            body += f'<a{target_attrs(item.get("target", "route-detail"))} class="route-option {"selected" if i == 0 else ""}"><div><span>方案 {i+1:02}</span><strong>{e(item["duration"])}</strong><small>{e(item["detail"])}</small></div><div class="route-line">'+''.join(f'<span class="route-badge">{e(x)}</span>' for x in item['legs'])+f'</div><p>{e(item.get("note", ""))}</p></a>'
    elif kind == 'geometry':
        shape = b.get('shape', 'polygon')
        shapes = {
            'point':'<circle cx="160" cy="90" r="7"/>',
            'circle':'<circle cx="160" cy="90" r="61"/>',
            'cluster':'<circle cx="95" cy="75" r="22"/><circle cx="220" cy="105" r="30"/>',
            'heat':'<circle cx="130" cy="100" r="65" opacity=".2"/><circle cx="160" cy="90" r="42" opacity=".4"/>',
        }
        vertices = {
            'polygon': [(62,135),(90,43),(210,35),(268,127),(180,155)],
            'line': [(40,130),(105,60),(180,110),(270,45)],
            'circle': [(160,90),(221,90)],
        }
        if shape in ('polygon', 'line'):
            points = ' '.join(f'{x},{y}' for x,y in vertices[shape])
            shapes[shape] = f'<polyline points="{points}" fill="none"/>' if shape == 'line' else f'<polygon points="{points}"/>'
        if shape not in shapes:
            raise ValueError('Unknown geometry: '+shape)
        anchors = ''.join(f'<circle class="shape-anchor" cx="{x}" cy="{y}" r="4"/>' for x,y in vertices.get(shape, []))
        body = f'<div class="geometry-preview"><svg viewBox="0 0 320 180" role="img" aria-label="{e(b.get("caption", "对象轮廓示意"))}">{shapes[shape]}{anchors}</svg><span>{e(b.get("caption", "对象轮廓示意"))}</span></div>'
    elif kind == 'pagination':
        body = f'<div class="page-pagination"><span>上一页</span><span>{e(b.get("value", "1 / 8"))}</span><span>下一页</span></div>'
    elif kind == 'empty':
        body = f'<div class="page-empty">{icon(b.get("icon", "compass"))}<h3>{e(b["text"])}</h3>{note(b.get("detail", ""))}'+''.join(action(x) for x in b.get('actions', []))+'</div>'
    else:
        raise ValueError('Unknown block type: '+kind)
    return f'<section class="{classes.strip()}"{attrs}>{title}{body}</section>'


def blocks(items):
    return ''.join(block(x) for x in items)


def radius_engraving():
    ticks = ''.join(f'<path transform="rotate({angle})" d="M38 0H{43 if angle % 90 == 0 else 40}"/>' for angle in range(0, 360, 10))
    return (f'<svg viewBox="-48 -48 96 96" aria-hidden="true" fill="none" stroke="currentColor">'
            '<g opacity=".38"><circle r="12"/><circle r="24"/></g>'
            f'<g opacity=".7"><circle r="36"/>{ticks}</g>'
            '<g transform="rotate(-30)"><path d="M0 0H36"/><circle r="2.5" fill="currentColor"/>'
            '<circle cx="36" r="2" fill="currentColor"/></g></svg>')


def city_engraving():
    return """<svg viewBox="-50 -41 100 82" aria-hidden="true" fill="none" stroke="currentColor" stroke-linejoin="round">
          <path d="M0 -23 48 1 0 25 -48 1Z M-48 5 0 29 48 5 M-24 -11 24 13 M-24 13 24 -11" opacity=".45"/>
          <g opacity=".82"><path d="M-36 -13 -22 -20 -8 -13V0L-22 7 -36 0Z M-36 -13 -22 -6 -8 -13 M-22 -6V7"/>
          <path d="M-14 3 0 -4 14 3V11L0 18 -14 11Z M-14 3 0 10 14 3 M0 10V18"/>
          <path d="M8 -19 22 -26 36 -19V0L22 7 8 0Z M8 -19 22 -12 36 -19 M22 -12V7"/></g>
          <path d="M0 -32V-13"/><circle cy="-32" r="3.5" fill="currentColor"/><circle cy="-32" r="7" opacity=".47"/></svg>"""


def coordinate_query(items):
    origin, pair, *rest = items
    if origin['id'] == 'city':
        source = block(origin)
        motif = city_engraving()
    else:
        choice = origin['items'][0]
        source = (f'<div class="coordinate-origin" data-block="system">{e(choice["label"])}'
                  f'<a class="page-action secondary mono"{target_attrs(choice["target"])}>'
                  f'{e(choice["value"])}{icon("chevron-down")}</a></div>')
        motif = graticule()
    return ('<div class="coordinate-query jade"><div class="query-origin">'
            + source + motif + '</div>' + block(pair) + '</div>' + blocks(rest))


def page_content(page, items):
    if page['id'] in ('geocoding', 'reverse-geocoding', 'coordinate-conversion'):
        return coordinate_query(items)
    return blocks(items)


def dock(active):
    return '<nav class="page-dock" data-optical="capsule" data-optical-selector="navigate" aria-label="页面底栏">'+''.join(f'<a{target_attrs(key)} class="{"active" if active == key else ""}"'+(' aria-current="page"' if active == key else '')+f'><span class="optical-ink">{icon(symbol)}<span>{label}</span></span></a>' for key,symbol,label in [('map','map','地图'),('tools','sliders-horizontal','工具'),('history','history','历史'),('settings','settings','设置')])+'</nav>'


def graticule():
    """A coordinate reference motif, deliberately without simulated measurements."""
    return """<svg class="graticule" viewBox="0 0 120 120" fill="none" stroke="currentColor" aria-hidden="true">
      <g transform="rotate(-24 60 60)">
        <circle cx="60" cy="60" r="44"/><circle cx="60" cy="60" r="50" stroke-dasharray="1 4.236"/>
        <ellipse cx="60" cy="60" rx="21" ry="44"/><ellipse cx="60" cy="60" rx="44" ry="13"/>
        <path d="M5 60h110M60 5v110M22 38q38 16 76 0M22 82q38-16 76 0"/>
        <path d="M64 11a50 50 0 0 1 46 49" stroke-width="2"/><circle cx="81" cy="60" r="3" fill="currentColor"/>
      </g></svg>"""


def directory(page):
    groups = page['blocks'][0]['groups']
    entries = [entry for group in groups for entry in group['items']]
    layout = Path(__file__).with_name('tools.html').read_text()
    markup = layout.format(
        title=e(page['displayTitle']), intro=e(page['intro']),
        groups={g['id']: e(g['label']) for g in groups},
        labels={x['target']: e(x['label']) for x in entries},
        hints={x['target']: e(x['hint']) for x in entries},
        links={x['target']: target_attrs(x['target']) for x in entries})
    if len(entries) != markup.count('data-tool=') or any(markup.count(target_attrs(x['target'])) != 1 for x in entries):
        raise ValueError('Each tools destination needs exactly one link')
    return markup


def commands(page):
    return ''.join(action(x) for x in page.get('actions', []))


def header(page, pages):
    if page.get('parent'):
        parent = pages[page['parent']]
        back = f'<a{target_attrs(parent["id"])} data-context-back class="page-back">{icon("chevron-right")}<span>{e(parent["title"])}</span></a>'
    else:
        name = {'history': 'LOGBOOK', 'settings': 'SETTINGS'}[page['id']]
        back = f'<p class="eyebrow">PUNTIVIA <span>/ {name}</span></p>'
    return f'<div class="page-toolbar">{back}<div data-header-actions>{commands(page)}</div></div>'


def heading(page):
    intro = note(page["intro"]) if page.get("intro") else ''
    return f'<header class="page-heading"><h2>{e(page.get("displayTitle", page["title"]))}</h2>{intro}</header>'


def overlay(page, pages, content):
    parent = pages[page['parent']]
    surface = page['layout'] + '-surface'
    # A short, inert excerpt gives context without registering hidden optical controls.
    backdrop = page_content(parent, parent['blocks'][:3]).replace('data-optical=', 'data-static-material=')
    context = f'<div class="scene-underlay" aria-hidden="true" inert>{heading(parent)}{backdrop}</div>'
    return (context + '<div class="scene-scrim"></div>'
            f'<div class="{surface}"><span class="sheet-handle"></span>'
            f'<div class="sheet-title"><h2>{e(page["title"])}</h2></div>'
            f'<div class="active-content">{content}</div>'
            f'<div class="sheet-actions" data-header-actions>{commands(page)}</div></div>')


def screen(page, pages):
    layout = page['layout']
    content = directory(page) if page['id'] == 'tools' else page_content(page, page['blocks'])
    phone = '<div class="screen-status"><span>14:32</span><span aria-hidden="true">'+icon('signal')+icon('wifi')+icon('battery-full')+'</span></div>'
    if layout in ('sheet', 'dialog'):
        phone += overlay(page, pages, content)
    elif layout == 'map':
        plane_label = 'SDK 底图与路线区域' if page['id'] == 'map-route' else 'SDK 底图区域'
        marker = ''
        if page['id'] in ('map', 'map-expanded'):
            marker = '<div class="map-reticle"><span></span></div>'
        elif page['id'] in ('map-selected', 'map-history'):
            symbol = 'map-pin' if page['id'] == 'map-selected' else 'history'
            marker = f'<div class="map-marker">{icon(symbol)}</div>'
        phone += f'<div class="map-plane"><div class="map-neutral-label">{plane_label}</div>{marker}</div>'
        if page['id'] == 'map-draw':
            phone += '<div class="map-edit-space" aria-hidden="true"></div>'
        else:
            phone += '<div class="map-toolbar">'
            phone += f'<a{target_attrs("search")} class="map-search-bar" data-optical="capsule">'+icon('search')+'<span>搜索地点或地址</span></a>'
            phone += f'<a{target_attrs("map-settings")} class="map-options" data-optical="capsule" aria-label="地图配置">{icon("layers-2")}</a>'
            phone += '<button type="button" class="map-north" data-requires-map data-optical="capsule" data-visual-action aria-label="恢复朝北">'+icon('compass')+'</button></div>'
            phone += '<div class="map-tool-rail" data-requires-map data-optical="capsule"><button type="button" data-visual-action aria-label="放大地图">'+icon('plus')+'</button><button type="button" data-visual-action aria-label="缩小地图">'+icon('minus')+'</button></div>'
        phone += '<div class="map-top-action"><button type="button" data-optical="capsule" data-visual-action aria-label="回到设备位置">'+icon('locate-fixed')+'</button></div>'
        phone += '<div class="map-attribution"><span>比例尺位置</span><span>SDK 归属标识位置</span></div>'
        # Limit the sticky dock to the reading area, even in a short browser window.
        phone += f'<div class="map-content"><div class="map-reading-surface jade"><div class="active-content">{content}</div></div>' + dock('map') + '</div>'
    elif page['id'] == 'tools':
        phone += f'<div class="active-content">{content}</div>' + dock('tools')
    else:
        phone += header(page, pages) + f'<div class="screen-page-content">{heading(page)}<div class="active-content">{content}</div></div>'
        if page.get('tab'):
            phone += dock(page['tab'])
    dock_class = ' has-dock' if page.get('tab') or layout == 'map' else ''
    return (f'<div class="screen layout-{e(layout)}{dock_class}" data-optical-root data-appearance="dark" '
            f'data-device="ios" data-group="{e(page["group"])}" data-page="{e(page["id"])}">{phone}</div>')
