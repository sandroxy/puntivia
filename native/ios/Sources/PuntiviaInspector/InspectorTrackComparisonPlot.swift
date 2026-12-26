import UIKit

/// Two facing rows, aligned by replay time. Heights are distances to the preceding
/// connected fix, with a common square-root scale so that a single excursion does not flatten the rest. Only the moving needle is uncached.
@MainActor final class InspectorTrackComparisonPlot: UIControl {
    static let blue = UIColor.themed(0x405f81,0xabc7e6)
    static var result: UIColor { InspectorTrackPlot.tint(for:.same) }
    static var change: UIColor { InspectorTrackPlot.tint(for:.changed) }
    private var data: InspectorTrackProcessing
    private var point = 0
    var choose: ((Int) -> Void)?
    private let upper = UIBezierPath(), lower = UIBezierPath(), accent = UIBezierPath()
    private let first = UIBezierPath(), last = UIBezierPath(), cuts = UIBezierPath(), holes = UIBezierPath()
    let vertices = InspectorLinePlot()
    private var cached = CGSize.zero
    private let inset: CGFloat = 9
    private var width: CGFloat { max(1,bounds.width-2*inset) }
    private var a: CGFloat { bounds.midY-9 }
    private var b: CGFloat { bounds.midY+9 }
    private func height(_ distance: Double?) -> CGFloat {
        guard let distance, data.ceiling > 0 else { return 1.4 }
        return 1.4 + (a-6)*sqrt(distance/data.ceiling)
    }

