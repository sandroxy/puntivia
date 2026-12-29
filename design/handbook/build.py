#!/usr/bin/env python3
"""Build an offline handbook from Markdown, tokens and local visual specimens."""
from __future__ import annotations

import argparse
import xml.etree.ElementTree as ET
import hashlib
import html
import json
import re
import shutil
import sys
from pathlib import Path
from urllib.parse import parse_qs

import markdown

sys.dont_write_bytecode = True
from tokens import Tokens
import atlas
import dependencies
import specimens as components

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parent
HERE = Path(__file__).resolve().parent
OUTPUT = ROOT / "build"
ICON = re.compile(r'\[icon:([a-z0-9-]+)\]')
SAMPLE = re.compile(r'<!-- sample: ([a-z0-9-]+) -->')


def escape(value):
    return html.escape(str(value), quote=True)


DRAWABLE = REPO / 'native/android/puntivia-inspector/src/main/res'


def compass_colors():
    rules = []
    for appearance, folder in [('light', 'values'), ('dark', 'values-night')]:
        colors = ET.parse(DRAWABLE / folder / 'compass.xml')
        variables = ';'.join(f'--{c.attrib["name"]}:{c.text}' for c in colors.findall('color'))
        rules.append(f'[data-appearance="{appearance}"]'+'{'+variables+'}')
    return '\n'.join(rules)


def native_icon(name):
    """Render tinted Inspector vectors, preserving transparent paths and cutouts."""
    path = DRAWABLE / 'drawable' / ('pv_' + name.replace('-', '_') + '.xml')
    attrs = '{http://schemas.android.com/apk/res/android}'
    vector = ET.parse(path).getroot()
    box = '0 0 ' + vector.attrib[attrs+'viewportWidth'] + ' ' + vector.attrib[attrs+'viewportHeight']

    def paint(color):
        if color in (None, '#00000000', '@android:color/transparent'):
            return 'none'
        if color.startswith('@color/pv_compass_'):
            return 'var(--' + color.split('/')[-1] + ')'
        return 'currentColor'

    paths = []
    for child in vector:
        if child.tag != 'path':
            raise ValueError('Unsupported icon group: ' + name)
        data = escape(child.attrib[attrs+'pathData'])
        width = child.get(attrs+'strokeWidth','0')
        fill = paint(child.get(attrs+'fillColor'))
        stroke = paint(child.get(attrs+'strokeColor'))
        cap = child.get(attrs+'strokeLineCap','butt')
        join = child.get(attrs+'strokeLineJoin','miter')
        rule = 'evenodd' if child.get(attrs+'fillType') == 'evenOdd' else 'nonzero'
        paths.append(f'<path d="{data}" stroke-width="{width}" fill="{fill}" fill-rule="{rule}" '
                     f'stroke="{stroke}" stroke-linecap="{cap}" stroke-linejoin="{join}"/>')
    return f'<svg class="icon" aria-hidden="true" viewBox="{box}">' + ''.join(paths) + '</svg>'


def icons(text):
    def replace(match):
        if match[1].startswith('pv-'): return native_icon(match[1][3:])
        path=ROOT/"assets/icons"/(match[1]+".svg")
        if not path.is_file():
            raise ValueError(f"Missing icon: {match[1]}")
        svg=path.read_text()
        svg=re.sub(r'<!--.*?-->', '', svg, flags=re.S)
        svg=re.sub(r'\sclass="[^"]*"', '', svg, count=1)
        svg=re.sub(r'<svg\b', '<svg aria-hidden="true" class="icon"', svg, count=1)
        return svg
    return ICON.sub(replace,text)


def table(headings, rows):
    return '<div class="table-wrap"><table><thead><tr>'+''.join(f'<th>{escape(x)}</th>' for x in headings)+'</tr></thead><tbody>'+''.join('<tr>'+''.join(f'<td>{x}</td>' for x in row)+'</tr>' for row in rows)+'</tbody></table></div>'


