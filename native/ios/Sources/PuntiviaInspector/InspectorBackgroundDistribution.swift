import SwiftUI

/// Both scales use the same receipt clock. Selection changes scale, never the task or the sample order.
struct InspectorBackgroundDistribution: View {
    typealias Snapshot = InspectorBackgroundSnapshot
    let data: Snapshot
    let selection: Int?
    let clock: InspectorHistoryText
    let choose: (Int) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var previous: Int?
    private var expanded: Bool { selection != nil && data.periods.count > 1 }

    var body: some View {
        let index = selection ?? previous
        let part = index.flatMap { data.periods.indices.contains($0) ? data.periods[$0] : nil }
        VStack(spacing: 0) {
            scale(data.entire)
            GeometryReader { proxy in
                let width = max(1, proxy.size.width - 10)
                let count = Int(width / 3)
                let upper = data.columns(in: data.entire, count: count)
                let lower = part.map { data.columns(in: $0, count: count) } ?? []
                Plot(data: data, upper: upper, lower: lower, part: part, progress: expanded ? 1 : 0)
                    .overlay(alignment: .topLeading) {
                        if data.periods.count > 1 {
                            Color.clear.frame(height: 73).contentShape(Rectangle()).simultaneousGesture(
                                DragGesture(minimumDistance: 0).onEnded { touch in
                                    guard abs(touch.translation.width) < 9, abs(touch.translation.height) < 9 else {
                                        return
                                    }
                                    let x = max(0, min(1, (touch.location.x - 5) / width))
                                    let time = data.entire.start + Int64(x * CGFloat(data.entire.duration))
                                    if let hit = data.periods.lastIndex(where: { $0.start <= time }) { choose(hit) }
                                })
                        }
                    }
            }.frame(height: expanded ? 180 : 77)
            if expanded, let part {
                scale(part).transition(.opacity)
            }
        }
        .onChange(of: selection) { if let selected = $0 { previous = selected } }
        .animation(reduceMotion ? nil : .easeInOut(duration: 0.36), value: expanded)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.backgroundDistribution")
    }

    private func scale(_ p: Snapshot.Period) -> some View {
        let precise = p.start != data.entire.start || p.end != data.entire.end || p.duration < 1000
        return HStack {
            Text(clock.readingTime(p.start, precise: precise))
            Spacer(minLength: 5)
            Text(clock.readingTime(p.end, precise: precise))
        }.font(Font(InspectorStyle.monospaced(11))).foregroundColor(Color(uiColor: .pvSub))
            .lineLimit(1).minimumScaleFactor(0.65)
    }

    struct Miniature: View {
        let data: Snapshot
        let selection: Int?
        let trace: Bool
        var highlight: Int64?
        @Environment(\.accessibilityReduceMotion) private var reduceMotion
        @State private var settled = false

        var body: some View {
            GeometryReader { proxy in
                let period = selection.map { data.periods[$0] } ?? data.entire
                let bins = data.columns(in: period, count: Int(max(1, proxy.size.width - 10) / 3))
                Plot(data: data, upper: bins, lower: [], part: selection == nil ? nil : period,
                     progress: trace && !settled && !reduceMotion ? 1 : 0, compact: true, highlight: highlight)
            }.frame(height: trace ? 48 : 30)
                .onAppear {
                    guard trace && !reduceMotion else { return }
                    withAnimation(.easeOut(duration: highlight == nil ? 0.38 : 0.64)) { settled = true }
                }.accessibilityHidden(true)
        }
    }

    /// The upper scale never moves. Only receipt time is encoded here, including the quiet
    /// edges of an interval. The separate report flow below it uses arrival order.
    struct Framed: View {
        let data: Snapshot
        let index: Int
        var focus: ClosedRange<Int>?
        var expanded = false
        @Environment(\.accessibilityReduceMotion) private var reduced

