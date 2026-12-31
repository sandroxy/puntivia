import Foundation

/// Report numbers are one-based within this snapshot. The SDK sequence and the stop index are independent.
struct InspectorTrackReports {
    static let pageSize = 24
    struct Entry {
        let id, category, outcome: String
        let received: Int64
        let sampled: Int64?
        let accuracy, speedMetersPerSecond: Double?
        let source, code, attempt, session: String?

        init(_ record: InspectorHistoryRecord) {
            id = record.id
            category = record.category
            outcome = record.outcome
            received = record.receivedAtMs
            let f = record.fields
            source = f["source"]
            code = f["nativeCode"]
            attempt = f["attempt"]
            session = f["session"]
            sampled = f["sampledAtMs"].flatMap(Int64.init).flatMap { $0 >= 0 ? $0 : nil }
            speedMetersPerSecond = f["speedMetersPerSecond"].flatMap(Double.init).flatMap { $0.isFinite && $0 >= 0 ? $0 : nil }
            accuracy = f["accuracyMeters"].flatMap(Double.init).flatMap { $0.isFinite && $0 >= 0 ? $0 : nil }
        }

        func groups(with next: Entry) -> Bool {
            category == "discarded" && session != nil && session == next.session
                && attempt != nil && attempt == next.attempt && outcome == next.outcome
                && source == next.source && code == next.code
        }
    }

    /// Differences use the two saved clocks independently, including zero and reversed readings.
    struct Interval {
        let sampled: Int64?
        let received: Int64
        init(_ a: Entry, _ b: Entry) {
            if let start = a.sampled, let end = b.sampled { sampled = end - start }
            else { sampled = nil }
            received = b.received - a.received
        }
    }

    struct Counts {
        var accepted = 0, discarded = 0, failed = 0
    }
    let recording: InspectorRecordingIndex?
    private let entries: [Entry]
    private let stops: [Int?]
    var count: Int { entries.count }
    init(entries: [Entry], stops: [InspectorTrack.Stop], recording: InspectorRecordingIndex? = nil) {
        self.recording = recording
        self.entries = entries
        var index = [Int?](repeating:nil,count:entries.count)
        for (i,p) in stops.enumerated() { index[p.report-1] = i }
        self.stops = index
    }

    subscript(report: Int) -> Entry { entries[report-1] }
    func stop(_ report: Int) -> Int? { stops[report-1] }

    func spansDays(_ span: ClosedRange<Int>,calendar: Calendar = .autoupdatingCurrent) -> Bool {
        func date(_ ms: Int64) -> Date { Date(timeIntervalSince1970:Double(ms)/1000) }
        let first = date(self[span.lowerBound].received)
        return span.contains { n in
            let row = self[n]
            if !calendar.isDate(date(row.received),inSameDayAs:first) { return true }
            return row.sampled.map { !calendar.isDate(date($0),inSameDayAs:first) } ?? false
        }
    }

    func counts(_ span: ClosedRange<Int>) -> Counts {
        var result = Counts()
        for n in span {
            switch self[n].category {
            case "accepted": result.accepted += 1
            case "discarded": result.discarded += 1
            default: result.failed += 1
            }
        }
        return result
    }

    func page(_ range: ClosedRange<Int>, index: Int) -> ClosedRange<Int> {
        let start = range.lowerBound + index*Self.pageSize
        return start...min(start+Self.pageSize-1,range.upperBound)
    }

    /// Align a page boundary to the first focused report. Every receipt still appears exactly once.
    struct Pages {
        private let range: ClosedRange<Int>
        private let inset: Int
        let count: Int

        init(_ range: ClosedRange<Int>, focus: ClosedRange<Int>?) {
            self.range = range
            let leading = focus.map { ($0.lowerBound-range.lowerBound)%pageSize } ?? 0
            inset = leading==0 || range.count<=pageSize ? 0 : pageSize-leading
            count = (inset+range.count+pageSize-1)/pageSize
        }

        func index(_ n: Int) -> Int { (n-range.lowerBound+inset)/pageSize }
        func at(_ index: Int) -> ClosedRange<Int> {
            let start = range.lowerBound+index*pageSize-inset
            return max(range.lowerBound,start)...min(start+pageSize-1,range.upperBound)
        }
    }

    func rows(_ page: ClosedRange<Int>, focus: ClosedRange<Int>? = nil) -> [ClosedRange<Int>] {
        var rows = [ClosedRange<Int>]()
        var start = page.lowerBound
        while start <= page.upperBound {
            var end = start
            while end < page.upperBound, self[start].groups(with:self[end+1]) {
                if let focus, focus.contains(end) != focus.contains(end+1) { break }
                if let recording, recording.address(end+1).ordinal != recording.address(end).ordinal+1 { break }
                end += 1
            }
            if end-start < 2 { end = start }
            rows.append(start...end)
            start = end+1
        }
        return rows
    }
}
