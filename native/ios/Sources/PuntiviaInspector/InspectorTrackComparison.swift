import UIKit

/// The original clock owns the selection even when the result has no surviving points.
@MainActor final class InspectorTrackComparison: UIView {
    typealias Data = InspectorTrackProcessing
    typealias Plot = InspectorTrackComparisonPlot
    private let t: InspectorText
    private let history: InspectorHistoryText
    private(set) var data: Data
    private(set) var point = 0
    private(set) var mode: Data.Layer = .overlay
    private let method = UIButton(type:.system)
    private let caption: InspectorTrackMetricTitle
    private let tolerance: InspectorLineTolerance
    private let reset = InspectorActionButton(primary:false,onFace:true)
    private let exact = InspectorActionButton(primary:false,onFace:true)
    private let done = InspectorActionButton(primary:false,onFace:true)
    private var tuning = false, finishRequested = false
    private var calculation: Task<Void,Never>?
    private var engine: InspectorTrackLine.Engine?
    private var savedLayer: Data.Layer = .overlay
    private(set) var line: InspectorTrackLine?
    var chooseMethod: (() -> Void)?
    var input: ((Double) -> Void)?
    var failure: ((Error) -> Void)?
    var drawLine: ((InspectorTrackLine,Data.Layer,Int,Bool) -> Void)?
    private let after = UILabel(), original = UILabel(), result = UILabel()
    private let arrow = UIImageView(image:UIImage(systemName:"arrow.right",withConfiguration:UIImage.SymbolConfiguration(pointSize:16,weight:.medium)))
    private let plot: Plot
    private let evidence = UIButton(type:.system)
    private let number = UILabel(), reason = UILabel(), reading = UILabel()
    private let chevron = UIImageView(image:UIImage(systemName:"chevron.right",withConfiguration:UIImage.SymbolConfiguration(pointSize:12,weight:.semibold)))
    private let tabs = Data.Layer.allCases.map { _ in UIButton(type:.system) }
    private let rule = UIView(), underline = UIView()
    private let previous = InspectorActionButton(primary:false,onFace:true)
    private let nextPoint = InspectorActionButton(primary:false,onFace:true)
    private let rules = InspectorActionButton(primary:false,onFace:true)
    private let jump = InspectorActionButton(primary:false,onFace:true)
    var configure: (() -> Void)?
    var inspect: (() -> Void)?
    var change: ((Data,Data.Layer,Int,Bool) -> Void)?