        var body: some View {
            GeometryReader { proxy in
                let part = data.periods[index]
                let count = max(2,Int((proxy.size.width-10)/3))
                Plot(data:data,upper:data.columns(in:data.entire,count:count),lower:data.columns(in:part,count:count),
                     part:nil,progress:expanded ? 1 : 0,compact:true,framed:part,focus:focus)
            }.frame(height:expanded ? 98 : 30)
                .animation(reduced ? nil : .easeInOut(duration:0.38),value:expanded)
                .accessibilityHidden(true)
        }
    }

    private struct Plot: View, Animatable {
        let data: Snapshot
        let upper, lower: [InspectorBackgroundTimeline.Column]
        let part: Snapshot.Period?
        var progress: CGFloat
        var compact = false
        var highlight: Int64?
        var framed: Snapshot.Period?
        var focus: ClosedRange<Int>?
        var animatableData: CGFloat {
            get { progress }
            set { progress = newValue }
        }
        @Environment(\.colorScheme) private var scheme
        private var dark: Bool { scheme == .dark }
        private var ink: Color { Color(uiColor: .pvSub) }
        private var rim: Color {
            dark ? Color(red: 0.57, green: 0.79, blue: 1) : Color(red: 0.25, green: 0.44, blue: 0.65)
        }

        var body: some View {
            Canvas { context, size in
                let w = max(1, size.width - 10)
                func x(_ value: Int64) -> CGFloat {
                    w * CGFloat(value - data.entire.start) / CGFloat(max(1, data.entire.duration))
                }
                context.translateBy(x: 5, y: 0)
                if compact {
                    miniature(context, w, framed == nil ? size.height / 2 : 15)
                    if let framed { interval(context,w,framed,x(framed.start),x(framed.end)) }
                    return
                }
                for p in data.periods {
                    let a = x(p.start)
                    let b = x(p.end)
                    if p.phase == .background { band(context, a, b) }
                    if p.phase.idle { pause(context, a, b, 8, 62) }
                    if p.phase == .unknown { hatch(context, a, b, 8) }
                }
                if !data.complete { hatch(context, 0, w, 8) }
                ruler(context, upper, w, 40)
                guard let part, progress > 0 else { return }
                let a = x(part.start)
                let b = x(part.end)
                let tint =
                    part.phase == .background
                    ? rim : part.phase == .foreground ? InspectorBackgroundStrip.acceptedColor(dark) : ink
                let left = a * (1 - progress)
                let right = b + (w - b) * progress
                let y = 72 + 42 * progress
                var layer = context
                layer.opacity = Double(progress)
                let start = CGPoint(x: a, y: 70)
                let end = CGPoint(x: b, y: 70)
                let c1 = CGPoint(x: a, y: 70 + 23 * progress)
                let c2 = CGPoint(x: left, y: y - 18 * progress)
                let d1 = CGPoint(x: b, y: c1.y)
                let d2 = CGPoint(x: right, y: c2.y)
                var path = Path()
                path.move(to: start)
                path.addCurve(to: CGPoint(x: left, y: y), control1: c1, control2: c2)
                path.addLine(to: CGPoint(x: right, y: y))
                path.addCurve(to: end, control1: d2, control2: d1)
                layer.fill(path, with: gradient(tint, 70, y, 0.30, 0.035))
                layer.stroke(path, with: .color(tint.opacity(0.65)), lineWidth: 0.8)
                line(layer, a, 70, b, 70, 1.5, tint)
                for edge in [a, b] {
                    line(layer, edge, 9, edge, 70, 0.8, tint.opacity(0.68))
                    dot(layer, edge, 70, 2.3, tint)
                }
                layer.fill(
                    Path(CGRect(x: left, y: y, width: right - left, height: 64)),
                    with: gradient(tint, y, y + 64, 0.16, 0))
                layer.translateBy(x: left, y: 0)
                if part.phase.idle { pause(layer, 0, right - left, y, 64) }
                if !data.complete || part.phase == .unknown { hatch(layer, 0, right - left, y) }
                ruler(layer, lower, right - left, y + 32)
            }
        }

