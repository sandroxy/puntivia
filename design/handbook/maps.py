"""Static examples of Inspector overlays. Positions and the street diagram are illustrative."""
import recordings
from primitives import journey_badges, action, e, icon, target_attrs


def scene(key, content, dock):
    edit = ' editing' if key == 'map-draw' else ''
    return (f'<div class="map-scene{edit}">'
            '<div class="map-content"><div class="map-reading-surface jade">'
            f'<div class="active-content">{content}</div></div>'
            '<div class="map-credit"><span>20 米</span><span>百度地图</span></div>'
            f'{dock}</div></div>')


def dial(heading):
    ticks = []
    for k in range(1, 36):
        end, weight = (72.5, 1.65) if k % 9 == 0 else (70.5, 1.25) if k % 3 == 0 else (67, .86)
        ticks.append(f'<path transform="rotate({k*10})" stroke-width="{weight}" d="M0 -63V-{end}"/>')
    frame = ('<div class="dial-rim"></div><svg class="dial-marks" viewBox="-86 -86 172 172">'
             '<g fill="none" stroke="currentColor" stroke-linecap="round">' + ''.join(ticks) +
             '<path class="pole-n" d="M-34.41 -67.54 A75.8 75.8 0 0 1 34.41 -67.54"/>'
             '<path class="pole-s" d="M34.41 67.54 A75.8 75.8 0 0 1 -34.41 67.54"/></g>'
             '<text y="-64" text-anchor="middle">N</text></svg>')
    if heading is not None:
        frame += (f'<div class="dial-direction" style="transform:rotate({heading}deg)">'
                  '<i></i><svg viewBox="0 0 172 172"><path d="M86 4l5.5 10h-11Z"/>'
                  '<path d="M63.23 31.03a59.5 59.5 0 0 1 45.54 0" fill="none"/></svg></div>')
    return frame


def marker(b):
    face = b.get('dial')
    if not face:
        return ''
    centre = ' edge' if b.get('edge') else ''
    html = f'<div class="device-mark{centre}"><div class="accuracy-circle" style="width:{b.get("circle",90)}px"></div>'
    if face == 'tilt':
        html += f'<span class="compact-bearing" style="transform:rotate({b["heading"]}deg)"></span>'
    else:
        html += dial(b.get('heading'))
        if face == 'live':
            html += '<div class="fix-wave"></div>'
    return html + '<span class="device-dot"></span></div>'


def map_symbol(starred, selected):
    if starred:
        # Match InspectorGeometryRenderer's 12 / 5.5 radii and centered anchor.
        path = 'M15 3 18.23 10.55 26.41 11.29 20.23 16.70 22.05 24.71 15 20.5 7.95 24.71 9.77 16.70 3.59 11.29 11.77 10.55Z'
        fill, edge, weight = ('#ffc91f','#d17a08',1.8) if selected else ('#ffb814','#fff',1.3)
        return (f'<svg class="star-symbol" viewBox="0 0 30 30" aria-hidden="true">'
                f'<path fill="{fill}" stroke="{edge}" stroke-width="{weight}" stroke-linejoin="round" d="{path}"/></svg>')
    return ('<svg class="point-symbol" viewBox="0 0 26 36" aria-hidden="true">'
            '<path d="M13 34C13 34 22 22 22 15A9 9 0 1 0 4 15C4 22 13 34 13 34Z" '
            'fill="#a6382c" stroke="#fff" stroke-width="1.3"/><circle cx="13" cy="15" r="3" fill="#fff"/></svg>')


