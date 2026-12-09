import BaiduMapAPI_Base
import Combine
import Darwin
import PuntiviaLocation
import UIKit

/// One explicit read supplies both the visible values and copied text. No location work or monitoring is started.
@MainActor final class InspectorRuntimeInfo: ObservableObject {
    enum Value {
        case text(String), label(String)
        func text(_ t: InspectorText) -> String {
            switch self { case .text(let value): return value; case .label(let key): return t(key) }
        }
    }
    struct Row: Identifiable {
        let id: String
        let title: String
        let value: Value
        var stacked = false
    }
    struct Group: Identifiable {
        var id: String { title }
        let title: String
        let rows: [Row]
    }
    struct Snapshot {
        let readAt: Date
        let consent: Bool
        let groups: [Group]
        let errors: [String]
    }
    private unowned let owner: PuntiviaInspectorController
    @Published private(set) var snapshot: Snapshot?
    init(owner: PuntiviaInspectorController) { self.owner = owner }
    func ensureSnapshot() {
        if snapshot == nil || snapshot?.consent != owner.runtime.hasConsent { refresh() }
    }
    func refresh() {
        let bundle = Bundle.main
        func text(_ value: String?) -> Value { value.flatMap { $0.isEmpty ? nil : .text($0) } ?? .label("field_absent") }
        func info(_ key: String) -> Value { text(bundle.object(forInfoDictionaryKey: key) as? String) }
        let readAt = Date()
        var errors = [String]()
        var machine = utsname()
        let model: Value
        if uname(&machine) == 0 {
            model = withUnsafeBytes(of: machine.machine) { .text(String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self)) }
        } else {
            model = .label("runtime_read_failed")
            errors.append("uname: " + String(cString: strerror(errno)))
        }
        let consent = owner.runtime.hasConsent
        var locationVersion = Value.label("runtime_consent_needed")
        if consent {
            do { locationVersion = text(try owner.runtime.operations.sdkVersion()) }
            catch let problem as LocationProblem { locationVersion = .label("runtime_read_failed"); errors.append(owner.copy.problem(problem)) }
            catch { locationVersion = .label("runtime_read_failed"); errors.append(error.localizedDescription) }
        }
        let groups = [
            Group(title: "runtime_host", rows: [
                Row(id: "runtime.appName", title: "runtime_app_name", value: text((bundle.object(forInfoDictionaryKey: "CFBundleDisplayName") as? String).flatMap { $0.isEmpty ? nil : $0 } ?? bundle.object(forInfoDictionaryKey: "CFBundleName") as? String)),
                Row(id: "runtime.appIdentifier", title: "runtime_app_identifier", value: text(bundle.bundleIdentifier), stacked: true),
                Row(id: "runtime.appVersion", title: "runtime_app_version", value: info("CFBundleShortVersionString")),
                Row(id: "runtime.appBuild", title: "runtime_app_build", value: info("CFBundleVersion"))
            ]),
            Group(title: "runtime_location_environment", rows: [
                Row(id: "runtime.system", title: "runtime_system", value: .text(UIDevice.current.systemName + " " + UIDevice.current.systemVersion)),
                Row(id: "runtime.model", title: "runtime_model", value: model),
                Row(id: "runtime.powerSaving", title: "runtime_power_saving", value: .label(ProcessInfo.processInfo.isLowPowerModeEnabled ? "runtime_power_on" : "runtime_power_off"))
            ]),
            Group(title: "runtime_sdk", rows: [
                Row(id: "locationVersion", title: "runtime_location_sdk", value: locationVersion),
                Row(id: "runtime.mapVersion", title: "runtime_map_sdk", value: text(BMKGetMapApiVersion()))
            ]),
            Group(title: "runtime_integration", rows: [
                Row(id: "runtime.key", title: "ak", value: .label(owner.runtime.accessKey == nil ? "missing" : "configured")),
                Row(id: "runtime.background", title: "runtime_background", value: .label((bundle.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String])?.contains("location") == true ? "runtime_declared" : "runtime_not_declared")),
                Row(id: "runtime.precisionPurpose", title: "runtime_precision_purpose", value: .label(owner.hasTemporaryPrecisionPurpose ? "configured" : "missing"))
            ])
        ]
        snapshot = Snapshot(readAt: readAt, consent: consent, groups: groups, errors: errors)
    }
    func readTime(_ t: InspectorText) -> String {
        snapshot.map { t.historyTime(Int64($0.readAt.timeIntervalSince1970 * 1000)) } ?? t("runtime_unavailable")
    }
    func copyText(_ t: InspectorText) -> String? {
        guard let snapshot else { return nil }
        var lines = [t("runtime_components"), t("runtime_read_at") + ": " + readTime(t)]
        for group in snapshot.groups {
            lines += ["", t(group.title)] + group.rows.map { t($0.title) + ": " + $0.value.text(t) }
        }
        lines += ["", t("runtime_key_hint")]
        if !snapshot.errors.isEmpty { lines += ["", t("runtime_read_failed")] + snapshot.errors }
        return lines.joined(separator: "\n")
    }
}
