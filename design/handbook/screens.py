"""Render small, composable visual primitives for the offline page atlas."""
from __future__ import annotations

from pathlib import Path
import json
from functools import lru_cache

import maps
import objects
import tracks
import background
import recordings
from primitives import journey_badges, e, icon, target_attrs, action, note


def sequence_classes(index, count):
    return ' sequence-item' + (' sequence-first' if index == 0 else '') + (' sequence-last' if index == count - 1 else '')


def row(item):
    label = item['label']
    platform = f' data-platform="{e(item["platform"])}"' if item.get('platform') else ''
    mode = item.get('mode', 'read')
    tag = 'a' if item.get('target') else 'div'
    attrs = (target_attrs(item.get('target')) if tag == 'a' else '') + platform
    if item.get('state'):
        attrs += f' data-open-state="{e(item["state"])}"'
    if item.get('target') == 'offline-city':
        attrs += f' data-subject="{e(label)}"'
    hint = f'<small>{e(item["hint"])}</small>' if item.get('hint') else ''
    if item.get('disabled'):
        attrs += ' aria-disabled="true"'
    if mode == 'switch':
        value = f'<span class="page-switch {"on" if item.get("on") else ""}" role="img" aria-label="{e(label)}：{"开启" if item.get("on") else "关闭"}"></span>'
    else:
        binding = ' data-current-accent' if item.get('valueRole') == 'accent' else ''
        value = f'<span class="row-value {"mono" if item.get("mono") else ""}"{binding}>{e(item.get("value", ""))}</span>'
        if (item.get('target') and not item.get('command')) or mode == 'choice':
            value += icon('pv-up' if item.get('expanded') else 'pv-down' if mode == 'choice' else 'pv-chevron')
    content = f'<{tag}{attrs} class="page-row">{icon(item["icon"]) if item.get("icon") else ""}<span class="row-label">{e(label)}{hint}</span><span class="row-end">{value}</span></{tag}>'
    if item.get('accessory'):
        control = item['accessory']
        remove = control.get('target') == 'offline-remove'
        tag = 'a' if remove else 'button'
        attrs = target_attrs('offline-remove') + f' data-subject="{e(label)}"' if remove else ' type="button"'
        bar = ''
        if 'progress' in item:
            percent = float(item['progress'])
            if not 0 <= percent <= 100:
                raise ValueError('Download percentage outside 0 to 100')
            bar = f'<div class="download-track" style="--download:{percent}%"><span></span></div>'
        return (f'<div class="package-row"><div>{content}{bar}</div>'
                f'<{tag}{attrs} class="{"remove-package" if remove else "package-action"}" '
                f'aria-label="{e(control["label"])} · {e(label)}">{icon(control["icon"])}</{tag}></div>')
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
    if kind == 'session-log':
        return block(dict(type='journal',id=b['id'],title=b['title'],items=background.history(),readings=True))
    if kind == 'activity':
        return background.render(b, attrs)
    if kind == 'recorder':
        return recordings.scene(b['face'], attrs)
    if kind == 'recording-usage':
        return (f'<div class="rec-usage"><small>{e(b["label"])}</small>'
                f'<b>{b["used"]:.2f} / {b["capacity"]} MiB</b>'
                f'<progress value="{b["used"]}" max="{b["capacity"]}" aria-label="{e(b["label"])}"></progress></div>')
    if kind == 'library':
        return recordings.library(b['face'], attrs)
    if kind == 'track':
        return tracks.scene(b['mode'], b['face'], attrs)
    if kind in ('selection-body','track-body'):
        return f'<div{attrs} class="review-sheet">{blocks(b["items"])}</div>'
    if kind.startswith('track-'):
        return tracks.reading(b)
    if kind == 'section':
        return f'<div{attrs}>{title}</div>'
    if kind in ('map-card', 'drawing'):
        body = maps.card(b) if kind == 'map-card' else maps.drawing(b)
    elif kind == 'address':
        region = f'<small>{icon("pv-pin")}{e(b["region"])}</small>' if b.get('region') else ''
        body = region + '<strong>' + e(b['street']) + '</strong>'
    elif kind in ('catalog', 'vertices', 'object-menu'):
        body = objects.content(b)
    elif kind == 'rows':
        body = ''.join(row(x) for x in b['items'])
        if b.get('timeline'):
            body = ''.join(f'<div class="event-row{sequence_classes(i, len(b["items"]))}">{row(x)}</div>' for i,x in enumerate(b['items']))
        if b.get('swap'):
            body = f'<div class="endpoint-pair jade"><div class="endpoint-fields">{body}</div>{action(dict(b["swap"], icon="pv-swap", iconOnly=True))}</div>'
    elif kind == 'coordinate-readings':
        for item in b['items']:
            tag = 'a' if item.get('target') else 'div'
            ink = ' input-value' if item.get('original') else ''
            label = f'<small>{e(item["label"])}</small>' if item.get('label') else ''
            text = e(item['value']).replace(',', ', ') if item.get('mono') else e(item['value'])
            value = f'<span class="{"mono" if item.get("mono") else ""}">{text}</span>'
            copy = action({'label': '复制坐标' if item.get('mono') else '复制地址', 'icon': 'pv-copy', 'iconOnly': True})
            body += (f'<div class="coordinate-reading{ink}"><{tag}{target_attrs(item.get("target"))}>'
                     f'{label}{value}</{tag}>{copy}</div>')
    elif kind == 'record-controls':
        refresh = action({'label': '刷新', 'icon': 'pv-refresh', 'iconOnly': True})
        summary = f'<p>{e(b["summary"])}</p>' if b.get('summary') else ''
        body = (f'<div class="record-count"><strong>{e(b["count"])}</strong><small>{e(b["status"])}</small></div>'
                + action(b['filter']) + refresh + summary)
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
            value = icon('pv-input-search') + value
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
            if item.get('bindAppearance'):
                hint = '<small data-inherited-appearance></small>'
            ink = f'<span class="optical-ink">{e(item["label"])}</span>' if b.get('material') == 'liquid' else f'<span>{e(item["label"])}</span>'
            choice = f' data-choice-accent="{e(item["accent"])}"' if item.get('accent') else ''
            chip = f'<i class="accent-chip" style="--choice-dark:var(--color-accent-{e(item["accent"])}-dark-action);--choice-light:var(--color-accent-{e(item["accent"])}-light-action)" aria-hidden="true"></i>' if item.get('accent') else ''
            items.append(f'<div class="page-choice {"selected" if selected else ""}"{choice}>{control}{chip}{ink}{hint}</div>')
        body = ''.join(items)
        if b.get('disclosure'):
            choice = e(b['selected'])
            opened = ' open' if b.get('expanded') else ''
            body = (f'<details name="history-condition"{opened}><summary>{e(b["title"])}<small>{choice}</small>'
                    + icon('pv-down') + '</summary>' + body + '</details>')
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
        if b.get('detail'):
            body += note(b['detail'])
        if b.get('actions'):
            body += '<div class="page-actions">' + ''.join(action(x) for x in b['actions']) + '</div>'
    elif kind == 'notice':
        symbol = {'danger':'pv-notice-error','success':'pv-notice-success'}.get(b.get('tone'), 'pv-notice-info')
        body = f'<div class="page-notice {e(b.get("tone", "info"))}">{icon(b.get("icon", symbol))}<div><strong>{e(b["text"])}</strong>{note(b["detail"]) if b.get("detail") else ""}</div></div>'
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
                stamp = f'<span class="entry-stamp">{objects.outline(item["shape"])}<span class="sr-only">{e(item.get("stamp",""))}</span></span>'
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
            destination = target_attrs(item.get("target"))
            if item.get("state"):
                destination += f' data-open-state="{e(item["state"])}"'
            body += f'<{tag}{destination} class="page-entry {e(tone)}{sequence}">{stamp}<div><strong>{e(title_text)}</strong>{details}</div>{value}{icon("pv-chevron") if item.get("target") else ""}</{tag}>'
    elif kind == 'timeline':
        for i, item in enumerate(b['items']):
            body += f'<div class="timeline-event {e(item.get("tone", ""))}{sequence_classes(i, len(b["items"]))}"><time>{e(item["time"])}</time><div><strong>{e(item["label"])}</strong><p>{e(item.get("detail", ""))}</p></div></div>'
    elif kind == 'route':
        body = ''.join(route_card(item) for item in b['items'])
    elif kind == 'trip':
        body = journey(b)
    elif kind == 'record-heading':
        body = f'<strong>{e(b["text"])}</strong>' + note(b['detail'])
    elif kind == 'record-position':
        addr = row({'label':b['address']}) if b.get('address') else ''
        copy = action(dict(label='复制坐标', icon='pv-copy', iconOnly=True))
        body = (f'<div class="position-face jade">{addr}<div><div><strong>{e(b["coordinate"])}</strong>'
                f'<small>{e(b["system"])}</small></div>{copy}</div>'
                f'<a{target_attrs("map-history")}>{icon("pv-map")}在地图上查看</a></div>')
    elif kind == 'evidence':
        body = evidence(b)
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
                  f'{e(choice["value"])}{icon("pv-down")}</a></div>')
        motif = graticule()
    return ('<div class="coordinate-query jade"><div class="query-origin">'
            + source + motif + '</div>' + block(pair) + '</div>' + blocks(rest))


