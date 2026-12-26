import UIKit

/// All metrics share replay time. Quantitative scales start at zero.
@MainActor final class InspectorTrackPlot: UIControl {
    typealias Profile = InspectorTrackProfile
    private let track: InspectorTrack
    private let duration: Int64
    private var series: Profile.Series
    private var filter = Profile.Filter.all
    private var selection: Int?
    private var bins = [Int?](), contextBins = [Int?]()
    private var cuts = [Int: Bool]()
    private let touchLight = CAGradientLayer()
    private let identical: String
    private let t: InspectorText
    private lazy var speeds = InspectorTrackSpeedPlot(track,duration:duration,t:t,view:self)
    private lazy var sources = InspectorTrackSourcePlot(track,duration:duration,t:t,view:self)
    private var previousIndex: Int?, nextIndex: Int?
    private var spacing: Bool { !sources.active && speeds.mode == nil && clock == nil && !accuracy }
    private var accuracy = false
    private var clock: InspectorTrackIntervals.Clock?
    static let intervalInk = UIColor.themed(0x8a4816,0xffd698)
    private static let intervalTick = UIColor.themed(0x775331,0xe1cba5)
    static let radiusInk = UIColor.themed(0x235f85,0x92d7f0)
    private let inset: CGFloat = 8
    private var span: CGFloat { max(1,bounds.width-2*inset) }
    private var baseline: CGFloat { bounds.height-29 }
    private static let quiet = UIColor.themed(0x00606e,0xa2edf0)
    private static let change = UIColor.themed(0x994215,0xffc086)
    var choose: ((Int) -> Void)?