def specimens(tokens,manifest,pages):
    samples=components.render(pages, icons)
    palette=[]
    for mode,label in [('dark','深色'),('light','浅色')]:
        swatches=[]
        for name in ['environmentTop','canvas','environmentBottom','ambient','faceStart','face','faceEnd','reflection','etch','switchOn','surface','raised','paper','ink','secondary','action','secondaryFill','onFaceFill','pressedFill','destructiveFill','disabledFill','disabledInk','glassInk','glassSelected','glassSolid','danger','warning','success','info','controlLine','highlight']:
            key=f'color.{mode}.{name}'
            swatches.append(f'<div class="swatch"><span style="background:{tokens.display(key)}"></span><strong>{name}</strong><code>{tokens.display(key)}</code></div>')
        palette.append(f'<div class="palette-set" data-appearance="{mode}"><h3>{label} / {mode}</h3><div class="swatches">'+''.join(swatches)+'</div></div>')
    samples['palette']='<div class="palette-pair">'+''.join(palette)+'</div>'
    checks=tokens.accent_contrast_rows()
    rows=[]
    for accent in manifest['accents']:
        name=accent['id']
        for mode,label in [('dark','深色'),('light','浅色')]:
            colors=[tokens.display(f'color.accent.{name}.{mode}.{role}') for role in ('action','accentInk','glassSelected')]
            ratios=[min(row[4] for row in checks if row[0:2]==(name,mode) and row[5]==limit) for limit in (4.5,3)]
            rows.append((escape(accent['name']),label,*colors,*(f'{ratio:.2f}:1' for ratio in ratios)))
    samples['accent-values']=table(['主题','外观','提交填色','选项文字','底栏选中','文字最低','边界最低'],rows)
    contrast={}
    for mode,fg,bg,ratio in tokens.contrast_rows():
        contrast.setdefault((fg,bg),{})[mode]=ratio
    samples['contrast']=table(['前景 / 背景','深色对比度','浅色对比度'],[(escape(f'{fg} / {bg}'),f'{values["dark"]:.2f}:1',f'{values["light"]:.2f}:1') for (fg,bg),values in contrast.items()])
    samples['material-values']=table(['材料参数','值','含义'],[(escape(k),escape(tokens.display(k)),escape(tokens.items[k]['$description'])) for k in tokens.items if k.startswith(('opacity.','dimension.blur.','shadow.'))])
    samples['type-scale']=table(['角色','逻辑字号','用途'],[(escape(k.rsplit('.',1)[-1]),escape(tokens.display(k)),escape(tokens.items[k]['$description'])) for k in tokens.items if k.startswith('dimension.font.')])
    for key in ('material-values','type-scale'):
        samples[key]=samples[key].replace('class="table-wrap"','class="table-wrap compact-reference"',1)
    return samples


def native_enums():
    android=(REPO/'native/android/puntivia-inspector/src/main/java/com/sandrox/puntivia/inspector/InspectorTools.java').read_text()
    android=re.search(r'enum Page\s*\{(.*?)\}',android,re.S)[1]
    aset=set(re.findall(r'\b[A-Z][A-Z_]+\b',android))
    ios=(REPO/'native/ios/Sources/PuntiviaInspector/InspectorToolsScreen.swift').read_text()
    ios=ios.split('enum Page: String {',1)[1].split('unowned let owner:',1)[0]
    iset=set()
    for line in ios.splitlines():
        if line.strip().startswith('case '):
            cases=line.strip()[5:]
            for part in cases.split(','):
                iset.add(re.match(r'\s*(\w+)',part)[1])
    return aset,iset


