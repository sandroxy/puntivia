"""Reused map, card and sheet compositions for the native history viewer."""
import json

from primitives import e, icon, target_attrs, action, note
import track_plots as plot


def both(android, ios):
    return f'<span data-platform="android">{android}</span><span data-platform="ios">{ios}</span>'


def value(v):
    if isinstance(v, dict):
        return both(e(v['android']),e(v['ios']))
    return e(v)


def link(key, content, state='default', cls='', attrs=''):
    state_attr = f' data-open-state="{e(state)}"' if state else ''
    return f'<a{target_attrs("track-"+key)}{state_attr} class="{cls}"{attrs}>{content}</a>'


def symbol(name, label, operation=''):
    control = f'data-review-action="{operation}"' if operation else 'data-visual-action'
    return f'<button type="button" aria-label="{label}" {control} class="round">{icon("pv-track-"+name)}</button>'


def scene(mode, face, attrs):
    tabs = ''.join(link(key, f'<span class="optical-ink">{name}</span>',None,
                        'active' if mode==key else '', ' aria-current="page"' if mode==key else '')
                   for key,name in [('replay','回看'),('analysis','分析'),('process','处理')])
    drawing = {'replay': plot.playback_map,'analysis': plot.analysis_map,'process': plot.comparison_map}[mode](face)
    follows = face=='following'
    follow = link('replay',icon('pv-track-follow' if not follows else 'pv-track-follow-active'),
                  'default' if follows else 'following','round follow',' aria-label="跟随游标"') if mode=='replay' else symbol('follow','跟随所选位置')
    return (f'<div{attrs} class="map-scene review-map {mode} {face}">'
            '<div class="map-plane"><div class="map-streets"><i></i><span>湖滨路</span><span>平海路</span></div></div>'
            '<div class="review-view"><div class="review-toolbar">'
            f'<a{target_attrs("request-detail")} data-context-back aria-label="收起回看" class="round">{icon("pv-down")}</a>'
            f'<nav data-optical="capsule" data-optical-selector="navigate" data-release="inside" aria-label="轨迹模式">{tabs}</nav>'
            +symbol('full','查看全程')+'</div>'
            f'<div class="review-viewport"><svg viewBox="0 0 320 306" class="track-path" aria-hidden="true">{drawing}</svg>{follow}</div>'
            '<div class="map-credit"><span>50 米</span><span>百度地图</span></div></div>'
            +panel(mode,face)+'</div>')


def panel(mode, face):
    content = {'replay': playback,'analysis': analysis,'process': comparison}[mode](face)
    line = ''
    if mode=='process' and face in plot.LINE_VIEWS:
        line = ' data-levels="'+e(json.dumps(plot.levels(face),separators=(',',':')))+'"'
    return f'<section{line} class="review-panel jade {mode}" data-view="{face}">{content}</section>'


