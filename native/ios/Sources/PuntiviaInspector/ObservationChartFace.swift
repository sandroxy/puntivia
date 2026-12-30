import SwiftUI
import UIKit

private func mix(_ a: CGFloat, _ b: CGFloat, _ progress: CGFloat) -> CGFloat { a + (b - a) * progress }
private func ramp(_ t: CGFloat, _ lower: CGFloat, _ upper: CGFloat) -> CGFloat {
    let x = min(1, max(0, (t - lower) / (upper - lower)))
    return x * x * (3 - 2 * x)
}

struct ObservationDrawing: UIViewRepresentable {
    var model: InspectorObservationChart
    var mode: ObservationPanel
    var reduced: Bool
    func makeUIView(context: Context) -> ObservationChartFace {
        let v = ObservationChartFace()
        v.isOpaque = false
        v.contentMode = .redraw
        return v
    }
    func updateUIView(_ view: ObservationChartFace, context: Context) {
        view.configure(model, mode, reduced)
    }
}
final class ObservationChartFace: UIView {
    private var data = ObservationDistribution(), active = -1, breakdown = -1
    private var copy = InspectorText(locale: nil)
    private var chinese: Bool { copy.usesChineseLabels }
    private var keys = [String](), captions = [String](), selected: String?
    private var night: Bool { traitCollection.userInterfaceStyle == .dark }
    private var c: CGContext { UIGraphicsGetCurrentContext()! }
    private var w: CGFloat { bounds.width }
    private let ink = UIColor.pvInk, sub = UIColor.pvSub
    private var ruleInk: UIColor { rgb(0x9ab7ad, 0x506b69) }
    private var colors: [UIColor] { [rgb(0x167764, 0x89dfc1), rgb(0xad5c19, 0xf3b377), rgb(0xb2403e, 0xff9084)] }

