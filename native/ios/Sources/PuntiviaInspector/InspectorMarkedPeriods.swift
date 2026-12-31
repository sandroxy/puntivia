import Foundation

/// Resolve only the distinct intervals that contain readings, off the UI thread. Neither
/// the playback clock nor a local report number can identify an interval on its own.
struct InspectorMarkedPeriods {
    let data: InspectorBackgroundSnapshot
    private var indexes = [String:Int]()
    private var tracks = [Int:InspectorTrack]()

    init(_ archive: InspectorRecordingArchive, _ capture: InspectorRecording.Capture,
         marks: [InspectorReviewMark]) throws {
        let snapshot = try capture.distribution(archive)
        data = snapshot
        for (index,part) in snapshot.periods.enumerated() {
            if let key = InspectorPeriodKey(part) { indexes[key.key] = index }
        }
        for mark in marks where mark.reading != .period {
            guard let key = mark.period, let i = indexes[key.key], tracks[i] == nil else { continue }
            tracks[i] = try capture.review(archive,period:snapshot.periods[i])
        }
    }

    func index(_ mark: InspectorReviewMark) -> Int? {
        guard let key = mark.period, let i = indexes[key.key] else { return nil }
        if mark.reading == .period && InspectorReviewMark.interval(data,index:i)?.matches(mark) != true { return nil }
        return i
    }

    func track(_ mark: InspectorReviewMark) -> InspectorTrack? {
        guard mark.reading != .period, let i = index(mark) else { return nil }
        return tracks[i]
    }
}
