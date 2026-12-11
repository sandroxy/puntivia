#!/usr/bin/env python3
"""Build an offline handbook from Markdown, tokens and local visual specimens."""
from __future__ import annotations

import argparse
import hashlib
import html
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

import markdown

sys.dont_write_bytecode = True
from tokens import Tokens

ROOT = Path(__file__).resolve().parents[1]
REPO = ROOT.parent
HERE = Path(__file__).resolve().parent
OUTPUT = REPO / ".build/design-handbook"
ICON = re.compile(r'\[icon:([a-z0-9-]+)\]')
SAMPLE = re.compile(r'<!-- sample: ([a-z0-9-]+) -->')


def escape(value):
    return html.escape(str(value), quote=True)


def icons(text):
    def replace(match):
        path=ROOT/"assets/icons"/(match[1]+".svg")
        if not path.is_file():
            raise ValueError(f"Missing icon: {match[1]}")
        svg=path.read_text()
        svg=re.sub(r'<!--.*?-->', '', svg, flags=re.S)
        svg=svg.replace('<svg ', '<svg aria-hidden="true" class="icon" ', 1)
        return svg
    return ICON.sub(replace,text)


def table(headings, rows):
    return '<div class="table-wrap"><table><thead><tr>'+''.join(f'<th>{escape(x)}</th>' for x in headings)+'</tr></thead><tbody>'+''.join('<tr>'+''.join(f'<td>{x}</td>' for x in row)+'</tr>' for row in rows)+'</tbody></table></div>'


def specimens(tokens):
    source=(HERE/'specimens.html').read_text()
    samples={name:icons(content) for name,content in re.findall(r'<!-- specimen: ([a-z0-9-]+) -->(.*?)<!-- end -->',source,re.S)}
    palette=[]
    for mode,label in [('dark','深色'),('light','浅色')]:
        swatches=[]
        for name in ['canvas','surface','raised','ink','secondary','action','paper','danger','warning','success','info','controlLine']:
            key=f'color.{mode}.{name}'
            swatches.append(f'<div class="swatch"><span style="background:{tokens.display(key)}"></span><strong>{name}</strong><code>{tokens.display(key)}</code></div>')
        palette.append(f'<div class="palette-set" data-appearance="{mode}"><h3>{label} / {mode}</h3><div class="swatches">'+''.join(swatches)+'</div></div>')
    samples['palette']='<div class="palette-pair">'+''.join(palette)+'</div>'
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


def validate(manifest,tokens,coverage,samples):
    ids={x['id'] for x in manifest['chapters']}
    for entry in manifest['chapters']:
        path=ROOT/entry['path']
        if not path.is_file(): raise ValueError(f'Missing chapter: {path.name}')
        for sample in SAMPLE.findall(path.read_text()):
            if sample not in samples:raise ValueError(f'Missing specimen: {sample}')
    for mode,fg,bg,ratio in tokens.contrast_rows():
        if ratio<4.5:raise ValueError(f'Contrast below 4.5: {mode} {fg}/{bg}: {ratio:.2f}')
    actual=native_enums()
    for platform,required in zip(('android','ios'),actual):
        declared=[name for row in coverage['pages'] for name in row[platform]]
        if len(declared)!=len(set(declared)):raise ValueError(f'Duplicate {platform} page mapping')
        missing=required-set(declared);extra=set(declared)-required
        if missing or extra:raise ValueError(f'{platform} coverage mismatch: missing={missing}, extra={extra}')
    for row in coverage['pages']:
        if row['pattern'] not in ids:raise ValueError(f'Unknown pattern: {row["pattern"]}')
        if not row.get('preserve') or not row.get('states'):raise ValueError('Incomplete coverage '+row['id'])
    for name in ['fonts/NotoSerifSC-headings.woff2','fonts/NotoSerifSC-OFL.txt','icons/LICENSE']:
        if not (ROOT/'assets'/name).is_file():raise ValueError(f'Missing required asset: {name}')
    for name in ['optical-atlas-map.png','optical-atlas-tools.png']:
        if not (ROOT/'references'/name).is_file():raise ValueError(f'Missing direction reference: {name}')
    print(f'Validated {len(tokens.items)} tokens, {len(manifest["chapters"])} chapters, {len(coverage["pages"])} groups; Android {len(actual[0])} / iOS {len(actual[1])} pages.')


