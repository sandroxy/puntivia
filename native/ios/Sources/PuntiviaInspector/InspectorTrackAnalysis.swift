import UIKit

/// A read-only instrument attached to the existing map and playback clock.
@MainActor final class InspectorTrackAnalysis: UIView {
    typealias Profile = InspectorTrackProfile
    private let track: InspectorTrack
    private let t: InspectorText
    private let history: InspectorHistoryText
    private let plot: InspectorTrackPlot
    private let number = UILabel(), interval = UILabel(), labels = UILabel()
    private let metricTitle: InspectorTrackMetricTitle
    private let comparisonBar = UIView(), between = UIButton(type:.system)
    private let comparisonButtons = [UIButton(type:.system),UIButton(type:.system)]
    typealias Clock = InspectorTrackIntervals.Clock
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
    var pair: Profile.Pair? { focus.displayedPair }
    var metric: Profile.Metric { focus.metric }
    var singlePoint: Bool { focus.singlePoint }
    private typealias Speed = InspectorTrackSpeeds.Mode
    private var sources: Bool { metric == .sources }
    private var hasChoice: Bool { track.profile.sources.groups.count > 1 }
    private var hasTabs: Bool { isSpeed || isTiming || sources }
    private let singleLabel = UILabel()
    var sourceReading: String { InspectorTrackSourcePlot.name(focus.source.label,t) }
    private var sourceTint: UIColor { InspectorTrackSourcePlot.ink(focus.source.label) }
    private var isSpeed: Bool { metric == .speed }
    private var speedData: InspectorTrackSpeeds.Readings { track.profile.speeds[focus.speed] }
    private var peakIndex: Int? {
        if isSpeed { return speedData.peak }
        return isTiming ? timing.longest : isAccuracy ? track.profile.accuracy.largest : series.peak
    }
    private var activeTab: Int { sources ? (focus.isolated ? 1 : 0) : isSpeed ? focus.speed.rawValue : (focus.clock == .sampled ? 0 : 1) }
    private var tabInk: UIColor { sources ? (focus.isolated ? sourceTint : .pvEtch) : isSpeed ? InspectorTrackSpeedPlot.ink(focus.speed) : InspectorTrackPlot.intervalInk }
    var isTiming: Bool { metric == .intervals }
    var detailsTitle: String { sources ? "track_source_summary" : isSpeed ? "track_speeds" : isTiming ? "track_intervals" : isAccuracy ? "track_accuracy_info" : "track_pair_info" }
    private var timing: InspectorTrackIntervals.Readings { track.profile.intervals[focus.clock] }
    var point: Int { focus.point }
    var change: ((Profile.Focus, Bool) -> Void)?
    var chooseMetric: (() -> Void)?
    var inspect: ((Bool) -> Void)?

