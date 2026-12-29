"""Receipt-time examples for background sessions and saved recordings in the offline atlas."""
from primitives import action, e, icon, target_attrs
import tracks

# The saved recording and replay share all 19 report identities. Times are milliseconds.
REPORTS = tuple((int(tracks.clocks(i)[1][-6:].replace('.', '')), 'unused' if i in (9, 10) else 'accepted')
                for i in range(1, 20))
PERIODS = ((0, 12000, 'front'), (12000, 22000, 'back'), (22000, 26000, 'front'),
           (26000, 30000, 'back'), (30000, 35000, 'front'))
PHASES = {'front': '前台', 'back': '后台', 'pause': '手动暂停', 'unknown': '状态未知'}


def link(page, text, state='', css='', label=''):
    attr = target_attrs(page)
    if state:
        attr += f' data-open-state="{e(state)}"'
    if label:
        attr += f' aria-label="{e(label)}"'
    return f'<a{attr} class="{e(css)}">{text}</a>'


def stamp(t, precise=False):
    minute, millis = divmod(t, 60000)
    return f'14:{20+minute:02}:{millis//1000:02}' + (f'.{millis%1000:03}' if precise else '')


def span(ms):
    return f'{ms/1000:.3f} s'


def slice_rows(rows, period):
    a, b, phase = period
    return [(t, k) for t, k in rows if a <= t < b]


def scale(rows, periods, left, right, selected=None, compact=False, page='', incomplete=False):
    """A single chart coordinate system keeps ticks, interval edges and the expansion aligned."""
    height = 30 if compact else 180 if selected is not None else 77
    def x(t):
        return 5 + 290 * (t - left) / (right - left)

    def ticks(values, origin, stop, y):
        axis = f'<path d="M5 {y}h290" class="bg-axis"/>'
        if not compact:
            axis += ''.join(f'<path d="M{i} {y-24}v48" class="bg-grid"/>' for i in range(5, 296, 29))
        columns = {}
        for t, kind in values:
            if origin <= t <= stop:
                col = round((t-origin)/(stop-origin)*96)
                columns[col, kind] = columns.get((col, kind), 0) + 1
        for (column, kind), count in columns.items():
            cx = 5 + column * 290/96
            h = (8 if compact else 17) + min(4 if compact else 10, count - 1)
            d = {'accepted': f'M0 -2v-{h}', 'unused': f'M0 2v{h}', 'error': 'M-2 -2l4 4m0 -4l-4 4'}[kind]
            axis += f'<path d="{d}" transform="translate({cx:g} {y})" class="tick {kind}"/>'
            if kind == 'accepted' and not compact:
                axis += f'<circle cx="{cx:g}" cy="{y-h-2}" r="1.7" fill="var(--rec-signal)"/>'
        return axis

    drawing = ''
    hits = ''
    for index, (start, end, phase) in enumerate(periods):
        a, b = x(start), x(end)
        if phase != 'front' or selected == index:
            drawing += (f'<g class="band {phase}"><rect x="{a:g}" y="3" width="{b-a:g}" height="{26 if compact else 66}"/>'
                        f'<path d="M{a:g} 3h{b-a:g}" stroke="currentColor"/></g>')
        if page and len(periods) > 1:
            hits += link(page, '', f'period-{index+1}', 'bg-hit', f'{PHASES[phase]} {stamp(start)}').replace(
                '<a ', f'<a style="left:{a/3:g}%;width:{(b-a)/3:g}%" ')
    if incomplete:
        drawing += ''.join(f'<path d="M{i} 65l23 -58" class="bg-incomplete"/>' for i in range(-15,295,7))
    drawing += ticks(rows, left, right, 15 if compact else 37)
    if selected is not None:
        period = periods[selected]
        start, end, kind = period
        a, b = x(start), x(end)
        path = f'M{a:g} 70 C{a:g} 93 5 96 5 114 H295 C295 96 {b:g} 93 {b:g} 70 Z'
        drawing += (f'<path class="bg-beam {kind}" d="{path}"/>'
                    + ticks(slice_rows(rows, period), start, end, 146))
    return (f'<div class="bg-plot{" compact" if compact else ""}{" expanded" if selected is not None else ""}">'
            f'<svg viewBox="0 0 300 {height}" preserveAspectRatio="none" aria-hidden="true">{drawing}</svg>{hits}</div>')


def outcomes(rows):
    return '<div class="bg-totals">' + ''.join(
        f'<div><strong>{sum(k == kind for _, k in rows)}</strong><small><b class="{kind}">{glyph}</b>{label}</small></div>'
        for kind, glyph, label in [('accepted', '⊥', '已采用'), ('unused', '⊤', '未采用'), ('error', '×', '未能定位')]) + '</div>'