def artwork(b, draft):
    shape = b.get('shape')
    if not shape or shape == 'point':
        return ''
    count = b.get('count', 5)
    coords = [(48,132),(83,43),(227,36),(253,130),(167,165)]
    if shape == 'line':
        coords = [(28,124),(90,53),(166,136),(258,48)]
    if count == 6:
        coords.insert(2, (151,16))
    if b.get('invalid'):
        coords[2], coords[3] = coords[3], coords[2]
    if shape == 'circle':
        coords = [(144,100)]
    coords = coords[:count]
    data = ' '.join(f'{x},{y}' for x,y in coords)
    tag = 'polygon' if not draft and shape == 'polygon' and count >= 3 else 'polyline'
    body = f'<{tag} points="{data}"/>' if count >= 2 else ''
    if shape == 'circle' and count and b.get('meters', not draft):
        body = '<circle cx="144" cy="100" r="72"/>'
    if draft:
        closed = shape == 'polygon' and count >= 3
        if closed:
            body += f'<path class="closing-edge" d="M{coords[-1][0]} {coords[-1][1]}L{coords[0][0]} {coords[0][1]}"/>'
        if 'slot' in b:
            slot = b['slot']
            neighbors = ([coords[slot-1]] if slot else []) + [coords[slot % count]]
            for x, y in neighbors:
                body += f'<path class="draft-guide" d="M144 100L{x} {y}"/>'
        if shape != 'circle':
            for n, (x,y) in enumerate(coords, 1):
                mark = ' class="active-vertex"' if n == b.get('move') else ''
                body += f'<g{mark} transform="translate({x} {y})"><circle r="11"/><text y="4">{n}</text></g>'
    return f'<svg class="drawing-outline" viewBox="0 0 288 200">{body}</svg>'


def display(b, draft=False):
    if b.get('blank'):
        return '<div class="map-display blank"><strong>地图待启用</strong></div>'
    # No tiles, real traces or provider credentials are embedded in the book.
    layer = ('<div class="map-display"><div class="map-plane" aria-hidden="true">'
             '<div class="map-streets"><i></i><span>湖滨路</span><span>平海路</span></div>')
    if not draft:
        layer += marker(b)
        if b['mode'] in ('place','point','history'):
            if b.get('range') and not b.get('hidden'):
                layer += '<div class="reference-circle"></div>'
            if b.get('other'):
                layer += f'<div class="reference-circle other">{map_symbol(True,False)}</div>'
            layer += '<div class="pin-mark">' + map_symbol(b.get('saved'), True) + '</div>'
        if b['mode'] == 'route':
            layer += ('<svg class="route-guide" viewBox="0 0 288 200">'
                      '<path d="M16 150L90 137L84 60L215 42L233 13"/><circle cx="16" cy="150" r="5"/>'
                      '<circle cx="233" cy="13" r="5"/></svg>')
    layer += artwork(b,draft) + ('<div class="aim"></div>' if draft else '') + '</div>'
    if draft:
        undo = b['shape'] != 'point'
        ready = (b['count'] >= {'point':0,'line':2,'polygon':3,'circle':1}[b['shape']]
                 and 'slot' not in b and (b['shape'] != 'circle' or b.get('meters')))
        cancel = dict(label='取消', target='objects')
        if 'slot' in b:
            state = 'line' if b['shape'] == 'line' else {2:'open',6:'inserted'}.get(b['count'],'default')
            cancel.update(target='map-draw',state=state)
        layer += '<div class="drawing-toolbar">' + action(cancel)
        if undo:
            layer += action({'label':'撤销','icon':'pv-undo','disabled':not b.get('undo') or 'slot' in b})
        layer += action({'label':'完成','style':'primary','disabled':not ready}) + '</div>'
        if b.get('invalid'):
            layer += '<p class="map-error">这些顶点无法形成有效图形，请调整重复、共线或交叉的边界。</p>'
    else:
        layer += (f'<div class="map-toolbar"><a class="search-map"{target_attrs("search")} aria-label="搜索地点或地址">'
                  f'{icon("pv-input-search")}<span>搜索地点或地址</span></a>'
                  f'<a{target_attrs("map-settings")} aria-label="地图配置">{icon("pv-layer")}</a>'
                  f'<button type="button" aria-label="恢复朝北" class="map-north"><small>N</small>{icon("pv-north")}</button></div>'
                  f'<div class="zoom-map"><button type="button" aria-label="放大">{icon("plus")}</button>'
                  f'<button type="button" aria-label="缩小">{icon("minus")}</button></div>')
    if not draft and b.get('recording'):
        layer += recordings.shortcut(b['recording'])
    picked = b.get('mode') in ('place','point','history','shape')
    text = '结束选点' if b.get('old') else '回到设备位置'
    layer += (f'<a class="recenter"{target_attrs("map")} aria-label="{text}">'
              f'{icon("pv-pin" if b.get("old") else "pv-target")}{text if picked else ""}</a></div>')
    return layer