def journey(item, link=''):
    title = f'<strong class="route-name">{e(item["title"])}</strong>' if item.get('title') else ''
    return (f'<div class="trip-heading"><strong>{e(item["duration"])}</strong>{link}</div>'
            + journey_badges(item) + title + note(item["detail"]))


def route_card(item):
    state = e(item.get("state", "default"))
    target = f' data-open-state="{state}"'
    label = '所选路线' if item.get('selected') else '在地图上查看'
    surface = ' jade' if item.get('selected') else ''
    return (f'<section class="route-option{surface}"><a{target_attrs("map-route")}{target}>'
            + journey(item, f'<span>{label}</span>') +
            f'</a><a{target_attrs("route-detail")}{target}>行程详情{icon("pv-down")}</a></section>')


@lru_cache(maxsize=1)
def history_fields():
    return json.loads((Path(__file__).parents[1] / 'pages/history-fields.json').read_text())


def evidence(b):
    body = note('显示当时实际使用的值，仅有差异时补充提交值。')
    for name, title in [('profile','当时实际配置'), ('raw','原始字段'), ('extras','临时附加字段')]:
        if name == 'extras' and not b.get('extras'):
            continue
        if name == 'profile' and b.get('missing'):
            body += note('未记录')
            continue
        opened = ' open' if name == b.get('opened') else ''
        body += (f'<details{opened}><summary>{title}{icon("pv-down")}</summary>'
                 + blocks(history_fields()[name]) + '</details>')
    return body