def playback(face):
    resumes = {'resume':'暂停后继续', 'foreground':'从后台返回后继续', 'retry':'定位中断后重试'}
    resumed = face in resumes
    live = face in ('default','following','landscape','playing','scrubbing')
    short, gap = face=='short', resumed or face in ('gap','break')
    elapsed = 15000 if face=='playing' else 16000
    clock = { 'playing':'16.720','receipt':'18.060','short':'02.557' }.get(face,'17.720')
    minute = '14:20'
    if resumed:
        minute, clock = '13:05', '32.720'
    elif face=='stationary':
        minute, clock = '12:06', '28.720'
    kind = {'playing':'估算位置','dwell':'两次观测之间','stationary':'坐标未变','receipt':'采样点 · 接收时间'}.get(face,'采样点')
    length = '0 m' if face=='stationary' else '82 m' if short else '381 m' if gap else '464 m'
    detail = 'estimated' if face in ('playing','dwell') else 'receipt' if face=='receipt' else 'default'
    seek = ('<input type="range" min="0" max="32000" step="1" value="'+str(elapsed)+'" aria-label="回看进度">') if live else ''
    range_percent = elapsed/320 if live else 100 if short else 46.67 if gap else 50
    span = .20925 if short else .8
    ticks = ''
    for i in range(9 if short else 31 if gap else 33):
        major = i%(10 if not short else 5)==0
        label = f'{i/10:.1f}s' if short else f'00:{i:02d}'
        pos = i*2.5 if not gap else 80*i/30
        classes = ('major ' if major else '') + ('recorded' if i%2==0 and not short else '')
        ticks += f'<i style="left:{pos:.4f}%" class="{classes}">'+(f'<span>{label}</span>' if major else '')+'</i>'
    marker = ('<b class="clock-gap">'+('╌' if face=='gap' else '∕∕')+'</b>' if gap else
              '<b class="clock-dwell"></b>' if face in ('stationary','dwell') else '')
    segment = '第 2 / 2 段' if gap else '第 1 / 1 段'
    if resumed:
        segment = f'2/2<span class="resume-reason"> · {resumes[face]}</span><span class="resume-duration"> 15 秒</span>'
    buttons = (link('details',icon('pv-notice-info'),detail,'round',' aria-label="回看详情"')
               +symbol('previous','上一点','previous' if live else '')
               +(f'<button type="button" aria-label="播放" class="round toggle" data-review-action="toggle">{icon("pv-track-play")}{icon("pv-track-pause")}</button>' if live else symbol('play','播放'))
               +symbol('next','下一点','next' if live else '')
               +'<button type="button" class="round" data-review-action="rate">1×</button>')
    return (f'<div class="clock-title"><span>12 月 20 日 · <b>{kind}</b></span><span>轨迹长度</span></div>'
            f'<div class="review-values"><span class="review-time">{minute}:{clock[:2]}<small>.{clock[3:]}</small></span>'
            f'<span class="review-length">{length}</span></div>'
            f'<div class="play-ruler" style="--progress:{range_percent}%;--span:{span}"><div class="time-ticks">{ticks}{marker}</div>'
            f'<div class="play-rail"><span></span></div>{seek}</div>'
            f'<div class="review-scale"><span>{"00:00.837" if short else "00:14" if gap else "00:15" if face=="playing" else "00:16"}</span>'
            f'<b>{segment}</b><span>{"00:00.837" if short else "00:30" if gap else "00:32"}</span></div>'
            f'<div class="review-buttons play-buttons">{buttons}</div>')


def heading(key, title, context, state='default'):
    return link(key, title+icon('pv-down'),state,'metric-button')+f'<span>{context}</span>'


def tabs(options, selected, mode='analysis'):
    return '<div class="metric-tabs">'+''.join(link(mode,text,key,'chosen' if key==selected else '') for key,text in options)+'</div>'


def arrows(left,right):
    return ('<div class="review-buttons">'+symbol('previous','上一个')+left+right+symbol('next','下一个')+'</div>')