def actions(*items):
    return '<div class="page-actions">' + ''.join(action(x) for x in items) + '</div>'


def facts(title, rows, kind=''):
    heading = f'<h3>{e(title)}</h3>' if title else ''
    return (f'<section class="map-facts {kind}">{heading}' +
            ''.join(f'<div><span>{e(key)}</span><strong class="{"absent" if value in ("未提供","暂不可用","未判定") else ""}">{e(value)}</strong></div>'
                    for key, value in rows) + '</section>')


def address(b):
    if 'street' not in b:
        return ''
    status = b.get('status')
    target = target_attrs('address-details') if not status else ''
    label = e(status) if status else f'{e(b["region"])}<wbr>{e(b["street"])}'
    return (f'<a class="map-address"{target}><span class="micro-heading">地址详情'
            f'{icon("pv-refresh" if status else "pv-arrow-right")}</span><strong>{label}</strong></a>')


def coordinates(b):
    if 'coordinate' not in b:
        return ''
    axes = ''.join(f'<div><small>{label}</small><strong>{e(v)}°</strong></div>'
                   for label,v in zip(['经度','纬度'],b['coordinate']))
    return (f'<div class="map-coordinates"><div class="micro-heading">经纬度 <span>—</span> {e(b.get("system", "GCJ-02"))}</div>'
            f'<div class="map-axes"><div>{axes}</div>' + action(dict(label='复制坐标',icon='pv-copy',iconOnly=True)) + '</div></div>')


def observation(b):
    rows = [('室内外','室内' if b.get('floor') else '室外')]
    if b.get('floor'):
        rows.append(('楼层',b['floor']))
    rows += [('设备朝向', str(b['heading']) + '°' if b.get('heading') is not None else '暂不可用'),
             ('行进方向','未提供'),('移动速度','0.8 m/s'),('海拔','12.4 m')]
    html = facts('现场观测', rows)
    source = ''.join(f'<div data-platform="{platform}"><span>定位来源</span><strong>{value}</strong></div>'
                     for platform,value in [('ios','iOS 系统定位'),('android','网络定位')])
    html = html.replace('</h3>', '</h3>' + source)
    times = facts('采样与接收',[('采样时间',b.get('sampled') or '未提供'),('接收时间',b['received'])],'map-times')
    return html + times + (f'<small class="time-hint">{e(b["interval"])}</small>' if b.get('interval') else '')


