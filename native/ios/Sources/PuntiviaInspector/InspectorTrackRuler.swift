import UIKit

/// The upper scale moves under the playhead. The lower strip seeks through the whole recording.
@MainActor final class InspectorTrackRuler: UIControl {
    private let track: InspectorTrack
    private let duration: Int64
    private let cuts: [Int64]
    private var origin: Int64 = 0
    private var down: CGFloat = 0
    private var overview = false
    var seek: ((Int64) -> Void)?
    var time: Int64 = 0 { didSet { setNeedsDisplay() } }
    private var scale: CGFloat { bounds.width / min(90000, max(4000, CGFloat(duration) * 1.25)) }

    init(track: InspectorTrack, duration: Int64, title: String) {
        self.track = track
        self.duration = duration
        cuts = zip(track.stops, track.stops.dropFirst()).compactMap { $0.section == $1.section ? nil : $1.progressMs }
        super.init(frame: .zero)
        backgroundColor = .clear
        isOpaque = false
        contentMode = .redraw
        isAccessibilityElement = true
        accessibilityLabel = title
        accessibilityIdentifier = "puntivia.trackSeek"
        accessibilityTraits = .adjustable
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    static func elapsed(_ ms: Int64) -> String {
        let s = ms / 1000
        return s >= 3600 ? String(format: "%lld:%02lld:%02lld", s/3600, s/60%60, s%60)
            : String(format: "%02lld:%02lld", s/60, s%60)
    }

    override var accessibilityValue: String? {
        get { Self.elapsed(time) + " / " + Self.elapsed(duration) }
        set { super.accessibilityValue = newValue }
    }
    override func accessibilityIncrement() { seek?(time + min(duration-time, 1000)) }
    override func accessibilityDecrement() { seek?(max(0,time-1000)) }

    override func beginTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
        let p = touch.location(in: self)
        down = p.x
        overview = p.y >= bounds.height - 24
        origin = time
        update(p.x)
        return true
    }
    override func continueTracking(_ touch: UITouch, with event: UIEvent?) -> Bool {
        update(touch.location(in: self).x)
        return true
    }
    override func endTracking(_ touch: UITouch?, with event: UIEvent?) {
        if let touch { update(touch.location(in: self).x) }
    }
    override func cancelTracking(with event: UIEvent?) { seek?(origin) }
    private func update(_ x: CGFloat) {
        guard bounds.width > 6 else { return }
        let value = overview ? (x-3)*CGFloat(duration)/(bounds.width-6) : CGFloat(origin)+(down-x)/scale
        seek?(value >= CGFloat(duration) ? duration : Int64(max(0,value.rounded())))
    }

    override func draw(_ rect: CGRect) {
        guard let ctx = UIGraphicsGetCurrentContext(), bounds.width > 6 else { return }
        let width = bounds.width, mid = bounds.midX, rail = bounds.height-10, foot = rail-24
        let etch = UIColor.pvEtch, unit = scale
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
                let text = major < 1000 ? String(format: "%.1fs", Double(ms)/1000) : Self.elapsed(ms)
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
        ctx.setLineCap(.butt)
        for cut in cuts {
            let slot = 3+(width-6)*CGFloat(cut)/CGFloat(duration)
            line(slot,rail-4,slot,rail+4,3,.pvPane)
            line(slot,rail-4,slot,rail+4,1,.pvSub)
            if cut < left || cut > right { continue }
            let x = mid+CGFloat(cut-time)*unit
            line(x-4,foot+10,x,foot+2,1.4,.pvInk)
            line(x,foot+10,x+4,foot+2,1.4,.pvInk)
        }
        dot(now,rail,5,.pvOnFaceFill)
        dot(now,rail,3.5,etch)
        line(mid,foot-24,mid,foot+11,2,etch)
        ctx.setFillColor(etch.cgColor)
        ctx.addLines(between: [CGPoint(x:mid-4,y:foot-27),CGPoint(x:mid,y:foot-21),CGPoint(x:mid+4,y:foot-27)])
        ctx.closePath()
        ctx.fillPath()
    }
}