    init(track: InspectorTrack, duration: Int64, t: InspectorText) {
        self.track = track
        self.t = t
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

    func display(_ focus: Profile.Focus) {
        let index = focus.selection
        let filter = focus.filter
        let next = focus.metric == .intervals ? focus.clock : nil
        let previous = speeds.mode
        let showingSources = sources.active
        previousIndex = focus.adjacent(-1)
        nextIndex = focus.adjacent(1)
        sources.display(focus)
        speeds.display(focus)
        if showingSources != sources.active || previous != speeds.mode || clock != next || self.filter != filter || accuracy != (focus.metric == .accuracy) {
            clock = next
            self.filter = filter
            accuracy = focus.metric == .accuracy
            accessibilityLabel = t(sources.active ? "track_sources" : speeds.mode?.title ?? clock?.title ?? (accuracy ? "track_accuracy_seek" : "track_pair_seek"))
            series = spacing ? track.profile.series(filter) : track.profile.all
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
        if sources.active { sources.prepare(span-sources.leading); return }
        if width+1 != bins.count {
            if speeds.mode != nil {
                bins = speeds.columns(width)
            } else if let clock {
                bins = track.profile.intervals[clock].columns(series.pairs,width:width,duration:duration)
            } else {
                bins = accuracy ? Profile.Accuracy.columns(track.stops,width:width,duration:duration)
                    : filter == .all ? contextBins : series.columns(width,duration:duration)
            }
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
        if let nextIndex { choose?(nextIndex) }
    }
    override func accessibilityDecrement() {
        if let previousIndex { choose?(previousIndex) }
    }

    private func pick(_ touch: UITouch) {
        let point = touch.location(in:self)
        if sources.active {
            let x = point.x-inset-sources.leading
            guard x >= -inset else { return }
            choose?(sources.pick(x,y:point.y,span:span-sources.leading))
            return
        }
        guard let last = bins.indices.last else { return }
        let x = min(last,max(0,Int((point.x-inset).rounded())))
        // Above the baseline a near miss on a thin stem should not land on a zero next to it.
        if spacing && baseline-point.y > 7 {
            for radius in 0...min(6,last) {
                for offset in [x-radius,x+radius] where bins.indices.contains(offset) {
                    guard let k = bins[offset] else { continue }
                    if level(series.pairs[k]) <= point.y+6 { choose?(k); return }
                }
            }
        }
        // A direct tap can hit either half of a tick. Between ticks the interval
        // belongs to its right endpoint, even when the previous mark is closer.
        let backwardReach = speeds.mode == .between ? 0 : (clock == nil ? last : 3)
        for radius in 0...max(x,last-x) {
            let a = x >= radius && radius <= backwardReach ? bins[x-radius] : nil
            let b = x+radius <= last ? bins[x+radius] : nil
            if let k = a ?? b { choose?(k); return }
        }
    }

    private func level(_ pair: Profile.Pair) -> CGFloat {
        let maximum = track.profile.all.maximum
        return maximum > 0 ? baseline-CGFloat(pair.meters/maximum)*(baseline-9) : baseline
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { speeds.stop(); sources.stop() }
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

    private func drawAccuracy(_ c: CGContext, base: CGFloat) {
        let profile = track.profile.accuracy
        let half = (base-12)/2, mid = base/2
        let ink = Self.radiusInk, quiet = UIColor.pvSub
        func line(_ x: CGFloat,_ y: CGFloat,_ end: CGFloat,_ width: CGFloat,_ color: UIColor) {
            c.setStrokeColor(color.cgColor)
            c.setLineWidth(width)
            c.move(to:CGPoint(x:x,y:y))
            c.addLine(to:CGPoint(x:x,y:end))
            c.strokePath()
        }
        func dot(_ x: CGFloat,_ y: CGFloat,_ r: CGFloat,_ color: UIColor, hollow: Bool = false) {
            let rect = CGRect(x:x-r,y:y-r,width:2*r,height:2*r)
            if hollow {
                c.setStrokeColor(color.cgColor)
                c.setLineWidth(1)
                c.strokeEllipse(in:rect)
            } else {
                c.setFillColor(color.cgColor)
                c.fillEllipse(in:rect)
            }
        }
        func extent(_ meters: Double) -> CGFloat {
            guard let max = profile.maximum, max > 0 else { return 0 }
            return half * CGFloat(meters/max)
        }
        c.setStrokeColor(ink.withAlphaComponent(0.36).cgColor)
        c.setLineWidth(0.8)
        c.move(to:CGPoint(x:inset,y:mid))
        c.addLine(to:CGPoint(x:inset+span,y:mid))
        c.strokePath()
        if profile.count == 0 {
            let note = NSAttributedString(string:t("track_accuracy_absent"),attributes:[
                .font:UIFont.systemFont(ofSize:12,weight:.medium),.foregroundColor:quiet])
            note.draw(at:CGPoint(x:(bounds.width-note.size().width)/2,y:5))
        }
        let body = ink.withAlphaComponent(0.37), tip = ink.withAlphaComponent(0.7)
        let inner = ink.withAlphaComponent(0.115), core = ink.withAlphaComponent(0.10)
        for (offset,k) in bins.enumerated() {
            guard let k else { continue }
            let x = inset+CGFloat(offset)
            guard let value = track.stops[k].accuracy else {
                dot(x,mid,1.65,quiet,hollow:true)
                continue
            }
            let h = extent(value)
            if value == 0 { dot(x,mid,1.5,tip); continue }
            line(x,mid-h,mid+h,0.85,body)
            line(x,mid-h*0.64,mid+h*0.64,1.4,inner)
            line(x,mid-h*0.24,mid+h*0.24,2,core)
            let cap = min(1.2,h*0.2)
            line(x,mid-h+cap,mid-h,1.2,tip)
            line(x,mid+h-cap,mid+h,1.2,tip)
        }
        guard let selection else { return }
        let fix = track.stops[selection], x = inset+span*CGFloat(fix.progressMs)/CGFloat(duration)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        touchLight.frame = CGRect(x:x-28,y:0,width:56,height:base+8)
        touchLight.colors = [ink.withAlphaComponent(0).cgColor,ink.withAlphaComponent(0.2).cgColor,ink.withAlphaComponent(0).cgColor]
        CATransaction.commit()
        line(x,2,base+9,1,ink.withAlphaComponent(0.60))
        if let value = fix.accuracy, value > 0 {
            let h = extent(value)
            c.saveGState()
            c.setShadow(offset:.zero,blur:7,color:ink.withAlphaComponent(0.75).cgColor)
            line(x,mid-h,mid+h,2.7,ink)
            for y in [mid-h,mid+h] { dot(x,y,2.8,ink) }
            c.restoreGState()
        }
        dot(x,mid,5.1,ink)
        dot(x,mid,3.2,.pvPane)
        if fix.accuracy != nil { dot(x,mid,1.65,ink) }
        line(x,base+8,base+10,3,ink)
    }

    // The highlighted span always uses playback progress. Switching clocks only moves the ticks vertically.
    private func drawIntervals(_ c: CGContext, base: CGFloat, clock: InspectorTrackIntervals.Clock) {
        let profile = track.profile.intervals
        let values = profile[clock].values
        let height = base-14, floor = base-5
        let ink = Self.intervalInk, quiet = Self.intervalTick
        let half = min(3.15,max(0.25,span/(CGFloat(values.count)*3)))
        func level(_ value: Int64) -> CGFloat { floor-height*CGFloat(max(0,value))/CGFloat(profile.ceilingMs) }
        func line(_ a: CGFloat,_ y: CGFloat,_ b: CGFloat,_ z: CGFloat,_ width: CGFloat,_ color: UIColor) {
            c.setStrokeColor(color.cgColor)
            c.setLineWidth(width)
            c.move(to:CGPoint(x:a,y:y))
            c.addLine(to:CGPoint(x:b,y:z))
            c.strokePath()
        }
        let soft = quiet.withAlphaComponent(0.095), mark = quiet.withAlphaComponent(0.78)
        for (offset,index) in bins.enumerated() {
            guard let index, index != selection else { continue }
            let x = inset+CGFloat(offset)
            guard let ms = values[index] else {
                c.setStrokeColor(UIColor.pvSub.cgColor)
                c.setLineWidth(1)
                c.strokeEllipse(in:CGRect(x:x-1.5,y:floor-1.5,width:3,height:3))
                continue
            }
            if ms < 0 {
                line(x-1.5,floor-2,x+1.5,floor+1,1.3,.pvSub)
            } else {
                let y = level(ms)
                line(x-half,y,x+half,y,3.5,soft)
                line(x-half,y,x+half,y,1.55,mark)
            }
        }
        guard let selection else { return }
        let pair = series.pairs[selection]
        let x = inset+span*CGFloat(pair.progressMs)/CGFloat(duration)
        let from = inset+span*CGFloat(track.stops[pair.end-1].progressMs)/CGFloat(duration)
        let y = level(values[selection] ?? 0)
        let dark = traitCollection.userInterfaceStyle == .dark
        if x-from >= 2 {
            let colors = [ink.withAlphaComponent(0).cgColor,ink.withAlphaComponent(dark ? 0.235 : 0.19).cgColor]
            if let shade = CGGradient(colorsSpace:nil,colors:colors as CFArray,locations:nil) {
                c.saveGState()
                c.clip(to:CGRect(x:from,y:0,width:x-from,height:base))
                c.drawLinearGradient(shade,start:.zero,end:CGPoint(x:0,y:base),options:[])
                c.restoreGState()
            }
            line(from,base-8,from,base+1,1.4,ink)
            line(from,base,x,base,1.45,ink)
        }
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        touchLight.frame = CGRect(x:x-23,y:0,width:46,height:base+8)
        touchLight.colors = [ink.withAlphaComponent(0).cgColor,ink.withAlphaComponent(0.18).cgColor,ink.withAlphaComponent(0).cgColor]
        CATransaction.commit()
        line(x,3,x,base+8,1,ink.withAlphaComponent(0.58))
        line(x,y,x,base,1.6,ink.withAlphaComponent(0.79))
        line(x,base+7,x,base+10,3,ink)
        if let ms = values[selection] {
            if ms < 0 { line(x-3,y-3,x+3,y+3,2,ink); return }
            c.saveGState()
            c.setShadow(offset:.zero,blur:7,color:ink.withAlphaComponent(0.82).cgColor)
            line(x-5,y,x+5,y,3.4,ink)
            c.restoreGState()
            line(x-3,y,x+3,y,1.15,UIColor.themed(0xffdfac,0xfff9e9))
        } else {
            c.setFillColor(UIColor.pvPane.cgColor)
            c.fillEllipse(in:CGRect(x:x-3,y:y-3,width:6,height:6))
            c.setStrokeColor(ink.cgColor)
            c.setLineWidth(1.6)
            c.strokeEllipse(in:CGRect(x:x-2.8,y:y-2.8,width:5.6,height:5.6))
        }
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
        for n in 1...3 where spacing && track.profile.all.maximum > 0 {
            let y = base-height*CGFloat(n)/3
            line(inset,y,inset+span,y,0.6,rule)
        }
        c.setLineDash(phase:0,lengths:[])
        let start = inset+sources.leading, range = span-sources.leading
        line(start,base,inset+span,base,0.8,secondary.withAlphaComponent(0.45))
        for n in 0...60 {
            let x = start+range*CGFloat(n)/60
            line(x,base+3,x,base+(n%10 == 0 ? 10 : n%5 == 0 ? 7 : 5),0.7,
                 secondary.withAlphaComponent(n%10 == 0 ? 0.78 : 0.42))
        }
        if sources.active { sources.draw(c,span:range,base:base,inset:start,touch:touchLight) }
        else if speeds.mode != nil { speeds.draw(c,span:span,base:base,inset:inset,touch:touchLight) }
        else if let clock { drawIntervals(c,base:base,clock:clock) }
        else if accuracy { drawAccuracy(c,base:base) }
        for (offset,gap) in cuts {
            let x = sources.active ? start+range*CGFloat(offset)/max(1,span.rounded()) : inset+CGFloat(offset)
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
        if spacing && track.profile.all.maximum == 0 && selection != nil {
            let text = NSAttributedString(string:identical,attributes:[
                .font:UIFont.systemFont(ofSize:13,weight:.medium),.foregroundColor:secondary])
            let size = text.size()
            text.draw(at:CGPoint(x:(bounds.width-size.width)/2,y:(base-size.height)/2))
        }
        if spacing {
            if filter != .all { plot(contextBins,track.profile.all,muted:true) }
            plot(bins,series,muted:false)
        }
        func stamp(_ text: String, at anchor: CGFloat, ink: UIColor) {
            let label = NSAttributedString(string:text,attributes:[
                .font:UIFont.monospacedDigitSystemFont(ofSize:11,weight:.medium),.foregroundColor:ink])
            let size = label.size()
            let left = range >= 186 ? sources.leading : 0
            label.draw(at:CGPoint(x:left+(bounds.width-left-size.width)*anchor,y:bounds.height-size.height))
        }
        stamp(InspectorTrackRuler.elapsed(0,duration:duration),at:0,ink:secondary)
        stamp(InspectorTrackRuler.elapsed(duration,duration:duration),at:1,ink:secondary)
        guard let selection else { return }
        if sources.active {
            stamp(InspectorTrackRuler.elapsed(track.stops[selection].progressMs,duration:duration),at:0.5,ink:sources.ink)
            return
        }
        if let mode = speeds.mode {
            let ms = mode == .reported ? track.stops[selection].progressMs : series.pairs[selection].progressMs
            stamp(InspectorTrackRuler.elapsed(ms,duration:duration),at:0.5,ink:InspectorTrackSpeedPlot.ink(mode))
            return
        }
        if accuracy {
            stamp(InspectorTrackRuler.elapsed(track.stops[selection].progressMs,duration:duration),at:0.5,ink:Self.radiusInk)
            return
        }
        let p = series.pairs[selection], x = inset+span*CGFloat(p.progressMs)/CGFloat(duration)
        if clock != nil {
            stamp(InspectorTrackRuler.elapsed(p.progressMs,duration:duration),at:0.5,ink:Self.intervalInk)
            return
        }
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
