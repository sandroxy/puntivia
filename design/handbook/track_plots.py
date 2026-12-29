"""A shared illustration in local metres, not device locations or a map projection."""
from math import dist, sqrt, atan2, degrees
from statistics import median

POINTS = [(44,270),(62,258),(80,247),(102,238),(112,219),(116,201),(120,180),(137,166),
          (205,212),(171,138),(185,125),(191,107),(197,89),(225,82),(246,88),(267,94),(286,86)]
ALL = list(range(len(POINTS)))
RETAINED = [i for i in ALL if i != 8]
ACCURACY = [6,5,8,10,9,None,8,7,12,8,6,9,24,8,5,7,11]
SPEED = [0,1.1,0.8,1.4,1.6,None,1.1,1.2,1.6,1.3,1.1,1.5,1.2,1.3,1.6,1.2,1.4]
NETWORK = {3,4,8,9,10,14,15,16}
DISTANCES = [dist(a,b) for a,b in zip(POINTS,POINTS[1:])]
CHANGED = [i for i in ALL[1:] if (i in NETWORK) != (i-1 in NETWORK)]
SAME = [i for i in ALL[1:] if i not in CHANGED]
LINE_VIEWS = ('line','tune','applied','full','compare','simplified','simplified-result','compare-result','full-result','applied-zero')
TOLERANCES = [0,1,2,5,10,20,50]
# Pre-drawn vertex selections for the seven labelled positions, not a second line engine.
RAW = [ALL, [0,2,3,4,6,7,8,9,10,12,13,15,16], [0,2,3,4,6,7,8,9,10,12,13,15,16],
       [0,3,6,7,8,9,10,12,13,15,16], [0,3,7,8,9,12,16], [0,3,7,8,9,12,16], [0,7,8,12,16]]
PROCESSED = [RETAINED, [0,2,3,4,6,10,12,13,15,16], [0,2,3,4,6,10,12,13,15,16],
             [0,3,6,10,12,13,15,16], [0,3,6,10,12,16], [0,3,12,16], [0,12,16]]


def levels(face):
    return PROCESSED if face in ('applied','simplified-result','compare-result','full-result','applied-zero') else RAW


def length(ends):
    return sum(DISTANCES[i-1] for i in ends)


def source_stats(indices):
    pairs = [i for i in indices if i-1 in indices]
    values = [ACCURACY[i] for i in indices if ACCURACY[i] is not None]
    return len(values),median(values) if values else None,len(pairs),length(pairs),max((DISTANCES[i-1] for i in pairs),default=None)


def poly(indices, cls):
    xy = ' '.join(f'{POINTS[i][0]},{POINTS[i][1]}' for i in indices)
    return f'<polyline points="{xy}" class="{cls}"/>'


def dot(x, y, radius, cls='', attrs=''):
    return f'<circle cx="{x}" cy="{y}" r="{radius}" class="{cls}" {attrs}/>'


def point(i, cls='anchor'):
    return dot(*POINTS[i], 3.6, cls)


def selection(face):
    return {'missing':5, 'same':9, 'zero':0, 'largest':12}.get(face,8)


def playback_map(face):
    if face in ('resume','foreground','retry'):
        face = 'break'
    if face == 'stationary':
        return dot(160,158,13,'aura') + dot(160,158,6,'anchor')
    if face in ('gap','break'):
        gap = poly([7,8],'hint') if face=='gap' else ''
        path = poly(ALL[:8],'played') + gap + poly(ALL[8:],'future')
    elif face == 'short':
        path = poly([7,8],'played')
    elif face == 'dwell':
        path = poly(ALL[:9],'played') + poly(ALL[8:],'future')
    else:
        path = poly(ALL,'future') + poly(ALL[:9],'played')
    if face != 'short':
        path += dot(*POINTS[0],5,'start')+'<rect class="end" x="281" y="81" rx="2" width="10" height="10"/>'
    x,y = POINTS[8]
    dx,dy = POINTS[9][0]-x,POINTS[9][1]-y
    if face == 'playing':
        dx,dy=x-POINTS[7][0],y-POINTS[7][1]
        x,y=x-dx/2,y-dy/2
    if face in ('dwell','gap','break','short'):
        return path+dot(x,y,13,'aura')+point(8)
    return (path+f'<g class="cursor" transform="translate({x} {y}) rotate({degrees(atan2(dy,dx)):.3f})">'
            +dot(0,0,16,'aura')+'<path d="M -10 0 C -10 -12 2 -13 18 0 C 2 13 -10 12 -10 0 Z"/>'
            +dot(0,0,5,'center')+'</g>')


