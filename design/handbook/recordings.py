"""Active recorder, receipt marks and archive previews in the offline atlas."""
from primitives import action, e, icon, target_attrs
import track_plots as plot
import tracks
import background


def link(key, face, body, cls, label='', back=False):
    attrs = target_attrs(key) + (f' data-open-state="{face}"' if face else '')
    if label:
        attrs += f' aria-label="{e(label)}"'
    if back:
        attrs += ' data-context-back'
    return f'<a{attrs} class="{cls}">{body}</a>'


def open_recording(face, label, style='primary'):
    return link('recording', face, label, 'page-action ' + style)


def reports():
    # Share receipt times with the point-pair sheet, including the two unused fixes.
    for millis, status in background.REPORTS:
        yield millis/1000, status


# These two examples share the same geometry and 15-second gap.
SPLIT = {'with-pause','retried'}


def marks(face, compact=False, whole=False):
    empty = face in NO_FIX and face != 'errors'
    ticks = [] if empty else list(reports())
    stop = 35
    band = ''
    if face == 'single':
        ticks = ticks[:1]
    elif face == 'errors':
        ticks = [(7,'error'),(15,'error')]
    elif face == 'limit':
        # One stroke per visible column at very high densities.
        ticks = [(i / 320 * stop, 'unused' if i % 9 == 0 else 'accepted') for i in range(320)]
    if face in SPLIT:
        stop = 50
        ticks = [(t + (15 if t > 17 else 0), status) for t, status in ticks]
        band = '<rect x="102" y="4" width="90" height="34" rx="3" fill="currentColor" opacity=".12"/>'
    if face == 'stale':
        stop = 76
    start, span = (0, stop) if whole else (stop - 60, 60)
    width = 72 if compact else 300
    if face in BACKGROUND:
        for a,b,kind in background.PERIODS:
            if kind == 'back':
                x = (a/1000-start)/span * width
                w = (b-a)/1000/span * width
                band += (f'<rect class="rec-back" x="{x:g}" y="4" width="{w:g}" height="34"/>'
                         f'<path stroke="var(--bg-blue)" d="M{x:g} 4h{w:g}"/>')
    lines = []
    for i in range(0,61,5 if compact else 1):
        x, d = width*i/60, 4 if i % 15 == 0 else 1.5
        lines.append(f'M{x:g} {21-d}v{d*2}')
    ink = (f'<path d="M0 21H{width}{"".join(lines)}" stroke="currentColor" opacity=".25" fill="none"/>')
    for t, status in ticks:
        if not start <= t <= stop:
            continue
        x = (t-start)/span * width
        shape = {'unused':'M0 24v10', 'accepted':'M0 18V6', 'error':'M-2 27l4 5m-4 0l4-5'}[status]
        ink += f'<path class="tick {status}" transform="translate({x:.2f})" d="{shape}"/>'
    return (f'<svg class="receipt-marks" viewBox="0 0 {width} 42" preserveAspectRatio="none" aria-hidden="true">'
            + band + ink + '</svg>')


def shortcut(face):
    if face in ('paired','watch'):
        watch = '<div>' + marks('live',True) + '<b>后台定位</b></div>'
        if face == 'paired':
            line = '<div>' + marks('live',True) + '<b>轨迹记录</b></div>'
            return link('current-tasks','', '<div>'+line+watch+'</div>'+icon('pv-chevron'), 'recording-shortcut paired')
        return link('background','default', marks('live',True)+'<span><b>后台定位中</b>00:00:35</span>'
                    +icon('pv-chevron'),'recording-shortcut watch')
    text = {'live':'轨迹记录中','paused':'轨迹已暂停','failed':'轨迹中断','unsaved':'轨迹保存失败'}[face]
    return link('recording', face, marks(face,True) +
                f'<span><b>{text}</b>00:00:35</span>'+icon('pv-chevron'), 'recording-shortcut '+face)


FOLLOW = {'live','near-limit','continuing'}
BACKGROUND = {'continuing','background-saved','archive'}