def analysis(face):
    index = plot.selection(face)
    clock = f'采样时间  14:20:{1+2*index:02d}.720'
    system = 'iOS 系统定位'
    network = both('网络未细分',system)
    pair, point = f'{index} → {index+1}', f'点 {index+1}'
    details = 'summary'
    view = 'default'
    key = 'default'
    tone = 'teal'
    if face in ('accuracy','missing','largest'):
        title,context,top = '水平精度',point,clock
        reading = '未记录' if face=='missing' else f'{plot.ACCURACY[index]}.0 m'
        right = both('Wi-Fi',system) if face in ('missing','largest') else network
        selector = '<div class="single-stat">已记录  16 / 17 <span>范围  5.0–24.0 m</span></div>'
        view,key,peak,summary,tone = 'accuracy','largest','最大半径 24.0 m','中位数 8.0 m','blue'
    elif face in ('interval','received','unknown','reversed'):
        received = face=='received'
        title,context = ('接收间隔' if received else '采样间隔'),pair
        top,right = ('采样间隔','2.000 s') if received else ('接收间隔','2.240 s')
        reading = {'unknown':'未记录','reversed':'时刻倒退','received':'2.240 s'}.get(face,'2.000 s')
        selector = tabs([('interval','采样'),('received','接收')],'received' if received else 'interval')
        selector = selector[:-6]+link('reports','中间 2 条  ›',cls='trace-link')+'</div>'
        view,key,summary='interval','received' if received else 'interval','中位数 2.000 s'
        peak,tone = ('最长 2.240 s','amber') if received else ('最长 2.000 s','blue')
    elif face in ('between','reported','zero','unavailable'):
        single = face in ('reported','zero')
        title,context = ('原生速度',point) if single else ('点间速度',pair)
        reading = {'reported':'1.60 m/s','zero':'0.00 m/s','unavailable':'无法计算'}.get(face,'41.05 m/s')
        top,right = ('点间速度  ·  '+pair,'41.05 m/s') if single else ('原生速度  ·  '+point,'1.60 m/s')
        if face=='zero':
            top,right='点间速度  ·  1 → 2','10.82 m/s'
        view = key = tone = 'reported' if single else 'between'
        selector = tabs([('reported','原生速度'),('between','点间速度')],view)
        selector = selector[:-6]+link('reports','本点回包  ›' if single else '点对回包  ›','point' if single else 'default','trace-link')+'</div>'
        summary,peak = ('中位数 1.25 m/s','峰值 1.60 m/s') if single else ('平均速度 14.49 m/s','峰值 41.05 m/s')
    elif face in ('source','isolated'):
        title,context,top = '来源分布',point,clock
        reading = both('网络未细分','系统定位')
        right = both('8 / 17  ·  47.1%','17 / 17  ·  100.0%')
        direct = link('reports','本点回包  ›','point','trace-link')
        android = tabs([('source','全部'),('isolated','只看此类')],face)
        selector = both(android[:-6]+direct+'</div>','<div class="single-stat">仅记录到一种标签'+direct+'</div>')
        details,peak,summary,tone = 'sources','相邻点距','来源统计','source'
    else:
        title,top = '相邻点距','采样间隔  2.000 s'
        same = face=='same'
        context,reading = pair,f'{plot.DISTANCES[index-1]:.1f} m'
        right = network if same else both('Wi-Fi → 网络未细分',system)
        key = 'same' if same else 'default'
        if face=='empty':
            context,reading,top,right='','—','','没有来源标签变化'
        selected = 'changed' if face=='empty' else face
        count = 0 if face=='empty' else 5
        selector = tabs([('default','全部  16'),('changed',both('标签变化  '+str(count),'标签变化  0')),('same',both('标签相同  11','标签相同  16'))],selected)
        selector = selector.replace('data-open-state="changed"','data-open-state="changed" data-ios-state="empty"')
        peak = both('峰值 81.4 m','峰值 82.1 m') if same else '峰值 82.1 m'
        summary = '累计连线 463.6 m' if face=='default' else '连线占比 '+('—' if face=='empty' else both('64.4%','100.0%') if same else '35.6%')
    left = link(details,summary+' ↗',view,'metric-stat')
    right_action=link('analysis',peak,key,'metric-stat') if face!='empty' else '<button disabled>峰值 —</button>'
    number = link('metrics',reading,cls='metric-number')
    return (f'<div class="analysis-read {tone}"><div class="metric-header"><div>{heading("metrics",title,context)}</div><span>{top}</span></div>'
            f'<div class="review-values">{number}<span class="metric-secondary">{right}</span></div></div>'
            + plot.graph(face) + '<div class="review-scale"><span>00:00</span><b>'+f'00:{2*index:02d}'+'</b><span>00:32</span></div>'
            +selector+arrows(left,right_action))


def comparison(face):
    drawing = face in plot.LINE_VIEWS
    tuning = face in ('line','tune','applied','applied-zero')
    processed = plot.levels(face) is plot.PROCESSED
    if drawing:
        levels = plot.levels(face)
        pos = 0 if face in ('line','applied-zero') else 3
        first,second = len(levels[0]),len(levels[pos])
        header = heading('method','绘线抽稀','处理后' if processed else '原始')
        detail = '顶点减少  '+f'{1-second/first:.1%}'
        decision = link('vertices','<span>点 2</span><b>省略 2 点</b><span>14:20:03.720  ›</span>','result' if processed else 'default','review-decision')
        suffix = '-result' if processed else ''
        options = tabs([(k+suffix,t) for k,t in [('full','完整线'),('compare','叠加'),('simplified','抽稀线')]],face,'process')
        buttons = arrows(link('process','容差  5 m','applied' if processed else 'tune','metric-stat'),
                         link('vertices','找变化  5' if processed else '找变化  4','result' if processed else 'default','metric-stat'))
    else:
        raw = face=='default'
        first = '463.6 m'
        second = {'default':first,'singletons':'无连续段','none':'无保留点','cut':'300.0 m'}.get(face,'344.1 m')
        header = heading('method','规则对照','原始 17','off' if raw else 'disabled' if face in ('singletons','none') else 'default')
        detail = '保留 · '+str(17 if raw or face=='singletons' else 0 if face=='none' else 16)+' 点'
        reason = {'default':'保留','cut':'精度超限','singletons':'间隔断开','none':'精度超限'}.get(face,'孤立跳点')
        evidence = {'default':'kept','cut':'cut','singletons':'separate','none':'removed'}.get(face,'default')
        decision = link('decision',f'<span>点 9</span><b>{reason}</b><span>14:20:17.720  ›</span>',evidence,'review-decision')
        options = tabs([('raw','原始'),('overlay','叠加'),('result','处理后')],face if face in ('raw','result') else 'overlay','process')
        changes=0 if raw else 17 if face=='none' else 16 if face=='singletons' else 1
        jump = link('decision',f'找变化  {changes}',evidence,'metric-stat') if changes>1 else f'<button disabled>找变化  {changes}</button>'
        buttons = arrows(link('rules','处理规则'+('  1' if not raw else ''),cls='metric-stat'),jump)
    top = (f'<div class="metric-header"><div>{header}</div><span class="result-caption">{detail}</span></div>'
           f'<div class="review-values comparison-values"><span>{first}</span><small>→</small><span>{second}</span></div>')
    if not tuning:
        return top+plot.twin(face)+decision+options+buttons
    labels = ''.join(f'<span>{v}</span>' for v in plot.TOLERANCES)
    return (top+plot.twin(face)+f'<div class="tolerance"><div>绘线容差<b>{plot.TOLERANCES[pos]} m</b></div>'
            f'<div class="tolerance-slider"><input type="range" min="0" max="6" value="{pos}" style="--level:{pos/6:.4%}" aria-label="绘线容差"><div>{labels}</div></div></div>'
            '<div class="review-buttons adjust">'+link('process','恢复原线',face,'metric-stat',' data-reset-line')
            +link('tolerance','精确输入',cls='metric-stat')
            +link('process','完成','compare-result' if processed else 'compare','metric-stat')+'</div>')


