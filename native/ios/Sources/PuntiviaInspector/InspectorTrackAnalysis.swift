import UIKit

/// A read-only instrument attached to the existing map and playback clock.
@MainActor final class InspectorTrackAnalysis: UIView {
    typealias Profile = InspectorTrackProfile
    private let track: InspectorTrack
    private let t: InspectorText
    private let history: InspectorHistoryText
    private let plot: InspectorTrackPlot
    private let spacing = UILabel(), number = UILabel(), interval = UILabel(), labels = UILabel()
    private let legend = UIStackView()
    private var titles = [String]()
    private let sourceFont = InspectorStyle.text(15,.semibold)
    private var sourceNames = [String]() {
        didSet { if sourceNames != oldValue { layOutSources() } }
    }
    private var legendWidth: CGFloat = -1
    private let rule = UIView(), underline = UIView()
    private let previous = InspectorActionButton(primary:false,onFace:true)
    private let nextPair = InspectorActionButton(primary:false,onFace:true)
    private let peak = InspectorActionButton(primary:false,onFace:true)
    private let summary = InspectorActionButton(primary:false,onFace:true)
    private var focus: Profile.Focus
    private var filter: Profile.Filter { focus.filter }
    private var series: Profile.Series { focus.series }
    private var atReading = false
    private let metricButton = UIButton(type:.system)
    private let recorded = UILabel(), range = UILabel()
    var isAccuracy: Bool { focus.metric == .accuracy }
    var pair: Profile.Pair? { focus.pair }
    var point: Int { focus.point }
    var change: ((Profile.Focus, Bool) -> Void)?
    var chooseMetric: (() -> Void)?
    var inspect: (() -> Void)?