def validate_links(markup, pages, sections):
    """Include links authored in Markdown, SVG templates and generated controls."""
    for tag in re.findall(r'<a\b[^>]*>', markup):
        match = re.search(r'href="([^"]+)"', tag)
        if not match:
            continue
        ref = html.unescape(match[1])
        if ref.startswith('#page/'):
            name, _, query = ref[6:].partition('?')
            state = re.search(r'data-open-state="([^"]+)"', tag)
            wanted = state[1] if state else parse_qs(query).get('state', ['default'])[0]
            if name not in pages or wanted not in pages[name]:
                raise ValueError(f'Unresolved page or state: {name}/{wanted}')
        elif ref.startswith('#') and ref[1:] not in sections:
            raise ValueError('Unknown chapter: ' + ref)
        elif not ref.startswith('#'):
            raise ValueError('Unexpected non-local handbook link: ' + ref)


def validate(manifest,tokens,coverage,samples):
    system = tokens.document['$extensions']['io.github.sandroxy.puntivia']
    if any(system[k] != manifest[k] for k in ['version','status']):
        raise ValueError('System and token metadata differ')
    style=(REPO/'native/ios/Sources/PuntiviaInspector/InspectorStyle.swift').read_text()
    aliases={'accent':'action','bad':'danger','sub':'secondary','pane':'surface','wash':'raised',
             'destructive':'danger','buttonSurface':'surface'}
    for name,light,dark in re.findall(r'let pv(\w+) = themed\(0x(\w+), 0x(\w+)\)',style):
        role=name[:1].lower()+name[1:]
        for mode,value in [('light',light),('dark',dark)]:
            path='color.'+mode+'.'+aliases.get(role,role)
            if path in tokens.items and tokens.display(path) != '#'+value.upper():
                raise ValueError('Palette differs from InspectorStyle for '+path)
    if coverage['sourceRevision'] != manifest['sourceRevision']:
        raise ValueError('The coverage index and handbook must refer to the same native revision')
    ids={x['id'] for x in manifest['chapters']}
    for entry in manifest['chapters']:
        path=ROOT/entry['path']
        if not path.is_file(): raise ValueError(f'Missing chapter: {path.name}')
        for sample in SAMPLE.findall(path.read_text()):
            if sample not in samples:raise ValueError(f'Missing specimen: {sample}')
    used={name for entry in manifest['chapters'] for name in SAMPLE.findall((ROOT/entry['path']).read_text())}
    if set(samples)-used:raise ValueError('Unused component specimens: '+str(set(samples)-used))
    for mode,fg,bg,ratio in tokens.contrast_rows():
        if ratio<4.5:raise ValueError(f'Contrast below 4.5: {mode} {fg}/{bg}: {ratio:.2f}')
    for mode in ('dark', 'light'):
        for fg,minimum in [('controlLine',3),('danger',4.5),('success',4.5),('warning',4.5),('info',4.5)]:
            for bg in ('canvas','surface','raised','faceStart','face','faceEnd','environmentTop','environmentBottom'):
                ratio=tokens.contrast(f'color.{mode}.{fg}',f'color.{mode}.{bg}')
                if ratio<minimum:raise ValueError(f'Contrast below {minimum}: {mode} {fg}/{bg}: {ratio:.2f}')
    accent_ids=[a['id'] for a in manifest['accents']]
    if len(accent_ids)!=len(set(accent_ids)) or set(accent_ids)!=set(tokens.document['color']['accent']):
        raise ValueError('Accent catalog and token families must match')
    if manifest['defaultAccent'] not in accent_ids:raise ValueError('Unknown default accent')
    roles={'action','onAction','accentInk','accentSoft','onAccentSoft','accentBorder','focus','focusOnPaper','glassSelected'}
    for mode in ('dark','light'):
        for role in roles:
            if tokens.value(f'color.{mode}.{role}')!=tokens.value(f'color.accent.{manifest["defaultAccent"]}.{mode}.{role}'):
                raise ValueError('Default appearance accent differs from catalog: '+mode+'/'+role)
    for accent in accent_ids:
        for mode in ('dark','light'):
            if set(tokens.document['color']['accent'][accent][mode])!=roles:raise ValueError('Incomplete accent roles: '+accent+'/'+mode)
    for accent,mode,fg,bg,ratio,minimum in tokens.accent_contrast_rows():
        if ratio<minimum:raise ValueError(f'Accent contrast below {minimum}: {accent}/{mode} {fg}/{bg}: {ratio:.2f}')
    if tokens.document['$extensions']['io.github.sandroxy.puntivia']['version']!=manifest['version']:
        raise ValueError('Token and handbook versions differ')
    actual=native_enums()
    for platform,required in zip(('android','ios'),actual):
        declared=[name for row in coverage['pages'] for name in row[platform]]
        if len(declared)!=len(set(declared)):raise ValueError(f'Duplicate {platform} page mapping')
        missing=required-set(declared);extra=set(declared)-required
        if missing or extra:raise ValueError(f'{platform} coverage mismatch: missing={missing}, extra={extra}')
    for row in coverage['pages']:
        if row['pattern'] not in ids:raise ValueError(f'Unknown pattern: {row["pattern"]}')
        if not row.get('preserve') or not row.get('states'):raise ValueError('Incomplete coverage '+row['id'])
    for name in ['icons/LICENSE','optics/LICENSE.txt','optics/NOTICE.txt']:
        if not (ROOT/'assets'/name).is_file():raise ValueError(f'Missing required asset: {name}')
    recipe=json.loads((ROOT/'tokens/glass-optics.json').read_text())
    if recipe['browser']['overlayTextContrast'] < 4.5:
        raise ValueError('Optical content protection must retain at least 4.5:1 text contrast')
    if recipe['lens']['dispersionSamples']!=7:
        raise ValueError('The adapted dispersion program requires exactly seven samples')
    if recipe['body']['height']-recipe['body']['inset']*2<44:
        raise ValueError('Glass specimen choices must retain a 44px minimum height')
    if not re.fullmatch(r'[0-9a-f]{40}',recipe['source']['revision']):
        raise ValueError('Glass recipe must pin its source revision')
    print(f'Validated {len(tokens.items)} tokens, {len(manifest["chapters"])} chapters, {len(coverage["pages"])} groups; Android {len(actual[0])} / iOS {len(actual[1])} pages.')


