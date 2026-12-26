import UIKit

/// Rows hold recorded labels. Only the horizontal axis is continuous.
@MainActor final class InspectorTrackSourcePlot {
    typealias Sources = InspectorTrackSources
    private let track: InspectorTrack
    private let duration: Int64
    private var data: Sources { track.profile.sources }
    private weak var view: UIView?
    private var width: CGFloat = 0
    private var dots = [CGPath]()
    private let names: [String]
    private let labelFont = UIFont.systemFont(ofSize:10.5,weight:.semibold)
    private let wrappedRow: Int?
    private let gutter: CGFloat
    var leading: CGFloat { active ? gutter : 0 }
    private var point = 0, prior = 0
    private var start: CFTimeInterval = 0
    private var link: CADisplayLink?
    private var phase: CGFloat = 1
    private(set) var active = false
    private var isolated = false
    var ink: UIColor { Self.ink(data.group(at:point).label) }

    static func ink(_ label: Sources.Source) -> UIColor {
        switch label {
        case .wifi: return .themed(0x00665f,0x89ead6)
        case .gnss: return .themed(0x175b92,0x86d3ff)
        case .network: return .themed(0x495a86,0xb5c7f9)
        case .cellular: return .themed(0x805422,0xefd092)
        case .system: return .themed(0x10627b,0x94dfee)
        case .offline: return .themed(0x506650,0xc0d9b8)
        case .cache: return .themed(0x66596e,0xdbcce2)
        case .unknown: return .pvSub
        }
    }

    static func name(_ label: Sources.Source, _ t: InspectorText) -> String {
        switch label {
        case .gnss: return "GNSS"
        case .wifi: return "Wi-Fi"
        case .network: return t("track_network_unspecified")
        case .unknown: return t("track_source_unknown_label")
        case .system: return t("track_source_ios")
        default: return InspectorHistoryText(t:t).source(label.rawValue)
        }
    }

    init(_ track: InspectorTrack, duration: Int64, t: InspectorText, view: UIView) {
        let rows = track.profile.sources.groups
        names = rows.map { group in
            let label = Self.name(group.label,t)
            return group.label == .network ? label.replacingOccurrences(of:" (",with:"\n(") : label
        }
        wrappedRow = names.firstIndex { $0.contains("\n") }
        let font = labelFont
        let widths = names.map { ($0 as NSString).size(withAttributes:[.font:font]).width }
        gutter = (2...4).contains(rows.count) ? ceil(widths.max() ?? 0)+7 : 0
        self.track = track
        self.duration = duration
        self.view = view
    }

    private func fraction(_ k: Int) -> CGFloat { CGFloat(track.stops[k].progressMs)/CGFloat(duration) }
    private func lane(_ row: Int) -> CGFloat {
        // Reserve one extra line for a long network label without shifting the time axis.
        if data.groups.count == 4, let wrappedRow {
            return 30+(CGFloat(row)-1.5)*12.5+CGFloat((row-wrappedRow).signum())*5.5
        }
        let step = min(26,44/CGFloat(max(1,data.groups.count-1)))
        return 29+(CGFloat(row)-CGFloat(data.groups.count-1)*0.5)*step
    }

    /// Merge overlapping marks within a row. Stepping still visits every fix.
    func prepare(_ span: CGFloat) {
        guard span != width else { return }
        width = span
        dots = data.groups.enumerated().map { row,group in
            let path = CGMutablePath()
            let y = lane(row)
            var previous = -CGFloat.infinity, pending = -CGFloat.infinity
            func addMark(before next: CGFloat) {
                guard pending.isFinite else { return }
                let radius = min(1.65,0.4*min(pending-previous,next-pending))
                path.addEllipse(in:CGRect(x:pending-radius,y:y-radius,width:2*radius,height:2*radius))
            }
            // Tight clusters shrink locally before they merge. Keep distant fixes full size.
            for k in group.points {
                let x = fraction(k)*span
                guard x-pending >= 2.2 else { continue }
                addMark(before:x)
                previous = pending
                pending = x
            }
            addMark(before:.infinity)
            return path
        }
    }

    func pick(_ x: CGFloat, y: CGFloat, span: CGFloat) -> Int {
        var best = point, score = CGFloat.infinity
        for (row,group) in data.groups.enumerated() where !isolated || row == data.row(at:point) {
            let list = group.points
            var lo = 0, hi = list.count
            while lo < hi {
                let mid = (lo+hi)/2
                if fraction(list[mid])*span < x { lo = mid+1 } else { hi = mid }
            }
            // Near a mark, prefer the touched row. On the time ruler only time matters.
            let dy = y >= 60 ? 0 : min(10,abs(y-lane(row))*0.45)
            for idx in max(0,lo-1)...min(lo,list.count-1) {
                let k = list[idx], dx = fraction(k)*span-x
                let cost = dx*dx+dy*dy
                if cost < score { score = cost; best = k }
            }
        }
        return best
    }

