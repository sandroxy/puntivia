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
        let environment = fix.details.environment
        var values = [("source", InspectorHistoryText(t: self).source(fix.details.source.rawValue)),
                      ("environment", self(environment == .indoor ? "indoor" : environment == .outdoor ? "history_outdoor" : "undetermined")),
                      ("sampled", fix.sampledAtMs.map(time) ?? self("unknown")), ("received", time(fix.receivedAtMs))]
        if let heading { values.append(("device_heading", String(format: "%.0f°", heading))) }
        if let v = fix.details.altitudeMeters { values.append(("altitude", String(format: "%.1f m", v))) }
        if let v = fix.details.speedMetersPerSecond { values.append(("speed", String(format: "%.1f m/s", v))) }
        if let v = fix.details.courseDegrees { values.append(("course", String(format: "%.0f°", v))) }
        if let floor = fix.details.floor { values.append(("floor", floor)) }
        return values
    }
    struct MapSample {
        let observations: [(String, String)]
        let unavailable: Set<String>
        let sampled: String?
        let received: String
        let interval: String?
    }
    /// Keep row positions across updates, never a previous measurement. Availability comes
    /// from the fix itself so a measured zero is distinct from any localized missing label.
    func mapSample(_ fix: LocationFix, heading: Double?, retained: inout Set<String>) -> MapSample {
        let values = Dictionary(uniqueKeysWithValues: observations(fix, heading: heading))
        let order = ["source", "environment", "floor", "device_heading", "course", "speed", "altitude"]
        if values["floor"] != nil { retained.insert("floor") }
        let rows = order.filter { $0 != "floor" || retained.contains($0) }.map { key in
            (key, values[key] ?? self(key == "device_heading" ? "runtime_unavailable" : "field_absent"))
        }
        var unavailable = Set(order.filter { values[$0] == nil })
        if fix.details.source == .unknown { unavailable.insert("source") }
        if fix.details.environment == .unknown { unavailable.insert("environment") }
        let clock = InspectorHistoryText(t: self)
        return MapSample(
            observations: rows, unavailable: unavailable,
            sampled: fix.sampledAtMs.map { clock.readingTime($0, precise: true) },
            received: clock.readingTime(fix.receivedAtMs, precise: true),
            interval: fix.sampledAtMs.map { mapInterval(sampled: $0, received: fix.receivedAtMs) })
    }
    /// Keep millisecond precision for cached fixes too. Clock skew can reverse the two timestamps.
    private func mapInterval(sampled: Int64, received: Int64) -> String {
        let ms = NSDecimalNumber(decimal: abs(Decimal(received) - Decimal(sampled))).uint64Value
        let duration: String
        if ms < 1000 {
            duration = "\(ms) ms"
        } else {
            let seconds = "\(ms / 1000 % 60)." + String(format: "%03d", Int(ms % 1000))
            let minutes = String(ms / 60_000 % 60)
            if ms >= 3_600_000 {
                duration = String(format: self("map_elapsed_hours"), String(ms / 3_600_000), minutes, seconds)
            } else if ms >= 60_000 {
                duration = String(format: self("map_elapsed_minutes"), minutes, seconds)
            } else {
                duration = String(format: self("map_elapsed_seconds"), seconds)
            }
        }
        return String(format: self(received < sampled ? "map_early_receipt" : "map_time_difference"), duration)
    }
    func sample(_ fix: LocationFix?) -> String {
        guard let fix else { return self("no_fix") }
        return ([point(fix.coordinate), row("accuracy", accuracy(fix))] + observations(fix, heading: nil).map(row)).joined(separator: "\n")
    }
    func problem(_ p: LocationProblem) -> String {
        ([p.stage, p.code] + [p.nativeDomain, p.nativeCode.map(String.init)].compactMap { $0 }).joined(
            separator: " · ")
    }
    func serviceEvent(_ stage:String) -> String {
        switch stage {
        case "joinedProvider": return self("run_joined")
        case "requestCancelled": return self("run_cancelled")
        case "mapAuthentication": return self("journal_map_auth")
        case "offlineMap": return self("journal_offline")
        case "mapUtilities": return self("journal_utilities")
        case "reverseGeocodeAuthentication": return self("journal_geocode")
        case "sdkDiagnostic": return self("journal_diagnostic")
        default: return eventName(stage)
        }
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
