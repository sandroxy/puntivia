"""Build the independent Tools composition without mutating the handbook."""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
import re
from html import escape
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = HERE.parents[1]
DESIGN = HERE.parent
OUTPUT = REPO / '.build/design-study'


def data_url(path: Path, mime: str) -> str:
    return 'data:' + mime + ';base64,' + base64.b64encode(path.read_bytes()).decode()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check', action='store_true')
    parser.add_argument('--handbook-url', default='../design-handbook/index.html')
    parser.add_argument('--review-images', type=Path, nargs=3, metavar=('ORIGINAL', 'BASELINE', 'CANDIDATE'))
    args = parser.parse_args()
    source = (HERE / 'tools.html').read_text()
    page = json.loads((DESIGN / 'pages/tools.json').read_text())[0]
    expected = {item['target'] for group in page['blocks'][0]['groups'] for item in group['items']}
    actual = re.findall(r'data-tool="([a-z-]+)"', source)
    if len(actual) != len(expected) or set(actual) != expected:
        raise ValueError('Tool navigation differs from the functional menu: ' + repr(actual))
    page_ids = {p['id'] for path in (DESIGN / 'pages').glob('*.json') if path.name not in ('samples.json', 'source-contract.json') for p in json.loads(path.read_text())}
    for target in re.findall(r'\{\{HANDBOOK\}\}#page/([a-z-]+)', source):
        if target not in page_ids:
            raise ValueError('Unknown handbook destination: ' + target)
    if not all((REPO / path).is_file() for path in page['sources']):
        raise ValueError('Native menu source is missing')

    shared = DESIGN / 'handbook'
    sampler = REPO / '.build/design-handbook-webdeps/node_modules/html2canvas-pro'
    fonts = REPO / 'native/ios/Sources/PuntiviaInspector/Resources/Type'
    chinese_font = DESIGN / 'assets/fonts/NotoSerifSC-headings.woff2'
    recipe = DESIGN / 'tokens/glass-optics.json'
    scripts = [shared / name for name in ('glass-optics.js', 'glass-backdrop.js', 'glass-surfaces.js')]
    dependencies = [HERE / 'tools.html', HERE / 'tools.css', HERE / 'compare.html', HERE / 'build.py', shared / 'materials.css', recipe, *scripts, chinese_font, fonts / 'InstrumentSerif-Regular.ttf', sampler / 'dist/html2canvas-pro.min.js', DESIGN / 'pages/tools.json', *(REPO / p for p in page['sources'])]
    icon_names = set(re.findall(r'\[icon:([a-z0-9-]+)\]', source))
    dependencies.extend(DESIGN / 'assets/icons' / (name + '.svg') for name in sorted(icon_names))
    digest = hashlib.sha256(b''.join(p.read_bytes() for p in dependencies)).hexdigest()
    if args.review_images and not all(path.is_file() for path in args.review_images):
        raise ValueError('Every comparison image must exist; missing evidence is not substituted')
    if args.check:
        print(f'13 tool entries, all destinations present; source {digest[:12]}')
        return

    def icon(match):
        svg = (DESIGN / 'assets/icons' / (match[1] + '.svg')).read_text()
        svg = re.sub(r'\sclass="[^"]*"', '', svg, count=1)
        return re.sub(r'<svg\b', '<svg class="icon" aria-hidden="true" focusable="false"', svg, count=1)

    css = (shared / 'materials.css').read_text() + '\n' + (HERE / 'tools.css').read_text()
    css = css.replace('{{CHINESE_FONT}}', data_url(chinese_font, 'font/woff2')).replace('{{LATIN_FONT}}', data_url(fonts / 'InstrumentSerif-Regular.ttf', 'font/ttf'))
    replacements = {
        '{{CSS}}': css,
        '{{HANDBOOK}}': escape(args.handbook_url, quote=True),
        '{{COMPARISON_LINK}}': '<a href="compare.html">三版对照</a>' if args.review_images else '',
        '{{DIGEST}}': digest[:12],
        '{{GLASS_RECIPE}}': recipe.read_text().replace('<', '\\u003c'),
        '{{DOM_SAMPLER}}': (sampler / 'dist/html2canvas-pro.min.js').read_text().replace('</script', '<\\/script'),
        '{{GLASS_JS}}': '\n'.join(p.read_text() for p in scripts),
    }
    html = re.sub(r'\[icon:([a-z0-9-]+)\]', icon, source)
    for key, value in replacements.items():
        html = html.replace(key, value)
    if re.search(r'\{\{[A-Z_]+\}\}', html):
        raise ValueError('Unresolved source placeholder')
    generated = {'index.html': html}
    licenses = [DESIGN / 'assets/fonts/NotoSerifSC-OFL.txt', fonts / 'OFL.txt', DESIGN / 'assets/icons/LICENSE', DESIGN / 'assets/optics/LICENSE.txt', DESIGN / 'assets/optics/NOTICE.txt', sampler / 'LICENSE']
    generated['licenses.html'] = '<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>Attribution</title><body><h1>Fonts, icons and optical materials</h1>' + ''.join('<h2>' + escape(p.parent.name + '/' + p.name) + '</h2><pre style="white-space:pre-wrap">' + escape(p.read_text()) + '</pre>' for p in licenses) + '</body></html>'
    if args.review_images:
        captions = [('最初认可的概念', '原始参考图 · d43237e'), ('开放式构图底稿', '600ecf4 · 390 px / 默认字号'), ('本轮候选', '完整构成研究 · 390 px / 默认字号')]
        figures = ''.join('<figure><figcaption><b>' + title + '</b><span>' + subtitle + '</span></figcaption><img alt="' + title + '工具首页" src="' + data_url(path, 'image/png') + '"></figure>' for path, (title, subtitle) in zip(args.review_images, captions))
        generated['compare.html'] = (HERE / 'compare.html').read_text().replace('{{FIGURES}}', figures)
    OUTPUT.mkdir(parents=True, exist_ok=True)
    release = OUTPUT / 'release.json'
    previous = set(json.loads(release.read_text())['generatedFiles']) if release.exists() else set()
    for name in previous - generated.keys():
        target = OUTPUT / name
        if target.resolve().is_relative_to(OUTPUT.resolve()) and target.is_file():
            target.unlink()
    for name, value in generated.items():
        (OUTPUT / name).write_text(value)
    release.write_text(json.dumps({'sourceDigest': digest, 'status': 'independent-review', 'generatedFiles': sorted(generated)}, indent=2) + '\n')
    print('Built independent composition: ' + str(OUTPUT.relative_to(REPO)) + '/index.html')


if __name__ == '__main__':
    main()