def rule(name, value):
    return f'<div class="bg-rule"><span>{name}</span><b>{value}</b></div>'


def axis(start, end, precise=False):
    return f'<div class="bg-axis-time"><span>{stamp(start,precise)}</span><span>{stamp(end,precise)}</span></div>'


def tasks():
    body = '<small>最近 60 秒回包</small>'
    for page, state, label, status, values in [
        ('recording', 'continuing', '轨迹记录', '正在记录', REPORTS),
        ('background', 'default', '后台定位', '任务进行中', REPORTS)]:
        body += link(page, f'<div><b>{label}<em>{status}</em></b>' + scale(values, (), -25000, 35000, compact=True)
                     + f'<small>最近收到 {stamp(values[-1][0])}<span>累计 {len(values)} 条</span></small></div>'
                     + icon('pv-chevron'), state, 'bg-choice ' + page)
    return body


END_LABELS = {
    'ended': '已正常结束',
    'access': '定位访问已中断',
    'consent-ended': '已撤回隐私同意，任务结束',
    'services-off': '系统定位服务已关闭，任务结束',
    'failure': '定位异常，任务已结束',
    'interrupted': '上次进程已结束，停止时间未知',
}


def watch(face):
    idle, waiting = face == 'idle', face == 'waiting'
    live = face in ('default', 'waiting')
    interrupted = face == 'interrupted'
    status = '尚未开始' if idle else END_LABELS.get(face, '任务进行中')
    rows = () if idle or waiting else REPORTS
    if interrupted:
        rows = REPORTS[:-1]
    if face == 'failure':
        rows = ((1730, 'error'),)
    stopped = 3000 if face in ('waiting','failure') else 35000
    periods = () if idle or waiting or face == 'failure' else PERIODS
    face_html = f'<b>{status}</b>'
    if rows:
        sample = rows[-1][0]
        face_html += (f'<small>最近收到 · 12 月 20 日</small><strong class="bg-clock">{stamp(sample)}'
                      f'<em>.{sample%1000:03}</em></strong>')
    if waiting:
        face_html += '<p>尚未收到定位回调</p>'
    if live:
        face_html += '<small>离开本页后，后台定位仍会继续。</small>'
    if interrupted:
        face_html += '<small>统计截至上次保存，留存的回包可能更新。</small>'
    else:
        start = max(0, stopped - 60000)
        face_html += ('<small class="bg-key">回包分布<span>后台时段</span></small>'
                      + scale(rows, periods, start, stopped) + ('' if idle else axis(start, stopped)))
    body = '<div class="bg-face jade">' + face_html + ('' if idle else outcomes(rows)) + '</div>'
    if not idle:
        n = sum(len(slice_rows(rows, p)) for p in periods if p[2] == 'back')
        body += ('<div class="bg-heading"><h3>最近一次定位任务</h3>' +
                 link('background-detail', icon('pv-pulse')+'任务详情', face, 'page-action secondary') + '</div>'
                 '<div class="bg-facts">' + rule('开始时间', stamp(0)) + rule('定位回调总数', len(rows))
                 + rule('其中在后台收到', n)
                 + (rule('结束时间',stamp(stopped)) if not live and not interrupted else '')
                 + link('background-records','本次定位记录'+icon('pv-chevron'),
                        'empty' if waiting else 'default','bg-rule') + '</div>')
        if face == 'consent-ended':
            body += '<small class="bg-problem">privacy · consentRequired</small>'
    body += '<small class="bg-note">刻线按接收时间显示最近一分钟的回包，计数涵盖整次任务。后台可能没有回包。记录按历史页规则保留，强制退出后需重新开启。</small>'
    if not idle:
        body += ('<h3>历史任务</h3><div class="bg-facts bg-archive">'
                 + link('background-records','<div><b>2026-12-19　14:20:00</b><small>已正常结束 · 00:35</small>'
                        '<small>已采用 17 · 未采用 2 · 未能定位 0</small></div>'+icon('pv-chevron'), 'past', 'bg-rule')
                 + link('background-detail',scale(REPORTS, PERIODS, 0, 35000, compact=True)+icon('pv-pulse'),
                        'past','bg-rule','查看历史任务详情') + '</div>')
    return body


