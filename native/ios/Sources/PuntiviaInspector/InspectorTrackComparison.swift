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
    private let before = UILabel(), after = UILabel(), original = UILabel(), result = UILabel()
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
        plot = Plot(data,t:t)
        super.init(frame:.zero)
        func label(_ view: UILabel,_ size: CGFloat, _ ink: UIColor, _ align: NSTextAlignment) {
            view.font = .monospacedDigitSystemFont(ofSize:size,weight:size > 18 ? .medium : .semibold)
            view.adjustsFontSizeToFitWidth = true
            view.minimumScaleFactor = 0.55
            view.textColor = ink
            view.textAlignment = align
        }
        for item in [before,after,original,result,arrow,plot,evidence,rule,underline] { addSubview(item) }
        label(before,12,Plot.blue,.left)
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
        button(rules,"Rules","track_rules",nil) { $0.configure?() }
        button(jump,"Change","track_next_change",nil) { panel in
            if let i = panel.data.nextChange(after:panel.point) { panel.select(i) }
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width, half = max(0,w/2-14)
        before.frame = CGRect(x:0,y:0,width:half,height:17)
        after.frame = CGRect(x:w-half,y:0,width:half,height:17)
        original.frame = CGRect(x:0,y:17,width:half,height:31)
        result.frame = CGRect(x:w-half,y:17,width:half,height:31)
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
        let captions = [[t("track_rules"),String(data.rules.count)],[t("track_changes"),String(data.changes.count)]]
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

    private func update() {
        let track = data.track
        before.text = String(format:t("track_before_count"),track.measured)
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
        reading.text = history.readingTime(stop.timeMs,precise:true)
        let spoken = [number.text!,reason.text!,reading.text!].joined(separator:" · ")
        evidence.accessibilityLabel = t("track_processing_info")
        evidence.accessibilityValue = spoken
        plot.accessibilityValue = spoken
        plot.display(data,point:point)
        change?(data,mode,point,seek)
    }
}