def page_content(page, items):
    if page['id'] in ('geocoding', 'reverse-geocoding', 'coordinate-conversion'):
        return coordinate_query(items)
    return blocks(items)


def dock(active):
    return '<nav class="page-dock" data-optical="capsule" data-optical-selector="navigate" aria-label="页面底栏">'+''.join(f'<a{target_attrs(key)} draggable="false" class="{"active" if active == key else ""}"'+(' aria-current="page"' if active == key else '')+f'><span class="optical-ink">{icon(symbol)}<span>{label}</span></span></a>' for key,symbol,label in [('map','pv-map','地图'),('tools','pv-tools','工具'),('history','pv-history','历史'),('settings','pv-settings','设置')])+'</nav>'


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
        watch=recordings.shortcut('watch'), paired=recordings.shortcut('paired'),
        live=recordings.shortcut('live'), paused=recordings.shortcut('paused'),
        groups={g['id']: e(g['label']) for g in groups},
        labels={x['target']: e(x['label']) for x in entries},
        hints={x['target']: e(x['hint']) for x in entries},
        links={x['target']: target_attrs(x['target']) for x in entries})
    directory_links = markup.split('<div class="tool-content">',1)[-1]
    if len(entries) != directory_links.count('data-tool=') or any(
            directory_links.count(target_attrs(x['target'])) != 1 for x in entries):
        raise ValueError('Each tools destination needs exactly one link')
    return markup