        private func pause(_ c: GraphicsContext, _ a: CGFloat, _ b: CGFloat, _ y: CGFloat, _ h: CGFloat) {
            let rect = CGRect(x: a, y: y, width: b - a, height: h)
            c.fill(Path(roundedRect: rect, cornerRadius: 3), with: .color(ink.opacity(0.10)))
            if b - a >= 10 {
                for x in [rect.midX - 2, rect.midX + 2] {
                    line(c, x, rect.midY - 5, x, rect.midY + 5, 1.8, ink.opacity(0.78))
                }
            }
        }

        private func interval(_ c: GraphicsContext, _ w: CGFloat, _ p: Snapshot.Period, _ a: CGFloat, _ b: CGFloat) {
            let edge = Color(uiColor:.pvEtch), foot = min(5,(b-a)/2)
            for (x,direction) in [(a,CGFloat(1)), (b,CGFloat(-1))] {
                line(c,x,2,x,28,1.45,edge)
                for y: CGFloat in [2,28] { line(c,x,y,x+direction*foot,y,1.45,edge) }
            }
            guard progress > 0 else { return }
            let left = a*(1-progress), right = b+(w-b)*progress, y = 28+progress*32
            var layer = c
            layer.opacity = Double(progress)
            var path = Path()
            path.move(to:.init(x:a,y:28))
            path.addCurve(to:.init(x:left,y:y),control1:.init(x:a,y:28+progress*16),
                          control2:.init(x:left,y:y-progress*15))
            path.addLine(to:.init(x:right,y:y))
            path.addCurve(to:.init(x:b,y:28),control1:.init(x:right,y:y-progress*15),
                          control2:.init(x:b,y:28+progress*16))
            let tint = p.phase == .background ? rim : InspectorBackgroundStrip.acceptedColor(dark)
            layer.fill(path,with:gradient(tint,28,y,0.24,0.04))
            layer.stroke(path,with:.color(tint.opacity(0.62)),lineWidth:0.9)
            layer.translateBy(x:left,y:0)
            let width = right-left
            self.ruler(layer,lower,width,y+18,scale:0.58)
            guard let focus else { return }
            let blue = InspectorRequestDistribution.blue
            var previous: CGFloat = -12
            for number in [focus.lowerBound,focus.upperBound] {
                let time = data.rows[p.range.lowerBound+number-1].time
                let x = width*CGFloat(time-p.start)/CGFloat(max(1,p.duration))
                guard x-previous > 5 else { continue }
                line(layer,x,y+3,x,y+33,1.4,blue)
                dot(layer,x,y+18,6,blue.opacity(0.22))
                dot(layer,x,y+18,3,blue)
                previous = x
            }
        }

        private func miniature(_ c: GraphicsContext, _ w: CGFloat, _ mid: CGFloat) {
            let scope = part ?? data.entire
            func x(_ time: Int64) -> CGFloat {
                w * CGFloat(time - scope.start) / CGFloat(max(1, scope.duration))
            }
            var layer = c
            layer.clip(to: Path(CGRect(x: -4, y: 0, width: w + 8, height: mid * 2)))
            for p in part.map({ [$0] }) ?? data.periods {
                let a = x(p.start), b = x(p.end)
                if p.phase == .background {
                    let rect = CGRect(x: a, y: 3, width: b - a, height: mid * 2 - 6)
                    layer.fill(Path(rect), with: gradient(rim, 3, mid * 2 - 3, 0.275, 0.02))
                    line(layer, a, 3, b, 3, 1, rim.opacity(0.82))
                }
                if p.phase.idle { pause(layer, a, b, 3, mid * 2 - 6) }
                if p.phase == .unknown { hatch(layer, a, b, 3) }
            }
            if !data.complete { hatch(layer, 0, w, 3) }
            if let highlight {
                let at = x(highlight), color = Color(uiColor: .pvInk)
                line(layer, at, 3, at, mid * 2 - 3, 1, color.opacity(0.55))
                dot(layer, at, mid, 4 + 5 * progress, InspectorBackgroundStrip.acceptedColor(dark).opacity(0.18 + 0.18 * progress))
                dot(layer, at, mid, 2.4, color)
            }
            ruler(c, upper, w, mid, scale: (mid - 5) / 25 + (framed == nil ? 0.16 * progress : 0))
        }

