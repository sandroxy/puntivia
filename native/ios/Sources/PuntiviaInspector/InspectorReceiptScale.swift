import UIKit

/// A rolling minute of receipt time. Paused spans remain visible and never imply provider silence.
@MainActor final class InspectorReceiptScale: UIView {
    private let recording: InspectorRecording
    private let labels: [String]
    private let frozen: String
    private let ink = UIColor.themed(0x006878,0x9aeaf3)
    private var timer: Timer?
    private var lights = [CGGradient]()

    init(_ recording: InspectorRecording, _ t: InspectorText) {
        self.recording = recording
        frozen = t("recording_edge")
        labels = [t("recording_window"),"−45","−30","−15",t("recording_now")]
        super.init(frame: .zero)
        isOpaque = false
        isAccessibilityElement = true
        accessibilityLabel = t("recording_report_hint")
        accessibilityIdentifier = "puntivia.recordingScale"
        contentMode = .redraw
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func ticking(_ enabled: Bool) {
        if enabled && timer == nil {
            let timer = Timer(timeInterval: 0.09, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated { self?.setNeedsDisplay() }
            }
            self.timer = timer
            RunLoop.main.add(timer, forMode: .common)
        } else if !enabled {
            timer?.invalidate()
            timer = nil
        }
        setNeedsDisplay()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { ticking(false) }
    }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        lights.removeAll()
        setNeedsDisplay()
    }

    override func draw(_ rect: CGRect) {
        let inset: CGFloat = 17, y: CGFloat = 30
        let width = bounds.width-2*inset-12
        guard width > 0, let c = UIGraphicsGetCurrentContext() else { return }
        // Let the light fade into the panel margins without shifting the time axis.
        c.saveGState()
        defer { c.restoreGState() }
        c.translateBy(x:inset,y:0)
        let grid = UIColor.pvSub.withAlphaComponent(0.27)
        c.setLineCap(.round)
        func line(_ x: CGFloat, _ y: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ thickness: CGFloat, _ color: UIColor) {
            c.setLineWidth(thickness)
            c.setStrokeColor(color.cgColor)
            c.move(to: CGPoint(x:x,y:y))
            c.addLine(to: CGPoint(x:x2,y:y2))
            c.strokePath()
        }
        line(6,y,width+6,y,0.8,grid)
        for i in 0...60 {
            let x = 6 + width*CGFloat(i)/60
            let h: CGFloat = i%15 == 0 ? 6 : i%5 == 0 ? 3 : 1
            line(x,y-h,x,y+h,0.85,grid)
            if i%15 == 0 {
                let held = i == 60 && !recording.running && recording.state != .ready
                let label = (held ? frozen : labels[i/15]) as NSString
                let style: [NSAttributedString.Key:Any] = [.font: UIFont.systemFont(ofSize: 10.5),.foregroundColor: UIColor.pvSub]
                let w = label.size(withAttributes: style).width
                label.draw(at: CGPoint(x: i == 0 ? 0 : i == 60 ? width+12-w : x-w/2,y:56),withAttributes:style)
            }
        }
        guard let data = recording.capture else { return }
        let now = recording.running ? InspectorRecording.now : data.frozen
        let colors = [ink,UIColor.pvEtch,UIColor.pvBad]
        if lights.isEmpty {
            let alpha: CGFloat = traitCollection.userInterfaceStyle == .dark ? 0.65 : 0.37
            lights = colors.compactMap { color in
                CGGradient(colorsSpace: nil,colors: [color.withAlphaComponent(alpha).cgColor,
                    color.withAlphaComponent(0).cgColor] as CFArray,locations:nil)
            }
        }
        for span in data.pauses where span.upperBound >= now-60_000 && span.lowerBound <= now {
            let left = 6 + width*max(0,1-CGFloat(now-span.lowerBound)/60_000)
            let right = 6 + width*min(1,1-CGFloat(now-span.upperBound)/60_000)
            UIColor.pvSub.withAlphaComponent(0.09).setFill()
            UIBezierPath(roundedRect: CGRect(x:left,y:y-16,width:right-left,height:32),cornerRadius:3).fill()
            if right-left >= 8 {
                let x = (left+right)/2
                line(x-1.6,y-4,x-1.6,y+4,1.4,.pvSub)
                line(x+1.6,y-4,x+1.6,y+4,1.4,.pvSub)
            }
        }
        var lastAccepted = CGFloat.infinity, lastUnused = CGFloat.infinity
        for i in data.reports.indices.reversed() {
            let event = data.reports[i], age = now-event.received
            if age > 60_000 { break }
            if age < 0 { continue }
            let x = 6 + width*(1-CGFloat(age)/60_000)
            let lane = event.category == "accepted" ? 0 : event.category == "discarded" ? 1 : 2
            let color = colors[lane]
            // Close reports keep their receipt times. Only stagger heads within the same lane.
            var head = y-7
            if lane == 0 {
                if lastAccepted-x < 3.5 { head = y-12 }
                else { head = y-19; lastAccepted = x }
            } else if lane == 1 {
                if lastUnused-x < 3.5 { head = y+8 }
                else { head = y+14; lastUnused = x }
            }
            let energy = timer != nil && age < 1750 && !UIAccessibility.isReduceMotionEnabled ? 1-CGFloat(age)/1750 : 0
            if energy > 0, lights.count == colors.count {
                c.saveGState()
                c.translateBy(x:x,y:head)
                c.scaleBy(x:1,y:0.5)
                c.setAlpha(energy)
                c.drawRadialGradient(lights[lane],startCenter:.zero,startRadius:0,endCenter:.zero,endRadius:20,options:[])
                c.restoreGState()
            }
            if lane == 2 {
                line(x-2,y-3,x+2,y+3,1.6,color)
                line(x-2,y+3,x+2,y-3,1.6,color)
            } else {
                line(x,y,x,head,lane == 0 ? 1.7 : 1.4,color)
                c.setFillColor(color.cgColor)
                let radius = 1.65+energy
                c.fillEllipse(in: CGRect(x:x-radius,y:head-radius,width:radius*2,height:radius*2))
                if energy > 0 {
                    c.setFillColor(UIColor.white.withAlphaComponent(energy).cgColor)
                    c.fillEllipse(in: CGRect(x:x-1.2,y:head-1.2,width:2.4,height:2.4))
                }
            }
        }
    }
}
