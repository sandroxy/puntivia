import Foundation

/// History labels derive from the saved record, never from today's runtime configuration.
struct InspectorHistoryText {
    let t: InspectorText
    func date(_ ms: Int64, precise: Bool = false) -> String {
        let f = DateFormatter()
        f.locale = t.locale
        f.dateFormat = precise ? "yyyy-MM-dd HH:mm:ss.SSS" : "yyyy-MM-dd"
        return f.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }
    private static func timeFormat(_ pattern: String) -> DateFormatter {
        let format = DateFormatter()
        format.locale = Locale(identifier: "en_US_POSIX")
        format.timeZone = .autoupdatingCurrent
        format.dateFormat = pattern
        return format
    }
    private static let seconds = timeFormat("HH:mm:ss")
    private static let milliseconds = timeFormat("HH:mm:ss.SSS")

    func readingTime(_ ms: Int64, precise: Bool) -> String {
        let format = precise ? Self.milliseconds : Self.seconds
        return format.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }
    func interrupted(_ r: InspectorHistoryRecord) -> Bool {
        r.isRequest && r.fields["endedAtMs"] == nil && r.fields["session"] != InspectorHistory.session
    }
    func status(_ r: InspectorHistoryRecord) -> String {
        if r.isRequest { return t(interrupted(r) ? "history_interrupted" : "history_" + r.outcome) }
        return t("history_" + r.category)
    }
    func summary(_ r: InspectorHistoryRecord) -> String {
        if r.isRequest {
            return t(r.fields["profile"] == "single" ? "profile_once" : "profile_watch") + " · "
                + t(r.fields["origin"] == "map" ? "history_map_request" : "history_caller_request")
        }
        let address = r.fields["address"].flatMap { $0.isEmpty ? nil : $0 }
        if r.category != "accepted" { return reason(r) + (address.map { " · " + $0 } ?? "") }
        return address ?? source(r.fields["source"])
    }
    func reason(_ r: InspectorHistoryRecord) -> String {
        r.category == "error" ? t.eventName(r.outcome) + (r.fields["nativeCode"].map { " · " + $0 } ?? "") : t.historyOutcome(r.outcome)
    }
    func source(_ raw: String?) -> String {
        let map = [
            "system": "system_source", "gnss": "history_source_gnss", "wifi": "history_source_wifi", "cellular": "history_source_cellular", "network": "history_source_network",
            "offline": "history_source_offline", "cache": "history_source_cache",
        ]
        return raw.flatMap { map[$0.lowercased()] }.map(t.callAsFunction) ?? t("unknown")
    }
    func number(_ r: InspectorHistoryRecord, _ key: String, unit: String, decimals: Int = 1) -> String {
        guard let value = r.fields[key].flatMap(Double.init), value.isFinite else {
            return t(r.fields["snapshotVersion"] == nil ? "history_not_recorded" : "field_absent")
        }
        return String(format: "%.*f", locale: t.locale, decimals, value) + unit
    }
    func accuracy(_ r: InspectorHistoryRecord) -> String? {
        guard let value = r.fields["accuracyMeters"].flatMap(Double.init), value.isFinite, value >= 0 else {
            return nil
        }
        return String(format: "±%.1f m", locale: t.locale, value)
    }
}
