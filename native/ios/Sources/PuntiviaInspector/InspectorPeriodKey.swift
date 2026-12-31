import Foundation

/// A sealed recording's phase boundary uses wall time and a half-open range of receipt offsets.
/// An empty interval is addressable even when it has no playback clock or observation ID.
struct InspectorPeriodKey: Equatable {
    typealias Period = InspectorBackgroundSnapshot.Period
    let start, end: Int64
    let range: Range<Int>
    let background: Bool

    init?(_ period: Period) {
        guard period.phase == .background || period.phase == .foreground else { return nil }
        start = period.start
        end = period.end
        range = period.range
        background = period.phase == .background
    }

    var phaseTitle: String { background ? "review_phase_back" : "review_phase_front" }

    // Qualify the existing unique reading key. Unqualified readings keep their full-record meaning.
    var key: String { "\(background ? "b":"f")/\(start)/\(end)/\(range.lowerBound)/\(range.upperBound)" }

    init?(key: String) {
        let fields = key.split(separator:"/",omittingEmptySubsequences:false)
        guard fields.count == 5, fields[0] == "b" || fields[0] == "f",
              let from = Int64(fields[1]), let until = Int64(fields[2]), from <= until,
              let first = Int(fields[3]), let limit = Int(fields[4]), first >= 0, first <= limit else { return nil }
        start = from
        end = until
        background = fields[0] == "b"
        range = first..<limit
    }

    func caption(_ t: InspectorText) -> String {
        t(phaseTitle)+"  ·  "+rangeText(t)
    }

    func rangeText(_ t: InspectorText) -> String {
        let clock = InspectorHistoryText(t:t)
        let cross = clock.date(start) != clock.date(end)
        let precise = end-start < 1000
        return cross ? clock.date(start,precise:true)+" –\n"+clock.date(end,precise:true) :
            clock.readingTime(start,precise:precise)+" – "+clock.readingTime(end,precise:precise)
    }
}
