import Foundation

/// A reading belongs to one immutable archive. Receipt ordinals and IDs must agree, even
/// when multiple observations share a coordinate, a timestamp, or a playback instant.
struct InspectorReviewMark: Identifiable, Equatable {
    enum Reading: String {
        case period, replay, spacing, changed, same, accuracy, sampled, received, reported, between, sources, isolated, rules, line

        @MainActor func caption(_ t: InspectorText) -> String {
            var text = t(title)
            switch self {
            case .changed: text += " · "+t("track_changed")
            case .same: text += " · "+t("track_unchanged")
            case .isolated: text += " · "+t("track_source_only")
            default: break
            }
            return text
        }

        var title: String {
            switch self {
            case .rules: return "track_rule_view"
            case .line: return "track_line"
            case .period: return "review_interval"
            case .replay: return "track_replay"
            case .spacing, .changed, .same: return "track_pair"
            case .accuracy: return "track_accuracy_info"
            case .sampled: return "track_sample_delta"
            case .received: return "track_receipt_delta"
            case .reported: return "track_reported_speed"
            case .between: return "track_between_speed"
            case .sources, .isolated: return "track_sources"
            }
        }
    }

    struct Target: Equatable {
        let id: UUID
        let recording: Bool
    }

    let id: UUID
    let reading: Reading
    let first, last: Int
    let startID, endID: String
    // Only an interpolated replay frame needs a clock. Never persist its computed coordinate.
    let frame: Int64?
    var name: String
    var period: InspectorPeriodKey?
    var trial: InspectorTrial?
    /// Place an interval before its first receipt. Consecutive empty intervals share the
    /// same offset and stay in wall-clock order, even if they were marked in reverse.
    var directoryPosition: (Int,Int64) {
        let base = period?.range.lowerBound ?? 0
        let offset = first > 0 ? first-1 : 0
        let position = base <= Int.max-offset ? base+offset : Int.max
        return (position,reading == .period ? period?.start ?? .max : .max)
    }

    var readingKey: String { reading.rawValue + (trial.map { "@"+$0.key } ?? "") + (period.map { "/"+$0.key } ?? "") }

    static func interval(_ data: InspectorBackgroundSnapshot, index: Int) -> Self? {
        guard data.complete, data.ordered, data.periods.indices.contains(index),
              let key = InspectorPeriodKey(data.periods[index]) else { return nil }
        let rows = data.rows[key.range]
        return .init(id:UUID(),reading:.period,first:0,last:0,startID:rows.first?.id ?? "",
                     endID:rows.last?.id ?? "",frame:nil,name:"",period:key)
    }

    var span: ClosedRange<Int> { first...last }

    func matches(_ other: Self) -> Bool {
        if trial != nil || other.trial != nil {
            return readingKey == other.readingKey && trial?.identity == other.trial?.identity
        }
        return period == other.period && reading == other.reading && first == other.first && last == other.last && frame == other.frame &&
            startID == other.startID && endID == other.endID
    }

    private static func anchor(_ track: InspectorTrack, _ reading: Reading, _ from: Int, _ to: Int,
                               frame: Int64? = nil) -> Self {
        let a = track.stops[from].report, b = track.stops[to].report
        return Self(id:UUID(),reading:reading,first:a,last:b,startID:track.reports[a].id,
                    endID:track.reports[b].id,frame:frame,name:"",period:track.recording?.period)
    }

    static func replay(_ track: InspectorTrack, at index: Int, frame: Int64?) -> Self? {
        let to = frame == nil ? index : index+1
        guard track.stops.indices.contains(index), track.stops.indices.contains(to) else { return nil }
        if let frame {
            let a = track.stops[index], b = track.stops[to]
            guard a.section == b.section, a.progressMs < frame, frame < b.progressMs else { return nil }
        }
        return anchor(track,.replay,index,to,frame:frame)
    }

    static func analysis(_ focus: InspectorTrackProfile.Focus) -> Self? {
        let reading: Reading
        switch focus.metric {
        case .spacing: reading = focus.filter == .all ? .spacing : focus.filter == .same ? .same : .changed
        case .accuracy: reading = .accuracy
        case .intervals: reading = focus.clock == .sampled ? .sampled : .received
        case .speed: reading = focus.speed == .reported ? .reported : .between
        case .sources: reading = focus.isolated ? .isolated : .sources
        }
        if focus.singlePoint { return anchor(focus.track,reading,focus.point,focus.point) }
        guard let pair = focus.displayedPair else { return nil }
        return anchor(focus.track,reading,pair.end-1,pair.end)
    }

    struct Position {
        let point: Int
        let frame: Int64?
        let focus: InspectorTrackProfile.Focus?
        var calculation: InspectorTrial.Calculation?
    }

    /// Offset by receipt order, not journal event number. Rebase an estimated frame only on
    /// exactly the same clock and endpoints. Re-resolve the metric against the full profile.
    func inRecording(from local: InspectorTrack, to full: InspectorTrack) -> Position? {
        guard trial == nil, let period, let source = local.recording, let destination = full.recording,
              source.id == destination.id, destination.period == nil, let position = resolve(in:local),
              period.range.upperBound <= full.reports.count else { return nil }
        let a = period.range.lowerBound+first, b = period.range.lowerBound+last
        var progress: Int64?
        if let frame {
            guard local.receiptTimeline == full.receiptTimeline, let i = full.reports.stop(a),
                  let j = full.reports.stop(b), j == i+1, full.stops[i].timeMs == local.stops[position.point].timeMs,
                  full.stops[j].timeMs == local.stops[position.point+1].timeMs else { return nil }
            progress = full.stops[i].progressMs + (frame-local.stops[position.point].progressMs)
        }
        return Self(id:id,reading:reading,first:a,last:b,startID:startID,endID:endID,frame:progress,name:name)
            .resolve(in:full)
    }

    /// Never substitute a nearby pair, a new maximum, or the same clock in another segment.
    func resolve(in track: InspectorTrack) -> Position? {
        guard period == track.recording?.period, first > 0, last >= first, last <= track.reports.count,
              track.reports[first].id == startID, track.reports[last].id == endID,
              let a = track.reports.stop(first), let b = track.reports.stop(last) else { return nil }
        if let trial {
            guard trial.valid(track,span:span), let point = track.reports.stop(trial.report) else { return nil }
            return .init(point:point,frame:nil,focus:nil)
        }
        if reading == .replay {
            guard let restored = Self.replay(track,at:a,frame:frame), matches(restored) else { return nil }
            return .init(point:a,frame:frame,focus:nil)
        }
        var focus = InspectorTrackProfile.Focus(track:track)
        focus.compare(reading == .same ? .same : reading == .changed ? .changed : .all,at:b)
        switch reading {
        case .spacing, .changed, .same: break
        case .accuracy: focus.metric = .accuracy
        case .sampled, .received:
            focus.metric = .intervals
            focus.clock = reading == .received ? .received : .sampled
        case .reported, .between:
            focus.metric = .speed
            focus.speed = reading == .reported ? .reported : .between
        case .sources, .isolated:
            focus.metric = .sources
            focus.isolated = reading == .isolated
        case .period, .replay, .rules, .line: return nil
        }
        if focus.singlePoint { focus.select(b) }
        guard let restored = Self.analysis(focus), matches(restored) else { return nil }
        return .init(point:b,frame:nil,focus:focus)
    }
}
