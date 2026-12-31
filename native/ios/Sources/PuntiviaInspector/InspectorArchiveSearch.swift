import Foundation

/// Use the same labels as the directory, even after a user supplies a custom name.
struct InspectorArchiveSearch {
    let t: InspectorText
    private let clock = DateFormatter()
    private let term: String

    init(_ search: String, t: InspectorText) {
        self.t = t
        term = Self.fold(search)
        clock.locale = Locale(identifier:"en_US_POSIX")
        clock.dateFormat = term.contains(".") ? "yyyy-MM-dd HH:mm:ss.SSS" : "yyyy-MM-dd HH:mm:ss"
    }

    private static func fold(_ value: String) -> String {
        value.lowercased().replacingOccurrences(of:"‑",with:"-").replacingOccurrences(of:"wi-fi",with:"wifi")
    }

    func matches(_ item: inout InspectorRecordingArchive.Item) -> Bool {
        if let name = item.name, Self.fold(name).contains(term) { return true }
        if let s = item.saved {
            var labels = [s.code,s.caption(t)].compactMap { $0 }
            if let source = s.source { labels.append(InspectorHistoryText(t:t).source(source)) }
            if !s.request { labels.append(t("history_"+s.category)) }
            if s.same { labels.append(t("reading_same")) }
            if s.request && s.count == 0 { labels.append(t(s.total == 0 ? "archive_no_reports":"archive_no_details")) }
            if let found = labels.first(where:{ Self.fold($0).contains(term) }) {
                item.match = found
                return true
            }
        }
        return clock.string(from:Date(timeIntervalSince1970:Double(item.started)/1000)).contains(term)
    }
}
