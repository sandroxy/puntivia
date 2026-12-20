"""Shared escaping, glyphs and link semantics for the offline reference."""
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
    if item.get('state'):
        attrs += f' data-open-state="{e(item["state"])}"'
    if item.get('iconOnly'):
        attrs += f' aria-label="{e(item["label"])}" title="{e(item["label"])}"'
        style += ' icon-only'
    if item.get('disabled'):
        attrs += ' aria-disabled="true"' + (' disabled' if tag == 'button' else '')
    image = icon(item['icon']) if item.get('icon') else ''
    return f'<{tag}{attrs} class="page-action {e(style)}">{image}<span>{e(item["label"])}</span></{tag}>'


def note(text, tone='muted'):
    return f'<p class="page-note {e(tone)}">{e(text)}</p>'


def journey_badges(item):
    if not item.get('badges'):
        return ''
    items = []
    for leg in item['badges']:
        mode = leg['mode']
        image = icon('pv-route-' + mode)
        separator = icon('pv-chevron') if items else ''
        items.append(f'<span>{separator}<span class="route-badge {e(mode)}">{image}{e(leg["title"])}</span></span>')
    return '<div class="route-line">' + ''.join(items) + '</div>'