    init(track: InspectorTrack, duration: Int64, t: InspectorText) {
        self.track = track
        focus = Profile.Focus(track:track)
        metricTitle = InspectorTrackMetricTitle(count:track.stops.count,t:t)
        self.t = t
        history = InspectorHistoryText(t:t)
        plot = InspectorTrackPlot(track:track,duration:duration,t:t)
        super.init(frame: .zero)
        addSubview(metricTitle)
        for label in [number,interval,labels] {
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
        comparisonBar.isHidden = true
        insertSubview(comparisonBar,belowSubview:rule)
        singleLabel.text = t("track_source_single")
        singleLabel.font = InspectorStyle.text(13,.medium)
        singleLabel.textColor = .pvSub
        singleLabel.adjustsFontSizeToFitWidth = true
        comparisonBar.addSubview(singleLabel)
        for button in comparisonButtons + [between] {
            button.titleLabel?.font = InspectorStyle.text(13,.semibold)
            button.titleLabel?.adjustsFontSizeToFitWidth = true
            button.titleLabel?.minimumScaleFactor = 0.65
            button.contentEdgeInsets = UIEdgeInsets(top:0,left:3,bottom:0,right:3)
            comparisonBar.addSubview(button)
        }
        for (n,button) in comparisonButtons.enumerated() {
            button.addAction(UIAction { [weak self] _ in self?.chooseTab(n) },for:.touchUpInside)
        }
        between.accessibilityIdentifier = "puntivia.trackBetween"
        between.setTitleColor(.pvEtch,for:.normal)
        between.addAction(UIAction { [weak self] _ in self?.inspect?(true) },for:.touchUpInside)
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
        button(peak,"Peak","track_pair_jump",nil) { owner in
            if owner.sources { owner.showSpacing() }
            else if let p = owner.peakIndex { owner.select(p) }
        }
        button(summary,"PairInfo","track_pair_info",nil) { $0.inspect?(false) }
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
        metricTitle.frame = CGRect(x:0,y:0,width:left,height:22)
        interval.frame = CGRect(x:left+4,y:0,width:w-left-4,height:19)
        number.frame = CGRect(x:0,y:22,width:left,height:36)
        labels.frame = CGRect(x:left+4,y:19,width:w-left-4,height:39)
        plot.frame = CGRect(x:0,y:60,width:w,height:92)
        legend.frame = CGRect(x:0,y:155,width:w,height:44)
        rule.frame = CGRect(x:0,y:198,width:w,height:0.7)
        comparisonBar.frame = legend.frame
        let slot = floor(w*(isSpeed || sources ? 0.32 : 0.28))
        singleLabel.frame = CGRect(x:0,y:0,width:2*slot-6,height:44)
        for (n,tab) in comparisonButtons.enumerated() { tab.frame = CGRect(x:CGFloat(n)*slot,y:0,width:slot,height:44) }
        between.frame = CGRect(x:2*slot,y:0,width:max(0,w-2*slot),height:44)
        let center = hasTabs ? slot*(CGFloat(activeTab)+0.5) : (CGFloat(filter.rawValue)+0.5)*w/3
        underline.frame = CGRect(x:center-20,y:197,width:40,height:2)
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
        metricTitle.alpha = pressed ? 0.6 : 1
        number.alpha = metricTitle.alpha
    }

    func resume(at index: Int) {
        if point != index {
            let current = metric
            focus.showSpacing(endingAt:index)
            focus.metric = current
        }
        atReading = false
        configure()
        refresh(seek:false)
    }

    var mark: InspectorReviewMark? { InspectorReviewMark.analysis(focus) }

    func restore(_ reading: Profile.Focus) {
        focus = reading
        atReading = true
        configure()
        refresh(seek:false)
    }

    func enter(at index: Int) {
        focus.compare(.all,at:index)
        focus.clock = track.receiptTimeline ? .received : .sampled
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
        presentMetric()
    }

    func isolate(_ group: InspectorTrackSources.Group) {
        let target = group.nearest(to:point)
        let seek = target != point
        if seek { focus.select(target) }
        focus.isolated = true
        configure()
        refresh(seek:seek)
    }

    func showSpacing(endingAt index: Int? = nil) {
        focus.showSpacing(endingAt:index)
        atReading = false
        configure()
        refresh(seek:index != nil)
    }

    private func chooseTab(_ index: Int) {
        guard index != activeTab else { return }
        if sources {
            focus.isolated = index == 1
            configure()
            refresh(seek:false)
            return
        }
        if isSpeed { focus.speed = Speed.allCases[index] }
        else { focus.clock = Clock.allCases[index] }
        presentMetric(morph:isSpeed)
    }

    private func presentMetric(morph: Bool = false) {
        atReading = false
        if !UIAccessibility.isReduceMotionEnabled {
            for item in morph ? [number,labels] : [plot,number,labels] {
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
        legend.isHidden = metric != .spacing
        comparisonBar.isHidden = !hasTabs
        singleLabel.isHidden = !sources || hasChoice
        if hasTabs {
            for (n,button) in comparisonButtons.enumerated() {
                let clock = Clock.allCases[n], speed = Speed.allCases[n], active = n == activeTab
                button.isHidden = !singleLabel.isHidden
                if sources {
                    button.accessibilityIdentifier = n == 0 ? "puntivia.trackAllSources" : "puntivia.trackOnlySource"
                    let key = n == 0 ? "track_source_all" : "track_source_only"
                    button.setTitle(t(key),for:.normal)
                    button.accessibilityLabel = n == 0 ? t(key) : t("track_source_switch")
                    button.isEnabled = true
                    button.accessibilityTraits = active ? [.selected,.button] : .button
                    button.setTitleColor(active ? tabInk : .pvSub,for:.normal)
                    continue
                }
                let id = isSpeed ? (n == 0 ? "ReportedSpeed" : "BetweenSpeed") : (n == 0 ? "SampleClock" : "ReceiptClock")
                button.accessibilityIdentifier = "puntivia.track"+id
                button.accessibilityLabel = t(isSpeed ? speed.title : clock.title)
                button.setTitle(t(isSpeed ? speed.caption : clock.caption),for:.normal)
                button.isEnabled = isSpeed || clock == .received || track.profile.intervals.sampled.count > 0
                button.accessibilityTraits = active ? [.selected,.button] : .button
                button.setTitleColor(active ? tabInk : .pvSub,for:.normal)
                button.setTitleColor(.pvSub.withAlphaComponent(0.5),for:.disabled)
            }
        }
        underline.isHidden = accuracy || !singleLabel.isHidden
        previous.accessibilityLabel = t(singlePoint ? "track_previous" : "track_pair_older")
        nextPair.accessibilityLabel = t(singlePoint ? "track_next" : "track_pair_newer")
        peak.accessibilityLabel = t(sources ? "track_pair" : isSpeed ? "track_speed_peak_jump" : isTiming ? "track_longest_jump" : accuracy ? "track_accuracy_jump" : "track_pair_jump")
        summary.accessibilityLabel = t(detailsTitle)
        number.accessibilityIdentifier = sources ? "puntivia.trackSource" : isSpeed ? "puntivia.trackSpeed" : isTiming ? "puntivia.trackInterval" : accuracy ? "puntivia.trackAccuracy" : "puntivia.trackPairDistance"
        let tint = InspectorTrackPlot.tint(for:filter)
        for (i,item) in legend.arrangedSubviews.enumerated() {
            let active = i == filter.rawValue
            (item as? UIButton)?.setTitleColor(active ? tint : .pvSub,for:.normal)
            item.accessibilityTraits = active ? [.selected,.button] : .button
        }
        underline.backgroundColor = hasTabs ? tabInk : tint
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
        let caption: String, reading: String, value: String, peakLabel: String
        let canJump: Bool
        if sources {
            caption = t("track_source_summary")
            reading = ""
            value = ""
            peakLabel = t("track_pair")
            canJump = true
        } else if isSpeed {
            caption = t(singlePoint ? "track_median" : "track_speed_average")
            let summary = singlePoint ? speedData.median : track.profile.speeds.average
            reading = summary.map(InspectorTrackSpeeds.format) ?? "—"
            peakLabel = t("track_pair_peak")
            value = speedData.maximum.map(InspectorTrackSpeeds.format) ?? ""
            canJump = (speedData.maximum ?? 0) > 0
        } else if isTiming {
            caption = t("track_median")
            reading = timing.medianMs.map(InspectorReportSheet.interval) ?? "—"
            peakLabel = t("track_longest")
            value = timing.maximum.map(InspectorReportSheet.interval) ?? ""
            canJump = (timing.maximum ?? 0) > 0
        } else {
            caption = t(isAccuracy ? "track_median" : filter == .all ? "track_pair_total" : "track_coverage")
            reading = isAccuracy ? track.profile.accuracy.median.map(Self.distance) ?? "—"
                : filter == .all ? Self.distance(total) : total == 0 ? "—" : Self.percent(series.meters/total)
            let maximum = isAccuracy ? track.profile.accuracy.maximum : series.maximum > 0 ? series.maximum : nil
            value = maximum.map(Self.distance) ?? ""
            peakLabel = t(isAccuracy ? "track_largest" : "track_pair_peak")
            canJump = (maximum ?? 0) > 0
        }
        let inner = bounds.width - 120, jump = floor(inner*0.43)
        let room = [inner-jump-10,jump-10]
        var words = [sources ? [caption+" ↗"] : [caption,reading+" ↗"],value.isEmpty ? [peakLabel] : [peakLabel,value]]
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
        // The source actions have no second reading. Keep the arrow with the title.
        if sources && size(false) < 11 {
            words[0] = [t("track_source_summary_short")+" ↗"]
        }
        var stacked = !sources && size(false) < 10.7
        // Keep long readings in the header and details when they would crowd the actions.
        if (isTiming || isSpeed) && stacked && size(true) < 9 {
            words = [[caption+" ↗"],[peakLabel]]
            stacked = false
        }
        var sharedFont = font.withSize(max(1,size(stacked)))
        if sources {
            for (i,lines) in words.enumerated() {
                sharedFont = fittingFont(sharedFont,lines:lines,width:room[i],limit:13)
            }
        }
        for (i,button) in [summary,peak].enumerated() {
            button.titleLabel?.numberOfLines = stacked ? 2 : 1
            button.titleLabel?.font = sharedFont
            button.setTitle(words[i].joined(separator:stacked ? "\n" : " "),for:.normal)
        }
        summary.accessibilityValue = caption+" "+reading
        peak.isEnabled = canJump
        peak.accessibilityValue = value
    }

    private func step(_ offset: Int) {
        if let next = focus.adjacent(offset) { select(next) }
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

    private func duration(_ ms:Int64?) -> String { ms.map(InspectorReportSheet.interval) ?? t("track_report_missing") }
    private func value(_ clock:Clock) -> Int64? {
        focus.intervalIndex.flatMap { track.profile.intervals[clock].values[$0] }
    }
    var intervalReading: String { duration(value(focus.clock)) }
    var intervalHint: String {
        t(focus.clock.title)+(focus.intervalPair.map { "  ·  \($0.end) → \($0.end+1)" } ?? "")
    }
    var spacingReading: String { focus.pair.map { Self.distance($0.meters) } ?? "—" }
    var accuracyReading: String { track.stops[point].accuracy.map(Self.distance) ?? t("track_report_missing") }
    var pointName: String { String(format:t("track_report_point"),point+1) }
    private var pairName: String { focus.pair.map { "\($0.end) → \($0.end+1)" } ?? "" }
    var pairHint: String {
        if focus.pair != nil { return t("track_report_pair")+"  ·  "+pairName }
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

    private func speedValue(_ mode: Speed) -> Double? {
        if mode == .reported { return track.profile.speeds.reported.values[point] }
        return focus.intervalIndex.flatMap { track.profile.speeds.between.values[$0] }
    }
    private func speedString(_ mode: Speed) -> String {
        speedValue(mode).map(InspectorTrackSpeeds.format) ?? t(mode == .reported ? "track_report_missing" : "track_speed_missing")
    }
    private func speedReference(_ mode: Speed) -> String {
        if mode == .reported { return pointName }
        return focus.intervalPair.map { "\($0.end) → \($0.end+1)" } ?? "—"
    }
    var speedReading: String { speedString(focus.speed) }
    var speedHint: String { t(focus.speed.title)+"  ·  "+speedReference(focus.speed) }

    private func refresh(seek: Bool) {
        previous.isEnabled = focus.adjacent(-1) != nil
        nextPair.isEnabled = focus.adjacent(1) != nil
        if seek { atReading = true }
        plot.display(focus)
        let text: String
        if sources {
            metricTitle.show(t("track_sources"),pointName,compact:t("track_source"))
            let n = focus.source.points.count
            interval.text = t(track.receiptTimeline ? "track_received" : "track_sampled")+"  "+history.readingTime(track.stops[point].timeMs,precise:true)
            text = sourceReading
            sourceNames = ["\(n) / \(track.measured)  ·  "+Self.percent(Double(n)/Double(track.measured))]
            let link = t("track_speed_trace_point")
            between.setTitle(link+"  ›",for:.normal)
            between.accessibilityLabel = link
        } else if isSpeed {
            let mode = focus.speed, other = mode.other
            metricTitle.show(t(mode.title),speedReference(mode),compact:t(mode.caption))
            interval.text = t(other.title)+"  ·  "+speedReference(other)
            text = speedReading
            sourceNames = [speedString(other)]
            let link = t(singlePoint ? "track_speed_trace_point" : "track_speed_trace_pair")
            between.setTitle(link+"  ›",for:.normal)
            between.accessibilityLabel = singlePoint ? link : t("track_trace_span")
        } else if isTiming, let p = pair {
            metricTitle.show(t(focus.clock.title),"\(p.end) → \(p.end+1)",compact:t(focus.clock.caption))
            interval.text = t(focus.clock.other.title)
            text = intervalReading
            sourceNames = [duration(value(focus.clock.other))]
            let n = track.stops[p.end].report-track.stops[p.end-1].report-1
            let link = n > 0 ? String(format:t("track_intermediate_reports"),n) : t("track_endpoints")
            between.setTitle(link+"  ›",for:.normal)
            between.accessibilityLabel = t("track_trace_span")+", "+link
        } else if isAccuracy {
            let stop = track.stops[point]
            metricTitle.show(t("track_accuracy"),pointName)
            interval.text = t(track.receiptTimeline ? "track_received" : "track_sampled")+"  "+history.readingTime(stop.timeMs,precise:true)
            text = accuracyReading
            sourceNames = [sourceName(stop.source)]
        } else if let p = pair {
            let a = track.stops[p.end-1], b = track.stops[p.end]
            metricTitle.show(t("track_pair"),pairName)
            interval.text = t(track.receiptTimeline ? "track_receipt_delta" : "track_sample_delta")+"  "+Self.delta(b.timeMs-a.timeMs)
            text = spacingReading
            let from = sourceName(a.source), to = sourceName(b.source)
            sourceNames = p.comparison == .same ? [to] : [from,to]
        } else {
            metricTitle.show(t("track_pair"),"")
            interval.text = nil
            text = "—"
            sourceNames = [pairHint]
        }
        let missing = isSpeed ? speedValue(focus.speed) == nil : isTiming ? value(focus.clock) == nil : isAccuracy && track.stops[point].accuracy == nil
        number.textColor = sources ? sourceTint : .pvInk
        number.minimumScaleFactor = sources ? 0.36 : 0.6
        number.font = sources ? .systemFont(ofSize:27,weight:.semibold)
            : .monospacedDigitSystemFont(ofSize:missing ? 18 : 30,weight:.medium)
        let value = NSMutableAttributedString(string:text)
        if !sources, !missing, let space = text.lastIndex(of:" ") {
            value.addAttributes([.font:InspectorStyle.numericSerif(18),.foregroundColor:UIColor.pvSub],
                                range:NSRange(space...,in:text))
        }
        number.attributedText = value
        plot.accessibilityValue = !isAccuracy && pair == nil ? pairHint
            : (isAccuracy ? pointName : pairName)+" · "+text+" · "+sourceNames.joined(separator:" → ")
        if isTiming {
            plot.accessibilityValue = intervalHint+" · "+text+" · "+t(focus.clock.other.title)+" "+sourceNames[0]
        }
        if isSpeed {
            plot.accessibilityValue = speedHint+" · "+text+" · "+(interval.text ?? "")+" · "+sourceNames[0]
        }
        if sources {
            plot.accessibilityValue = pointName+" · "+text+" · "+t("track_source_distribution")+" "+sourceNames[0]
        }
        let name = sources ? t("track_sources")+" · "+pointName : isSpeed ? speedHint : t(isTiming ? focus.clock.title : isAccuracy ? "track_accuracy_info" : "track_pair")
        metricButton.accessibilityValue = name+" · "+text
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
        if isSpeed, let p = pair {
            let a = track.stops[p.end-1], b = track.stops[p.end]
            let values = speedData
            rows.append(Reading(.heading,speedHint+"   ·   "+grouped(speedReading)))
            if singlePoint {
                let stop = track.stops[point]
                rows.append(Reading(.value,sourceName(stop.source)+"   ·   "+t("track_report_field")+" #"+String(stop.report)))
                rows.append(Reading(.note,t(track.receiptTimeline ? "track_received" : "track_sampled")+"   "+history.date(stop.timeMs,precise:true)))
            } else {
                rows.append(Reading(.value,t("track_speed_distance")+"   "+grouped(Self.distance(p.meters))))
                let ms = value(.sampled)
                rows.append(Reading(.value,t("track_sample_delta")+"   "+grouped(duration(ms))))
                if let ms {
                    if ms <= 0 { rows.append(Reading(.note,t(ms == 0 ? "track_speed_reason_zero" : "track_speed_reason_reversed"))) }
                } else { rows.append(Reading(.note,t("track_speed_reason_missing"))) }
                for stop in [a,b] {
                    let accuracy = stop.accuracy.map { "   ± "+grouped(Self.distance($0)) } ?? ""
                    rows.append(Reading(.value,"#\(stop.report)   "+sourceName(stop.source)+accuracy))
                }
            }
            rows.append(Reading(.value,t(focus.speed.other.title)+"  ·  "+speedReference(focus.speed.other)+"   "+grouped(speedString(focus.speed.other))))
            rows.append(Reading(.trace,t("track_inspect_reports")))
            rows.append(Reading(.heading,t(singlePoint ? "track_speed_reported_summary" : "track_speed_between_summary")))
            rows.append(Reading(.value,t("track_included")+"   \(values.count) / \(values.values.count)"))
            rows.append(Reading(.value,t("track_speed_zero_count")+"   \(values.zeros)"))
            rows.append(Reading(.value,t(singlePoint ? "track_speed_absent_count" : "track_speed_uncalculated_count")+"   \(values.values.count-values.count)"))
            if singlePoint {
                rows.append(Reading(.value,t("track_median")+"   "+grouped(values.median.map(InspectorTrackSpeeds.format) ?? "—")))
            } else if let average = profile.speeds.average {
                rows.append(Reading(.value,t("track_speed_total")+"   "+grouped(Self.distance(profile.speeds.meters))+"   ·   "+grouped(String(format:"%.3f s",profile.speeds.seconds))))
                rows.append(Reading(.value,t("track_speed_average")+"   "+grouped(InspectorTrackSpeeds.format(average))))
            }
            rows.append(Reading(.value,t("track_pair_peak")+"   "+grouped(values.maximum.map(InspectorTrackSpeeds.format) ?? "—")))
            rows.append(Reading(.note,t(singlePoint ? "track_speed_reported_note" : "track_speed_between_note")))
            if !singlePoint { rows.append(Reading(.note,t("track_speed_average_note"))) }
            if track.receiptTimeline { rows.append(Reading(.note,t("track_speed_receipt_note"))) }
            rows.append(Reading(.note,t("track_speed_scale_note")))
            return rows
        }
        if isTiming, let p = pair {
            let a = track.stops[p.end-1].report, b = track.stops[p.end].report
            rows.append(Reading(.heading,t("track_report_pair")+"   ·   \(p.end) → \(p.end+1)   ·   "+grouped(Self.distance(p.meters))))
            for clock in Clock.allCases {
                rows.append(Reading(.value,t(clock.title)+"   "+grouped(duration(value(clock)))))
            }
            rows.append(Reading(.note,String(format:t("track_report_range"),a,b)))
            rows.append(Reading(.trace,t("track_inspect_reports")))
            rows.append(Reading(.heading,t(focus.clock.title)+"   ·   "+t("track_interval_stats")))
            rows.append(Reading(.value,t("track_included")+"   \(timing.count) / \(timing.values.count)"))
            rows.append(Reading(.value,t("track_median")+"   "+grouped(duration(timing.medianMs))))
            rows.append(Reading(.value,t("track_longest")+"   "+grouped(duration(timing.maximum))))
            if timing.reversed > 0 { rows.append(Reading(.value,t("track_clock_reversed")+"   "+count(timing.reversed))) }
            if profile.intervals.sampled.count == 0 { rows.append(Reading(.note,t("track_no_samples"))) }
            rows.append(Reading(.note,t(track.receiptTimeline ? "track_receipt_axis" : "track_sample_axis")))
            rows.append(Reading(.note,t("track_clock_key")))
            rows.append(Reading(.note,t("track_interval_note")))
            return rows
        }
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