    init(track: InspectorTrack, duration: Int64, t: InspectorText) {
        self.track = track
        focus = Profile.Focus(track:track)
        self.t = t
        history = InspectorHistoryText(t:t)
        plot = InspectorTrackPlot(track:track,duration:duration,t:t)
        super.init(frame: .zero)
        for label in [spacing,number,interval,labels] {
            label.textColor = .pvInk
            label.adjustsFontSizeToFitWidth = true
            label.minimumScaleFactor = 0.60
            label.font = InspectorStyle.text(12,.semibold)
            addSubview(label)
        }
        metricButton.accessibilityIdentifier = "puntivia.trackMetric"
        metricButton.accessibilityLabel = t("track_metrics")
        metricButton.addAction(UIAction { [weak self] _ in self?.chooseMetric?() },for:.touchUpInside)
        metricButton.addAction(UIAction { [weak self] _ in self?.metricPressed(true) },for:.touchDown)
        metricButton.addAction(UIAction { [weak self] _ in self?.metricPressed(false) },for:[.touchCancel,.touchUpInside,.touchUpOutside,.touchDragExit])
        metricButton.addAction(UIAction { [weak self] _ in self?.metricPressed(true) },for:.touchDragEnter)
        addSubview(metricButton)
        number.isAccessibilityElement = false
        spacing.isAccessibilityElement = false
        spacing.textColor = .pvEtch
        number.accessibilityIdentifier = "puntivia.trackPairDistance"
        interval.textColor = .pvSub
        interval.textAlignment = .right
        labels.textAlignment = .right
        labels.font = sourceFont
        labels.adjustsFontSizeToFitWidth = false
        labels.accessibilityIdentifier = "puntivia.trackPairLabels"
        plot.choose = { [weak self] in self?.select($0) }
        addSubview(plot)
        for item in [legend,rule,underline] { addSubview(item) }
        for label in [recorded,range] {
            label.font = .monospacedDigitSystemFont(ofSize:13,weight:.medium)
            label.adjustsFontSizeToFitWidth = true
            label.minimumScaleFactor = 0.68
            label.textColor = .pvSub
            label.isHidden = true
            addSubview(label)
        }
        recorded.text = t("track_recorded")+"  \(track.profile.accuracy.count) / \(track.stops.count)"
        range.textAlignment = .right
        range.text = t("track_range")+"  "+accuracyRange
        legend.distribution = .fillEqually
        rule.backgroundColor = .pvLine
        underline.layer.cornerRadius = 1
        let keys = ["track_all_pairs","track_changed","track_unchanged"]
        for f in Profile.Filter.allCases {
            let tab = UIButton(type:.system)
            tab.accessibilityIdentifier = "puntivia.trackFilter\(f.rawValue)"
            tab.titleLabel?.font = InspectorStyle.text(13,.semibold)
            tab.titleLabel?.textAlignment = .center
            tab.contentEdgeInsets = UIEdgeInsets(top:0,left:3,bottom:0,right:3)
            let title = t(keys[f.rawValue])+"  \(track.profile.series(f).pairs.count)"
            titles.append(title)
            tab.setTitle(title,for:.normal)
            tab.accessibilityLabel = t("track_comparison")+", "+title
            tab.addAction(UIAction { [weak self] _ in self?.compare(f) },for:.touchUpInside)
            legend.addArrangedSubview(tab)
        }
        func button(_ view: InspectorActionButton, _ id: String, _ key: String, _ symbol: String?,
                    _ callback: @escaping (InspectorTrackAnalysis) -> Void) {
            view.accessibilityIdentifier = "puntivia.track"+id
            view.accessibilityLabel = t(key)
            view.contentEdgeInsets = .zero
            if let symbol {
                view.setImage(UIImage(systemName:symbol,withConfiguration:UIImage.SymbolConfiguration(pointSize:17,weight:.medium)),for:.normal)
                view.layer.cornerRadius = 24
            }
            view.addAction(UIAction { [weak self] _ in if let self { callback(self) } },for:.touchUpInside)
            addSubview(view)
        }
        button(previous,"PairPrevious","track_pair_older","backward.end.fill") { $0.step(-1) }
        button(nextPair,"PairNext","track_pair_newer","forward.end.fill") { $0.step(1) }
        button(peak,"Peak","track_pair_jump",nil) { if let p = $0.isAccuracy ? $0.track.profile.accuracy.largest : $0.series.peak { $0.select(p) } }
        button(summary,"PairInfo","track_pair_info",nil) { $0.inspect?() }
        for button in [summary,peak] {
            button.titleLabel?.font = InspectorStyle.text(13,.semibold)
            button.titleLabel?.adjustsFontForContentSizeCategory = false
            button.titleLabel?.numberOfLines = 1
            button.titleLabel?.lineBreakMode = .byClipping
            button.titleLabel?.textAlignment = .center
            button.contentEdgeInsets = UIEdgeInsets(top:0,left:4,bottom:0,right:4)
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width, left = floor(w*0.48)
        metricButton.frame = CGRect(x:0,y:0,width:left,height:58)
        recorded.frame = CGRect(x:0,y:155,width:left,height:44)
        range.frame = CGRect(x:left+6,y:155,width:w-left-6,height:44)
        spacing.frame = CGRect(x:0,y:0,width:left,height:19)
        interval.frame = CGRect(x:left+4,y:0,width:w-left-4,height:19)
        number.frame = CGRect(x:0,y:19,width:left,height:39)
        labels.frame = CGRect(x:left+4,y:19,width:w-left-4,height:39)
        plot.frame = CGRect(x:0,y:60,width:w,height:92)
        legend.frame = CGRect(x:0,y:155,width:w,height:44)
        rule.frame = CGRect(x:0,y:198,width:w,height:0.7)
        underline.frame = CGRect(x:(CGFloat(filter.rawValue)+0.5)*w/3-20,y:197,width:40,height:2)
        if w > 0, w != legendWidth {
            legendWidth = w
            layOutLegend(width:w)
            layOutSources()
            updateActions()
        }
        let inner = w-96-24, jump = floor(inner*0.43)
        previous.frame = CGRect(x:0,y:206,width:48,height:48)
        summary.frame = CGRect(x:56,y:206,width:inner-jump,height:48)
        peak.frame = CGRect(x:w-56-jump,y:206,width:jump,height:48)
        nextPair.frame = CGRect(x:w-48,y:206,width:48,height:48)
    }

    private func metricPressed(_ pressed: Bool) {
        spacing.alpha = pressed ? 0.6 : 1
        number.alpha = spacing.alpha
    }

    func enter(at index: Int) {
        focus.compare(.all,at:index)
        atReading = false
        configure()
        refresh(seek:false)
    }

    private func compare(_ value: Profile.Filter) {
        guard value != filter else { return }
        focus.compare(value,at:focus.point)
        configure()
        refresh(seek:pair != nil)
    }

    func show(_ metric: Profile.Metric) {
        guard metric != focus.metric else { return }
        focus.metric = metric
        atReading = false
        if !UIAccessibility.isReduceMotionEnabled {
            for item in [plot,number,labels] {
                let transition = CATransition()
                transition.type = .fade
                transition.duration = 0.18
                item.layer.add(transition,forKey:"metric")
            }
        }
        configure()
        refresh(seek:false)
    }

    private func configure() {
        let accuracy = isAccuracy
        recorded.isHidden = !accuracy
        range.isHidden = !accuracy
        legend.isHidden = accuracy
        underline.isHidden = accuracy
        previous.accessibilityLabel = t(accuracy ? "track_previous" : "track_pair_older")
        nextPair.accessibilityLabel = t(accuracy ? "track_next" : "track_pair_newer")
        peak.accessibilityLabel = t(accuracy ? "track_accuracy_jump" : "track_pair_jump")
        summary.accessibilityLabel = t(accuracy ? "track_accuracy_info" : "track_pair_info")
        number.accessibilityIdentifier = accuracy ? "puntivia.trackAccuracy" : "puntivia.trackPairDistance"
        let tint = InspectorTrackPlot.tint(for:filter)
        for (i,item) in legend.arrangedSubviews.enumerated() {
            let active = i == filter.rawValue
            (item as? UIButton)?.setTitleColor(active ? tint : .pvSub,for:.normal)
            item.accessibilityTraits = active ? [.selected,.button] : .button
        }
        underline.backgroundColor = tint
        setNeedsLayout()
        updateActions()
    }

    // Optical sizing changes the advances of individual glyphs. Measure each final line.
    private func fits(_ lines: [String], font: UIFont, width: CGFloat) -> Bool {
        lines.allSatisfy { ($0 as NSString).size(withAttributes:[.font:font]).width <= width }
    }

    private func fittingFont(_ font: UIFont, lines: [String], width: CGFloat, limit: CGFloat) -> UIFont {
        var size = min(limit,font.pointSize)
        while width > 0 && size > 9 && !fits(lines,font:font.withSize(size),width:width) {
            size = max(9,size-0.5)
        }
        return font.withSize(size)
    }

    // Put every count on its own line if one of the filters would wrap.
    private func layOutLegend(width: CGFloat) {
        let font = InspectorStyle.text(13,.semibold)
        let slot = floor(width/3)-8
        let stacked = !fits(titles,font:font.withSize(11),width:slot)
        let lines = stacked ? titles.flatMap { $0.components(separatedBy:"  ") } : titles
        let shared = fittingFont(font,lines:lines,width:slot,limit:stacked ? 13 : 16)
        for (i,item) in legend.arrangedSubviews.enumerated() {
            guard let tab = item as? UIButton else { continue }
            tab.titleLabel?.numberOfLines = stacked ? 2 : 1
            tab.titleLabel?.font = shared
            tab.setTitle(stacked ? titles[i].replacingOccurrences(of:"  ",with:"\n") : titles[i],for:.normal)
        }
    }

    private func updateActions() {
        let total = track.profile.all.meters
        guard bounds.width > 120 else { return }
        let caption = t(isAccuracy ? "track_median" : filter == .all ? "track_pair_total" : "track_coverage")
        let reading = isAccuracy ? track.profile.accuracy.median.map(Self.distance) ?? "—"
            : filter == .all ? Self.distance(total) : total == 0 ? "—" : Self.percent(series.meters/total)
        let maximum = isAccuracy ? track.profile.accuracy.maximum : series.maximum > 0 ? series.maximum : nil
        let value = maximum.map(Self.distance) ?? ""
        let peakLabel = t(isAccuracy ? "track_largest" : "track_pair_peak")
        let inner = bounds.width - 120, jump = floor(inner*0.43)
        let room = [inner-jump-10,jump-10]
        let words = [[caption,reading+" ↗"],value.isEmpty ? [peakLabel] : [peakLabel,value]]
        // UIKit may truncate a button in the middle before auto-shrinking its title.
        // Fit the two actions as one row and only wrap between the caption and its reading.
        let font = InspectorStyle.text(13,.semibold)
        func size(_ stacked: Bool) -> CGFloat {
            var scale: CGFloat = 1
            for (i,parts) in words.enumerated() {
                for text in stacked ? parts : [parts.joined(separator:" ")] {
                    let width = (text as NSString).size(withAttributes:[.font:font]).width
                    scale = min(scale,room[i]/width)
                }
            }
            return min(13,font.pointSize*scale)
        }
        let stacked = size(false) < 10.7
        let sharedFont = font.withSize(max(1,size(stacked)))
        for (i,button) in [summary,peak].enumerated() {
            button.titleLabel?.numberOfLines = stacked ? 2 : 1
            button.titleLabel?.font = sharedFont
            button.setTitle(words[i].joined(separator:stacked ? "\n" : " "),for:.normal)
        }
        summary.accessibilityValue = caption+" "+reading
        peak.isEnabled = (maximum ?? 0) > 0
        peak.accessibilityValue = value
    }

    private func step(_ offset: Int) {
        if let selection = focus.selection { select(selection+offset) }
    }

    private func select(_ value: Int) {
        guard (0..<focus.count).contains(value) else { return }
        guard value != focus.selection || !atReading else { return }
        focus.select(value)
        refresh(seek:true)
    }

    private func sourceName(_ raw: String?) -> String {
        raw?.lowercased() == "network" ? t("track_network_unspecified") : history.source(raw)
    }

    // Break only at the arrow when a pair will not fit at a readable size.
    private func layOutSources() {
        let line = sourceNames.joined(separator:" → ")
        let room = labels.bounds.width - 1
        let split = room > 0 && sourceNames.count == 2 && !fits([line],font:sourceFont.withSize(12),width:room)
        let parts = split ? [sourceNames[0],"→ "+sourceNames[1]] : [line]
        labels.font = fittingFont(sourceFont,lines:parts,width:room,limit:split ? 15 : sourceFont.pointSize)
        labels.numberOfLines = parts.count
        labels.text = parts.joined(separator:"\n")
        labels.accessibilityLabel = line
    }

    var spacingReading: String { pair.map { Self.distance($0.meters) } ?? "—" }
    var accuracyReading: String { track.stops[point].accuracy.map(Self.distance) ?? t("track_report_missing") }
    var pointName: String { String(format:t("track_report_point"),point+1) }
    private var pairName: String { pair.map { "\($0.end) → \($0.end+1)" } ?? "" }
    var pairHint: String {
        if pair != nil { return t("track_report_pair")+"  ·  "+pairName }
        if track.profile.same.pairs.isEmpty && track.profile.changed.pairs.isEmpty { return t("track_no_labels") }
        return t(filter == .changed ? "track_no_changes" : "track_no_same")
    }
    private var accuracyRange: String {
        let data = track.profile.accuracy
        guard let low = data.minimum, let high = data.maximum else { return "—" }
        if low == high { return Self.distance(low) }
        let left = Self.distance(low), right = Self.distance(high)
        if left.hasSuffix(" m") && right.hasSuffix(" m") { return String(left.dropLast(2))+"–"+right }
        return left+" – "+right
    }

    private func refresh(seek: Bool) {
        let selection = focus.selection
        previous.isEnabled = (selection ?? 0) > 0
        nextPair.isEnabled = selection.map { $0+1 < focus.count } ?? false
        if seek { atReading = true }
        plot.display(focus)
        let text: String
        if isAccuracy {
            let stop = track.stops[point]
            spacing.text = t("track_accuracy")+"  ⌄  ·  "+pointName
            interval.text = t(track.receiptTimeline ? "track_received" : "track_sampled")+"  "+history.readingTime(stop.timeMs,precise:true)
            text = accuracyReading
            sourceNames = [sourceName(stop.source)]
        } else if let p = pair {
            let a = track.stops[p.end-1], b = track.stops[p.end]
            spacing.text = t("track_pair")+"  ⌄  ·  "+pairName
            interval.text = t(track.receiptTimeline ? "track_receipt_delta" : "track_sample_delta")+"  "+Self.delta(b.timeMs-a.timeMs)
            text = spacingReading
            let from = sourceName(a.source), to = sourceName(b.source)
            sourceNames = p.comparison == .same ? [to] : [from,to]
        } else {
            spacing.text = t("track_pair")+"  ⌄"
            interval.text = nil
            text = "—"
            sourceNames = [pairHint]
        }
        let missing = isAccuracy && track.stops[point].accuracy == nil
        number.font = .monospacedDigitSystemFont(ofSize:missing ? 18 : 30,weight:.medium)
        let value = NSMutableAttributedString(string:text)
        if !missing, let space = text.lastIndex(of:" ") {
            value.addAttributes([.font:InspectorStyle.numericSerif(18),.foregroundColor:UIColor.pvSub],
                                range:NSRange(space...,in:text))
        }
        number.attributedText = value
        plot.accessibilityValue = !isAccuracy && pair == nil ? pairHint
            : (isAccuracy ? pointName : pairName)+" · "+text+" · "+sourceNames.joined(separator:" → ")
        metricButton.accessibilityValue = t(isAccuracy ? "track_accuracy_info" : "track_pair")+" · "+text
        change?(focus,seek)
    }

    struct Reading {
        enum Kind { case heading, value, note, trace }
        let kind: Kind
        let text: String
        init(_ kind: Kind,_ text: String) { self.kind = kind; self.text = text }
    }

    var readings: [Reading] {
        let profile = track.profile, total = profile.all.meters
        func grouped(_ value: String) -> String {
            value.replacingOccurrences(of:" ",with:"\u{00a0}")
        }
        var rows = [Reading]()
        if isAccuracy {
            let stop = track.stops[point]
            rows.append(Reading(.heading,pointName+"   ·   "+grouped(accuracyReading)))
            rows.append(Reading(.value,sourceName(stop.source)+"   ·   "+t("track_report_field")+" #\(stop.report)"))
            rows.append(Reading(.note,t(track.receiptTimeline ? "track_received" : "track_sampled")+"   "+history.date(stop.timeMs,precise:true)))
            rows.append(Reading(.trace,t("track_inspect_reports")))
            rows.append(Reading(.heading,t("track_accuracy_summary")))
            rows.append(Reading(.value,recorded.text ?? ""))
            rows.append(Reading(.value,t("track_median")+"   "+(profile.accuracy.median.map(Self.distance) ?? "—")))
            rows.append(Reading(.value,t("track_range")+"   "+accuracyRange))
            for key in ["track_accuracy_stats","track_accuracy_note","track_radius_note"] { rows.append(Reading(.note,t(key))) }
            return rows
        }
        if let p = pair {
            let a = track.stops[p.end-1], b = track.stops[p.end]
            rows.append(Reading(.heading,t("track_pair_selected")+"  ·  \(p.end) → \(p.end+1)    "+grouped(Self.distance(p.meters))))
            rows.append(Reading(.note,t("track_pair_records")+"  \(a.report) → \(b.report)   ·   "+t(track.receiptTimeline ? "track_received" : "track_sampled")))
            for stop in [a,b] {
                rows.append(Reading(.value,history.date(stop.timeMs,precise:true)+"   "+grouped(sourceName(stop.source))))
            }
            // iOS nativeCode is an error code, never an Android positioning result type.
            if p.comparison == nil {
                rows.append(Reading(.note,t("track_unknown_note")))
            } else if p.comparison == .changed {
                rows.append(Reading(.note,t("track_labels_only_note")))
            } else if b.source?.lowercased() == "system" {
                rows.append(Reading(.note,t("track_system_note")))
            } else if b.source?.lowercased() == "network" {
                rows.append(Reading(.note,t("track_network_same_note")))
            }
        }
        rows.append(Reading(.trace,t("track_inspect_reports")))
        rows.append(Reading(.heading,t("track_pair_total")+"   "+grouped(Self.distance(total))))
        rows.append(Reading(.value,String(format:t("track_stats"),track.measured,track.retained,track.sections)))
        func count(_ n: Int) -> String { n == 1 ? t("track_pair_one") : String(format:t("track_pair_count"),n) }
        func row(_ key: String,_ series: Profile.Series) {
            let share = total > 0 ? Self.percent(series.meters/total) : "—"
            rows.append(Reading(.value,t(key)+"   "+count(series.pairs.count)+"   ·   "+grouped(Self.distance(series.meters))+"   ·   "+share))
        }
        row("track_changed",profile.changed)
        row("track_unchanged",profile.same)
        let unknown = profile.all.pairs.count-profile.changed.pairs.count-profile.same.pairs.count
        if unknown > 0 { rows.append(Reading(.value,t("track_pair_unknown")+"   "+count(unknown))) }
        rows.append(Reading(.value,t("track_zeros")+"   "+count(profile.all.zeros)))
        if !profile.changed.pairs.isEmpty {
            rows.append(Reading(.heading,t("track_change_breakdown")))
            row("track_labels_only",profile.changed)
        }
        rows.append(Reading(.note,t("track_share_note")))
        rows.append(Reading(.note,t("track_label_note")))
        if track.receiptTimeline { rows.append(Reading(.note,t("track_receipt_note"))) }
        rows.append(Reading(.note,t("track_pair_note")))
        return rows
    }

    static func distance(_ meters: Double) -> String {
        if meters == 0 { return "0 m" }
        if meters < 0.1 { return "<0.1 m" }
        return meters >= 1000 ? String(format:"%.2f km",meters/1000) : String(format:"%.1f m",meters)
    }

    static func percent(_ fraction: Double) -> String {
        if fraction > 0 && fraction < 0.0005 { return "<0.1%" }
        if fraction < 1 && fraction >= 0.9995 { return ">99.9%" }
        return String(format:"%.1f%%",fraction*100)
    }

    static func delta(_ ms: Int64) -> String {
        String(format:"%lld.%03lld s",ms/1000,ms%1000)
    }
}
