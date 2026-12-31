import UIKit

/// Receipt time expands from the rolling minute to the full recording on finish. Paused spans remain visible and never imply provider silence.
@MainActor final class InspectorReceiptScale: UIView {
    private let recording: InspectorRecording
    private let labels: [String]
    private let frozen: String
    private let ink = UIColor.themed(0x006878,0x9aeaf3)
    private var timer: Timer?
    private let t: InspectorText
    private var finalLabels = [String]()
    private var link: CADisplayLink?
    private var previousFrame: CFTimeInterval = 0
    private var progress: CGFloat = 0
    private var fraction: CGFloat = 0
    private var displayed: UUID?
    private var lights = [CGGradient]()
    private var backgroundBand, returnLight: CGGradient?

    var openPeriods: ((Int64?) -> Void)? {
        didSet {
            if oldValue == nil && openPeriods != nil {
                addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(open(_:))))
            }
        }
    }
    var canExplore = false {
        didSet {
            guard oldValue != canExplore else { return }
            accessibilityTraits = canExplore ? .button : []
            accessibilityHint = canExplore ? t("recording_periods") : nil
            setNeedsDisplay()
        }
    }

    override func accessibilityActivate() -> Bool {
        guard canExplore, let openPeriods else { return false }
        openPeriods(nil)
        return true
    }

    @objc private func open(_ tap: UITapGestureRecognizer) {
        guard canExplore, let data = recording.capture else { return }
        let point = tap.location(in: self)
        let x = (point.x - 23) / max(1, bounds.width - 46)
        let time = data.started + Int64(x * CGFloat(max(1, data.frozen - data.started)))
        openPeriods?(point.y < 54 && fraction >= 0.99 ? time : nil)
    }

    init(_ recording: InspectorRecording, _ t: InspectorText) {
        self.t = t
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

    // Shift the ticks, not the entire view. All lanes and pause boundaries share this time axis.
    func presentSummary(animate: Bool) {
        guard recording.ended, let data = recording.capture else {
            accessibilityValue = nil
            displayed = nil
            stopTransition()
            fraction = 0
            var label = t("recording_report_hint")
            if let data = recording.capture, !data.backgroundSpans.isEmpty {
                label += " " + String(format:t("recording_scope_legend"),data.lastBackgroundReceipts)
            }
            accessibilityLabel = label
            return
        }
        guard displayed != data.id else { return }
        displayed = data.id
        let start = Date(timeIntervalSince1970: Double(data.started)/1000)
        let end = Date(timeIntervalSince1970: Double(data.frozen)/1000)
        let crossDay = !Calendar.current.isDate(start,inSameDayAs:end)
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier:"en_US_POSIX")
        formatter.dateFormat = crossDay ? "MM/dd HH:mm:ss" : "HH:mm:ss"
        let seconds = max(0,data.frozen-data.started)/1000
        let duration = String(format:"%02lld:%02lld:%02lld",seconds/3600,seconds/60%60,seconds%60)
        finalLabels = [formatter.string(from:start),t("recording_entire")+"  "+duration,formatter.string(from:end)]
        accessibilityLabel = t("recording_summary_hint")
        var value = finalLabels.joined(separator:", ")
        if let source = recording.sourceSection, source.capture.parts.count > 1 {
            value += ", " + source.capture.label(source.index,t)
        }
        accessibilityValue = value
        stopTransition()
        if animate, window != nil, !UIAccessibility.isReduceMotionEnabled {
            fraction = 0
            progress = 0
            previousFrame = CACurrentMediaTime()
            let link = CADisplayLink(target:self,selector:#selector(advance))
            self.link = link
            link.add(to:.main,forMode:.common)
        }
        setNeedsDisplay()
    }

    @objc private func advance() {
        // The SDK can block the main thread while it fits the entire path.
        // Keep the scale legible across that stall without changing any recorded time.
        let now = CACurrentMediaTime()
        let delta = min(now - previousFrame, 1.0/15.0)
        previousFrame = now
        progress = min(1,progress + delta/0.96)
        fraction = progress*progress*(3-2*progress)
        if progress >= 1 || UIAccessibility.isReduceMotionEnabled { stopTransition() }
        setNeedsDisplay()
    }

    func stopTransition() {
        if link != nil { setNeedsDisplay() }
        link?.invalidate()
        link = nil
        fraction = displayed == nil ? 0 : 1
    }

    // Use the same receipt column as the finished scale, including density bins.
    func position(of received: Int64) -> CGPoint? {
        guard let data = recording.capture, data.frozen > data.started,
              received >= data.started, received <= data.frozen, bounds.width > 46 else { return nil }
        let width = bounds.width-46
        var progress = 1-CGFloat(data.frozen-received)/CGFloat(data.frozen-data.started)
        if CGFloat(data.reports.count) > width/3.5 {
            let bins = max(1,Int(width/4.2))
            progress = (CGFloat(min(bins-1,Int(progress*CGFloat(bins))))+0.5)/CGFloat(bins)
        }
        return CGPoint(x:23+width*progress,y:30)
    }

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
        if window == nil { ticking(false); stopTransition() }
    }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        lights.removeAll()
        backgroundBand = nil
        returnLight = nil
        setNeedsDisplay()
    }

    // Reproject the same receipt times at every width. Never stretch a snapshot of the ticks.
    var miniature = false
    private var axis: (start: CGPoint, width: CGFloat, amount: CGFloat)?
    func placeAxis(at start: CGPoint, width: CGFloat, expansion: CGFloat) {
        axis = (start,width,expansion)
        setNeedsDisplay()
    }

    // Project the receipt clock into the same window as the stems, including during expansion.
    private func drawBackgroundSpans(_ c: CGContext,_ data: InspectorRecording.Capture,now: Int64,window: CGFloat,width: CGFloat) {
        let dark = traitCollection.userInterfaceStyle == .dark
        let rim = UIColor.themed(0x4070a6,0x91caff)
        let top: CGFloat = 5
        if backgroundBand == nil {
            let blue = UIColor.themed(0x5482cc,0x4d94e8)
            backgroundBand = CGGradient(colorsSpace:nil,colors:[blue.withAlphaComponent(0.33).cgColor,
                blue.withAlphaComponent(0.14).cgColor,blue.withAlphaComponent(0).cgColor] as CFArray,locations:nil)
            let light = UIColor.themed(0x3378bf,0xb7edff)
            returnLight = CGGradient(colorsSpace:nil,colors:[light.withAlphaComponent(dark ? 0.59 : 0.45).cgColor,
                light.withAlphaComponent(0).cgColor] as CFArray,locations:nil)
        }
        c.saveGState()
        defer { c.restoreGState() }
        c.setStrokeColor(rim.cgColor)
        c.setLineWidth(1)
        for (i, interval) in data.backgroundSpans.enumerated() {
            let age = CGFloat(now-interval.upperBound)
            guard age <= window, interval.lowerBound < now else { continue }
            let left = 6+width*max(0,1-CGFloat(now-interval.lowerBound)/window)
            let right = 6+width*min(1,1-age/window)
            guard right > left else { continue }
            if let backgroundBand {
                c.saveGState()
                c.clip(to:CGRect(x:left,y:top,width:right-left,height:51-top))
                c.drawLinearGradient(backgroundBand,start:CGPoint(x:0,y:top),end:CGPoint(x:0,y:51),options:[])
                c.restoreGState()
            }
            c.move(to:CGPoint(x:left,y:CGFloat(now-interval.lowerBound) <= window ? top+3 : top))
            c.addLine(to:CGPoint(x:left,y:top))
            c.addLine(to:CGPoint(x:right,y:top))
            if age >= 0 { c.addLine(to:CGPoint(x:right,y:top+3)) }
            c.strokePath()
            guard i == data.backgroundSpans.count-1, timer != nil, age >= 0, age < 1450,
                  !UIAccessibility.isReduceMotionEnabled, let returnLight else { continue }
            let power = 1-age/1450
            c.saveGState()
            c.translateBy(x:right,y:top)
            c.scaleBy(x:1,y:0.72)
            c.setAlpha(power*power)
            c.drawRadialGradient(returnLight,startCenter:.zero,startRadius:0,endCenter:.zero,endRadius:12,options:[])
            c.restoreGState()
            c.setAlpha(power)
            c.move(to:CGPoint(x:right,y:top))
            c.addLine(to:CGPoint(x:right,y:top+4+12*power))
            c.strokePath()
        }
    }

    override func draw(_ rect: CGRect) {
        let amount: CGFloat = miniature ? 0 : axis?.amount ?? 1
        let y: CGFloat = 30
        let inset: CGFloat = miniature ? -2 : (axis?.start.x ?? 23)-6
        let center = miniature ? bounds.midY : axis?.start.y ?? y
        let width = axis?.width ?? (bounds.width-2*inset-12)
        guard width > 0, let c = UIGraphicsGetCurrentContext() else { return }
        // Let the light fade into the panel margins without shifting the time axis.
        c.saveGState()
        defer { c.restoreGState() }
        c.translateBy(x:inset,y:center)
        c.scaleBy(x:1,y:0.58+0.42*amount)
        c.translateBy(x:0,y:-y)
        let grid = UIColor.pvSub.withAlphaComponent(0.27)
        c.setLineCap(.round)
        func line(_ x: CGFloat, _ y: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ thickness: CGFloat, _ color: UIColor) {
            c.setLineWidth(thickness)
            c.setStrokeColor(color.cgColor)
            c.move(to: CGPoint(x:x,y:y))
            c.addLine(to: CGPoint(x:x2,y:y2))
            c.strokePath()
        }
        let now = recording.running ? InspectorRecording.now : recording.capture?.frozen ?? 0
        let span = CGFloat(max(1,now-(recording.capture?.started ?? now)))
        let window = fraction == 1 ? span : 60_000 * pow(span/60_000,fraction)
        if let data = recording.capture, !data.backgroundSpans.isEmpty {
            drawBackgroundSpans(c,data,now:now,window:window,width:width)
        }
        // A lower bracket recalls the originating request. The upper lane is reserved for background time.
        if fraction == 1, !miniature, let source = recording.sourceSection, source.capture.drawable {
            let part = source.capture.parts[source.index]
            if let end = part.end {
                let left = 6+width*(1-CGFloat(now-part.start)/span)
                let right = 6+width*(1-CGFloat(now-end)/span)
                let color = UIColor.themed(0x286589,0x97d7ff)
                line(left,52,right,52,1.25,color.withAlphaComponent(0.64))
                line(left,52,left,49,1.75,color)
                line(right,52,right,49,1.75,color)
            }
        }
        line(6,y,width+6,y,0.8,grid)
        let labelStyle: [NSAttributedString.Key:Any] = [.font:UIFont.monospacedDigitSystemFont(ofSize:10.5,weight:.medium),
                                                       .foregroundColor:UIColor.pvSub]
        let liveAlpha = max(0,1-fraction*3)*max(0,5*amount-4)
        for i in stride(from:0,through:60,by:width < 135 ? 5 : 1) {
            let x = 6 + width*CGFloat(i)/60
            let h: CGFloat = i%15 == 0 ? 6 : i%5 == 0 ? 3 : 1
            line(x,y-h,x,y+h,0.85,grid)
            if i%15 == 0, liveAlpha > 0 {
                let held = i == 60 && !recording.running && !recording.ended && recording.state != .ready
                let label = (held ? frozen : labels[i/15]) as NSString
                let style = labelStyle
                c.setAlpha(liveAlpha)
                let w = label.size(withAttributes: style).width
                label.draw(at: CGPoint(x: i == 0 ? 0 : i == 60 ? width+12-w : x-w/2,y:56),withAttributes:style)
                c.setAlpha(1)
            }
        }
        guard let data = recording.capture else { return }
        if fraction > 0.45, finalLabels.count == 3 {
            c.setAlpha((fraction-0.45)/0.55)
            let edge = (finalLabels[0] as NSString).size(withAttributes:labelStyle).width
            for (i,label) in finalLabels.enumerated() {
                var style = labelStyle
                var value = label
                if i == 1 && canExplore {
                    style[.font] = UIFont.systemFont(ofSize: 12, weight: .semibold)
                    style[.foregroundColor] = tintColor
                    value = label + "  ›"
                    if (value as NSString).size(withAttributes:style).width+2*edge+16 > width+12 {
                        value = t("recording_intervals") + "  ›"
                    }
                }
                let w = (value as NSString).size(withAttributes:style).width
                if i == 1 && w+2*edge+16 > width+12 {
                    if canExplore { ("›" as NSString).draw(at:CGPoint(x:width/2+3,y:55),withAttributes:style) }
                    continue
                }
                let x = i == 0 ? 0 : i == 2 ? width+12-w : (width+12-w)/2
                (value as NSString).draw(at:CGPoint(x:x,y:56),withAttributes:style)
            }
            c.setAlpha(1)
        }
        let colors = [ink,UIColor.pvEtch,UIColor.pvBad]
        if lights.isEmpty {
            let alpha: CGFloat = traitCollection.userInterfaceStyle == .dark ? 0.65 : 0.37
            lights = colors.compactMap { color in
                CGGradient(colorsSpace: nil,colors: [color.withAlphaComponent(alpha).cgColor,
                    color.withAlphaComponent(0).cgColor] as CFArray,locations:nil)
            }
        }
        for span in data.pauses where CGFloat(now-span.upperBound) <= window && span.lowerBound <= now {
            let left = 6 + width*max(0,1-CGFloat(now-span.lowerBound)/window)
            let right = 6 + width*min(1,1-CGFloat(now-span.upperBound)/window)
            UIColor.pvSub.withAlphaComponent(0.09).setFill()
            UIBezierPath(roundedRect: CGRect(x:left,y:y-16,width:right-left,height:32),cornerRadius:3).fill()
            if right-left >= 8 {
                let x = (left+right)/2
                line(x-1.6,y-4,x-1.6,y+4,1.4,.pvSub)
                line(x+1.6,y-4,x+1.6,y+4,1.4,.pvSub)
            }
        }
        if fraction > 0, CGFloat(data.reports.count) > width/3.5 {
            // Stem height shows local report density. Compress the high end to keep quiet intervals legible.
            let bins = max(1,Int(width/4.2))
            var columns = [Int](repeating:0,count:3*bins)
            for event in data.reports {
                let age = CGFloat(now-event.received)
                guard age >= 0, age <= window else { continue }
                let lane = event.category == "accepted" ? 0 : event.category == "discarded" ? 1 : 2
                let index = min(bins-1,Int((1-age/window)*CGFloat(bins)))
                columns[3*index+lane] += 1
            }
            for i in 0..<bins {
                let x = 6+width*(CGFloat(i)+0.5)/CGFloat(bins)
                for lane in 0...1 {
                    let n = columns[3*i+lane]
                    guard n > 0 else { continue }
                    let extent = min(1,log1p(CGFloat(n))/log(CGFloat(32)))
                    let height = lane == 0 ? -5-17*extent : 4+13*extent
                    line(x,y+(lane == 0 ? -2 : 2),x,y+height,1.8,colors[lane])
                }
            }
            var lastCross = -CGFloat.infinity
            for i in 0..<bins where columns[3*i+2] > 0 {
                let x = 6+width*(CGFloat(i)+0.5)/CGFloat(bins)
                if x-lastCross < 9 { continue }
                lastCross = x
                line(x-1.9,y-2.2,x+1.9,y+2.2,1.4,.pvBad)
                line(x-1.9,y+2.2,x+1.9,y-2.2,1.4,.pvBad)
            }
            return
        }
        var lastAccepted = CGFloat.infinity, lastUnused = CGFloat.infinity
        // Bound the number of painted stems by screen width. Never combine categories or mutate evidence.
        var last = [CGFloat](repeating:.infinity,count:3)
        let reports = data.reports
        for i in reports.indices.reversed() {
            let event = reports[i], age = now-event.received
            if CGFloat(age) > window { if recording.ended { continue }; break }
            if age < 0 { continue }
            let x = 6 + width*(1-CGFloat(age)/window)
            let lane = event.category == "accepted" ? 0 : event.category == "discarded" ? 1 : 2
            if abs(last[lane]-x) < 2.8 { continue }
            last[lane] = x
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
            let energy = (timer != nil || link != nil || ((miniature || axis != nil) && recording.running)) && age < 1750 && !UIAccessibility.isReduceMotionEnabled
                ? (1-CGFloat(age)/1750)*max(0,1-fraction*2) : 0
            if energy > 0, lights.count == colors.count {
                c.saveGState()
                c.translateBy(x:x,y:head)
                c.scaleBy(x:0.6+0.4*amount,y:0.5)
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