def commands(page):
    return ''.join(action(x) for x in page.get('actions', []))


def header(page, pages):
    parent = pages.get(page['parent'])
    title = e(page.get('displayTitle', page['title']))
    if parent:
        name = e(parent.get('navTitle', parent['title']))
        left = (f'<a{target_attrs(parent["id"])} data-context-back aria-label="返回{name}" class="page-back">'
                f'{icon("pv-back")}</a>')
        line = f'<span data-parent-name>{name}</span>'
    else:
        left = ''
        line = '<span class="eyebrow">PUNTIVIA / ' + {'history':'LOGBOOK', 'settings':'SETTINGS'}[page['id']] + '</span>'
    return (f'<header class="page-toolbar">{left}<div class="page-heading">{line}<h2>{title}</h2></div>'
            f'<div data-header-actions>{commands(page)}</div></header>')


def overlay(page, pages, content):
    parent = pages[page['parent']]
    if parent['group'] in ('tracks','recordings') and parent['layout'] != 'journal':
        while parent['layout'] == 'sheet':
            parent = pages[parent['parent']]
        if parent['id'] == 'recording':
            face = {'recording-finish':'live', 'recording-notices':'failed', 'recording-delete':'archive',
                    'recording-scope':'default', 'recording-retry':'delivery-failed',
                    'recording-intervals':'background-saved'}.get(page['id'], 'saved')
            backdrop = recordings.scene(face, ' data-block="body"')
        else:
            backdrop = block(parent['blocks'][0])
    elif parent['id'] == 'tools':
        backdrop = directory(parent)
    elif parent['layout'] == 'map':
        backdrop = maps.scene(parent['id'], block(parent['blocks'][0]), '')
    else:
        backdrop = (f'<div class="parent-caption">{e(parent.get("displayTitle", parent["title"]))}</div>'
                    + page_content(parent, parent['blocks'][:3]))
    backdrop = backdrop.replace('data-optical=', 'data-static-material=')
    context = f'<div class="scene-underlay" aria-hidden="true" inert>{backdrop}</div>'
    surface = page['layout'] + '-surface'
    back = ''
    if page['id'] == 'background-reports' or (page['group'] == 'tracks' and pages[page['parent']]['layout'] == 'sheet'):
        back = f'<a{target_attrs(page["parent"])} data-context-back aria-label="返回">{icon("pv-back")}</a>'
    return (context + '<div class="scene-scrim"></div>'
            f'<div class="{surface}"><span class="sheet-handle"></span>'
            f'<div class="sheet-title">{back}<h2>{e(page.get("displayTitle", page["title"]))}</h2></div>'
            f'<div class="active-content">{content}</div>'
            f'<div class="sheet-actions" data-header-actions>{commands(page)}</div></div>')


def screen(page, pages):
    layout = page['layout']
    content = directory(page) if page['id'] == 'tools' else page_content(page, page['blocks'])
    phone = '<div class="screen-status"><span>14:32</span><span aria-hidden="true">'+icon('signal')+icon('wifi')+icon('battery-full')+'</span></div>'
    if layout in ('sheet', 'dialog'):
        phone += overlay(page, pages, content)
    elif layout == 'map':
        phone += maps.scene(page['id'], content, dock('map'))
    elif layout == 'review':
        phone += f'<div class="active-content">{content}</div>'
    elif page['id'] == 'tools':
        phone += f'<div class="active-content">{content}</div>' + dock('tools')
    else:
        phone += header(page, pages) + f'<div class="screen-page-content"><div class="active-content">{content}</div></div>'
        if page.get('tab'):
            phone += dock(page['tab'])
    dock_class = ' has-dock' if page.get('tab') or layout == 'map' else ''
    return (f'<div class="screen layout-{e(layout)}{dock_class}" data-optical-root data-appearance="dark" '
            f'data-device="ios" data-group="{e(page["group"])}" data-page="{e(page["id"])}">{phone}</div>')
