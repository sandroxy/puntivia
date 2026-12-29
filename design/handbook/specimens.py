"""Component references taken from the same blocks as the page atlas."""
from __future__ import annotations

import maps
import screens
from primitives import e


def render(pages, icons):
    by_id = {p['id']:p for p in pages}

    def part(key, block, variant='default'):
        page = by_id[key]
        state = next(v for v in page['variants'] if v['id'] == variant)
        source = next(item for item in page['blocks'] if item['id'] == block)
        return state['replace'].get(block, [source])[0]

    def section(key, block, variant='default'):
        return screens.block(part(key, block, variant))

    def example(key, title, children, variant='default'):
        page = by_id[key]
        reference = '#page/' + key + ('?state=' + variant if variant != 'default' else '')
        return (f'<figure class="component-example"><div class="screen specimen layout-{e(page["layout"])}" '
                f'data-appearance="dark" data-device="ios" data-page="{e(key)}" data-group="{page["group"]}" '
                f'data-state="{e(variant)}" data-optical-root>{children}</div>'
                f'<figcaption><a href="{reference}">{e(title)} ↗</a></figcaption></figure>')

    def face(contents):
        return '<div class="map-reading-surface jade">' + contents + '</div>'

    place = part('map-selected', 'card')
    examples = {
        'background-live': example('background', '后台定位 · 最近一分钟与累计', section('background','body')),
        'background-detail': example('background-detail', '区间展开 · 7 条回包', section('background-detail','body','period-2'), 'period-2'),
        'background-tasks': example('current-tasks', '同时运行 · 两份独立统计', section('current-tasks','body')),
        'recording-live': example('recording', '记录中 · 近一分钟的接收刻线', screens.recordings.panel('live'), 'live'),
        'recording-archive': example('recording', '从库中打开 · 完整接收分布', screens.recordings.panel('archive'), 'archive'),
        'track-playback': example('track-replay', '回看 · 采样点与进度光尾', screens.tracks.panel('replay', 'default')),
        'track-speed': example('track-analysis', '速度 · 原生光点与点间薄带', screens.tracks.panel('analysis','between'), 'between'),
        'track-line': example('track-process', '绘线抽稀 · 容差与顶点', screens.tracks.panel('process','tune'), 'tune'),
        'materials': example('map-settings', '地图配置 · 启动视野', section('map-settings', 'viewport')),
        'typography': example('address-details', '地址详情 · 行政区和门牌', section('address-details','address') + section('address-details','nearby')),
        'spacing': example('drawing-vertices', '顶点 · 开放多边形', section('drawing-vertices','vertex-list','open'), 'open'),
        'icons': example('objects', '地图绘制 · 单项操作', section('objects','items')),
        'motion': example('distance', '两点测距 · 可以点交换键', section('distance','pair')),
        'actions': example('map-selected', '选点 · 地址、操作与坐标', face(maps.card(place, include_display=False))),
        'inputs': example('config-android-scan-ms', '扫描间隔 · 校验失败', section('config-android-scan-ms','value','invalid'), 'invalid'),
        'surfaces': example('history-filter', '筛选记录 · 条件在原处展开', screens.overlay(by_id['history-filter'],by_id,screens.blocks(by_id['history-filter']['blocks']))),
        'navigation': example('history', '历史 · 顶栏与筛选', screens.header(by_id['history'], by_id) + section('history','filter') + screens.dock('history')),
        'information': example('map-expanded', '设备位置 · 观测与时间', face(maps.observation(part('map-expanded','card')))),
        'map-overlay': example('map', '地图 · 设备位置', '<div class="map-scene">'+maps.display(part('map','card'))+'</div>'),
    }
    return {key:icons(markup) for key,markup in examples.items()}