def path(face, miniature=False):
    if face in NO_FIX:
        return ''
    # A break lifts the pen. Only the start and end of the entire recording get caps.
    groups = [plot.ALL[:8], plot.ALL[8:]] if face in SPLIT else [plot.ALL]
    pieces = []
    if face in ('single','stationary'):
        u, v = 160, 153
    else:
        pieces.extend(plot.poly(group, 'played') for group in groups)
        x,y = plot.POINTS[0]
        u,v = plot.POINTS[-1]
        pieces.append(f'<circle class="rec-origin" cx="{x}" cy="{y}" r="{13 if miniature else 5}"/>')
    if face in FOLLOW or face in ('overview','landscape'):
        pieces.append(f'<g transform="translate({u} {v})"><circle r="27" class="rec-radius"/>'
                      '<path d="M-6 -9L0 -21L6 -9Z" class="rec-arrow"/><circle r="6" class="rec-center"/></g>')
    elif face in SUMMARY and face not in ('single','stationary'):
        d = 22 if miniature else 9
        pieces.append(f'<rect class="end" x="{u-d/2}" y="{v-d/2}" width="{d}" height="{d}" rx="2"/>')
    else:
        pieces.append(f'<circle class="anchor" cx="{u}" cy="{v}" r="{12 if miniature else 5}"/>')
    view = f'{u-160} {v-153} 320 306' if face in FOLLOW else '0 0 320 306'
    return f'<svg viewBox="{view}" class="track-path rec-path" aria-hidden="true">' + ''.join(pieces) + '</svg>'


TIMES = {'with-pause':('13:05:00','13:05:50'), 'retried':('13:05:00','13:05:50'), 'stationary':('12:06:11','12:06:46'),
         'single':('11:40:00','11:40:35'), 'errors':('09:37:08','09:37:43')}
SUMMARY = {'background-saved','saved','archive','stationary','with-pause','retried','single','none','errors','limit','interrupted','unsaved','saving','embedded'}
BROWSING = {'archive','stationary','with-pause','retried','single','none','errors','interrupted'}
NO_FIX = {'allowed','delivery-failed','default','waiting','none','errors'}


def scene(face, attrs):
    summary, fix = face in SUMMARY, face not in NO_FIX
    caller = 'recording-library' if face in BROWSING else 'tools'
    close = link(caller,'',icon('pv-down'),'round','收起',True)
    button = tracks.symbol('full','查看全程') if fix else '<i></i>'
    if face in FOLLOW:
        follow = link('recording','overview',icon('pv-track-follow-active'),'round','取消跟随')
        button = link('recording','overview',icon('pv-track-full'),'round','查看全程')
    elif face=='overview':
        follow = link('recording','live',icon('pv-track-follow'),'round','跟随最新位置')
    else:
        follow = tracks.symbol('follow','跟随最新位置') if not summary and fix else ''
    following = ' following' if face in FOLLOW else ''
    title = '记录摘要' if summary else '轨迹记录'
    return (f'<div{attrs} class="map-scene review-map recorder {face}{following}"><div class="map-plane">'
            '<div class="map-streets"><i></i><span>湖滨路</span><span>平海路</span></div></div>'
            f'<div class="review-view"><div class="review-toolbar">{close}<strong>{title}</strong>{button}</div>'
            f'<div class="review-viewport">{path(face)}{follow}</div>'
            '<div class="map-credit"><span>50 米</span><span>百度地图</span></div></div>' + panel(face) + '</div>')


def controls(face):
    if face == 'unsaved':
        return action('重试')
    if face in ('default','allowed'):
        return open_recording('continuing' if face == 'allowed' else 'waiting','开始记录')
    if face == 'delivery-failed':
        return link('recording-retry','','重试','page-action primary')+link('recording-finish','','结束','page-action secondary')
    if face not in SUMMARY:
        title = '重试' if face in ('failed','combined') else '继续记录' if face in ('paused','background') else '暂停'
        return (open_recording('paused' if title=='暂停' else 'live', title) +
                link('recording-finish','','结束','page-action secondary'))
    if face == 'saving':
        return ''.join(action(dict(label=x, disabled=True)) for x in ('完成','新建记录'))
    if face == 'none':
        return link('recording-library','','完成','page-action primary',back=True)
    if face in ('single','errors'):
        return (action(dict(label='查看回包',style='primary')) +
                link('recording-library','','返回轨迹库','page-action secondary',back=True))
    # Only enter replay for the matching reference series. Other examples are stills.
    replay = {'saved':'default','archive':'default','embedded':'default','with-pause':'resume','retried':'retry','stationary':'stationary'}
    play = (link('track-replay',replay[face],'轨迹回看','page-action primary')
            if face in replay else action(dict(label='轨迹回看',style='primary')))
    secondary = (link('track-reports','all','查看回包','page-action secondary') if face=='archive'
                 else action('查看回包') if face in BROWSING else open_recording('default','新建记录','secondary'))
    return play+secondary


