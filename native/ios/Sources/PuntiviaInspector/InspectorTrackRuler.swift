import UIKit

/// The upper scale moves under the playhead. The lower strip seeks through the whole recording.
@MainActor final class InspectorTrackRuler: UIControl {
    private let track: InspectorTrack
    private let duration: Int64
    private var origin: Int64 = 0
    private var down: CGFloat = 0
    private var overview = false
    private static let railInset: CGFloat = 10
    private static let scaleGap: CGFloat = 24
    var needleEnd: CGPoint {
        CGPoint(x:bounds.midX,y:bounds.height-Self.railInset-Self.scaleGap+11)
    }
    private let needleLight = NeedleLight()
    var seek: ((Int64) -> Void)?
    var time: Int64 = 0 { didSet { setNeedsDisplay() } }
    private var scale: CGFloat { bounds.width / min(90000, max(4000, CGFloat(duration) * 1.25)) }

    init(track: InspectorTrack, duration: Int64, title: String) {
        self.track = track
        self.duration = duration
        super.init(frame: .zero)
        backgroundColor = .clear
        isOpaque = false
        contentMode = .redraw
        needleLight.isUserInteractionEnabled = false
        needleLight.isOpaque = false
        needleLight.alpha = 0
        addSubview(needleLight)
        isAccessibilityElement = true
        accessibilityLabel = title
        accessibilityIdentifier = "puntivia.trackSeek"
        accessibilityTraits = .adjustable
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        let foot = bounds.height - Self.railInset - Self.scaleGap
        needleLight.frame = CGRect(x: bounds.midX - 16, y: foot - 35, width: 32, height: 48)
    }

    /// The new axis starts at the first playable fix, independent of the time spent waiting for it.
    func markArrival() {
        guard !UIAccessibility.isReduceMotionEnabled, !isTracking, time == 0 else { return }
        needleLight.alpha = 0.85
        UIView.animate(withDuration: 0.5, delay: 0, options: [.allowUserInteraction, .curveEaseOut]) {
            self.needleLight.alpha = 0
        }
    }