    init(_ data: Data,t: InspectorText) {
        self.data = data
        self.t = t
        history = InspectorHistoryText(t:t)
        caption = InspectorTrackMetricTitle(count:data.track.measured,t:t)
        tolerance = InspectorLineTolerance(t)
        plot = Plot(data,t:t)
        super.init(frame:.zero)
        func label(_ view: UILabel,_ size: CGFloat, _ ink: UIColor, _ align: NSTextAlignment) {
            view.font = .monospacedDigitSystemFont(ofSize:size,weight:size > 18 ? .medium : .semibold)
            view.adjustsFontSizeToFitWidth = true
            view.minimumScaleFactor = 0.55
            view.textColor = ink
            view.textAlignment = align
        }
        for item in [method,after,original,result,arrow,plot,evidence,rule,underline,tolerance] { addSubview(item) }
        caption.fixedReference = true
        method.addSubview(caption)
        method.accessibilityIdentifier = "puntivia.trackMethod"
        method.addAction(UIAction { [weak self] _ in self?.chooseMethod?() },for:.touchUpInside)
        tolerance.adjust = { [weak self] in self?.adjust($0) }
        label(after,12,Plot.result,.right)
        label(original,26,.pvInk,.left)
        label(result,26,Plot.result,.right)
        arrow.contentMode = .center
        arrow.tintColor = .pvSub
        plot.choose = { [weak self] in self?.select($0) }
        for item in [number,reason,reading,chevron] {
            item.isUserInteractionEnabled = false
            evidence.addSubview(item)
        }
        label(number,13,.pvSub,.left)
        label(reason,15,.pvInk,.center)
        label(reading,13,.pvSub,.right)
        chevron.contentMode = .center
        chevron.tintColor = .pvEtch
        evidence.accessibilityIdentifier = "puntivia.trackDecision"
        evidence.addAction(UIAction { [weak self] _ in self?.inspect?() },for:.touchUpInside)
        evidence.addAction(UIAction { [weak self] _ in self?.evidence.alpha = 0.55 },for:[.touchDown,.touchDragEnter])
        evidence.addAction(UIAction { [weak self] _ in self?.evidence.alpha = 1 },for:[.touchUpInside,.touchDragExit,.touchUpOutside,.touchCancel])
        rule.backgroundColor = .pvLine
        underline.layer.cornerRadius = 1
        for (i,tab) in tabs.enumerated() {
            tab.setTitle(t(["track_before","track_overlay","track_after"][i]),for:.normal)
            tab.accessibilityIdentifier = "puntivia.trackLayer\(i)"
            tab.titleLabel?.font = InspectorStyle.text(13,.semibold)
            tab.titleLabel?.adjustsFontSizeToFitWidth = true
            tab.addAction(UIAction { [weak self] _ in self?.show(Data.Layer.allCases[i]) },for:.touchUpInside)
            addSubview(tab)
        }
        func button(_ view: InspectorActionButton,_ id: String,_ key: String,_ symbol: String?,
                    _ action: @escaping (InspectorTrackComparison) -> Void) {
            view.accessibilityIdentifier = "puntivia.track"+id
            view.accessibilityLabel = t(key)
            view.contentEdgeInsets = .zero
            if let symbol {
                view.setImage(UIImage(systemName:symbol,withConfiguration:UIImage.SymbolConfiguration(pointSize:17,weight:.medium)),for:.normal)
                view.layer.cornerRadius = 24
            } else {
                view.contentEdgeInsets = .init(top:0,left:4,bottom:0,right:4)
                view.titleLabel?.font = InspectorStyle.text(13,.semibold)
                view.titleLabel?.adjustsFontSizeToFitWidth = true
                view.titleLabel?.minimumScaleFactor = 0.65
                view.titleLabel?.lineBreakMode = .byClipping
                view.titleLabel?.textAlignment = .center
            }
            view.addAction(UIAction { [weak self] _ in if let self { action(self) } },for:.touchUpInside)
            addSubview(view)
        }
        button(previous,"ProcessPrevious","track_previous","backward.end.fill") { $0.select($0.point-1) }
        button(nextPoint,"ProcessNext","track_next","forward.end.fill") { $0.select($0.point+1) }
        button(reset,"LineReset","track_line_zero",nil) { $0.adjust(0) }
        button(exact,"LineExact","track_line_exact",nil) { $0.input?($0.tolerance.value) }
        button(done,"LineDone","track_line_done",nil) { panel in
            if panel.calculation == nil { panel.tune(false) }
            else { panel.finishRequested = true }
        }
        for (button,key) in [(reset,"track_line_zero"),(exact,"track_line_exact"),(done,"track_line_done")] {
            button.setTitle(t(key),for:.normal)
        }
        button(rules,"Rules","track_rules",nil) { panel in
            if panel.line != nil { panel.tune(true) } else { panel.configure?() }
        }
        button(jump,"Change","track_next_change",nil) { panel in
            if let line = panel.line {
                if let i = line.nextChange(after:panel.point) { panel.select(i) }
            } else if let i = panel.data.nextChange(after:panel.point) { panel.select(i) }
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width, half = max(0,w/2-14)
        method.frame = CGRect(x:0,y:0,width:half+10,height:48)
        caption.frame = CGRect(x:0,y:0,width:half+10,height:21)
        tolerance.frame = CGRect(x:0,y:114,width:w,height:88)
        for (i,button) in [reset,exact,done].enumerated() {
            button.frame = CGRect(x:(w+8)*CGFloat(i)/3,y:206,width:(w-16)/3,height:48)
        }
        after.frame = CGRect(x:w-half,y:0,width:half,height:17)
        original.frame = CGRect(x:0,y:20,width:half,height:29)
        result.frame = CGRect(x:w-half,y:20,width:half,height:29)
        arrow.frame = CGRect(x:half,y:14,width:28,height:26)
        plot.frame = CGRect(x:0,y:48,width:w,height:66)
        evidence.frame = CGRect(x:0,y:114,width:w,height:44)
        number.frame = CGRect(x:0,y:0,width:w*0.23,height:44)
        reason.frame = CGRect(x:w*0.24,y:0,width:w*0.39,height:44)
        reading.frame = CGRect(x:w*0.64,y:0,width:max(0,w*0.36-20),height:44)
        chevron.frame = CGRect(x:w-15,y:0,width:15,height:44)
        for (i,tab) in tabs.enumerated() { tab.frame = CGRect(x:w*CGFloat(i)/3,y:158,width:w/3,height:44) }
        rule.frame = CGRect(x:0,y:200,width:w,height:0.7)
        underline.frame = CGRect(x:tabs[mode.rawValue].center.x-20,y:199,width:40,height:2)
        let slot = max(0,(w-120)/2)
        previous.frame = CGRect(x:0,y:206,width:48,height:48)
        rules.frame = CGRect(x:56,y:206,width:slot,height:48)
        jump.frame = CGRect(x:w-56-slot,y:206,width:slot,height:48)
        nextPoint.frame = CGRect(x:w-48,y:206,width:48,height:48)
        // Fit both actions together. Only break between the label and its count.
        let captions = line.map { [[t("track_line_limit"),InspectorLineTolerance.caption($0.tolerance)],
            [t("track_changes"),String($0.shortcuts.count)]] }
            ?? [[t("track_rules"),String(data.rules.count)],[t("track_changes"),String(data.changes.count)]]
        func fits(_ font: UIFont,_ lines: [String]) -> Bool {
            lines.allSatisfy { ($0 as NSString).size(withAttributes:[.font:font]).width <= slot-11 }
        }
        let inline = captions.map { $0.joined(separator:"  ") }
        let stacked = !fits(.systemFont(ofSize:11,weight:.semibold),inline)
        let lines = stacked ? captions.flatMap { $0 } : inline
        var font = UIFont.systemFont(ofSize:13,weight:.semibold)
        while font.pointSize > 9 && !fits(font,lines) { font = font.withSize(font.pointSize-0.5) }
        for (i,button) in [rules,jump].enumerated() {
            button.titleLabel?.numberOfLines = stacked ? 2 : 1
            if button.titleLabel?.font != font { button.titleLabel?.font = font }
            let caption = stacked ? captions[i].joined(separator:"\n") : inline[i]
            if button.title(for:.normal) != caption { button.setTitle(caption,for:.normal) }
        }
    }

    func restoreLine(_ result: InspectorTrackLine) {
        line = result
        engine = .init(result.source,coordinates:data.track.stops.map(\.coordinate))
    }

    func enter(at i: Int) {
        point = i
        update()
    }

    func apply(_ result: Data) {
        data = result
        mode = .overlay
        update()
        if !UIAccessibility.isReduceMotionEnabled {
            let fade = CATransition()
            fade.type = .fade
            fade.duration = 0.22
            plot.layer.add(fade,forKey:"rules")
        }
    }

    var methodIndex: Int { line.map { $0.source.processed ? 2 : 1 } ?? 0 }

    func switchMethod(_ index: Int) {
        guard index != methodIndex else { return }
        suspend()
        if line == nil { savedLayer = mode }
        engine = nil
        line = nil
        if index != 0 {
            let source = InspectorLineSource(data,processed:index == 2)
            line = InspectorTrackLine(source)
            engine = .init(source,coordinates:data.track.stops.map(\.coordinate))
            mode = .overlay
            tuning = source.adjustable
        } else { mode = savedLayer; tuning = false }
        update()
    }

    private func cancelPending() {
        finishRequested = false
        calculation?.cancel()
        calculation = nil
    }

    func suspend() {
        cancelPending()
        if let line {
            tolerance.display(line.tolerance,pending:false)
            reset.isEnabled = line.tolerance > 0
        }
    }

    private func tune(_ open: Bool) {
        if open && !tuning && mode == .original { show(.overlay) }
        tuning = open
        for item in [evidence,rule,underline,previous,rules,jump,nextPoint]+tabs { item.isHidden = open }
        for item in [tolerance,reset,exact,done] { item.isHidden = !open }
        rules.isEnabled = line?.source.adjustable ?? true
        if let line {
            tolerance.display(line.tolerance,pending:false)
            reset.isEnabled = line.tolerance > 0
        }
    }

    func adjust(_ value: Double) {
        guard value.isFinite, value >= 0, let engine, let line, value != tolerance.value else { return }
        cancelPending()
        guard value != line.tolerance else { suspend(); return }
        tolerance.display(value,pending:true)
        reset.isEnabled = value > 0
        calculation = Task { [weak self] in
            do {
                let result = try await engine.render(value)
                guard !Task.isCancelled, let self else { return }
                let same = result.matches(self.line)
                self.line = result
                self.calculation = nil
                if self.finishRequested {
                    self.tuning = false
                    self.finishRequested = false
                    self.update()
                } else if same {
                    self.tolerance.display(value,pending:false)
                    self.rules.accessibilityValue = InspectorLineTolerance.decimal(value)+" m"
                    self.setNeedsLayout()
                } else { self.update() }
            } catch {
                guard !Task.isCancelled, let self else { return }
                self.suspend()
                self.update()
                self.failure?(error)
            }
        }
    }

    private func update() {
        let track = data.track
        let title = t(line == nil ? "track_rule_view" : "track_line")
        let context = line.map { t($0.source.processed ? "track_line_result_short" : "track_line_raw_short") }
            ?? String(format:t("track_rule_total"),track.measured)
        caption.show(title,context,compact:t(line == nil ? "track_rule_short" : "track_line_short"))
        method.accessibilityLabel = t("track_method")+" · "+title+" · "+context
        rules.accessibilityIdentifier = line == nil ? "puntivia.trackRules" : "puntivia.trackAdjust"
        rules.accessibilityLabel = t(line == nil ? "track_rules" : "track_line_tolerance")
        for (i,tab) in tabs.enumerated() {
            let labels = line == nil ? ["track_before","track_overlay","track_after"] : ["track_line_full","track_overlay","track_line_reduced"]
            tab.setTitle(t(labels[i]),for:.normal)
        }
        tune(tuning && line != nil)
        if let line {
            let count = line.source.count
            after.text = count > 0 ? t("track_line_less")+"  "+InspectorTrackAnalysis.percent(Double(count-line.count)/Double(count)) : t("track_no_survivors")
            original.text = String(count)
            result.text = String(line.count)
            result.font = .monospacedDigitSystemFont(ofSize:26,weight:.medium)
            rules.accessibilityValue = InspectorLineTolerance.decimal(line.tolerance)+" m"
            jump.accessibilityValue = String(line.shortcuts.count)
            show(mode)
            return
        }
        after.text = String(format:t("track_after_count"),data.retained)
        original.text = InspectorTrackAnalysis.distance(data.originalMeters)
        result.text = data.meters.map(InspectorTrackAnalysis.distance) ?? t(data.retained == 0 ? "track_no_survivors" : "track_no_links")
        result.font = .monospacedDigitSystemFont(ofSize:data.meters == nil ? 18 : 26,weight:.medium)
        rules.accessibilityValue = String(data.rules.count)
        jump.accessibilityValue = String(data.changes.count)
        show(mode)
    }

    private func show(_ layer: Data.Layer) {
        mode = layer
        let ink = layer == .original ? Plot.blue : layer == .overlay ? UIColor.pvEtch : Plot.result
        for (i,tab) in tabs.enumerated() {
            tab.setTitleColor(i == mode.rawValue ? ink : .pvSub,for:.normal)
            tab.accessibilityTraits = i == mode.rawValue ? [.button,.selected] : .button
        }
        underline.backgroundColor = ink
        setNeedsLayout()
        refresh(seek:false)
    }

    private func select(_ i: Int) {
        guard data.effects.indices.contains(i) else { return }
        point = i
        refresh(seek:true)
    }

    private func refresh(seek: Bool) {
        let stop = data.track.stops[point], effect = data.effects[point]
        previous.isEnabled = point > 0
        nextPoint.isEnabled = point+1 < data.effects.count
        jump.isEnabled = !data.changes.isEmpty && !(data.changes.count == 1 && data.changes.first == point)
        number.text = String(format:t("track_report_point"),point+1)
        reason.text = t(effect == .kept && data.unchecked(point) ? "track_no_time_test" : effect.key)
        reason.textColor = effect == .kept ? .pvInk : Plot.change
        if let line {
            let span = line.spans[point]
            let skipped = span.map(line.skipped) ?? 0
            if let span { number.text = "\(span.lowerBound+1) → \(span.upperBound+1)" }
            reason.text = skipped > 0 ? String(format:t("track_line_omitted"),skipped) :
                t(line.source.rank[point] < 0 ? "track_line_outside" : span == nil ? "track_line_isolated" : "track_line_kept")
            reason.textColor = skipped > 0 ? Plot.result : .pvInk
            jump.isEnabled = !line.shortcuts.isEmpty && !(line.shortcuts.count == 1 && line.shortcuts.first == span?.upperBound)
            if skipped > 0, !line.kept[point] {
                number.text = String(format:t("track_report_point"),point+1)
            }
        }
        reading.text = history.readingTime(stop.timeMs,precise:true)
        let spoken = [number.text!,reason.text!,reading.text!].joined(separator:" · ")
        evidence.accessibilityLabel = t(line == nil ? "track_processing_info" : "track_line_inspect")
        plot.accessibilityLabel = t(line == nil ? "track_comparison_plot" : "track_line_plot")
        evidence.accessibilityValue = spoken
        plot.accessibilityValue = spoken
        plot.vertices.display(line)
        plot.display(data,point:point)
        if let line { drawLine?(line,mode,point,seek) } else { change?(data,mode,point,seek) }
    }
}