def panel(face):
    summary = face in SUMMARY
    title = {'allowed':'尚未开始','delivery-failed':'记录中断','default':'尚未开始','waiting':'等待定位','background':'退到后台，已暂停','paused':'已暂停',
             'failed':'记录中断','combined':'记录中断','unsaved':'保存失败','saving':'正在保存','limit':'已达回包上限',
             'interrupted':'中断 · 已恢复','embedded':'仅本次会话'}.get(face,'已保存' if summary else '正在记录')
    meta = {'delivery-failed':'后台定位不可用','continuing':'允许后台','waiting':'尚未收到回包','paused':'最近采用 · 14:20:33',
            'background':'最近采用 · 14:20:33','stale':'位置已过期 · 14:20:33','failed':'缺少定位权限','combined':'缺少定位权限',
            'single':'未形成连续段','errors':'无有效位置','none':'未收到回包','interrupted':'截至最后写入',
            'with-pause':'2 段 · 暂停 1 次','retried':'2 段 · 暂停 0 次'}.get(face, '1 段 · 暂停 0 次' if summary else '1 秒前采样')
    state = 'bad' if face in ('failed','unsaved','combined','delivery-failed') else 'muted' if face in ('default','allowed','background','paused','saving') else 'accent' if face in ('limit','interrupted') else 'ok'
    accepted = 0 if face in NO_FIX else 1 if face=='single' else 9000 if face=='limit' else 17
    unused = 0 if accepted<2 else 1000 if face=='limit' else 2
    errors = 2 if face=='errors' else 0
    elapsed = {'allowed':'00:00','delivery-failed':'00:00','default':'00:00','waiting':'00:03','stale':'01:16','limit':'45:00'}.get(face,'00:35')
    length = '—' if accepted<2 else '0 m' if face=='stationary' else f'{plot.length([i for i in plot.ALL[1:] if i!=8]):.0f} m' if face in SPLIT else '464 m'
    start, end = TIMES.get(face,('14:20:00','15:05:00' if face=='limit' else '14:20:35'))
    labels = [start,'全程  00:'+('00:50' if face in SPLIT else elapsed),end] if summary else ['近 60 秒','−45','−30','−15','截止' if face in ('background','paused','failed','combined') else '现在']
    total = '<small>累计</small>' if accepted+unused+errors<100 else ''
    axis = ''.join(f'<span>{label}</span>' for label in labels)
    if summary:
        menu = link('recording-menu','archive' if face in BROWSING else 'default',icon('pv-more'),'round','记录管理')
        name = link('recording-rename','','湖滨路','rec-title') if face in ('archive','saved') else '2026年12月20日 '+start[:5]
        if face in ('saving','unsaved'):
            menu = '<button class="round" disabled>'+icon('pv-more')+'</button>'
        details = f'<div class="rec-name"><div><small>记录名称</small><strong>{name}</strong></div>{menu}</div>'
    else:
        values = ('—','—','—') if not accepted else ('11 m','1.4 m/s',tracks.both('网络未细分','iOS 系统定位'))
        details = '<div class="rec-values">'+''.join(f'<div><small>{label}</small><strong>{v}</strong></div>' for label,v in zip(('水平精度','原生速度','定位来源'),values))+'</div>'
    notices = {'failed':'定位中断 1 次','retried':'定位中断 1 次','unsaved':'查看错误详情','near-limit':'轨迹存储将满','combined':'轨迹存储将满<br>定位中断 1 次'}
    if face in notices:
        details += link('recording-notices','default' if face=='failed' else face,f'<span>{notices[face]}</span>'+icon('pv-chevron'),'rec-notice')
    status = f'<span>{meta}</span>'
    if face in ('default', 'allowed'):
        choice = '仅前台' if face == 'default' else '后台继续'
        status = link('recording-scope', face, choice+icon('pv-down'), 'rec-scope')
    if face == 'continuing':
        status = '<b class="rec-delivery">允许后台</b><span>1 秒前收到</span>'
    ribbon = marks(face,whole=summary)
    if summary and face in ('background-saved','archive','with-pause','saved'):
        target = {'with-pause':'paused','saved':'foreground'}.get(face,'default')
        if face in BACKGROUND:
            for index,(a,b,kind) in enumerate(background.PERIODS,1):
                ref = link('recording-intervals',f'period-{index}', '', 'bg-hit', background.PHASES[kind]+background.stamp(a))
                ribbon += ref.replace('<a ', f'<a style="left:{a/350:g}%;width:{(b-a)/350:g}%" ')
        else:
            ribbon += link('recording-intervals',target,'','bg-hit','时段明细')
        ribbon = '<div class="rec-ribbon">'+ribbon+'</div>'
        axis = link('recording-intervals',target,axis,'rec-interval-link')
    return (f'<section class="review-panel jade rec-face"><div class="rec-status"><strong class="{state}">●  {title}</strong>{status}</div>'
            f'<div class="rec-duration"><div><small>开启时长</small><strong>00:{elapsed}</strong></div>'
            f'<div><small>轨迹长度</small><b>{length}</b></div></div>'
            f'<div class="rec-counts">{total}<b>↑ 采用　{accepted}</b><b>↓ 未采用　{unused}</b><b class="{"bad" if errors else ""}">× 异常　{errors}</b></div>'
            +ribbon+f'<div class="rec-axis">{axis}</div>'+details
            +'<div class="rec-actions">'+controls(face)+'</div></section>')