def detail(face, recording):
    page = 'recording-intervals' if recording else 'background-detail'
    selected = int(face.split('-')[-1])-1 if face.startswith('period-') else None
    live = (face in ('default','waiting','silent') or selected is not None) and not recording
    label = '记录摘要' if recording else END_LABELS.get(face, '任务进行中' if live else '已正常结束')
    rows = REPORTS
    periods = PERIODS
    if face in ('waiting', 'failure'):
        periods = ((0, 3000, 'front'),)
        rows = () if face == 'waiting' else ((1730, 'error'),)
    elif face == 'silent':
        rows = ()
    elif face == 'partial':
        rows = rows[9:]
    elif face == 'paused':
        periods = ((0,17000,'front'),(17000,32000,'pause'),(32000,50000,'front'))
        rows = tuple((t if t < 17000 else t+15000, c) for t,c in rows)
        selected = 1
    elif face == 'foreground':
        periods = ((0,35000,'front'),)
    elif face == 'unknown':
        periods = ((0,35000,'unknown'),)
    elif face == 'interrupted':
        periods = PERIODS[:-1] + ((30000, REPORTS[-1][0], 'front'),)
    elif face == 'dense':
        periods = tuple((i*500,(i+1)*500,'back' if i%2 else 'front') for i in range(70))
        rows = tuple((i*3,'unused' if i%7==0 else 'accepted') for i in range(10000))
    end = periods[-1][1]
    saved = REPORTS if face == 'partial' else REPORTS[:-1] if face == 'interrupted' else rows
    total = len(saved)
    background = sum(len(slice_rows(saved, p)) for p in periods if p[2]=='back')
    ms = sum(b-a for a,b,k in periods if k=='back')
    duration = '—' if face in ('interrupted','unknown') else f'00:{ms//1000:02}<em>.{ms%1000:03}</em>'
    if recording and face == 'unknown':
        background = '—'
    date = '12 月 19 日' if face == 'past' else '12 月 20 日'
    content = f'<div class="bg-status"><b>{label}</b><small>{date}</small></div>'
    if face == 'interrupted':
        content += '<small>统计截至上次保存，留存的回包可能更新。</small>'
    content += (f'<div class="bg-values"><div><small>后台时长</small><strong>{duration}</strong></div>'
                f'<div><small>后台收到 / 全程</small><strong>{background}<em> / {total}</em></strong></div></div>')
    if live:
        content += f'<small class="bg-captured">截至 {stamp(end)}</small>'
    sample = face in ('default', 'ended', 'past') or face.startswith('period-')
    partial = face in ('partial', 'interrupted')
    content += axis(0, end) + scale(rows, periods, 0, end, selected,
                                   page=page if sample else '', incomplete=partial)
    qty = '当前留存' if partial else '收到'
    subset = rows
    heading = '全程'
    switch = '<small class="bg-prompt">点选时段展开</small>' if len(periods)>1 else ''
    a, b, kind = 0, end, 'all'
    if selected is not None:
        a, b, kind = periods[selected]
        subset = slice_rows(rows, periods[selected])
        heading = f'{PHASES[kind]} · {span(b-a)}'
        content += axis(a, b, True)
        switch = link(page, '全程', 'default', 'page-action secondary') if sample else action('全程')
    count = f'<small>{qty} {len(subset)}</small>' if kind != 'pause' else ''
    content += f'<div class="bg-scope"><div><b>{heading}</b> {count}</div>{switch}</div>'
    if kind != 'pause':
        content += outcomes(subset)
    if partial:
        content += '<small class="bg-note">只统计留存的回包，无法据此判断空白时段是否收到回包。</small>'
    if face == 'interrupted':
        content += '<small>只显示到最后一次有记录的时刻。</small>'
    if face == 'unknown':
        content += '<small>部分时段缺少前后台记录。</small>'
    if kind == 'pause':
        content += '<small>此时段没有记录，暂停和中断时长不计入回包间隔。</small>'
    elif not subset:
        content += '<small>这段时间没有收到回包</small>'
    elif not partial and face != 'unknown':
        gaps = [q[0]-p[0] for p,q in zip(subset, subset[1:])]
        if gaps:
            content += rule('最长接收间隔', span(max(gaps)))
        content += rule('首包前等待', span(subset[0][0]-a)) + rule('末包后等待', span(b-subset[-1][0]))
    if subset:
        mode = 'period-'+str(selected+1) if selected is not None else 'default'
        view = f'查看回包 · {len(subset)}'
        reports = link('background-reports',view,mode,'page-action secondary') if sample else action(view)
        play = '回看本段' if selected is not None else '回看全程'
        replay = link('track-replay',play,'default','page-action secondary') if sample and selected is None else action(play)
        can_play = sum(k == 'accepted' for _,k in subset) >= 2
        content += '<div class="bg-actions">'+reports+(replay if can_play else '')+'</div>'
        if not can_play:
            content += '<small>没有可连续回看的两个定位点。</small>'
    title = '时段明细' if recording else '前后台区间'
    listing = ''
    for i, period in enumerate(periods):
        a, b, kind = period
        here = i == selected
        count = f'<span>{qty} {len(slice_rows(rows, period))}</span>' if kind != 'pause' else ''
        line = (f'<div><b><em>{PHASES[kind]}</em> {span(b-a)}{count}</b>'
                f'<small>{stamp(a,here)} – {stamp(b,here)}</small></div>')
        if len(periods)>1:
            line += icon('pv-up' if here else 'pv-chevron')
        css = 'bg-period ' + kind + (' selected' if here else '')
        listing += (link(page,line,'period-'+str(i+1),css) if sample
                    else f'<div class="{css}">{line}</div>')
    return (f'<div class="bg-face jade">{content}</div><div class="bg-heading"><h3>{title}</h3>'
            f'<small>{len(periods)}</small></div><div class="bg-periods">{listing}</div>')