def markdown_html(source):
    text=markdown.markdown(source,extensions=['tables','fenced_code','sane_lists','toc'],extension_configs={'toc':{'permalink':False}})
    return re.sub(r'<table>(.*?)</table>',r'<div class="table-wrap"><table>\1</table></div>',text,flags=re.S)


def source_digest():
    digest=hashlib.sha256()
    for path in sorted(ROOT.rglob('*')):
        if path.is_file() and not path.is_relative_to(OUTPUT) and not any(part.startswith('.') or part == '__pycache__' for part in path.relative_to(ROOT).parts):
            digest.update(str(path.relative_to(ROOT)).encode());digest.update(path.read_bytes())
    return digest.hexdigest()


def resolve_chapter_links(markup, manifest):
    for chapter in manifest['chapters']:
        for prefix in ('', '../'):
            markup = markup.replace(f'href="{prefix}{chapter["path"]}"', f'href="#{chapter["id"]}"')
    return markup


def checked_atlas(manifest, pages, samples):
    references = {p['id']: {v['id'] for v in p['variants']} for p in pages}
    sections = {'cover', 'coverage', 'token-reference', *(x['id'] for x in manifest['chapters'])}
    markup = atlas.render(pages, icons, manifest['accents'], manifest['defaultAccent'])
    templates, payload = markup.split('<script type="application/json" id="atlas-data">')
    validate_links(templates, references, sections)
    for page in json.loads(payload.removesuffix('</script>')).values():
        for state in page['variants']:
            fragments = [state.get('actions', '')]
            for blocks in state['replace'].values():
                fragments.append(blocks)
            validate_links(''.join(fragments), references, sections)
    for entry in manifest['chapters']:
        source = (ROOT / entry['path']).read_text()
        markdown_with_samples = SAMPLE.sub(lambda match: samples[match[1]], source)
        validate_links(resolve_chapter_links(markdown_html(markdown_with_samples), manifest), references, sections)
    return markup


