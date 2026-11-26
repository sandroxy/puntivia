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
        String(
            format: "%.6f, %.6f  ·  %@", locale: Locale(identifier: "en_US_POSIX"), p.latitude, p.longitude,
            p.coordinateSystem.rawValue)
    }
    func clock(_ date: Date) -> String {
        date.formatted(Date.FormatStyle(date: .omitted, time: .standard).locale(locale))
    }
    func time(_ ms: Int64) -> String { clock(Date(timeIntervalSince1970: Double(ms) / 1000)) }
    func accuracy(_ fix: LocationFix) -> String {
        fix.horizontalAccuracyMeters.map { String(format: "± %.0f m", locale: locale, $0) } ?? self("unknown")
    }
    func sample(_ fix: LocationFix?) -> String {
        guard let fix else { return self("no_fix") }
        var lines = [point(fix.coordinate), row("accuracy", accuracy(fix)),
                     row("source", self(fix.details.source == .system ? "system_source" : "unknown")),
                     row("environment", self(fix.details.environment == .indoor ? "indoor" : "undetermined"))]
        if let floor = fix.details.floor { lines.append(row("floor", floor)) }
        return (lines + [
            row("sampled", fix.sampledAtMs.map(time) ?? self("unknown")),
            row("received", time(fix.receivedAtMs)),
        ]).joined(separator: "\n")
    }
    func problem(_ p: LocationProblem) -> String {
        ([p.stage, p.code] + [p.nativeDomain, p.nativeCode.map(String.init)].compactMap { $0 }).joined(
            separator: " · ")
    }
    func event(_ e: DiagnosticEvent) -> String {
        let source = e.attempt == 0 ? "map" : "#\(e.attempt)"
        return "\(clock(e.recordedAt))   \(source)  +\(e.elapsedMs) ms  \(e.stage)"
            + (e.nativeCode.map { " · \($0)" } ?? "")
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

extension UIColor {
    static let pvAccent = UIColor {
        $0.userInterfaceStyle == .dark
            ? UIColor(red: 0.50, green: 0.87, blue: 0.75, alpha: 1)
            : UIColor(red: 0.02, green: 0.37, blue: 0.28, alpha: 1)
    }
    static let pvCanvas = UIColor {
        $0.userInterfaceStyle == .dark
            ? UIColor(red: 0.06, green: 0.10, blue: 0.09, alpha: 1)
            : UIColor(red: 0.93, green: 0.95, blue: 0.94, alpha: 1)
    }
}