def history():
    items = []
    for n, (_, status) in enumerate(REPORTS, 1):
        k = n-1 if n<9 else n-3
        _,received,_ = tracks.clocks(n)
        accuracy = tracks.plot.ACCURACY[k]
        item = dict(stamp=received, value=f'±{accuracy:.1f} m' if accuracy is not None else '',
                    target='history-record')
        if status == 'unused':
            item.update(label='未采用', tone='warning', state='discarded', detail='早于已采用的采样')
        else:
            item.update(label='已采用', tone='success', details={
                'android':'网络未细分' if k in tracks.plot.NETWORK else 'Wi-Fi', 'ios':'iOS 系统定位'})
        items.append(item)
    return items[::-1]


def evidence(face):
    part = PERIODS[int(face.split('-')[1])-1] if face.startswith('period-') else (0,35000,'all')
    a, b, kind = part
    subset = slice_rows(REPORTS, part)
    label = PHASES.get(kind, '全程')
    content = (f'<b class="bg-caption">{label} · {stamp(a,True)} – {stamp(b,True)}</b>'
               + scale(subset, [(a,b,kind)] if kind=='back' else [], a,b,compact=True)
               + outcomes(subset) + '<small>按接收顺序排列，序号从本段第一条留存回包算起。</small>')
    content += '<div class="report-sequence">'
    point = 0
    for i,(t,k) in enumerate(subset,1):
        ordinal = REPORTS.index((t,k))+1
        sample, received, delay = tracks.clocks(ordinal)
        if k == 'accepted':
            point += 1
        label = f'点 {point}' if k == 'accepted' else '未采用 · 采样时间早于上一条'
        content += (f'<details class="report-item"><summary><b>#{i}　{label}</b>'
                    f'<div><span>采样时间<strong>{sample}</strong></span>'
                    f'<span>接收时间<strong>{received}</strong></span></div>'
                    f'<small>{tracks.report_entry(ordinal)}</small>'+icon('pv-chevron')+'</summary>'
                    + rule('采样至接收',f'{delay} ms')
                    + '<small>此间隔可能包含缓存和设备时钟差异，不等同于网络耗时。</small></details>')
    return content+'</div>'


def render(block, attrs):
    mode, face = block['mode'], block['face']
    if mode in ('scope','retry'):
        retry = mode == 'retry'
        content = '<p>后台定位未能启用。可以重试，或仅在前台继续本次记录。</p>' if retry else ''
        choices = [('live' if retry else 'default', '仅在前台继续' if retry else '暂停记录',
                    '收起页面不影响记录。离开应用后暂停，需手动继续。'),
                   ('continuing' if retry else 'allowed', '重试后台定位' if retry else '继续记录',
                    '在后台继续定位，可能增加耗电。系统可能限制更新。')]
        for state, label, hint in choices:
            desc = '' if retry else f'<small>{hint}</small>'
            mark = '<span>✓</span>' if state == face else ''
            content += link('recording', f'<div><b>{label}</b>{desc}</div>{mark}', state, 'bg-choice')
    elif mode == 'start':
        content = '<b>开始时间 · 14:20:00</b>'
    elif mode == 'tasks':
        content = tasks()
    elif mode == 'live':
        content = watch(face)
    elif mode == 'reports':
        content = evidence(face)
    else:
        content = detail(face, mode == 'archive')
    return f'<section{attrs} class="bg-session {mode}">{content}</section>'
