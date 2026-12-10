import Foundation
import PuntiviaLocation
import UIKit

struct InspectorText {
    private let bundle: Bundle
    let usesChineseLabels: Bool
    let locale: Locale

    init(locale: Locale?) {
        self.locale = locale ?? .autoupdatingCurrent
        let preferences = locale.map { [$0.identifier] } ?? Bundle.module.preferredLocalizations
        let language =
            Bundle.preferredLocalizations(from: ["en", "zh-Hans"], forPreferences: preferences).first ?? "en"
        usesChineseLabels = language == "zh-Hans"
        if let path = Bundle.module.path(forResource: language, ofType: "lproj"), let localized = Bundle(path: path) {
            bundle = localized
        } else {
            bundle = .module
        }
    }
    func callAsFunction(_ key: String) -> String { bundle.localizedString(forKey: key, value: nil, table: nil) }
    func row(_ key: String, _ value: String) -> String { self(key) + "   " + value }
    func point(_ p: GeoPoint) -> String {
        InspectorCoordinateText.format(p) + "  ·  " + p.coordinateSystem.displayName
    }
    func clock(_ date: Date) -> String {
        date.formatted(Date.FormatStyle(date: .omitted, time: .standard).locale(locale))
    }
    func preciseClock(_ date: Date) -> String {
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.dateFormat = "HH:mm:ss.SSS"
        return formatter.string(from: date)
    }
    func time(_ ms: Int64) -> String { clock(Date(timeIntervalSince1970: Double(ms) / 1000)) }
    func distance(_ meters: Double) -> String {
        String(format: meters >= 1000 ? "%.1f km" : "%.0f m", locale: locale, meters >= 1000 ? meters / 1000 : meters)
    }
    func duration(_ seconds: Int) -> String {
        let format = DateComponentsFormatter(); format.unitsStyle = .abbreviated
        format.allowedUnits = seconds < 60 ? [.second] : seconds < 3600 ? [.minute] : [.hour, .minute]
        var calendar = Calendar.current; calendar.locale = locale; format.calendar = calendar
        return format.string(from: TimeInterval(seconds)) ?? "\(seconds) s"
    }
    func historyTime(_ ms: Int64) -> String {
        Date(timeIntervalSince1970: Double(ms) / 1000).formatted(Date.FormatStyle(date: .numeric, time: .standard).locale(locale))
    }
    func historyOutcome(_ outcome: String) -> String {
        let names = ["fixAccepted": "history_accepted", "coordinateRejected": "history_invalid_coordinate",
                     "networkCacheReplay": "history_cached", "sampleTimeRepeated": "history_duplicate",
                     "sampleOutOfOrder": "history_out_of_order"]
        return self(names[outcome] ?? "history_error")
    }
    func accuracy(_ fix: LocationFix) -> String {
        fix.horizontalAccuracyMeters.map { String(format: "± %.0f m", locale: locale, $0) } ?? self("unknown")
    }
    func observations(_ fix: LocationFix, heading: Double?) -> [(String, String)] {
        var values = [("source", self(fix.details.source == .system ? "system_source" : "unknown")),
                      ("environment", self(fix.details.environment == .indoor ? "indoor" : "undetermined")),
                      ("sampled", fix.sampledAtMs.map(time) ?? self("unknown")), ("received", time(fix.receivedAtMs))]
        if let heading { values.append(("device_heading", String(format: "%.0f°", heading))) }
        if let v = fix.details.altitudeMeters { values.append(("altitude", String(format: "%.1f m", v))) }
        if let v = fix.details.speedMetersPerSecond { values.append(("speed", String(format: "%.1f m/s", v))) }
        if let v = fix.details.courseDegrees { values.append(("course", String(format: "%.0f°", v))) }
        if let floor = fix.details.floor { values.append(("floor", floor)) }
        return values
    }
    /// Keep transiently missing measurements in place without presenting an old value as current.
    func mapObservations(_ fix: LocationFix, heading: Double?, retained: inout Set<String>) -> [(String, String)] {
        let values = Dictionary(uniqueKeysWithValues: observations(fix, heading: heading))
        let order = ["source", "environment", "device_heading", "altitude", "speed", "course", "floor"]
        retained.formUnion(["source", "environment", "device_heading", "altitude", "speed", "course"])
        retained.formUnion(values.keys)
        return order.filter { retained.contains($0) }.map { key in
            (key, values[key] ?? self(key == "device_heading" ? "runtime_unavailable" : "field_absent"))
        }
    }
    func sample(_ fix: LocationFix?) -> String {
        guard let fix else { return self("no_fix") }
        return ([point(fix.coordinate), row("accuracy", accuracy(fix))] + observations(fix, heading: nil).map(row)).joined(separator: "\n")
    }
    func problem(_ p: LocationProblem) -> String {
        ([p.stage, p.code] + [p.nativeDomain, p.nativeCode.map(String.init)].compactMap { $0 }).joined(
            separator: " · ")
    }
    func eventName(_ stage: String) -> String {
        let names = ["providerFailed":"history_event_failure","permissionDenied":"history_event_denied","servicesDisabled":"history_event_services","consentRequired":"history_event_consent","missingKey":"history_event_key","providerCallback":"history_event_callback","configurationConflict":"history_event_conflict","backgroundModeMissing":"history_event_background","invalidTimeout":"history_event_timeout_invalid","timeout":"first_timeout","coordinateSystemUnavailable":"attempt_rejected","sampleTimeRepeated":"history_duplicate","sampleOutOfOrder":"history_out_of_order","networkCacheReplay":"history_cached","checkingPermission":"history_event_permission","authenticationResult":"history_event_auth","requestCancelled":"history_event_cancel","joinedProvider":"history_event_join","watchStale":"history_event_stale","watchRecovered":"history_event_recovered","recoveryRestart":"history_event_restart","recoveryRequest":"history_event_retry","singleRetry":"history_event_single_retry","indoorRequested":"history_event_indoor","invalidFix":"history_event_invalid","supplementUnavailable":"history_event_supplement",
                     "initializing": "attempt_init", "coordinateRejected": "attempt_rejected",
                     "providerUnavailable": "attempt_unavailable", "fixAccepted": "first_accepted",
                     "providerStarted": "provider_started",
                     "providerStopped": "provider_stopped",
                     "authenticating": "auth_check",
                     "authenticationFailed": "auth_failed",
                     "firstFixTimeout": "first_timeout"]
        return names[stage].map { self($0) } ?? stage
    }
    func event(_ e: DiagnosticEvent) -> String {
        let source = e.attempt == 0 ? "map" : "#\(e.attempt)"
        return "\(clock(e.recordedAt))   \(source)  +\(e.elapsedMs) ms  \(e.stage)"
            + (e.nativeCode.map { " · \($0)" } ?? "")
    }
    func firstFixTime(_ entries: [DiagnosticEvent]) -> String {
        guard let attempt = entries.last(where: { $0.stage == "fixAccepted" })?.attempt,
            let first = entries.first(where: { $0.stage == "fixAccepted" && $0.attempt == attempt })
        else { return "—" }
        return String(format: "%.2f s", locale: locale, Double(first.elapsedMs) / 1000)
    }
    func timeline(_ entries: [DiagnosticEvent]) -> String {
        guard !entries.isEmpty else { return self("none") }
        var lines = [String]()
        if let first = entries.first(where: \.failure) { lines.append(row("first_error", event(first))) }
        if let last = entries.last(where: { $0.failure && $0.nativeCode == 505 }) {
            lines.append(row("last505", event(last)))
        }
        if let latest = entries.last(where: { $0.stage == "fixAccepted" }),
            let first = entries.first(where: { $0.attempt == latest.attempt && $0.stage == "fixAccepted" })
        {
            lines.append(row("first_fix", event(first)))
        }
        return (lines + [self("history")] + entries.suffix(10).reversed().map(event)).joined(separator: "\n")
    }
}

extension CoordinateSystem {
    var displayName: String {
        switch self { case .gcj02: return "GCJ-02"; case .bd09ll: return "BD-09LL"; case .wgs84: return "WGS-84" }
    }
}