def facts(heading, items):
    rows = ''.join(f'<div><dt>{e(k)}</dt><dd>{value(v)}</dd></div>' for k,v in items)
    return f'<div class="track-facts"><strong>{e(heading)}</strong><dl>{rows}</dl></div>'


def choice(row):
    body = f'<span>{e(row["label"])}<small>{e(row["hint"])}</small></span><b>{value(row.get("value",""))}</b>'
    if row.get('selected'):
        body+=icon('pv-check')
    return (f'<a{target_attrs(row["target"])} data-open-state="{e(row["state"])}"'
            f' class="metric-choice {"chosen" if row.get("selected") else ""}"'
            + (' aria-disabled="true"' if row.get('disabled') else '') + f'>{body}</a>')


def sources(android):
    indices = plot.NETWORK if android else plot.ALL
    valid,radius,count,length,peak = plot.source_stats(indices)
    label = '网络未细分' if android else '系统定位'
    explanation = '网络未细分表示记录中没有更细的网络标签，无法据此判断信号来源。' if android else '系统定位没有进一步标明信号来源。'
    choices = link('analysis','只看所选来源','isolated','metric-stat') if android else ''
    return (facts('回看点数占比',[('Wi-Fi','9 / 17  ·  52.9%'),('网络未细分','8 / 17  ·  47.1%')] if android else [('系统定位','17 / 17  ·  100.0%')])
            +facts(label,[('有精度读数的点',valid),('水平精度中位数',f'{radius:.1f} m'),
                          ('同标签相邻点对',count),('累计连线',f'{length:.1f} m'),('最大点距',f'{peak:.1f} m')])
            +note(explanation)+'<div class="review-buttons">'+choices
            +link('analysis','查看最大点距','same' if android else 'default','metric-stat')+'</div>')


def clocks(n):
    index = n-1 if n<9 else n-3
    sample = 1720 + 2000*index
    if n in (9,10):
        sample = 13720
    received = {9:16120,10:16620,11:18060}.get(n,sample+100)
    def stamp(ms):
        return f'14:20:{ms//1000:02d}.{ms%1000:03d}'
    return stamp(sample),stamp(received),received-sample


def report_label(n):
    return '未采用 · 采样时间早于上一条' if n in (9,10) else f'点 {n if n<9 else n-2}'


def report_entry(n):
    k = n-1 if n<9 else n-3
    source = '网络未细分' if k in plot.NETWORK else 'Wi-Fi'
    accuracy = plot.ACCURACY[k]
    return (both(source,'iOS 系统定位')+
            (f'  ·  ± {accuracy:.1f} m' if accuracy is not None else ''))


