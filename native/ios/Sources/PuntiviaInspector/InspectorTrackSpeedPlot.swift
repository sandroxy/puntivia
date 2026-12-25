import UIKit

/// Time controls horizontal placement. Only measured samples determine speed and vertical scale.
@MainActor final class InspectorTrackSpeedPlot {
    typealias Mode = InspectorTrackSpeeds.Mode
    private let track: InspectorTrack
    private let duration: Int64
    private let t: InspectorText
    private weak var view: UIView?
    private var raw = [Int?](), edges = [Int?]()
    private var edge = 0, point = 0
    private let dotRadius: CGFloat = 4.9
    private var phase: CGFloat = 0, origin: CGFloat = 0
    private var start: CFTimeInterval = 0
    private var link: CADisplayLink?
    private(set) var mode: Mode?
    private var data: InspectorTrackSpeeds { track.profile.speeds }
    private var pairs: [InspectorTrackProfile.Pair] { track.profile.all.pairs }
    private var target: CGFloat { mode == .between ? 1 : 0 }
    static func ink(_ mode: Mode) -> UIColor {
        mode == .reported ? .themed(0x006978,0x89e7fa) : .themed(0x086451,0xabf3da)
    }

    init(_ track: InspectorTrack, duration: Int64, t: InspectorText, view: UIView) {
        self.track = track
        self.duration = duration
        self.t = t
        self.view = view
    }

    func columns(_ width: Int) -> [Int?] {
        if raw.count != width+1 {
            raw = data.reported.columns(width:width,duration:duration) { track.stops[$0].progressMs }
            edges = data.between.columns(width:width,duration:duration) { pairs[$0].progressMs }
        }
        return mode == .reported ? raw : edges
    }

