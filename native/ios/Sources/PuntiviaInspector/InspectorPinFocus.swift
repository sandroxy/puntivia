import Foundation

/// A single observation value in native units, never an alternate playback source.
/// Titles come from the live mark, and measurement labels follow the current language.
struct InspectorPinFocus {
    let mark: InspectorReviewMark
    let preview: String

    static func make(_ mark: InspectorReviewMark, _ position: InspectorReviewMark.Position?) -> Self {
        var value: String?
        if let focus = position?.focus {
            let track = focus.track
            switch focus.metric {
            case .spacing: value = focus.pair.map { String($0.meters) }
            case .accuracy: value = track.stops[focus.point].accuracy.map { String($0) }
            case .intervals: value = focus.intervalIndex.flatMap { track.profile.intervals[focus.clock].values[$0] }.map { String($0) }
            case .speed: value = focus.selection.flatMap { track.profile.speeds[focus.speed].values[$0] }.map { String($0) }
            case .sources: value = focus.source.label.rawValue
            }
        } else if let position { value = String(position.point+1) }
        return Self(mark:mark,preview:value ?? "")
    }

    @MainActor func title(_ t: InspectorText) -> String {
        if !mark.name.isEmpty { return mark.name }
        if mark.reading == .period, let part = mark.period { return t(part.phaseTitle) }
        return mark.reading.caption(t)
    }

    @MainActor func context(_ t: InspectorText) -> String? {
        let metric = mark.name.isEmpty || mark.reading == .period ? nil : mark.reading.caption(t)
        guard let part = mark.period, mark.reading != .period || !mark.name.isEmpty else { return metric }
        return t(part.phaseTitle)+(metric.map { " · "+$0 } ?? "")
    }

    @MainActor func detail(_ t: InspectorText) -> String {
        (context(t).map { $0+" · " } ?? "")+value(t)
    }

    @MainActor func value(_ t: InspectorText) -> String {
        func grouped(_ value: String) -> String { value.replacingOccurrences(of:" ",with:"\u{00a0}") }
        if let trial = mark.trial {
            if trial.base == .rules { return t(trial.decision.title)+" · "+grouped("\(trial.original) → \(trial.result)") }
            return grouped(InspectorTrackAnalysis.distance(trial.tolerance))+" · "+grouped(String(format:t("pin_vertices"),trial.result))
        }
        if mark.reading == .period, let part = mark.period {
            let count = part.range.count
            let reports = grouped(String(format:t(count == 1 ? "archive_one_count" : "archive_count"),count))
            return InspectorHistoryText(t:t).readingTime(part.start,precise:false)+" · "+reports
        }
        guard !preview.isEmpty else { return t(mark.reading == .between ? "track_speed_missing" : "track_report_missing") }
        let invalid = t("review_inactive")
        switch mark.reading {
        case .replay:
            if let frame = mark.frame { return t("review_frame")+" · "+grouped(InspectorReportSheet.interval(frame)) }
            return t("review_point")+" "+preview
        case .accuracy: return Double(preview).map { "±"+grouped(InspectorTrackAnalysis.distance($0)) } ?? invalid
        case .spacing, .same, .changed: return Double(preview).map(InspectorTrackAnalysis.distance).map(grouped) ?? invalid
        case .sampled, .received: return Int64(preview).map(InspectorReportSheet.interval).map(grouped) ?? invalid
        case .reported, .between: return Double(preview).map(InspectorTrackSpeeds.format).map(grouped) ?? invalid
        case .sources, .isolated: return InspectorTrackSourcePlot.name(InspectorTrackSources.label(preview),t)
        case .period, .rules, .line: return invalid
        }
    }
}