def card(b, include_display=True):
    mode, expanded = b['mode'], b.get('expanded')
    label = {'place':'所选地点','device':'连续定位','permission':'定位状态','route':'路线规划','history':'历史位置'}.get(mode)
    obj = mode in ('shape','point')
    if obj:
        label = '已星标' if b.get('saved') else '绘制对象'
    symbol = 'pv-pulse' if mode in ('device','permission') else 'pv-map' if mode == 'route' else 'pv-pin'
    html = (display(b) if include_display else "") + '<div class="card-caption">' + icon(symbol) + label
    if b.get('retry'):
        html += action(dict(label='重试',icon='pv-refresh',iconOnly=True))
    if b.get('coordinate') or obj or mode == 'route':
        dest = ('map' if expanded else 'map-expanded') if mode == 'device' else None
        attr = target_attrs(dest) if dest else ' href="#page/' + {'route':'map-route','history':'map-history','place':'map-selected'}.get(mode,'map-shape') + '" data-fold-card'
        if not dest and not expanded:
            target = 'map-selected' if mode == 'place' else 'map-route'
            attr = target_attrs(target)
        elif not dest:
            attr += ' aria-expanded="' + str(bool(expanded)).lower() + '"'
        html += f'<a{attr}>{"收起" if expanded else "详情"}{icon("pv-down" if expanded else "pv-up")}</a>'
    html += f'</div><div class="map-title"><div><strong>{e(b["name"])}</strong>'
    dot = f'<i class="{b.get("dial","")}"></i>' if mode in ('device','permission') else ''
    html += f'<small>{dot}{e(b["detail"])}</small></div>'
    if 'accuracy' in b:
        html += f'<div class="accuracy"><strong>{e(b["accuracy"])}<em> m</em></strong><small>水平精度</small></div>'
    html += '</div>'
    if b.get('cta'):
        html += actions(dict(label=b['cta'],style='primary',target='access'))
    if mode == 'route':
        html += actions(dict(label='移除地图上的路线',target='map'))
    if not expanded:
        return html
    html += '<div class="map-details">'
    nearby = dict(label='搜索周边',target='search')
    star = dict(label='取消星标' if b.get('saved') else '加星标',icon='pv-star')
    if mode == 'device':
        html += address(b) + coordinates(b) + observation(b) + actions(nearby,star)
    elif mode == 'history':
        html += coordinates(b) + facts('记录信息',[('采样时间','14:32:07.418'),('接收时间','14:32:07.602')])
        html += actions(dict(label='路线规划',target='routes',style='primary'),nearby,star)
        technical = [('原始记录坐标',b['original'])] if b.get('original') else []
        html += facts('技术详情',technical+[('原始处理原因','accepted'),('记录标识','1042')],'technical')
    elif mode in ('place','point'):
        buttons = [dict(label='路线规划',style='primary',target='routes'),nearby]
        html += address(b) + actions(*buttons, *([] if obj else [star])) + coordinates(b)
        caption = '参考范围' + ('<small>地图标注中已隐藏</small>' if b.get('hidden') else '')
        html += f'<div class="range-settings"><span>{caption}</span>'
        if b.get('range'):
            html += action(dict(label='100 m',target='map-radius'))
        html += (f'<a{target_attrs("map-radius")} aria-label="参考半径"><span class="page-switch {"on" if b.get("range") else ""}"></span></a></div>')
        if b.get('reference'):
            html += facts('距离参考位置',[('参考位置时间',b['reference']),('参考位置精度',b['accuracyHint'])])
    elif mode == 'shape':
        html += facts('',[('长度',b['length'])] if b.get('length') else [('面积',b['area'])])
        if b.get('area'):
            html += f'<a class="region-test"{target_attrs("geometry")}>区域运算{icon("pv-chevron")}</a>'
    elif mode == 'route':
        html += journey_badges(b) + '<ol class="route-steps">' + ''.join(f'<li>{e(step)}</li>' for step in b['legs']) + '</ol>'
    if obj:
        state = b.get('shape','point')
        html += actions(star,dict(label='编辑',target='map-draw',state='default' if state=='polygon' else state),
                        dict(label='删除',style='danger',target='object-delete'))
    return html + '</div>'


def drawing(b):
    kind, count = b['shape'], b['count']
    name = {'polygon':'多边形','line':'折线','point':'点标记','circle':'圆形'}[kind]
    value = f'{count} 个点'
    command = '添加顶点'
    if kind == 'point':
        value = '移动地图，将准星对准目标位置。'
    elif kind == 'circle':
        value = '移动地图确定圆心，设置半径后完成。'
        command = '圆心移到这里' if count else '设为圆心'
    elif 'move' in b:
        value = f'调整第 {b["move"]} 个顶点<br>移动地图，将准星对准目标位置。'
        command = '调整到这里'
    elif 'slot' in b:
        n = b['slot']
        value = (f'在 {n} 和 {n%count+1} 之间插入' if n else '在第一个点前插入') + '<br>移动地图，对准新顶点'
        command = '在此插入'
    html = display(b, True) + f'<div class="draft-title"><strong>{name} 1</strong>' + action(dict(label='修改名称',target='object-rename',icon='pv-edit',iconOnly=True)) + '</div>'
    html += f'<small class="draft-description">{value}</small>'
    if kind == 'point':
        return html
    html += actions(dict(label=command,icon='pv-target'))
    if kind == 'circle' or count:
        target = 'drawing-radius' if kind=='circle' else 'drawing-vertices'
        label = '半径（米）' + (' · 100' if b.get('meters') else '') if kind=='circle' else f'顶点 · {count}'
        attrs = target_attrs(target) if 'slot' not in b else ' aria-disabled="true"'
        state = 'line' if kind == 'line' else 'single' if count == 1 else 'open' if count == 2 else 'six' if count == 6 else ''
        extra = f' data-open-state="{state}"' if target == 'drawing-vertices' and state else ''
        html += f'<a class="edit-disclosure"{attrs}{extra}>{label}{icon("pv-down")}</a>'
    return html