    func display(_ focus: InspectorTrackProfile.Focus) {
        let wasActive = active
        active = focus.metric == .sources
        guard active else { stop(); return }
        let changed = wasActive && data.row(at:point) != data.row(at:focus.point)
        prior = point
        point = focus.point
        isolated = focus.isolated
        stop()
        guard changed, !UIAccessibility.isReduceMotionEnabled, view?.window != nil else { return }
        phase = 0
        start = CACurrentMediaTime()
        let ticker = CADisplayLink(target:self,selector:#selector(tick))
        ticker.add(to:.main,forMode:.common)
        link = ticker
    }

    func stop() { link?.invalidate(); link = nil; phase = 1 }
    @objc private func tick() {
        phase = min(1,(CACurrentMediaTime()-start)/0.19)
        if phase >= 1 || view?.window == nil { stop() }
        view?.setNeedsDisplay()
    }

    func draw(_ c: CGContext, span: CGFloat, base: CGFloat, inset: CGFloat, touch: CAGradientLayer) {
        let row = data.row(at:point)
        let x = inset+span*fraction(point), y = lane(row), tone = ink
        func line(_ a: CGFloat,_ b: CGFloat,_ d: CGFloat,_ e: CGFloat,_ w: CGFloat,_ color: UIColor) {
            c.setStrokeColor(color.cgColor)
            c.setLineWidth(w)
            c.move(to:CGPoint(x:a,y:b))
            c.addLine(to:CGPoint(x:d,y:e))
            c.strokePath()
        }
        func glow(_ k: Int,_ intensity: CGFloat) {
            let color = Self.ink(data.group(at:k).label)
            let colors = [color.withAlphaComponent(0.31*intensity).cgColor,color.withAlphaComponent(0).cgColor]
            guard let shade = CGGradient(colorsSpace:nil,colors:colors as CFArray,locations:nil) else { return }
            c.saveGState()
            c.translateBy(x:inset+span*fraction(k),y:lane(data.row(at:k)))
            let px = span*fraction(k)
            let extent = min(52,min(px,span-px)+16)
            c.scaleBy(x:extent,y:min(13,40/CGFloat(data.groups.count)))
            c.drawRadialGradient(shade,startCenter:.zero,startRadius:0,endCenter:.zero,endRadius:1,options:[])
            c.restoreGState()
        }
        if phase < 1 { glow(prior,1-phase) }
        glow(point,0.4+0.6*phase)
        let dim = UIColor.pvSub
        line(x,3,x,base+8,0.9,tone.withAlphaComponent(0.50))
        for (r,path) in dots.enumerated() {
            let label = data.groups[r].label, level = lane(r)
            let color = Self.ink(label)
            let muted = isolated && r != row
            line(inset,level,inset+span,level,0.7,color.withAlphaComponent(muted ? 0.11 : 0.24))
            let pigment = (muted ? dim : color).withAlphaComponent(muted ? 0.25 : r == row ? 0.94 : 0.76)
            c.setFillColor(pigment.cgColor)
            c.setStrokeColor(pigment.cgColor)
            c.setLineWidth(1)
            c.saveGState()
            c.translateBy(x:inset,y:0)
            c.addPath(path)
            if label == .unknown { c.strokePath() } else { c.fillPath() }
            c.restoreGState()
            if gutter > 0 {
                let text = NSAttributedString(string:names[r],attributes:[
                    .font:labelFont,
                    .foregroundColor:(muted ? dim : color).withAlphaComponent(muted ? 0.5 : 0.94)])
                text.draw(at:CGPoint(x:0,y:level-text.size().height/2))
            }
        }
        line(x-1.8,base+9,x+1.8,base+9,2,tone)
        c.setStrokeColor(tone.cgColor)
        c.setLineWidth(1)
        c.strokeEllipse(in:CGRect(x:x-6,y:y-6,width:12,height:12))
        c.setFillColor(UIColor.themed(0xf5faf5,0x14272d).cgColor)
        c.fillEllipse(in:CGRect(x:x-4.9,y:y-4.9,width:9.8,height:9.8))
        c.setFillColor(tone.cgColor)
        let center = CGRect(x:x-3.2,y:y-3.2,width:6.4,height:6.4)
        if data.groups[row].label == .unknown { c.strokeEllipse(in:center) } else { c.fillEllipse(in:center) }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        touch.frame = CGRect(x:x-32,y:y-4,width:64,height:8)
        touch.colors = [tone.withAlphaComponent(0).cgColor,tone.withAlphaComponent(0.24).cgColor,tone.withAlphaComponent(0).cgColor]
        CATransaction.commit()
    }
}