    init(_ data: InspectorTrackProcessing,t: InspectorText) {
        self.data = data
        super.init(frame:.zero)
        isOpaque = false
        isAccessibilityElement = true
        accessibilityIdentifier = "puntivia.trackComparisonPlot"
        accessibilityTraits = .adjustable
        accessibilityLabel = t("track_comparison_plot")
        contentMode = .redraw
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func display(_ result: InspectorTrackProcessing, point: Int) {
        if result !== data { cached = .zero; data = result }
        self.point = point
        setNeedsDisplay()
    }
    override func accessibilityIncrement() { choose?(point+1) }
    override func accessibilityDecrement() { choose?(point-1) }
    private func select(_ touch: UITouch) {
        choose?(data.nearest((touch.location(in:self).x-inset)/width))
    }
    override func beginTracking(_ touch: UITouch,with event: UIEvent?) -> Bool {
        select(touch)
        setNeedsDisplay()
        return true
    }
    override func continueTracking(_ touch: UITouch,with event: UIEvent?) -> Bool { select(touch); return true }
    override func endTracking(_ touch: UITouch?,with event: UIEvent?) {
        if let touch { select(touch) }
        setNeedsDisplay()
    }
    override func cancelTracking(with event: UIEvent?) { setNeedsDisplay() }

    private func x(_ i: Int) -> CGFloat {
        inset + width*CGFloat(data.track.stops[i].progressMs)/CGFloat(data.originalDuration)
    }

    private func build() {
        for path in [upper,lower,accent,first,last,cuts,holes] { path.removeAllPoints() }
        let n = max(1,Int(width/2))
        var peaks = [Int?](repeating:nil,count:n+1), lows = peaks, changes = peaks
        func segment(_ path: UIBezierPath,_ start: CGFloat,_ y: CGFloat,_ end: CGFloat,_ z: CGFloat) {
            path.move(to:CGPoint(x:start,y:y))
            path.addLine(to:CGPoint(x:end,y:z))
        }
        // Stroke each connected run once. Thousands of overlapping round caps at the same
        // height otherwise dominate rasterization even though they form a straight line.
        func baseline(_ path: UIBezierPath,_ y: CGFloat,result: Bool) {
            var end = data.effects.count-1
            while end > 0 {
                var start = end
                if result {
                    while let prior = data.from[start] { start = prior }
                } else {
                    while data.before[start] != nil { start -= 1 }
                }
                if start < end { segment(path,x(start),y,x(end),y) }
                end = min(start,end-1)
            }
        }
        baseline(first,a,result:false)
        baseline(last,b,result:true)
        for i in data.effects.indices {
            let p = x(i), k = min(n,Int(((p-inset)/width*CGFloat(n)).rounded()))
            if peaks[k] == nil || (data.before[i] ?? -1) > (data.before[peaks[k]!] ?? -1) { peaks[k] = i }
            if !data.effects[i].removed, lows[k] == nil || (data.after[i] ?? -1) > (data.after[lows[k]!] ?? -1) { lows[k] = i }
            if data.effects[i] != .kept { changes[k] = i }
        }
        for i in peaks.compactMap({$0}) {
            let p = x(i), changed = data.before[i] != nil && data.from[i] != i-1
            segment(changed ? accent : upper,p,a,p,a-height(data.before[i]))
        }
        for i in lows.compactMap({$0}) { segment(lower,x(i),b,x(i),b+height(data.after[i])) }
        for i in changes.compactMap({$0}) {
            let p = x(i)
            if data.effects[i].cut {
                for side: CGFloat in [-1.6,1.6] { segment(cuts,p+side-1.5,b+4,p+side+1.5,b-4) }
            } else {
                holes.append(UIBezierPath(ovalIn:CGRect(x:p-2.8,y:b-2.8,width:5.6,height:5.6)))
            }
        }
        cached = bounds.size
    }

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext(), width > 1 else { return }
        if vertices.draw(self,context:c,width:width,point:point) { return }
        if cached != bounds.size { build() }
        let blue = Self.blue, teal = Self.result, warm = Self.change
        let ink = data.effects[point] == .kept ? teal : warm
        let p = x(point), mid = CGPoint(x:p,y:bounds.midY)
        let colors = [ink.withAlphaComponent(isTracking ? 0.28 : 0.17).cgColor,ink.withAlphaComponent(0).cgColor]
        if let gradient = CGGradient(colorsSpace:nil,colors:colors as CFArray,locations:[0,1]) {
            c.drawRadialGradient(gradient,startCenter:mid,startRadius:0,endCenter:mid,endRadius:42,options:[])
        }
        func stroke(_ path: UIBezierPath,_ color: UIColor,_ width: CGFloat,_ cap: CGLineCap = .round) {
            path.lineWidth = width
            path.lineCapStyle = cap
            color.setStroke()
            path.stroke()
        }
        stroke(first,blue.withAlphaComponent(0.45),1,.butt)
        stroke(last,teal.withAlphaComponent(0.48),1,.butt)
        stroke(upper,blue.withAlphaComponent(0.78),1.5)
        stroke(lower,teal.withAlphaComponent(0.88),1.5)
        stroke(accent,warm,2)
        stroke(cuts,warm,1.6)
        stroke(holes,warm,1.5)
        c.setStrokeColor(ink.withAlphaComponent(0.78).cgColor)
        c.setLineWidth(1)
        c.move(to:CGPoint(x:p,y:3)); c.addLine(to:CGPoint(x:p,y:bounds.height-3)); c.strokePath()
        for y in [a,b] {
            let tone = y == a ? blue : ink
            func dot(_ radius: CGFloat,_ color: UIColor) {
                c.setFillColor(color.cgColor)
                c.fillEllipse(in:CGRect(x:p-radius,y:y-radius,width:2*radius,height:2*radius))
            }
            dot(8,tone.withAlphaComponent(0.15))
            if y == b, data.effects[point].cut {
                dot(6,.pvCanvas)
                let split = UIBezierPath()
                for dx: CGFloat in [-2,2] {
                    split.move(to:CGPoint(x:p+dx-1.6,y:y+4.2))
                    split.addLine(to:CGPoint(x:p+dx+1.6,y:y-4.2))
                }
                stroke(split,tone,2)
            } else {
                dot(5,tone)
                dot(3.4,.pvCanvas)
                if y == a || !data.effects[point].removed { dot(2,tone) }
            }
        }
    }
}