    func display(_ focus: InspectorTrackProfile.Focus) {
        let previous = mode
        mode = focus.metric == .speed ? focus.speed : nil
        guard let mode, let index = focus.intervalIndex else { stop(); return }
        let animate = previous != nil && previous != mode && point == focus.point && edge == index
        point = focus.point
        edge = index
        if !animate || UIAccessibility.isReduceMotionEnabled || view?.window == nil {
            stop()
            return
        }
        origin = phase
        start = CACurrentMediaTime()
        link?.invalidate()
        let ticker = CADisplayLink(target:self,selector:#selector(tick))
        ticker.add(to:.main,forMode:.common)
        link = ticker
    }

    func stop() {
        link?.invalidate()
        link = nil
        phase = target
    }

    @objc private func tick() {
        let elapsed = min(1,(CACurrentMediaTime()-start)/0.36)
        phase = origin+(target-origin)*CGFloat(elapsed*elapsed*(3-2*elapsed))
        if elapsed >= 1 || view?.window == nil { stop() }
        view?.setNeedsDisplay()
    }

    private func caption(_ mode: Mode, height: CGFloat) -> String? {
        guard let peak = data[mode].maximum else {
            return t(mode == .reported ? "track_speed_no_report" : "track_speed_no_edges")
        }
        if peak == 0 { return t("track_speed_zero_only") }
        // A large peak in the other series can compress every reading into the zero marker.
        guard peak/data.ceiling*height < dotRadius else { return nil }
        return t("track_speed_shared_scale")+"  0 – "+InspectorTrackSpeeds.format(data.ceiling)
    }

    func draw(_ c: CGContext, span: CGFloat, base: CGFloat, inset: CGFloat, touch: CAGradientLayer) {
        guard let mode, !raw.isEmpty, edge < pairs.count else { return }
        let pair = pairs[edge], floor = base-5, ceiling = data.ceiling
        let dark = view?.traitCollection.userInterfaceStyle == .dark
        let blue = Self.ink(.reported), green = Self.ink(.between), ink = Self.ink(mode)
        func x(_ k:Int) -> CGFloat { inset+span*CGFloat(track.stops[k].progressMs)/CGFloat(duration) }
        func level(_ value:Double) -> CGFloat { floor-(ceiling > 0 ? (floor-9)*CGFloat(value/ceiling) : 0) }
        func line(_ a:CGFloat,_ y:CGFloat,_ b:CGFloat,_ end:CGFloat,_ width:CGFloat,_ color:UIColor) {
            c.setStrokeColor(color.cgColor)
            c.setLineWidth(width)
            c.move(to:CGPoint(x:a,y:y))
            c.addLine(to:CGPoint(x:b,y:end))
            c.strokePath()
        }
        func dot(_ x:CGFloat,_ y:CGFloat,_ radius:CGFloat,_ color:UIColor) {
            c.setFillColor(color.cgColor)
            c.fillEllipse(in:CGRect(x:x-radius,y:y-radius,width:2*radius,height:2*radius))
        }
        func hollow(_ x:CGFloat,_ r:CGFloat,_ opacity:CGFloat) {
            c.setLineWidth(1.1)
            c.setStrokeColor(UIColor.pvSub.withAlphaComponent(opacity).cgColor)
            c.strokeEllipse(in:CGRect(x:x-r,y:floor-r,width:r*2,height:r*2))
        }
        let measured = data.reported.values[point], estimate = data.between.values[edge]
        let both = measured != nil && estimate != nil
        if phase < 1 {
            c.saveGState()
            c.setAlpha(1-phase)
            let radius: CGFloat = CGFloat(track.measured)*5 > span ? 1.05 : 1.85
            for case let k? in raw where k != point || (!both && mode == .between) {
                let a = x(k)
                guard let value = data.reported.values[k] else { hollow(a,radius,0.82); continue }
                let y = level(value)
                dot(a,y,1.85*radius,blue.withAlphaComponent(0.12))
                dot(a,y,radius,blue.withAlphaComponent(0.86))
            }
            c.restoreGState()
        }
        if phase > 0 {
            c.saveGState()
            c.setAlpha(phase)
            for case let k? in edges where k != edge || (!both && mode == .reported) {
                let end = pairs[k].end, a = x(end-1), b = x(end)
                guard let v = data.between.values[k] else { hollow(b,1.55,0.8); continue }
                let y = level(v), gap = min(1.8,(b-a)*0.24)
                if b-a < 1.5 { dot(b,y,0.78,green.withAlphaComponent(0.8)); continue }
                line(a+gap,y,b-gap,y,3.8,green.withAlphaComponent(0.12))
                line(a+gap,y,b-gap,y,1.85,green.withAlphaComponent(0.76))
                line(a+gap,y-0.65,b-gap,y-0.65,0.55,green)
            }
            c.restoreGState()
        }
        if let text = caption(mode,height:floor-9) {
            let opacity = mode == .reported ? 1-phase : phase
            let message = NSAttributedString(string:text,attributes:[
                .font:UIFont.systemFont(ofSize:12,weight:.medium),
                .foregroundColor:UIColor.pvSub.withAlphaComponent(opacity)])
            message.draw(at:CGPoint(x:inset+(span-message.size().width)/2,y:base*0.32))
        }

        let a = x(pair.end-1), b = x(pair.end), pin = x(point)
        // Morph only a matching observation and its edge. A missing value never travels through zero.
        let amount = both ? phase : target
        let value = mode == .reported ? measured : estimate
        let y: CGFloat
        if let measured, let estimate { y = level(measured)+(level(estimate)-level(measured))*phase }
        else { y = value.map(level) ?? floor }
        let left = pin+(a-pin)*amount, right = pin+(b-pin)*amount
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        touch.frame = CGRect(x:right-23,y:0,width:46,height:base+8)
        touch.colors = [ink.withAlphaComponent(0).cgColor,ink.withAlphaComponent(0.2).cgColor,ink.withAlphaComponent(0).cgColor]
        CATransaction.commit()
        c.saveGState()
        if !both { c.setAlpha(mode == .reported ? 1-phase : phase) }
        line(right,y,right,base+8,1,ink.withAlphaComponent(0.68))
        line(right,base+7,right,base+10,3,ink)
        if value == nil { hollow(right,3.1,1); c.restoreGState(); return }
        if right-left > 0.5 {
            let colors = [ink.withAlphaComponent((dark ? 0.23 : 0.18)*amount).cgColor,ink.withAlphaComponent(0).cgColor]
            if let gradient = CGGradient(colorsSpace:nil,colors:colors as CFArray,locations:nil) {
                c.saveGState()
                c.clip(to:CGRect(x:left,y:y,width:right-left,height:base-y))
                c.drawLinearGradient(gradient,start:CGPoint(x:left,y:y),end:CGPoint(x:left,y:base),options:[])
                c.restoreGState()
            }
            line(left,base-4,left,base,1.4,ink.withAlphaComponent(amount))
            line(left,base,right,base,1.2,ink.withAlphaComponent(amount*0.75))
        }
        c.saveGState()
        c.setShadow(offset:.zero,blur:dark ? 9 : 5,color:ink.withAlphaComponent(dark ? 0.86 : 0.52).cgColor)
        let r = dotRadius+(2.1-dotRadius)*amount
        if right-left > 0.5 { line(left,y,right,y,2*r,ink) }
        else { dot(right,y,r,ink) }
        c.restoreGState()
        let glint = UIColor.themed(0xd4fffc,0xf1ffff)
        if right-left > 1 { line(left,y-0.65,right,y-0.65,0.9,glint.withAlphaComponent(0.86*amount)) }
        dot(right,y,2.4-amount,glint)
        c.restoreGState()
    }
}
