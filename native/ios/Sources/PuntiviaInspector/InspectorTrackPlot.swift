import UIKit

/// A common time and distance scale for the three source comparisons.
@MainActor final class InspectorTrackPlot: UIControl {
    private typealias Profile = InspectorTrackProfile
    private let track: InspectorTrack
    private let duration: Int64
    private var series: Profile.Series
    private var filter = Profile.Filter.all
    private var selection: Int?
    private var bins = [Int?](), contextBins = [Int?]()
    private var cuts = [Int: Bool]()
    private let touchLight = CAGradientLayer()
    private let identical: String
    private let inset: CGFloat = 8
    private var span: CGFloat { max(1,bounds.width-2*inset) }
    private var baseline: CGFloat { bounds.height-29 }
    private static let quiet = UIColor.themed(0x00606e,0xa2edf0)
    private static let change = UIColor.themed(0x994215,0xffc086)
    var choose: ((Int) -> Void)?

    init(track: InspectorTrack, duration: Int64, t: InspectorText) {
        self.track = track
        identical = t("track_all_equal")
        self.duration = duration
        series = track.profile.all
        super.init(frame: .zero)
        backgroundColor = .clear
        isOpaque = false
        contentMode = .redraw
        clipsToBounds = true
        accessibilityIdentifier = "puntivia.trackPlot"
        isAccessibilityElement = true
        accessibilityTraits = .adjustable
        accessibilityLabel = t("track_pair_seek")
        touchLight.opacity = 0
        touchLight.startPoint = CGPoint(x:0,y:0.5)
        touchLight.endPoint = CGPoint(x:1,y:0.5)
        layer.addSublayer(touchLight)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func display(_ filter: InspectorTrackProfile.Filter, index: Int?) {
        if self.filter != filter {
            self.filter = filter
            series = track.profile.series(filter)
            bins.removeAll()
            setNeedsLayout()
        }
        selection = index
        isEnabled = index != nil
        accessibilityTraits = isEnabled ? .adjustable : [.notEnabled]
        setNeedsDisplay()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let width = Int(span.rounded())
        if width+1 != contextBins.count {
            contextBins = track.profile.all.columns(width,duration: duration)
            cuts.removeAll(keepingCapacity: true)
            for i in track.cuts {
                let stop = track.stops[i]
                let x = Int((Double(stop.progressMs)/Double(duration)*Double(width)).rounded())
                cuts[x] = (cuts[x] ?? true) && stop.gapBefore
            }
        }
        if width+1 != bins.count {
            bins = filter == .all ? contextBins : series.columns(width,duration: duration)
        }
    }

    /// The map and plot share the same key. Missing labels cannot imply agreement.
    static func tint(for filter: InspectorTrackProfile.Filter?) -> UIColor {
        switch filter {
        case nil: return .pvSub
        case .all: return .pvEtch
        case .changed: return change
        case .same: return quiet
        }
    }

    override func accessibilityIncrement() {
        if let selection, selection+1 < series.pairs.count { choose?(selection+1) }
    }
    override func accessibilityDecrement() {
        if let selection, selection > 0 { choose?(selection-1) }
    }

    private func pick(_ touch: UITouch) {
        guard let last = bins.indices.last else { return }
        let point = touch.location(in:self)
        let x = min(last,max(0,Int((point.x-inset).rounded())))
        // Above the baseline a near miss on a thin stem should not land on a zero next to it.
        if baseline-point.y > 7 {
            for radius in 0...min(6,last) {
                for offset in [x-radius,x+radius] where bins.indices.contains(offset) {
                    guard let k = bins[offset] else { continue }
                    if level(series.pairs[k]) <= point.y+6 { choose?(k); return }
                }
            }
        }
        for radius in 0...max(x,last-x) {
            let a = x >= radius ? bins[x-radius] : nil, b = x+radius <= last ? bins[x+radius] : nil
            if let k = a ?? b { choose?(k); return }
        }
    }

    private func level(_ pair: Profile.Pair) -> CGFloat {
        let maximum = track.profile.all.maximum
        return maximum > 0 ? baseline-CGFloat(pair.meters/maximum)*(baseline-9) : baseline
    }

    override func beginTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
        pick(touch)
        touchLight.removeAnimation(forKey:"fade")
        touchLight.opacity = 1
        return true
    }
    override func continueTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
        pick(touch)
        return true
    }
    override func endTracking(_ touch: UITouch?, with event: UIEvent?) {
        if let touch { pick(touch) }
        fade()
    }
    override func cancelTracking(with event: UIEvent?) { fade() }
    private func fade() {
        touchLight.opacity = 0
        if UIAccessibility.isReduceMotionEnabled { return }
        let fade = CABasicAnimation(keyPath:"opacity")
        fade.fromValue = 1
        fade.toValue = 0
        fade.duration = 0.20
        touchLight.add(fade,forKey:"fade")
    }

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext() else { return }
        let base = baseline, top: CGFloat = 9, height = base-top
        let secondary = UIColor.pvSub, rule = secondary.withAlphaComponent(0.24)
        func line(_ x: CGFloat,_ y: CGFloat,_ x2: CGFloat,_ y2: CGFloat,_ width: CGFloat,_ color: UIColor) {
            c.setStrokeColor(color.cgColor)
            c.setLineWidth(width)
            c.move(to: CGPoint(x:x,y:y))
            c.addLine(to: CGPoint(x:x2,y:y2))
            c.strokePath()
        }
        func dot(_ x: CGFloat,_ y: CGFloat,_ radius: CGFloat,_ color: UIColor) {
            c.setFillColor(color.cgColor)
            c.fillEllipse(in: CGRect(x:x-radius,y:y-radius,width:radius*2,height:radius*2))
        }
        c.setLineCap(.round)
        c.setLineDash(phase:0,lengths:[1,4])
        for n in 1...3 where track.profile.all.maximum > 0 {
            let y = base-height*CGFloat(n)/3
            line(inset,y,inset+span,y,0.6,rule)
        }
        c.setLineDash(phase:0,lengths:[])
        line(inset,base,inset+span,base,0.8,secondary.withAlphaComponent(0.45))
        for n in 0...60 {
            let x = inset+span*CGFloat(n)/60
            line(x,base+3,x,base+(n%10 == 0 ? 10 : n%5 == 0 ? 7 : 5),0.7,
                 secondary.withAlphaComponent(n%10 == 0 ? 0.78 : 0.42))
        }
        for (offset,gap) in cuts {
            let x = inset+CGFloat(offset)
            if gap {
                line(x-2,base-5,x-2,base-11,1.4,.pvInk)
                line(x+2,base-5,x+2,base-11,1.4,.pvInk)
            } else {
                line(x-3,base-5,x,base-11,1.4,.pvInk)
                line(x+1,base-5,x+4,base-11,1.4,.pvInk)
            }
        }
        func plot(_ bins: [Int?],_ values: Profile.Series, muted: Bool) {
            for (offset,position) in bins.enumerated() {
                guard let position else { continue }
                let p = values.pairs[position], x = inset+CGFloat(offset), y = level(p)
                let tone = muted ? secondary.withAlphaComponent(0.17) : Self.tint(for:p.comparison)
                if p.meters > 0 {
                    if muted { line(x,base,x,y,1,tone); continue }
                    line(x,base,x,y,1.25,tone.withAlphaComponent(0.82))
                    line(x,y+(base-y)*0.6,x,y,1.6,tone)
                    line(x,base,x,y,4,tone.withAlphaComponent(0.08))
                    dot(x,y,3.7,tone.withAlphaComponent(0.13))
                    dot(x,y,1.85,tone)
                } else { dot(x,base,muted ? 0.7 : 1.25,tone) }
            }
        }
        if track.profile.all.maximum == 0 && selection != nil {
            let text = NSAttributedString(string:identical,attributes:[
                .font:UIFont.systemFont(ofSize:13,weight:.medium),.foregroundColor:secondary])
            let size = text.size()
            text.draw(at:CGPoint(x:(bounds.width-size.width)/2,y:(base-size.height)/2))
        }
        if filter != .all { plot(contextBins,track.profile.all,muted:true) }
        plot(bins,series,muted:false)
        func stamp(_ text: String, at anchor: CGFloat, ink: UIColor) {
            let label = NSAttributedString(string:text,attributes:[
                .font:UIFont.monospacedDigitSystemFont(ofSize:11,weight:.medium),.foregroundColor:ink])
            let size = label.size()
            label.draw(at:CGPoint(x:(bounds.width-size.width)*anchor,y:bounds.height-size.height))
        }
        stamp(InspectorTrackRuler.elapsed(0,duration:duration),at:0,ink:secondary)
        stamp(InspectorTrackRuler.elapsed(duration,duration:duration),at:1,ink:secondary)
        guard let selection else { return }
        let p = series.pairs[selection], x = inset+span*CGFloat(p.progressMs)/CGFloat(duration)
        let y = level(p), tone = Self.tint(for:p.comparison)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        touchLight.frame = CGRect(x:x-28,y:0,width:56,height:base+8)
        touchLight.colors = [tone.withAlphaComponent(0).cgColor,tone.withAlphaComponent(0.22).cgColor,
                             tone.withAlphaComponent(0).cgColor]
        CATransaction.commit()
        line(x,track.profile.all.maximum == 0 ? base-14 : top-5,x,base+9,1,tone.withAlphaComponent(0.75))
        line(x,base,x,y,2.3,tone)
        c.saveGState()
        c.setShadow(offset:.zero,blur:10,color:tone.withAlphaComponent(0.75).cgColor)
        dot(x,y,5.2,tone)
        c.restoreGState()
        dot(x,y,3.1,.pvPane)
        dot(x,y,1.5,tone)
        line(x-3,base+10,x+3,base+10,2,tone)
        stamp(InspectorTrackRuler.elapsed(p.progressMs,duration:duration),at:0.5,ink:tone)
    }
}