    private var layout = ObservationChartLayout(ObservationDistribution())
    private var mode = ObservationPanel.overview, route = ObservationPanel.overview
    private var phase: CGFloat = 0, initial: CGFloat = 0, begin: CFTimeInterval = 0
    private var timer: CADisplayLink?
    private var ready = false
    private var bottom: CGFloat = 294
    // Animate only the transition between projections. Metadata polls must not restart the display link.
    func configure(_ m: InspectorObservationChart, _ next: ObservationPanel, _ reduced: Bool) {
        data = m.data
        active = m.index
        breakdown = m.breakdown
        keys = m.keys
        captions = keys.map(m.reason)
        selected = m.history.scope.outcome
        copy = m.copy
        layout = ObservationChartLayout(data)
        defer {
            ready = true
            setNeedsDisplay()
        }
        if !ready || reduced || window == nil || (route == .relations && !data.hasFlow) {
            mode = next
            finish()
            return
        }
        guard mode != next else { return }
        mode = next
        if mode != .overview {
            if route != mode { phase = 0 }
            route = mode
        }
        initial = phase
        begin = CACurrentMediaTime()
        if timer == nil {
            let link = CADisplayLink(target: self, selector: #selector(step(_:)))
            link.add(to: .main, forMode: .common)
            timer = link
        }
    }
    private func finish() {
        timer?.invalidate()
        timer = nil
        route = mode
        phase = mode == .overview ? 0 : 1
    }
    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { finish() }
    }
    @objc private func step(_ link: CADisplayLink) {
        let elapsed = CGFloat((link.targetTimestamp - begin) / (route == .relations ? 0.84 : 0.59))
        phase = mode == .overview ? max(0, initial - elapsed) : min(1, initial + elapsed)
        if (mode == .overview && phase == 0) || (mode != .overview && phase == 1) { finish() }
        setNeedsDisplay()
    }
    override func traitCollectionDidChange(_ previousTraitCollection: UITraitCollection?) {
        super.traitCollectionDidChange(previousTraitCollection)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previousTraitCollection)
            || previousTraitCollection?.preferredContentSizeCategory != traitCollection.preferredContentSizeCategory
        {
            setNeedsDisplay()
        }
    }
    func rgb(_ light: Int, _ dark: Int) -> UIColor {
        let n = night ? dark : light
        return UIColor(
            red: CGFloat(n >> 16) / 255, green: CGFloat((n >> 8) & 255) / 255, blue: CGFloat(n & 255) / 255, alpha: 1)
    }
    func mist(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ col: UIColor, _ alpha: CGFloat) {
        let grad = CGGradient(
            colorsSpace: CGColorSpaceCreateDeviceRGB(),
            colors: [col.withAlphaComponent(alpha).cgColor, col.withAlphaComponent(0).cgColor] as CFArray,
            locations: nil)!
        let point = CGPoint(x: x, y: y)
        c.drawRadialGradient(grad, startCenter: point, startRadius: 0, endCenter: point, endRadius: r, options: [])
    }
    func shade(_ path: UIBezierPath, _ x: CGFloat, _ y: CGFloat, _ X: CGFloat, _ Y: CGFloat, _ a: UIColor, _ b: UIColor)
    {
        let gradient = CGGradient(
            colorsSpace: CGColorSpaceCreateDeviceRGB(), colors: [a.cgColor, b.cgColor] as CFArray, locations: nil)!
        c.saveGState()
        path.addClip()
        c.drawLinearGradient(
            gradient, start: CGPoint(x: x, y: y), end: CGPoint(x: X, y: Y),
            options: [.drawsAfterEndLocation, .drawsBeforeStartLocation])
        c.restoreGState()
    }
    func text(
        _ str: String, _ x: CGFloat, _ y: CGFloat, _ size: CGFloat, _ limit: CGFloat, _ color: UIColor,
        _ align: Int = -1, _ face: Int = 0
    ) {
        guard limit > 0 else { return }
        let size =
            size
            * min(
                size >= 18 ? 1.06 : 1.14,
                max(1, UIFontMetrics.default.scaledValue(for: 1, compatibleWith: traitCollection)))
        let f: UIFont
        switch face {
        case 2: f = InspectorStyle.serif(size).withSize(size)
        case 3: f = UIFont.monospacedSystemFont(ofSize: size, weight: .regular)
        default: f = UIFont.systemFont(ofSize: size, weight: face == 1 ? .medium : .regular)
        }
        let str = str as NSString
        var attrs: [NSAttributedString.Key: Any] = [.font: f, .foregroundColor: color]
        var sz = str.size(withAttributes: attrs)
        if sz.width > limit {
            attrs[.font] = f.withSize(size * limit / max(1, sz.width))
            sz = str.size(withAttributes: attrs)
        }
        str.draw(
            at: CGPoint(x: x - (align < 0 ? 0 : (align == 0 ? sz.width / 2 : sz.width)), y: y - sz.height / 2),
            withAttributes: attrs)
    }
    func dot(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ color: UIColor) {
        color.setFill()
        c.fillEllipse(in: CGRect(x: x - r, y: y - r, width: 2 * r, height: 2 * r))
    }
    func rule(_ x: CGFloat, _ y: CGFloat, _ X: CGFloat, _ Y: CGFloat, _ col: UIColor, _ thickness: CGFloat) {
        col.setStroke()
        c.setLineWidth(thickness)
        c.move(to: .init(x: x, y: y))
        c.addLine(to: .init(x: X, y: Y))
        c.strokePath()
    }
    func caret(_ x: CGFloat, _ y: CGFloat) {
        rule(x - 2, y - 3, x + 1, y, sub, 1.1)
        rule(x + 1, y, x - 2, y + 3, sub, 1.1)
    }
    func box(_ x: CGFloat, _ y: CGFloat, _ X: CGFloat, _ Y: CGFloat, _ r: CGFloat, _ col: UIColor) {
        col.setFill()
        UIBezierPath(roundedRect: CGRect(x: x, y: y, width: X - x, height: Y - y), cornerRadius: r).fill()
    }
    func arc(_ rad: CGFloat, _ thickness: CGFloat, _ start: CGFloat, _ sweep: CGFloat, _ color: UIColor) {
        color.setStroke()
        let a = UIBezierPath(
            arcCenter: .zero, radius: rad, startAngle: start * .pi / 180, endAngle: (start + sweep) * .pi / 180,
            clockwise: true)
        a.lineWidth = thickness
        a.stroke()
    }
    func ring(_ tracks: Bool) {
        let r = min(w * 0.228, 83)
        c.saveGState()
        c.translateBy(x: w * 0.257, y: 134)
        c.scaleBy(x: r / 80, y: r / 80)
        mist(3, 7, 89, rgb(0x04201f, 0x04201f), 0.32)
        shade(
            UIBezierPath(ovalIn: CGRect(x: -79, y: -79, width: 158, height: 158)), -36, -65, 40, 70,
            rgb(0xfffef5, 0x475b57), rgb(0xb3cbc1, 0x142527))
        arc(79, 0.8, 0, 360, .white.withAlphaComponent(night ? 0.22 : 0.8))
        arc(77, 0.65, 0, 360, ink.withAlphaComponent(0.21))
        shade(
            UIBezierPath(ovalIn: CGRect(x: -65, y: -65, width: 130, height: 130)), 0, -63, 0, 65,
            rgb(0xe1ebe1, 0x142628), rgb(0xf7f8eb, 0x243b37))
        arc(63, 0.7, 0, 360, ink.withAlphaComponent(0.18))
        arc(61, 0.8, 0, 360, .white.withAlphaComponent(night ? 0.1 : 0.9))
        arc(70, 10, 0, 360, rgb(0x9bb8ac, 0x102224))
        if tracks {
            var angle: CGFloat = -90
            for k in 0..<3 where data.counts[k] > 0 {
                let sweep = 360 * CGFloat(data.counts[k]) / CGFloat(data.total)
                let lit = active < 0 || active == k
                let col = colors[k]
                let strength: CGFloat = lit ? 1 : 0.18
                let gap = data.total == data.counts[k] ? 0 : min(1.5, sweep * 0.12)
                let a = angle + gap / 2
                let b = sweep - gap
                arc(70, lit ? 10 : 7, a, b, col.withAlphaComponent(strength))
                arc(73.7, 2, a, b, .white.withAlphaComponent(strength * 0.25))
                arc(66, 1.9, a, b, UIColor.black.withAlphaComponent(strength * 0.24))
                arc(74.9, 0.65, a, b, UIColor.white.withAlphaComponent(0.83 * strength))
                if lit {
                    arc(69, 19, a, b, col.withAlphaComponent(0.105))
                    arc(69, 25, a, b, col.withAlphaComponent(0.05))
                    if sweep < 4 {
                        let theta = (angle + sweep / 2) * .pi / 180
                        let x = 70 * cos(theta)
                        let y = 70 * sin(theta)
                        mist(x, y, 8, col, 0.6)
                        dot(x, y, 3.2, rgb(0xfffcf0, 0x132626))
                        dot(x, y, 2.4, col)
                    }
                }
                angle += sweep
            }
        }
        for j in 0..<120 {
            rule(
                0, -59, 0, j % 10 == 0 ? -52 : (j % 5 == 0 ? -54 : -56.8),
                ink.withAlphaComponent(j % 10 == 0 ? 0.8 : 0.31), j % 10 == 0 ? 1 : 0.58)
            c.rotate(by: .pi / 60)
        }
        mist(-27, -30, 60, UIColor.white, night ? 0.08 : 0.48)
        if active >= 0 || data.period >= 0 { text(observationCountLabel(data.total), 0, -6, 43, 101, ink, 0, 2) }
        text(copy("overview_total"), 0, 22, 11, 76, sub, 0, 1)
        c.restoreGState()
    }

    func labels(_ t: CGFloat) {
        let move = ramp(t, 0.09, 0.6)
        let fade = 1 - ramp(t, 0.02, 0.24)
        let arrival = ramp(t, 0.35, 0.58)
        let edge = w - min(98, max(69, w * 0.228))
        for i in 0..<3 {
            let left = w * 0.511
            let right = w - 10
            let y = 82 + CGFloat(i) * 52
            layer(fade) {
                if i > 0 { rule(left + 9, y - 26, right - 8, y - 26, ruleInk.withAlphaComponent(0.55), 0.6) }
                if active == i { box(left, y - 22, right, y + 22, 12, colors[i].withAlphaComponent(0.12)) }
                dot(left + 11, y, 3.2, colors[i])
                text(copy.reportCategory(i), left + 22, y, 13, min(53, (right - left) * 0.35), sub, -1, 1)
                if data.counts[i] > 0 { caret(right - 8, y) }
            }
            let anchor = mix(y, layout.resultCenters[i], move)
            if arrival > 0 {
                if active == i {
                    box(edge + 6, anchor - 23, w - 7, anchor + 23, 10, colors[i].withAlphaComponent(0.14 * arrival))
                }
                text(
                    copy.reportCategory(i), w - 14, anchor - 12, 12, w - edge - 24, sub.withAlphaComponent(arrival), 1,
                    1)
            }
            let n = data.origin >= 0 && t > 0 ? data.detail[i] : data.counts[i]
            let from = active == i ? colors[i] : ink
            let to = n == 0 ? sub : colors[i]
            let color = blend(from, to, move)
            text(
                observationCountLabel(n), mix(right - 20, w - 14, move), anchor + 10 * move, 26,
                mix(max(32, right - left - 93), w - edge - 24, move), color, 1, 2)
        }
    }
    private func blend(_ a: UIColor, _ b: UIColor, _ p: CGFloat) -> UIColor {
        if p == 0 { return a }
        if p == 1 { return b }
        var r: CGFloat = 0
        var g: CGFloat = 0
        var k: CGFloat = 0
        var x: CGFloat = 0
        var y: CGFloat = 0
        var z: CGFloat = 0
        a.resolvedColor(with: traitCollection).getRed(&r, green: &g, blue: &k, alpha: nil)
        b.resolvedColor(with: traitCollection).getRed(&x, green: &y, blue: &z, alpha: nil)
        return UIColor(red: mix(r, x, p), green: mix(g, y, p), blue: mix(k, z, p), alpha: 1)
    }
    private func header() {
        let home = mode == .overview
        let title =
            home ? copy("overview_reports") : (mode == .time ? copy("overview_receipt") : copy("overview_relations"))
        let dx: CGFloat = home ? (data.hasFlow ? (chinese ? 127 : min(156, w * 0.49)) : min(132, w * 0.42)) : 88
        let left = w - 13 - dx
        text(title, 18, 28, 16, left - 28, ink, -1, 1)
        if home && !data.hasFlow {
            let caption =
                data.origins.count == 1 ? copy.observationCaption(data.origins[0]) : copy.reportCount(data.total)
            text(caption, w - 18, 28, 13, min(w * 0.48, 130), sub, 1, 1)
            return
        }
        box(left, 10, w - 13, 46, 18, ink.withAlphaComponent(0.075))
        if home {
            for d: CGFloat in [-5, 0, 5] {
                let path = UIBezierPath()
                path.move(to: .init(x: left + 13, y: 28))
                path.addCurve(
                    to: .init(x: left + 27, y: 28 + d), controlPoint1: .init(x: left + 20, y: 28),
                    controlPoint2: .init(x: left + 20, y: 28 + d))
                path.lineWidth = 1.5
                sub.setStroke()
                path.stroke()
            }
            text(copy("overview_flows"), left + 34, 28, 13, dx - 56, ink, -1, 1)
            caret(w - 27, 28)
        } else {
            rule(left + 20, 24, left + 16, 28, ink, 1.4)
            rule(left + 16, 28, left + 20, 32, ink, 1.4)
            text(copy("overview_home"), left + 29, 28, 13, dx - 37, ink, -1, 1)
        }
    }
    func layer(_ opacity: CGFloat, _ paint: () -> Void) {
        if opacity <= 0 { return }
        c.saveGState()
        if opacity < 1 {
            c.setAlpha(opacity)
            c.beginTransparencyLayer(auxiliaryInfo: nil)
        }
        paint()
        if opacity < 1 { c.endTransparencyLayer() }
        c.restoreGState()
    }
    func timeline(_ t: CGFloat) {
        let unfold = ramp(t, 0.09, 0.88)
        let grow = ramp(t, 0.26, 0.94)
        let lines = ramp(t, 0.39, 0.81)
        let axis = ramp(t, 0.71, 0.97)
        let early = 1 - ramp(t, 0, 0.4)
        let floor = mix(259, 198, unfold)
        let step = (w - 28) / CGFloat(data.days.count)
        let thick = min(34, step * 0.54)
        let dx = (w - 36) / CGFloat(data.bins.count)
        let peak = CGFloat(max(1, data.days.map { active < 0 ? $0.reduce(0, +) : $0[active] }.max() ?? 1))
        rule(17, floor, w - 17, floor, sub.withAlphaComponent(0.44), 0.6)
        layer(early) {
            for j in 0...data.bins.count {
                let x = 18 + dx * CGFloat(j)
                if j % data.perGroup == 0 { rule(x, floor - 37, x, floor + 4, ruleInk.withAlphaComponent(0.38), 0.6) }
                rule(x, floor - 1.6, x, floor + 1.6, sub.withAlphaComponent(0.58), 0.6)
            }
            text(data.first, 18, 276, 10.3, w * 0.3, sub, -1, 3)
            text(data.last, w - 18, 276, 10.3, w * 0.3, sub, 1, 3)
            text(copy("overview_receipt"), w / 2 - 6, 275, 11.5, w * 0.27, ink, 0, 1)
            let a = w / 2 + min(w * 0.15, chinese ? 26 : 40)
            rule(a - 3, 277, a, 274, ink, 1.2)
            rule(a, 274, a + 3, 277, ink, 1.2)
        }
        if lines > 0 {
            for j in 1...2 {
                let y = floor - CGFloat(j) * 37
                rule(16, y, w - 16, y, ruleInk.withAlphaComponent(lines * 0.32), 0.55)
            }
            if data.period >= 0 {
                let x = step * CGFloat(data.period)
                box(15 + x, 101, 13 + x + step, 222, 8, ink.withAlphaComponent(0.085 * lines))
            }
        }
        for (i, day) in data.days.enumerated() {
            let x = 14 + step * (CGFloat(i) + 0.5)
            var y = floor
            for k in 0..<3 where day[k] > 0 {
                let lit = active < 0 || active == k
                let col = colors[k]
                let h: CGFloat = lit ? CGFloat(day[k]) * 74 / peak : 0
                if t < 0.96 {
                    var offset: CGFloat = 0
                    for b in i * data.perGroup..<(i + 1) * data.perGroup {
                        let row = data.bins[b]
                        if row[k] == 0 { continue }
                        let unit = 33 / CGFloat(data.maxBin)
                        let preceding = k > 0 ? row[0] + (k > 1 ? row[1] : 0) : 0
                        let z = mix(floor - CGFloat(preceding) * unit, y - offset, grow)
                        let a = mix(18 + dx * (CGFloat(b) + 0.5), x, unfold)
                        let half = mix(dx * 0.335, thick / 2, grow)
                        let slice: CGFloat = lit ? CGFloat(row[k]) * 74 / peak : 0
                        let dh = mix(unit * CGFloat(row[k]), slice, grow)
                        let alpha: CGFloat = (lit ? 1 : 0.17) * (1 - ramp(t, 0.72, 0.96))
                        if dh > 0.02 {
                            let path = UIBezierPath(rect: CGRect(x: a - half, y: z - dh, width: half * 2, height: dh))
                            shade(
                                path, a, z, a, z - dh, col.withAlphaComponent(0.68 * alpha),
                                col.withAlphaComponent(alpha))
                            if dh < 2 { dot(a, z - dh - 1, 1.5, col.withAlphaComponent(alpha * early)) }
                        }
                        offset += slice
                    }
                }
                let light = ramp(t, 0.67, 0.98)
                if h > 0 && light > 0 {
                    if h > 5 { mist(x, y - h, thick * 1.1, col, 0.18 * light) }
                    let rect = CGRect(x: x - thick / 2, y: y - h, width: thick, height: h)
                    let path = UIBezierPath(roundedRect: rect, cornerRadius: min(3, h * 0.14))
                    shade(path, x, y, x, y - h, col.withAlphaComponent(0.47 * light), col.withAlphaComponent(light))
                    if h > 4 {
                        for a in stride(from: CGFloat(2), to: thick - 1, by: 2.6) {
                            rule(
                                rect.minX + a, y - h + 2, rect.minX + a, y - 1,
                                UIColor.white.withAlphaComponent(0.24 * light), 0.65)
                        }
                        rule(
                            rect.minX + 2, y - h + 1, rect.maxX - 2, y - h + 1,
                            UIColor.white.withAlphaComponent(0.6 * light), 0.8)
                    } else {
                        dot(x, y - h - 1.8, 1.8, col.withAlphaComponent(light))
                    }
                }
                y -= h
            }
            if lines > 0 {
                let n = active < 0 ? day.reduce(0, +) : day[active]
                text(
                    observationCountLabel(n), x, y - 10, 11.5, step - 6,
                    (active < 0 ? ink : colors[active]).withAlphaComponent(lines), 0, 1)
                var date = data.dates[i]
                if data.daily && step < 41 && i > 0 && i < data.days.count - 1 && !date.hasSuffix("/1") {
                    date = String(date.split(separator: "/").last ?? "")
                }
                let sparse = step < 57 && date.count > 6
                if !sparse || i % 2 == 0 {
                    text(date, x, 211, 10.8, sparse ? step * 1.6 : step - 5, sub.withAlphaComponent(axis), 0, 3)
                }
            }
        }
        let values = data.period < 0 ? data.counts : data.detail
        let amount = active < 0 ? values.reduce(0, +) : values[active]
        let move = ramp(t, 0.02, 0.7)
        let scale = min(w * 0.228, 83) / 80
        if active < 0 && data.period < 0 {
            let label = observationCountLabel(amount)
            let startWidth =
                min(101, (label as NSString).size(withAttributes: [.font: InspectorStyle.serif(43).withSize(43)]).width)
                * scale
            text(
                label, mix(w * 0.257 - startWidth / 2, 18, move), mix(134 - 6 * scale, 76, move),
                mix(43 * scale, 44, move), mix(101 * scale, w * 0.42, move), ink, -1, 2)
        } else {
            layer(ramp(t, 0.12, 0.52)) {
                text(observationCountLabel(amount), 18, 76, 44, w * 0.42, active < 0 ? ink : colors[active], -1, 2)
            }
        }
        layer(lines) {
            let span =
                data.period >= 0
                ? data.periods[data.period] : (data.daily ? copy("overview_calendar") : copy("overview_time"))
            if active >= 0 && data.period >= 0 && !data.daily {
                text(copy.reportCategory(active), w - 18, 66, 12, w * 0.5, sub, 1, 1)
                text(span, w - 18, 84, 12, w * 0.54, ink, 1, 3)
            } else {
                text((active < 0 ? "" : copy.reportCategory(active) + " · ") + span, w - 18, 76, 13, w * 0.5, sub, 1, 1)
            }
        }
        layer(ramp(t, 0.52, 0.87)) {
            for k in 0..<3 {
                let d = (w - 24) / 3
                let left = 12 + d * CGFloat(k)
                if k > 0 { rule(left, 235, left, 273, ruleInk.withAlphaComponent(0.63), 0.6) }
                if active == k { box(left + 4, 227, left + d - 4, 283, 10, colors[k].withAlphaComponent(0.15)) }
                dot(left + 15, 240, 3, colors[k])
                text(copy.reportCategory(k), left + 24, 240, 12, d - 30, sub, -1, 1)
                text(observationCountLabel(values[k]), left + 12, 263, 27, d - 37, active == k ? colors[k] : ink, -1, 2)
                if values[k] > 0 { caret(left + d - 15, 262) }
            }
        }
    }
    // Rotate the seam to the left, reduce curvature, then separate only at result boundaries.
    func unwind(_ t: CGFloat, _ edge: CGFloat) {
        let p = ramp(t, 0.15, 0.6)
        let separate = ramp(t, 0.46, 0.68)
        let half = CGFloat.pi * (1 - p)
        let r = min(w * 0.228, 83) * 0.875
        let mid = mix(134, (20 + layout.extent) / 2, separate)
        let reach = mix(r, 55, p) + 12 * sin(.pi * p)
        let x = mix(w * 0.257 + r, edge, p)
        let rotation = CGFloat.pi * 0.5 * (1 - ramp(t, 0.02, 0.19))
        let radius: CGFloat = p < 0.996 ? reach / sin(min(half, .pi / 2)) : 0
        let width = mix(r / 7, 4, p)
        var offset: CGFloat = 0
        for k in 0..<3 where data.counts[k] > 0 {
            let share = CGFloat(data.counts[k]) / CGFloat(data.total)
            var focus: CGFloat = active < 0 || active == k ? 1 : 0.19
            if data.origin >= 0 { focus *= 1 - 0.9 * ramp(t, 0.7, 1) }
            let col = colors[k]
            let dy = separate * (layout.resultCenters[k] - mid - (offset + share / 2 - 0.5) * 110)
            if p < 0.996 {
                let phi = rotation + half * (2 * offset - 1)
                let angle = phi * 180 / CGFloat.pi
                let sweep = half * 2 * share * 180 / CGFloat.pi
                let gap = min(1.5 * (1 - p), sweep * 0.12)
                c.saveGState()
                c.translateBy(x: x - radius, y: mid + dy)
                arc(radius, width + 10, angle, sweep, col.withAlphaComponent(0.09 * focus))
                arc(radius, width, angle + gap / 2, sweep - gap, col.withAlphaComponent(focus))
                arc(
                    radius + width * 0.32, 1, angle + gap / 2, sweep - gap,
                    UIColor.white.withAlphaComponent(0.4 * focus))
                if share < 0.011 {
                    dot(
                        cos(phi + half * share) * radius, sin(phi + half * share) * radius, 2.4,
                        col.withAlphaComponent(focus))
                }
                c.restoreGState()
            } else {
                let top = mid + (offset - 0.5) * 110 + dy
                box(edge - 2, top, edge + 2, top + 110 * share, 1, col.withAlphaComponent(focus))
                if 110 * share < 3 { dot(edge, top + 55 * share, 2.5, col.withAlphaComponent(focus)) }
            }
            offset += share
        }
    }
    func ribbon(
        _ left: CGFloat, _ right: CGFloat, _ from: CGFloat, _ to: CGFloat, _ h: CGFloat, _ col: UIColor,
        _ alpha: CGFloat, _ t: CGFloat
    ) {
        let reach = ramp(t, 0.56, 0.99)
        guard reach > 0 else { return }
        let x = mix(right, left, reach)
        let y = mix(to, from, ramp(t, 0.56, 0.96))
        let a = mix(x, right, 0.46)
        let b = mix(x, right, 0.54)
        func curve(_ off: CGFloat) -> UIBezierPath {
            let path = UIBezierPath()
            path.move(to: .init(x: x, y: y + off))
            path.addCurve(
                to: .init(x: right, y: to + off), controlPoint1: .init(x: a, y: y + off),
                controlPoint2: .init(x: b, y: to + off))
            return path
        }
        if h >= 0.65 {
            let path = curve(0)
            path.addLine(to: .init(x: right, y: to + h))
            path.addCurve(
                to: .init(x: x, y: y + h), controlPoint1: .init(x: b, y: to + h), controlPoint2: .init(x: a, y: y + h))
            path.close()
            shade(path, x, 0, right, 0, col.withAlphaComponent(0.6 * alpha), col.withAlphaComponent(0.93 * alpha))
            c.saveGState()
            path.addClip()
            let glow = mix(x, right, 0.37 + 0.22 * reach)
            mist(glow, (y + to + h) / 2, 48, rgb(0xfffdf0, 0xdffff4), alpha * (night ? 0.15 : 0.36))
            for offset in stride(from: CGFloat(1), to: h, by: 2.55) {
                let line = curve(offset)
                line.lineWidth = 0.58
                UIColor.white.withAlphaComponent(alpha * 0.24).setStroke()
                line.stroke()
            }
            c.restoreGState()
        }
        if h < 1.2 {
            let hair = curve(h / 2)
            hair.lineWidth = 0.65
            col.withAlphaComponent(alpha * 0.85).setStroke()
            hair.stroke()
        }
        if h < 3 {
            dot(x, y + h / 2, 1.95, col.withAlphaComponent(alpha))
            dot(right, to + h / 2, 1.95, col.withAlphaComponent(alpha))
        }
        rule(x, y, x, y + h, col.withAlphaComponent(alpha), 2)
        rule(right, to, right, to + h, col.withAlphaComponent(alpha), 3)
    }
    func relations(_ t: CGFloat) {
        let left = min(102, max(75, w * 0.247))
        let right = w - min(98, max(69, w * 0.228))
        let src = layout.sourceCenters
        let dst = layout.resultCenters
        let origin = data.origin
        unwind(t, right)
        if t > 0.56 {
            for pass in 0...1 {
                var ends = dst
                for k in 0..<3 { ends[k] -= layout.weight(data.counts[k]) / 2 }
                for (i, key) in data.origins.enumerated() {
                    guard let row = data.flows[key] else { continue }
                    var start = src[i] - layout.weight(row.reduce(0, +)) / 2
                    for k in 0..<3 where row[k] > 0 {
                        let h = layout.weight(row[k])
                        let lit = (origin < 0 || origin == i) && (active < 0 || active == k)
                        if (pass == 1) == (h < 1.2) {
                            ribbon(left, right, start, ends[k], h, colors[k], lit ? 1 : 0.15, t)
                        }
                        start += h
                        ends[k] += h
                    }
                }
            }
        }
        layer(ramp(t, 0.55, 0.86)) {
            for (i, key) in data.origins.enumerated() {
                guard let row = data.flows[key] else { continue }
                let n = active < 0 ? row.reduce(0, +) : row[active]
                let y = src[i]
                if origin == i { box(7, y - 23, left - 6, y + 23, 10, ink.withAlphaComponent(0.1)) }
                if !chinese && key == "network" {
                    text(copy("overview_network"), 14, y - 15, 10.5, left - 23, sub, -1, 1)
                    text(copy("overview_unspecified"), 14, y - 4, 10.5, left - 23, sub, -1, 0)
                } else {
                    text(copy.observationCaption(key), 14, y - 11, 12, left - 22, sub, -1, 1)
                }
                text(observationCountLabel(n), 14, y + 11, 23, left - 22, n > 0 ? ink : sub, -1, 2)
            }
            let visible = origin < 0 ? data.counts : data.detail
            let n = active < 0 ? visible.reduce(0, +) : visible[active]
            var title =
                origin >= 0
                ? data.selectionLabel(copy) : (active >= 0 ? copy.reportCategory(active) : copy("overview_all"))
            var result = copy.reportCount(n)
            if origin >= 0 && active >= 0 && visible.reduce(0, +) > 0 {
                title =
                    chinese ? title + " 中" + copy.reportCategory(active) : copy.reportCategory(active) + " · " + title
                let rate = 100 * Double(n) / Double(visible.reduce(0, +))
                let value =
                    rate > 0 && rate < 0.1
                    ? "<0.1%" : (rate > 99.9 && rate < 100 ? ">99.9%" : String(format: "%.1f%%", rate))
                result = observationCountLabel(n) + " / " + observationCountLabel(visible.reduce(0, +)) + " · " + value
            }
            text(title, 16, layout.extent - 18, 12, w * 0.45, sub, -1, 1)
            text(result, w - 16, layout.extent - 18, 12, w * 0.48, ink, 1, 1)
        }
    }

    override func draw(_ rect: CGRect) {
        guard data.total > 0, w > 0 else { return }
        bottom = route == .relations ? mix(294, layout.extent, ramp(phase, 0.1, 0.86)) : 294
        let face = UIBezierPath(
            roundedRect: CGRect(x: 0.6, y: 0.6, width: w - 1.2, height: bottom - 1.2), cornerRadius: 23)
        c.saveGState()
        face.addClip()
        shade(face, 12, 0, w * 0.68, bottom, rgb(0xe7eee4, 0x253c3c), rgb(0xd2e2da, 0x162b2e))
        mist(w * 0.08, 30, 200, rgb(0xffffed, 0x609182), night ? 0.2 : 0.78)
        mist(w * 0.93, 255, 182, rgb(0xfff5d8, 0xbb8556), night ? 0.11 : 0.38)
        mist(w * 0.2, bottom, 127, colors[0], night ? 0.05 : 0.08)
        header()
        let relation = route == .relations && phase > 0
        let home = 1 - ramp(phase, 0, relation ? 0.21 : 0.35)
        layer(home) {
            ring(!relation)
            if !relation { labels(0) }
        }
        if relation {
            layer(home) { timeline(0) }
            relations(phase)
            labels(phase)
        } else {
            timeline(phase)
        }
        c.restoreGState()
        face.lineWidth = 0.8
        ruleInk.withAlphaComponent(0.79).setStroke()
        face.stroke()
        if !keys.isEmpty {
            let parts = breakdown == 0 ? data.sources : data.reasons
            text(
                breakdown == 0 ? copy("overview_used_sources") : copy("overview_reasons"), 1, bottom + 32, 19, w * 0.62,
                ink,
                -1, 1)
            let value = copy.reportCount(data.detail[breakdown])
            let end = min(w * 0.33, 26 + CGFloat(value.count) * 7)
            let edge: CGFloat = chinese ? 109 : (breakdown == 0 ? 202 : 105)
            if w - end > edge + 9 {
                rule(edge, bottom + 32, w - end, bottom + 32, ruleInk.withAlphaComponent(0.72), 0.7)
            }
            text(value, w - 1, bottom + 32, 12, end - 6, sub, 1, 1)
            for (i, key) in keys.enumerated() {
                let y = bottom + 70 + 44 * CGFloat(i)
                let n = parts[key] ?? 0
                if selected == key { box(0, y - 20, w, y + 20, 8, colors[breakdown].withAlphaComponent(0.1)) }
                text(captions[i], 2, y, 13, w * 0.465 - 13, ink, -1, 1)
                let left = w * 0.465
                let right = w - 75
                let limit = left + (right - left) * CGFloat(n) / CGFloat(max(1, data.detail[breakdown]))
                rule(left, y, right, y, ruleInk.withAlphaComponent(0.45), 2)
                shade(
                    UIBezierPath(
                        roundedRect: CGRect(x: left, y: y - 1.9, width: limit - left, height: 3.8), cornerRadius: 1.9),
                    left, y, limit, y, colors[breakdown].withAlphaComponent(0.54), colors[breakdown])
                text(observationCountLabel(n), w - (breakdown == 1 ? 19 : 3), y, 14, 49, ink, 1, 3)
                if breakdown == 1 { caret(w - 6, y) }
            }
        }
    }
}