def markdown_html(source):
    text=markdown.markdown(source,extensions=['tables','fenced_code','sane_lists','toc'],extension_configs={'toc':{'permalink':False}})
    return re.sub(r'<table>(.*?)</table>',r'<div class="table-wrap"><table>\1</table></div>',text,flags=re.S)


def source_digest():
    digest=hashlib.sha256()
    for path in sorted(ROOT.rglob('*')):
        if path.is_file() and '__pycache__' not in path.parts:
            digest.update(str(path.relative_to(ROOT)).encode());digest.update(path.read_bytes())
    return digest.hexdigest()


def build(manifest,tokens,coverage,samples):
    OUTPUT.mkdir(parents=True,exist_ok=True)
    digest=source_digest()
    release=OUTPUT/'release.json'
    previous=json.loads(release.read_text()) if release.is_file() else {}
    if previous.get('sourceDigest') != digest:
        (OUTPUT/'optical-atlas.pdf').unlink(missing_ok=True)
    assets=OUTPUT/'assets';assets.mkdir(exist_ok=True)
    shutil.copytree(ROOT/'assets/fonts',assets/'fonts',dirs_exist_ok=True)
    shutil.copy2(ROOT/'assets/icons/LICENSE',assets/'Lucide-LICENSE.txt')
    shutil.copy2(ROOT/'assets/README.md',assets/'README.md')
    fontroot=REPO/'native/ios/Sources/PuntiviaInspector/Resources/Type'
    for name in ('InstrumentSerif-Regular.ttf','InstrumentSerif-Italic.ttf','OFL.txt'):
        shutil.copy2(fontroot/name,assets/'fonts'/name)
    shutil.copytree(ROOT/'references',assets/'references',dirs_exist_ok=True)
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
    nav.extend(['<a href="#coverage"><span>18</span>全项目覆盖索引</a>','<a href="#token-reference"><span>19</span>变量参考</a>','<a href="#references"><span>20</span>已确认方向参考</a>'])
    coverage_rows=[]
    for row in coverage['pages']:
        platforms=' / '.join(x for x in ('Android' if row['android'] else '', 'iOS' if row['ios'] else '') if x) or '地图上下文'
        coverage_rows.append((f'<strong>{escape(row["title"])}</strong><br><small>{platforms}</small>',f'<a href="#{row["pattern"]}">{escape(row["pattern"])}</a>',escape(row['preserve']),escape(row['states'])))
    chapters.append('<section class="chapter" id="coverage"><div class="chapter-kicker">18 / Coverage</div><h2 class="chapter-title">全项目覆盖索引</h2><p>规范覆盖不等于原生迁移完成。以下每一项均需在迁移时保留能力与重要状态；枚举映射由构建器校验。</p>'+table(['场景','范式','保留内容','重要状态'],coverage_rows)+'</section>')
    tokenrows=[(f'<code>{escape(k)}</code>',escape(tokens.display(k)),escape(v['$description'])) for k,v in tokens.items.items() if not k.startswith('color.palette.')]
    chapters.append('<section class="chapter" id="token-reference"><div class="chapter-kicker">19 / Tokens</div><h2 class="chapter-title">精确设计变量</h2><p>来源：tokens/optical-atlas.tokens.json。尺寸为逻辑设计单位，原生按平台映射。玻璃需在合成背景上复核。</p>'+table(['语义名称','值','用途'],tokenrows)+'</section>')
    chapters.append('<section class="chapter" id="references"><div class="chapter-kicker">20 / References</div><h2 class="chapter-title">已确认的视觉方向</h2><p>用于气质、构图、光影和材料关系。演示数据、艺术化地图、逐个尺寸和原生效果不在确认范围内。</p><div class="reference-grid"><figure><img src="assets/references/optical-atlas-map.png" alt="已确认的光学图志地图页概念"/><figcaption>地图方向 · SDK 底图不按此图重绘</figcaption></figure><figure><img src="assets/references/optical-atlas-tools.png" alt="已确认的光学图志工具页概念"/><figcaption>工具方向 · 六组十三入口</figcaption></figure></div></section>')
    cover=icons((HERE/'cover.html').read_text()).replace('{{VERSION}}',manifest['version'])
    css=tokens.css()+'\n'+(HERE/'style.css').read_text().replace('{{VERSION}}',manifest['version'])
    js=(HERE/'app.js').read_text()
    document=(HERE/'template.html').read_text()
    replacements={'{{TITLE}}':'Puntivia · 光学图志视觉规范','{{VERSION}}':manifest['version'],'{{CSS}}':css,'{{JS}}':js,'{{NAV}}':''.join(nav),'{{COVER}}':cover,'{{CHAPTERS}}':''.join(chapters),'{{DIGEST}}':digest[:12]}
    for key,value in replacements.items():document=document.replace(key,value)
    # Product source links are readable in Markdown; offline HTML uses in-book anchors.
    path_ids={x['path']:x['id'] for x in manifest['chapters']}
    for path,key in path_ids.items():document=document.replace(f'href="{path}"',f'href="#{key}"')
    (OUTPUT/'index.html').write_text(document)
    (OUTPUT/'tokens.css').write_text(tokens.css())
    (OUTPUT/'design-tokens.json').write_text(json.dumps(tokens.document,ensure_ascii=False,indent=2)+'\n')
    release.write_text(json.dumps({'version':manifest['version'],'status':manifest['status'],'sourceDigest':digest,'functionalSourceRevision':manifest['sourceRevision']},indent=2)+'\n')
    print('Built',OUTPUT.relative_to(REPO)/'index.html')