def library(face, attrs):
    filtered = face=='filtered'
    result = shortcut('live' if face=='active' else 'paused') if face in ('active','paused') else ''
    if face=='near-limit':
        result += '<p class="rec-caution">存储空间将满，请检查已保存的轨迹。</p>'
    query = '湖滨路' if face=='filtered' else '河坊街' if face=='no-match' else '搜索轨迹名称'
    result += ('<div class="rec-search"><span>'+icon('pv-input-search')+query+'</span>'+
               link('recording-dates','',icon('pv-calendar')+'日期','page-action '+('primary' if filtered else 'secondary'))+'</div>')
    if filtered:
        result += '<p class="rec-dates">2026-12-20</p>'
    empty = {'empty':'还没有已保存的轨迹','no-match':'没有符合条件的轨迹','loading':'正在读取','failure':'读取轨迹失败'}
    if face in empty:
        result += f'<p class="rec-caution">{empty[face]}</p>'
        if face == 'empty':
            result += '<p>在「工具」中打开「轨迹记录」，结束后就能在这里找到。</p>'
        elif face=='no-match':
            result += link('recording-library','default','清除筛选','page-action secondary')
        elif face=='failure':
            result += action('重试')
    else:
        result += '<div class="page-section-title"><h3>2026-12-20</h3></div>'
        items = [('archive','湖滨路','464 m','00:35')]
        for kind, length in [('with-pause','381 m'),('stationary','0 m'),('single','—'),('errors','—')]:
            items.append((kind, ' – '.join(TIMES[kind]),length,'00:35'))
        for kind, name, length, duration in items[:1] if filtered else items:
            drawing = path(kind,True) or '<span>—</span>'
            info = '<small>14:20:00 – 14:20:35</small>' if kind=='archive' else ''
            note = '<small>无有效位置</small>' if kind=='errors' else ''
            row = (f'<i>{drawing}</i><div><strong>{name}</strong>{info}'
                   f'<p><b>{length}</b> 开启　{duration}</p>{note}{marks(kind,whole=True)}</div>'+icon('pv-chevron'))
            result += link('recording',kind,row,'rec-entry')
    return f'<section{attrs} class="track-library">{result}</section>'