def analysis_map(face):
    i = selection(face)
    base = poly(ALL,'context')
    if face=='empty':
        return base
    if face in ('source','isolated'):
        base += ''.join(point(j,'label-dot '+('network' if j in NETWORK else 'wifi')) for j in ALL)
    elif face in ('accuracy','largest'):
        base += dot(*POINTS[i],ACCURACY[i],'precision')
    elif face not in ('reported','missing','zero'):
        base += poly([i-1,i],'played') + point(i-1,'origin')
    return base + dot(*POINTS[i],11,'aura') + point(i)


def comparison_map(face):
    if face in LINE_VIEWS:
        sets = levels(face)
        ids = sets[0] if face in ('line','applied-zero') else sets[3]
        context = '' if face.startswith('simplified') else poly(sets[0],'context')
        if face.startswith('full'):
            ids = sets[0]
        line = poly(ids, 'result-line')
        dots = ''.join(dot(*POINTS[i], 2.8, 'vertex'+(' omitted' if i not in ids else ''),f'data-index="{i}"') for i in sets[0])
        return context+line+dots+dot(*POINTS[1],9,'aura')+point(1,'origin')
    context = '' if face=='result' else poly(ALL,'context')
    if face=='none':
        return context+''.join(point(i,'rejected') for i in ALL)
    if face=='singletons':
        return context+''.join(point(i) for i in ALL)
    if face=='default':
        return poly(ALL,'played') + point(8)
    if face=='cut':
        return context+poly(ALL[:8],'played')+poly(ALL[9:],'played')+point(8,'rejected')
    raw = '' if face=='result' else poly([7,8,9],'altered')+point(8,'rejected')
    return context+raw+('' if face=='raw' else poly(RETAINED,'played')+point(7)+point(9))


def chart(body, kind):
    return f'<svg class="track-chart {kind}" viewBox="0 0 320 84" aria-hidden="true">{body}</svg>'


def focus(x, y, missing=False):
    return (f'<path class="needle" d="M{x} 3 V74"/>'+dot(x,y,8,'aura') +
            dot(x,y,3.6,'open' if missing else 'mark'))


