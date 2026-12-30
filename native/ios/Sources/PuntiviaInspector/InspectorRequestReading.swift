import Foundation
import SQLite3

/// One observation scope, two independent page cursors. Only the history home needs this projection.
struct InspectorRequestReading {
    typealias Record = InspectorHistoryRecord

    struct Card {
        let request: Record
        let retained, accepted, discarded: Int
        let arrival: Double?
        let samePosition: Bool
        let source: String?
        let accuracy: Double?
        let timing: InspectorHistoryActivity.Span?
        let preview: InspectorRecordingPreview

        init(_ request: Record, reader: InspectorTrack.Reader, path: [InspectorTrack.Vertex]) {
            self.request = request
            let reports = reader.entries
            retained = reports.count
            var start = request.receivedAtMs
            var end = request.fields["endedAtMs"].flatMap(Int64.init) ?? start
            var latest: InspectorTrackReports.Entry?
            var used = 0, skipped = 0
            let first = start, finalTime = end
            for entry in reports {
                start = min(start,entry.received)
                end = max(end,entry.received)
                if entry.category == "accepted" { used += 1; latest = entry }
                if entry.category == "discarded" { skipped += 1 }
            }
            // Never estimate a position along an interval with an unknown or reversed end.
            arrival = reports.count == 1 && end == finalTime && start == first && finalTime > first
                ? Double(reports[0].received-first)/Double(finalTime-first) : nil
            discarded = skipped
            accepted = used
            accuracy = latest?.accuracy
            source = latest?.source
            samePosition = path.count > 1 && path.count == used && path.allSatisfy {
                $0.point.coordinateSystem == path[0].point.coordinateSystem &&
                    $0.point.latitude == path[0].point.latitude && $0.point.longitude == path[0].point.longitude
            }
            timing = end > start ? InspectorHistoryActivity.Span(start,end) : nil
            preview = InspectorRecordingPreview(started: start, until: end, reports: reports, path: path)
        }
    }

    // Requests are updated in place. Freeze only open payloads and directory membership.
    struct Directory {
        var ordered = [String]()
        var outside = Set<String>()
        var open = [String: Record]()
        let revision: Int
    }

    var rows = [Record]()
    var cards = [String: Card]()
    var matches = [String: Int]()
    var from, until: Int64?
    let narrowed: Bool
    let total, offset: Int
    let latest: Record?
    let directory: Directory
    let retention: Int64
}
