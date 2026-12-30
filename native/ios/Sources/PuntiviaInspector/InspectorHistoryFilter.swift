import Foundation

/// Immutable query scope and the upper row boundary of a reader's current snapshot.
struct InspectorHistoryFilter {
    enum Range: Int, CaseIterable {
        case all, hour, day, today, week, fiveMinutes, halfHour

        var duration: Int64? {
            switch self {
            case .all, .today: return nil
            case .fiveMinutes: return 300_000
            case .halfHour: return 1_800_000
            case .hour: return 3_600_000
            case .day: return 86_400_000
            case .week: return 604_800_000
            }
        }
        func start(at now: Int64, calendar: Calendar) -> Int64? {
            switch self {
            case .all: return nil
            case .fiveMinutes, .halfHour, .hour, .day, .week: return duration.map { now - $0 }
            case .today:
                let date = Date(timeIntervalSince1970: Double(now) / 1000)
                return Int64(calendar.startOfDay(for: date).timeIntervalSince1970 * 1000)
            }
        }
    }

    var focus: ObservationFocus?
    var range: Range?
    var category: String?, source: String?, outcome: String?, task: String?, request: String?
    var from: Int64?, until: Int64?, ceiling: Int64?
    var requests = false
    // A new snapshot moves relative windows. Pagination retains the original lower bound.
    func refreshed(at now: Int64, calendar: Calendar = .current) -> Self {
        var next = self
        next.ceiling = nil
        next.focus = nil
        if let range { next.from = range.start(at: now, calendar: calendar) }
        return next
    }
}