        private func gradient(_ color: Color, _ a: CGFloat, _ b: CGFloat, _ from: Double, _ to: Double)
            -> GraphicsContext.Shading
        {
            .linearGradient(
                Gradient(colors: [color.opacity(from), color.opacity(to)]),
                startPoint: CGPoint(x: 0, y: a), endPoint: CGPoint(x: 0, y: b))
        }

        private func band(_ c: GraphicsContext, _ a: CGFloat, _ b: CGFloat) {
            c.fill(Path(CGRect(x: a, y: 8, width: b - a, height: 62)), with: gradient(rim, 8, 70, 0.32, 0.03))
            line(c, a, 8, b, 8, 1, rim)
            for x in [a, b] {
                c.fill(Path(CGRect(x: x - 0.4, y: 8, width: 0.8, height: 62)), with: gradient(rim, 8, 70, 0.9, 0.15))
                line(c, x, 8, x, 13, 1.7, rim)
            }
        }

        private func hatch(_ c: GraphicsContext, _ a: CGFloat, _ b: CGFloat, _ y: CGFloat) {
            var layer = c
            layer.clip(to: Path(CGRect(x: a, y: y, width: b - a, height: 62)))
            for x in stride(from: a - 31, to: b, by: 9) {
                line(layer, x, y + 62, x + 31, y, 0.65, ink.opacity(0.23))
            }
        }

        private func ruler(
            _ c: GraphicsContext, _ columns: [InspectorBackgroundTimeline.Column], _ width: CGFloat, _ y: CGFloat,
            scale: CGFloat = 1
        ) {
            if !compact { for i in 0...40 {
                let x = width * CGFloat(i) / 40
                if i % 10 == 0 {
                    for j in -3...3 { dot(c, x, y + CGFloat(j * 8), 0.72, ink.opacity(0.36)) }
                } else {
                    line(c, x, y - 1, x, y + (i % 5 == 0 ? 5 : 2), 0.75, ink.opacity(0.4))
                }
            } }
            line(c, 0, y, width, y, 0.75, ink.opacity(0.47))
            let accepted = InspectorBackgroundStrip.acceptedColor(dark)
            let discarded = InspectorBackgroundStrip.skippedColor(dark)
            for (i, col) in columns.enumerated() {
                let x = width * CGFloat(i) / CGFloat(max(1, columns.count - 1))
                if col.accepted > 0 {
                    let top = y - (15 + CGFloat(min(4, col.accepted - 1)) * 2) * scale
                    line(c, x, y - 1, x, top, 1.45, accepted)
                    dot(c, x, top, 1 + 0.95 * scale, accepted)
                }
                if col.discarded > 0 {
                    line(c, x, y + 1, x, y + (13 + CGFloat(min(4, col.discarded - 1)) * 2) * scale, 1.65, discarded)
                }
                if col.errors > 0 {
                    let color = Color(uiColor: .pvBad)
                    line(c, x - 2.7, y - 2.7, x + 2.7, y + 2.7, 1.7, color)
                    line(c, x - 2.7, y + 2.7, x + 2.7, y - 2.7, 1.7, color)
                }
            }
        }

        private func dot(_ c: GraphicsContext, _ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ color: Color) {
            c.fill(Path(ellipseIn: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r)), with: .color(color))
        }

        private func line(
            _ c: GraphicsContext, _ x: CGFloat, _ y: CGFloat, _ u: CGFloat, _ v: CGFloat, _ weight: CGFloat,
            _ color: Color
        ) {
            var path = Path()
            path.move(to: CGPoint(x: x, y: y))
            path.addLine(to: CGPoint(x: u, y: v))
            c.stroke(path, with: .color(color), style: .init(lineWidth: weight, lineCap: .round))
        }
    }
}