def pdf():
    candidates=[os.environ.get('PUNTIVIA_CHROME',''),'/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',shutil.which('google-chrome'),shutil.which('chromium'),shutil.which('chromium-browser')]
    browser=next((x for x in candidates if x and Path(x).is_file()),None)
    if not browser:raise RuntimeError('PDF export requires local Chrome/Chromium. Set PUNTIVIA_CHROME or print index.html from your browser.')
    (OUTPUT/'optical-atlas.pdf').unlink(missing_ok=True)
    with tempfile.TemporaryDirectory(prefix='pdf-profile-',dir=OUTPUT) as profile:
        command=[browser,'--headless','--disable-gpu','--no-pdf-header-footer',f'--user-data-dir={profile}','--run-all-compositor-stages-before-draw','--virtual-time-budget=5000',f'--print-to-pdf={OUTPUT / "optical-atlas.pdf"}',(OUTPUT/'index.html').as_uri()+'?print=1']
        result=subprocess.run(command,capture_output=True,text=True,timeout=60)
        if result.returncode or not (OUTPUT/'optical-atlas.pdf').is_file():raise RuntimeError('Chrome PDF export failed: '+result.stderr[-1200:])
    print('Exported', (OUTPUT/'optical-atlas.pdf').relative_to(REPO))


def package(manifest):
    target=OUTPUT/f'optical-atlas-{manifest["version"]}.zip'
    with zipfile.ZipFile(target,'w',compression=zipfile.ZIP_DEFLATED) as archive:
        for name in ['index.html','tokens.css','design-tokens.json','release.json','optical-atlas.pdf']:
            path=OUTPUT/name
            if path.exists():archive.write(path,'optical-atlas/'+name)
        for path in sorted((OUTPUT/'assets').rglob('*')):
            if path.is_file():archive.write(path,'optical-atlas/'+str(path.relative_to(OUTPUT)))
        for path in sorted(ROOT.rglob('*')):
            if path.is_file() and '__pycache__' not in path.parts:archive.write(path,'source/design/'+str(path.relative_to(ROOT)))
    print('Packaged',target.relative_to(REPO))


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--check',action='store_true',help='Validate sources without generating output')
    parser.add_argument('--pdf',action='store_true',help='Also export PDF using local Chrome/Chromium')
    args=parser.parse_args()
    manifest=json.loads((ROOT/'system.json').read_text())
    coverage=json.loads((ROOT/'patterns/coverage.json').read_text())
    tokens=Tokens(ROOT/'tokens/optical-atlas.tokens.json');samples=specimens(tokens)
    validate(manifest,tokens,coverage,samples)
    if args.check:return
    build(manifest,tokens,coverage,samples)
    if args.pdf:pdf()
    package(manifest)


if __name__=='__main__':
    try:main()
    except (ValueError,RuntimeError,OSError,subprocess.TimeoutExpired) as error:
        print(f'Handbook build failed: {error}',file=sys.stderr);sys.exit(1)