def build(manifest,tokens,coverage,samples,pages,preview):
    OUTPUT.mkdir(parents=True,exist_ok=True)
    digest=source_digest()
    release=OUTPUT/'release.json'
    fontroot=REPO/'native/ios/Sources/PuntiviaInspector/Resources/Type'
    sampler=dependencies.package()
    assets={
        'assets/Lucide-LICENSE.txt':ROOT/'assets/icons/LICENSE',
        **{'assets/optics/'+name:ROOT/'assets/optics'/name for name in ('LICENSE.txt','NOTICE.txt')},
        'assets/html2canvas-pro-LICENSE.txt':sampler/'LICENSE',
        **{'assets/fonts/'+name:fontroot/name for name in ('InstrumentSerif-Regular.ttf','InstrumentSerif-Italic.ttf','OFL.txt','PuntiviaDisplaySC-Regular.ttf','NotoSerifSC-OFL.txt')},
    }
    generated={'index.html','release.json',*assets}
    previous=set(json.loads(release.read_text()).get('generatedFiles',[])) if release.exists() else set()
    for name in sorted(previous-generated):
        obsolete=(OUTPUT/name).resolve()
        if not obsolete.is_relative_to(OUTPUT.resolve()):
            raise ValueError('Generated-file manifest points outside the build directory')
        if obsolete.is_file():obsolete.unlink()
    for name,source in assets.items():
        destination=OUTPUT/name;destination.parent.mkdir(parents=True,exist_ok=True)
        shutil.copy2(source,destination)
    nav=[];chapters=[]
    for index,chapter in enumerate(manifest['chapters'],1):
        key=chapter['id']; source=(ROOT/chapter['path']).read_text()
        body=SAMPLE.sub(lambda m:samples[m[1]],source)
        content=markdown_html(body)
        content=re.sub(r'<h1[^>]*>(.*?)</h1>',r'<h2 class="chapter-title">\1</h2>',content,count=1,flags=re.S)
        # Give repeated headings stable, unique anchors.
        content=re.sub(r'id="([^"]+)"',lambda m:f'id="{key}-{m[1]}"',content)
        nav.append(f'<a href="#{key}"><span>{index:02}</span>{escape(chapter["title"])}</a>')
        chapters.append(f'<section class="chapter" id="{key}"><div class="chapter-kicker">{index:02} / {escape(chapter["group"])}</div>{content}<div class="source-note">规范源：{escape(chapter["path"])}</div></section>')
    coverage_number=len(manifest['chapters'])+1
    token_number=coverage_number+1
    nav.extend([f'<a href="#coverage"><span>{coverage_number:02}</span>全项目覆盖索引</a>',f'<a href="#token-reference"><span>{token_number:02}</span>变量参考</a>'])
    implementation_labels={'native-composition':'原生构图', 'shared-controls':'复用组件', 'map-overlay':'地图操作层'}
    coverage_rows=[]
    for row in coverage['pages']:
        platforms=' / '.join(x for x in ('Android' if row['android'] else '', 'iOS' if row['ios'] else '') if x) or '地图上下文'
        candidates=[page for page in pages if page['coverage']==row['id']]
        first=next((page for page in candidates if page['layout'] not in ('dialog','sheet')),candidates[0])
        coverage_rows.append((f'<strong><a href="#page/{first["id"]}">{escape(row["title"])}</a></strong><br><small>{platforms} · {implementation_labels[row["implementation"]]}</small>',f'<a href="#{row["pattern"]}">{escape(row["pattern"])}</a>',escape(row['preserve']),escape(row['states'])))
    chapters.append(f'<section class="chapter" id="coverage"><div class="chapter-kicker">{coverage_number:02} / Coverage</div><h2 class="chapter-title">全项目覆盖索引</h2><p>点击场景查看对应页面。名录覆盖两端页面枚举，抽屉和地图状态单独列出。</p>'+table(['场景','范式','保留内容','重要状态'],coverage_rows)+'</section>')
    tokenrows=[(f'<code>{escape(k)}</code>',escape(tokens.display(k)),escape(v['$description'])) for k,v in tokens.items.items()]
    chapters.append(f'<section class="chapter" id="token-reference"><div class="chapter-kicker">{token_number:02} / Tokens</div><h2 class="chapter-title">精确设计变量</h2><p>来源：tokens/optical-atlas.tokens.json。尺寸为逻辑设计单位，原生按平台映射。玻璃需在合成背景上复核。</p>'+table(['语义名称','值','用途'],tokenrows)+'</section>')
    cover=icons((HERE/'cover.html').read_text().replace('{{DIAL}}',atlas.screens.maps.marker({'dial':'live','heading':42}))).replace('{{VERSION}}',manifest['version']).replace('{{REVISION}}',manifest['sourceRevision'][:8])
    css=tokens.css()+compass_colors()+'\n'+'\n'.join((HERE/name).read_text().replace('{{VERSION}}',manifest['version']) for name in ('style.css','materials.css','atlas.css','screens.css','scenes.css','maps.css','objects.css','tools.css','tracks.css','recordings.css','background.css'))
    js='\n'.join((HERE/name).read_text() for name in ('app.js','atlas.js','glass-optics.js','glass-backdrop.js','glass-surfaces.js','exchange.js','tracks.js'))
    document=(HERE/'template.html').read_text()
    replacements={'{{TITLE}}':'Puntivia · 光学图志视觉规范','{{VERSION}}':manifest['version'],'{{CSS}}':css,'{{JS}}':js,'{{DOM_SAMPLER}}':(sampler/'dist/html2canvas-pro.min.js').read_text().replace('</script','<\\/script'),'{{NAV}}':''.join(nav),'{{COVER}}':cover,'{{CHAPTERS}}':''.join(chapters),'{{DIGEST}}':digest[:12],'{{ATLAS}}':preview,'{{REVISION}}':manifest['sourceRevision'][:8],'{{GLASS_RECIPE}}':json.dumps(json.loads((ROOT/'tokens/glass-optics.json').read_text()),ensure_ascii=False).replace('<','\\u003c')}
    for key,value in replacements.items():document=document.replace(key,value)
    document = resolve_chapter_links(document, manifest)
    (OUTPUT/'index.html').write_text(document)
    release.write_text(json.dumps({'version':manifest['version'],'status':manifest['status'],'sourceDigest':digest,'functionalSourceRevision':manifest['sourceRevision'],'pageConcepts':len(pages),'stateViews':sum(len(p['variants']) for p in pages),'generatedFiles':sorted(generated)},indent=2)+'\n')
    print('Built',OUTPUT.relative_to(REPO)/'index.html')


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    mode=parser.add_mutually_exclusive_group()
    mode.add_argument('--check',action='store_true',help='Validate sources without generating output')
    mode.add_argument('--accept-source-review',action='store_true',help='Record native-source fingerprints after reviewing and updating affected page concepts')
    args=parser.parse_args()
    manifest=json.loads((ROOT/'system.json').read_text())
    coverage=json.loads((ROOT/'patterns/coverage.json').read_text())
    pages=atlas.load(ROOT)
    tokens=Tokens(ROOT/'tokens/optical-atlas.tokens.json')
    samples=specimens(tokens,manifest,pages)
    validate(manifest,tokens,coverage,samples)
    preview = checked_atlas(manifest,pages,samples)
    if args.accept_source_review:
        atlas.accept_source_review(pages,ROOT)
    atlas.validate(pages,ROOT,native_enums(),coverage)
    if not args.check and not args.accept_source_review:
        build(manifest,tokens,coverage,samples,pages,preview)


if __name__=='__main__':
    try:main()
    except (ValueError,RuntimeError,OSError) as error:
        print(f'Handbook build failed: {error}',file=sys.stderr);sys.exit(1)