def reports(face):
    if face=='unplayable':
        return (facts('全部回包  ·  2',[('已采用','1'),('未采用','0'),('失败','1')])
                +facts('#1  已采用 · 未入段',[('采样时刻','14:20:01.720'),('接收时刻','14:20:01.820')])
                +facts('#2  失败',[('采样时刻','未记录'),('接收时刻','14:20:03.940')]))
    if face=='reversed':
        return facts('回包 8 – 9',[('采样间隔','时刻倒退'),('接收间隔','2.000 s')])+note('采样顺序倒退，原记录仍可查看。')
    start,end = {'point':(11,11),'all':(1,19),'range':(8,12),'start':(1,4)}.get(face,(8,11))
    if face.startswith('start-'):
        stop = int(face.split('-')[1])
        end = stop + (2 if stop>=9 else 0)
    all_reports = face=='all'
    title = f'回包 {start} – {end}' if start!=end else '1 条'
    switch = link('reports','当前点对' if all_reports else '全部回包 · 19','default' if all_reports else 'all','metric-stat')
    body = f'<div class="report-scope"><strong>{title}</strong>{switch}</div>'
    if start<end and not all_reports:
        a,b = ('4.000','4.000') if face=='range' else ('2.000','2.240')
        if face.startswith('start'):
            a=b=f'{(end-1-(2 if end>9 else 0))*2}.000'
        body += f'<div class="report-deltas"><span>采样间隔<b>{a} s</b></span><span>接收间隔<b>{b} s</b></span></div>'
    else:
        body+=facts('回包状态',[('已采用',end-start+1-(2 if all_reports else 0)),('未采用',2 if all_reports else 0),('失败',0)])
    body+='<div class="report-sequence">'
    for n in range(start,end+1):
        if n==9:
            open_run = face=='expanded'
            body+=link('reports','<b>#9 – 10  ·  未采用</b>采样时间早于上一条<small>'+('收起' if open_run else '展开 2 条')+'</small>',
                       'default' if open_run else 'expanded','report-item run')
        if n in (9,10) and face!='expanded':
            continue
        sample,received,_=clocks(n)
        content=(f'<b>#{n}  ·  {report_label(n)}</b>'
                 f'<div><span>采样时刻<strong>{sample}</strong></span><span>接收时刻<strong>{received}</strong></span></div>'
                 f'<small>{report_entry(n)}</small>')
        detail = {8:'first',9:'old',10:'repeated',11:'default',12:'last'}.get(n)
        body+=link('report',content+icon('pv-chevron'),detail,'report-item') if detail else f'<div class="report-item">{content}</div>'
    return body+'</div>'+note('按回包顺序排列。序号仅对应打开时仍保留的记录。')


def report_detail(face):
    n = {'first':8,'old':9,'repeated':10,'last':12}.get(face,11)
    sample,received,delta=clocks(n)
    body=f'<strong>#{n}  ·  {report_label(n)}</strong><p>{report_entry(n)}</p>'
    pairs = [('采样时刻','未记录' if face=='legacy' else sample),('接收时刻',received)]
    if face!='legacy':
        pairs.append(('采样至接收',f'{delta} ms'))
    body+=facts('12 月 20 日',pairs)
    if face!='legacy':
        body+=note('此间隔可能包含缓存和设备时钟差异，不等同于网络耗时。')
    if n==11 and face!='legacy':
        body+=action(dict(label='在回看中定位到第 9 点',style='primary',target='track-replay'))
    if face=='expired':
        return body+note('原记录已不在保留范围内，仅展示打开时的快照。')
    if face=='failed':
        return body+note('历史记录暂时无法保存或读取 · 存储不可用','danger')+link('report','重试',cls='metric-stat')
    if face=='legacy':
        return body+note('原始记录未保留采样时间。')
    k = n-1 if n<9 else n-3
    source={'android':'网络定位','ios':'iOS 系统定位'}
    expanded=' open' if face=='raw' else ''
    fields=[('水平精度',f'{plot.ACCURACY[k]:.1f} m'),('原生速度',f'{plot.SPEED[k]:.2f} m/s')]
    coordinates=[('GCJ-02','120.16312580, 30.26043780')] if n==11 else []
    return (body+facts('原始记录',[('定位来源',source)]+coordinates)
            +f'<details{expanded}><summary>原始字段</summary>'+facts('原始字段',fields)
            +facts('当时下发参数',[('坐标系','GCJ-02')])
            +facts('当时实际配置',[('请求地址','开启')])+'</details>')


def reading(b):
    kind=b['type']
    if kind=='track-menu':
        return ''.join(choice(item) for item in b['items'])
    if kind=='track-facts':
        return facts(b['heading'],[(x['label'],x['value']) for x in b['items']])
    if kind=='track-sources':
        return both(sources(True),sources(False))
    if kind=='track-reports':
        return reports(b['face'])
    if kind=='track-report':
        return report_detail(b['face'])
    raise ValueError('Unknown track reading: '+kind)
