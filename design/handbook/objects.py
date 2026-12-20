"""Drawing and saved-object rows share the same three independent accessory targets."""
from primitives import action, e, icon, target_attrs


def outline(shape):
    # These glyphs identify tools, without implying a surveyed map or scale.
    paths = {
        'point': '<circle cx="22" cy="22" r="4" fill="currentColor"/><path d="M22 3v10m0 18v10M3 22h10m18 0h10"/>',
        'circle': '<circle cx="22" cy="22" r="16"/><path d="M22 22l11-11"/><circle cx="22" cy="22" r="1.5"/>',
        'line': '<path d="M4 32l10-17 12 10 13-16"/><circle cx="14" cy="15" r="2"/><circle cx="26" cy="25" r="2"/>',
        'polygon': '<path d="M4 27 12 8l19 2 8 21-17 5Z" fill="currentColor" fill-opacity=".08"/><path d="m12 8 10 28 9-26" opacity=".5" stroke-dasharray="2 3"/>',
    }
    return f'<svg class="object-outline" aria-hidden="true" viewBox="0 0 44 44" stroke="currentColor" fill="none" stroke-width="1.25">{paths[shape]}</svg>'


def vertex_targets(b):
    count, closed = len(b['points']), b['closed']
    shape = 'polygon' if closed else 'line'
    if not closed:
        yield shape, count, 'slot', 0, '在第一个点前插入'
    for n in range(1, count+1):
        yield shape, count, 'move', n, f'第 {n} 个顶点'
        if n < count or closed and count >= 3:
            yield shape, count, 'slot', n, f'在 {n} 和 {n % count + 1} 之间插入'


def vertex_state(shape, count, op, n):
    # The authored examples also serve as stable links from the chapters.
    key = f'{shape}-{count}-{op}-{n}'
    return {'polygon-5-move-2': 'move', 'polygon-5-slot-2': 'insert',
            'polygon-5-slot-5': 'closing', 'line-4-slot-0': 'prepend'}.get(key, key)


def draft_variants(b):
    """Resolve the selected vertex and both neighbours from the displayed list."""
    for shape, count, op, n, label in vertex_targets(b):
        draft = {'type':'drawing', 'id':'draft', 'shape':shape, 'count':count, op:n}
        title = '折线' if shape == 'line' else '多边形'
        if count == 6 or count < 3:
            draft['undo'] = True
        display = ('调整' if op == 'move' else '') + label
        yield {'id':vertex_state(shape, count, op, n), 'label':f'{title} · {count} 点 · {display}',
               'replace':{'draft':[draft]}}


def vertices(b):
    html = ''
    for shape, count, op, number, label in vertex_targets(b):
        state = vertex_state(shape, count, op, number)
        attrs = target_attrs('map-draw') + f' data-open-state="{state}"'
        if op == 'slot':
            html += f'<a{attrs} class="slot-link"><span>{icon("plus")}{label}</span></a>'
        else:
            html += (f'<div class="vertex-item"><a{attrs}>{label}<small>{e(b["points"][number-1])}</small></a>'
                     f'<button type="button" aria-label="删除{label}">{icon("pv-trash")}</button></div>')
    return html


def content(b):
    if b['type'] == 'vertices':
        return vertices(b)
    if b['type'] == 'object-menu':
        return ''.join(f'<a{target_attrs(target)}>{icon(name)}{label}</a>'
                       for target, name, label in [('object-rename','pv-edit','修改名称'), ('object-delete','pv-trash','删除对象')])
    html = ''
    for item in b['items']:
        hidden, muted = item.get('hidden'), item.get('layerOff')
        saved, shape = item.get('saved'), item['shape']
        status = '已隐藏 · ' if hidden else '分组已隐藏 · ' if muted else ''
        eye = '随分组显示' if muted and hidden else '单独隐藏' if muted else '在地图上显示' if hidden else '从地图上隐藏'
        state = 'star' if saved and shape == 'point' else 'default' if shape == 'polygon' else shape
        html += (f'<div class="object-item"><a{target_attrs("map-shape")} data-open-state="{state}">'
                 f'{outline(shape)}<span>{e(item["label"])}<small>{status}{e(item["hint"])}</small></span></a>'
                 f'<button class="{"subdued" if muted else ""}" type="button" aria-label="{eye}">'
                 f'{icon("pv-input-eye-off" if hidden else "pv-input-eye")}</button>'
                 f'<button type="button" aria-label="{"取消星标" if saved else "加星标"}">'
                 f'{icon("pv-star-filled" if saved else "pv-star")}</button>'
                 f'<a{target_attrs("object-menu")} data-subject="{e(item["label"])}" aria-label="更多操作">{icon("pv-more")}</a></div>')
    return html