    private func illuminateNeedle(_ active: Bool) {
        guard !overview else { return }
        let duration = UIAccessibility.isReduceMotionEnabled ? 0 : (active ? 0.10 : 0.16)
        UIView.animate(withDuration: duration, delay: 0, options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseOut]) {
            self.needleLight.alpha = active ? 1 : 0
        }
    }

    // The entire playback shares one precision, including its zero and last frame.
    static func elapsed(_ ms: Int64, duration: Int64) -> String {
        duration < 1000 ? String(format: "00:00.%03lld", ms) : scaleTime(ms)
    }

    private static func scaleTime(_ ms: Int64) -> String {
        let s = ms / 1000
        return s >= 3600 ? String(format: "%lld:%02lld:%02lld", s/3600, s/60%60, s%60)
            : String(format: "%02lld:%02lld", s/60, s%60)
    }

    override var accessibilityValue: String? {
        get { Self.elapsed(time, duration: duration) + " / " + Self.elapsed(duration, duration: duration) }
        set { super.accessibilityValue = newValue }
    }
    override func accessibilityIncrement() { seek?(time + min(duration-time, 1000)) }
    override func accessibilityDecrement() { seek?(max(0,time-1000)) }

    override func beginTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
        let p = touch.location(in: self)
        down = p.x
        overview = p.y >= bounds.height - Self.scaleGap
        origin = time
        illuminateNeedle(true)
        update(p.x)
        return true
    }
    override func continueTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
        update(touch.location(in: self).x)
        return true
    }
    override func endTracking(_ touch: UITouch?, with event: UIEvent?) {
        if let touch { update(touch.location(in: self).x) }
        illuminateNeedle(false)
    }
    override func cancelTracking(with event: UIEvent?) {
        seek?(origin)
        illuminateNeedle(false)
    }
    private func update(_ x: CGFloat) {
        guard bounds.width > 6 else { return }
        let value = overview ? (x-3)*CGFloat(duration)/(bounds.width-6) : CGFloat(origin)+(down-x)/scale
        seek?(value >= CGFloat(duration) ? duration : Int64(max(0,value.rounded())))
    }

    override func draw(_ rect: CGRect) {
        guard let ctx = UIGraphicsGetCurrentContext(), bounds.width > 6 else { return }
        let width = bounds.width, mid = bounds.midX, rail = bounds.height - Self.railInset
        let foot = rail - Self.scaleGap, etch = UIColor.pvEtch, unit = scale
        let dark = traitCollection.userInterfaceStyle == .dark
        let center = CGPoint(x: mid, y: rail/2)
        if let light = CGGradient(colorsSpace: nil, colors: [etch.withAlphaComponent(0.20).cgColor,
            etch.withAlphaComponent(0).cgColor] as CFArray, locations: nil) {
            ctx.drawRadialGradient(light, startCenter: center, startRadius: 0, endCenter: center, endRadius: rail/2, options: [])
        }
        func line(_ x1: CGFloat, _ y1: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ w: CGFloat, _ color: UIColor) {
            ctx.setStrokeColor(color.cgColor)
            ctx.setLineWidth(w)
            ctx.move(to: CGPoint(x: x1,y: y1))
            ctx.addLine(to: CGPoint(x: x2,y: y2))
            ctx.strokePath()
        }
        func dot(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, _ color: UIColor) {
            ctx.setFillColor(color.cgColor)
            ctx.fillEllipse(in: CGRect(x: x-r, y: y-r, width: r*2, height: r*2))
        }
        let steps: [Int64] = [100,200,500,1000,2000,5000,10000,15000,30000,60000]
        let minWidth: CGFloat = duration >= 3_600_000 ? 68 : 49
        let major = steps.first { CGFloat($0) * unit >= minWidth } ?? 60000
        let sub = major/10
        let half = Int64(mid/unit)+major
        let left = max(0,time-half), right = time+min(half,duration-time)
        for ms in stride(from: left/sub*sub, through: right, by: Int(sub)) {
            let x = mid+CGFloat(ms-time)*unit
            let main = ms%major == 0
            let dim = max(0.14,min(1,min(x,width-x)/33))
            let color = (ms <= time ? etch : .pvSub).withAlphaComponent(dim * (main ? 0.95 : 0.52))
            let height: CGFloat = main ? 24 : ms%(major/2) == 0 ? 16 : 9
            line(x,foot-height,x,foot,main ? 1.25 : 0.65,color)
            if main, x > 0, x < width {
                let text = major < 1000 ? String(format: "%.1fs", Double(ms)/1000) : Self.scaleTime(ms)
                let attributes: [NSAttributedString.Key:Any] = [.font: UIFont.monospacedSystemFont(ofSize: 10, weight: .regular), .foregroundColor: color]
                let size = text.size(withAttributes: attributes)
                if x >= size.width/2 && width-x >= size.width/2 {
                    text.draw(at: CGPoint(x: x-size.width/2, y: foot-30-size.height+2), withAttributes: attributes)
                }
            }
        }
        // The band retains every observation dot and never crosses a segment boundary.
        ctx.setLineCap(.round)
        var k = max(0,track.lastStop(at: left))
        while k < track.stops.count, track.stops[k].progressMs <= right {
            guard let group = track.repeated(at: k,between: false) else { k += 1; continue }
            let from = max(left,track.stops[group.lowerBound].progressMs)
            let to = min(right,track.stops[group.upperBound].progressMs)
            if to > from {
                line(mid+CGFloat(from-time)*unit,foot+6,mid+CGFloat(to-time)*unit,foot+6,3.5,etch.withAlphaComponent(0.28))
            }
            k = group.upperBound+1
        }
        var lastMark: CGFloat = -10
        for i in max(0,track.lastStop(at: left))..<track.stops.count {
            let ms = track.stops[i].progressMs
            if ms > right { break }
            let x = mid+CGFloat(ms-time)*unit
            if x-lastMark < 2.4 { continue }
            dot(x,foot+6,1.15,(ms <= time ? etch : .pvSub).withAlphaComponent(0.65))
            lastMark = x
        }
        let now = 3+(width-6)*CGFloat(time)/CGFloat(duration)
        ctx.setLineCap(.round)
        line(3,rail,width-3,rail,2.4,.pvLine)
        line(3,rail,now,rail,2.4,etch)
        InspectorTrackTail.draw(from: 3, to: now, at: rail, dark: dark)
        ctx.setLineCap(.butt)
        var lastSlot: CGFloat = -10, lastCut: CGFloat = -10
        for index in track.cuts {
            let stop = track.stops[index], cut = stop.progressMs
            let slot = 3+(width-6)*CGFloat(cut)/CGFloat(duration)
            if slot-lastSlot >= 5 {
                line(slot,rail-4,slot,rail+4,3,.pvPane)
                if stop.gapBefore {
                    line(slot,rail-4,slot,rail-1,1.4,.pvSub)
                    line(slot,rail+1,slot,rail+4,1.4,.pvSub)
                } else {
                    line(slot,rail-4,slot,rail+4,1,.pvSub)
                }
                lastSlot = slot
            }
            if cut < left || cut > right { continue }
            let x = mid+CGFloat(cut-time)*unit
            if x-lastCut < 12 { continue }
            lastCut = x
            if stop.gapBefore {
                line(x-5,foot+6,x-1.5,foot+6,2,etch)
                line(x+1.5,foot+6,x+5,foot+6,2,etch)
            } else {
                line(x-4,foot+10,x,foot+2,1.4,.pvInk)
                line(x,foot+10,x+4,foot+2,1.4,.pvInk)
            }
        }
        dot(now,rail,1.48,InspectorTrackTail.headColor(played: now - 3, dark: dark))
        Self.drawNeedle(in: ctx, x: mid, foot: foot, color: etch)
    }

    private static func drawNeedle(in ctx: CGContext, x: CGFloat, foot: CGFloat, color: UIColor) {
        ctx.setStrokeColor(color.cgColor)
        ctx.setFillColor(color.cgColor)
        ctx.setLineWidth(2)
        ctx.move(to: CGPoint(x: x, y: foot - 24))
        ctx.addLine(to: CGPoint(x: x, y: foot + 11))
        ctx.strokePath()
        ctx.addLines(between: [CGPoint(x: x - 4, y: foot - 27), CGPoint(x: x, y: foot - 21),
                               CGPoint(x: x + 4, y: foot - 27)])
        ctx.closePath()
        ctx.fillPath()
    }

    // Only the fixed readout brightens. Core Animation fades it independently of time and map updates.
    private final class NeedleLight: UIView {
        override func draw(_ rect: CGRect) {
            guard let ctx = UIGraphicsGetCurrentContext() else { return }
            let dark = traitCollection.userInterfaceStyle == .dark
            let hue = dark ? UIColor(red: 1, green: 232/255, blue: 186/255, alpha: 1)
                           : UIColor(red: 225/255, green: 144/255, blue: 48/255, alpha: 1)
            let strength: CGFloat = dark ? 0.40 : 0.36
            let colors = [hue.withAlphaComponent(strength), hue.withAlphaComponent(strength*0.38),
                          hue.withAlphaComponent(0)]
            if let halo = CGGradient(colorsSpace: nil, colors: colors.map { $0.cgColor } as CFArray,
                                     locations: [0, 0.38, 1]) {
                ctx.saveGState()
                ctx.translateBy(x: bounds.midX, y: bounds.midY)
                ctx.scaleBy(x: bounds.midX, y: bounds.midY)
                ctx.drawRadialGradient(halo, startCenter: .zero, startRadius: 0,
                                       endCenter: .zero, endRadius: 1, options: [])
                ctx.restoreGState()
            }
            let color = dark ? UIColor(red: 1, green: 250/255, blue: 231/255, alpha: 1)
                             : UIColor(red: 177/255, green: 95/255, blue: 16/255, alpha: 1)
            InspectorTrackRuler.drawNeedle(in: ctx, x: bounds.midX, foot: bounds.midY + 11, color: color)
        }
    }
}