def graph(face):
    index = selection(face)
    x = 8+index*19
    body = '<path class="gridline" d="M8 66 H312"/>'
    if face in ('accuracy','missing','largest'):
        body += '<path class="gridline" d="M8 35 H312"/>'
        for i,v in enumerate(ACCURACY):
            a = 8+i*19
            if v is None:
                body += dot(a,35,2.5,'open')
            else:
                body += f'<path class="stem" d="M{a} {35-v} v{v*2}"/>'+dot(a,35-v,1.35)+dot(a,35+v,1.35)
        return chart(body+focus(x,35,face=='missing'),'precision-plot')
    if face in ('interval','received','unknown','reversed','between','unavailable','reported','zero'):
        received = face=='received'
        speed = face in ('between','unavailable','reported','zero')
        single = face in ('reported','zero')
        for i in ALL if single else ALL[1:]:
            a = 8+i*19
            if (i==8 and face in ('unknown','unavailable')) or (single and SPEED[i] is None):
                body += dot(a,66,2.4,'open')
                continue
            if face=='reversed' and i==8:
                body+=f'<path class="stem" d="M{a-3} 70 l6 -8"/>'
                continue
            if speed:
                y = 66-round((SPEED[i] if single else DISTANCES[i-1]/2)*1.37,2)
            else:
                delay = 0.24 if i==8 else -0.24 if i==9 else 0
                y = 66-round((2+delay if received else 2)*24,2)
            if i==index and not single:
                body += f'<rect x="{a-19}" y="{y}" width="19" height="{66-y}" class="interval-glow"/>'
            if single:
                body += dot(a,y,2.5)
            else:
                width = 19 if speed else 7
                body += f'<path class="{"lit" if i==index else "dash"}" d="M{a-width} {y} h{width}"/>'
        if speed:
            return chart(body+focus(x,66 if face in ('zero','unavailable') else 64 if single else 10,face=='unavailable'),'speed-plot single' if single else 'speed-plot')
        return chart(body+focus(x,12 if received else 66 if face in ('unknown','reversed') else 18,face=='unknown'),'receipt-plot' if received else 'precision-plot')
    if face in ('source','isolated'):
        android = '<g data-platform="android">'
        for label,y,cls in [('Wi-Fi',18,'wifi'),('网络未细分',48,'network')]:
            android+=f'<g class="{cls}"><text x="4" y="{y+4}">{label}</text><path class="gridline" d="M75 {y} H312"/>'
            android+=''.join(dot(76+i*14.7,y,2.1) for i in ALL if (i in NETWORK)==(cls=='network'))+'</g>'
        android+='<g class="network">'+focus(193.6,48)+'</g></g>'
        ios = '<g data-platform="ios"><path class="gridline" d="M8 32 H312"/>'
        ios += ''.join(dot(8+i*19,32,1.85) for i in ALL)+focus(x,32)+'</g>'
        return chart(android+ios,'sources-plot')
    # Point spacing is linear. Only the facing rows in the comparison use square roots.
    body += '<path class="gridline guides" d="M8 47 H312 M8 28 H312 M8 9 H312"/>'
    for i,d in enumerate(DISTANCES,1):
        a,y=8+i*19,66-round(d/max(DISTANCES)*57,2)
        dim=face=='empty' or face=='same' and i in CHANGED or face=='changed' and i in SAME
        cls=('switch' if i in CHANGED else 'same-source')+(' subdued' if dim else '')
        body+=f'<g class="{cls}"><path class="stem" d="M{a} {y} V66"/>'+dot(a,y,1.9)+'</g>'
    if face!='empty':
        body+=f'<g class="{"switch" if index in CHANGED else "same-source"}">'+focus(x,66-round(DISTANCES[index-1]/max(DISTANCES)*57,2))+'</g>'
    return chart(body,'spacing-plot')


def twin(face):
    drawing = face in LINE_VIEWS
    sets = levels(face)
    selected = 1 if drawing else 8
    body = '<path class="gridline" d="M8 29 H312 M8 50 H312"/>'
    if drawing:
        for i in sets[0]:
            a=8+i*19
            body+=dot(a,29,2.1)
            omitted=i not in sets[0 if face in ('line','applied-zero') else 3]
            body+=dot(a,50,2.9,'vertex'+(' omitted' if omitted else ''),f'data-index="{i}"')
    else:
        for i,d in enumerate(DISTANCES,1):
            a=8+i*19
            h=round(sqrt(d)*2.9,1)
            body+=f'<path class="stem baseline" d="M{a} 29 v-{h}"/>'
            if face=='none' or i==8 and face!='default' and face!='singletons':
                body+=dot(a,50,2.9,'rejected')
            elif face=='singletons' or face=='cut' and i==9:
                body+=f'<path class="cut" d="M{a-4} 55 l4 -10 m1 10 l4 -10"/>'
            else:
                if i==9 and face!='default':h=round(sqrt(dist(POINTS[7],POINTS[9]))*2.9,1)
                body+=f'<path class="stem" d="M{a} 50 v{h}"/>'
    a=8+19*selected
    return chart(body+focus(a,29)+dot(a,50,3.5,'open'),'twin-plot')
