import BaiduMapAPI_Base
import PuntiviaLocation
import SwiftUI

/// Reports the running host and linked SDKs without starting a positioning request.
@MainActor struct InspectorRuntimePage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @State private var locationVersion: String?
    @State private var error: String?
    private var t: InspectorText { screen.t }
    private var bundle: Bundle { .main }
    private func info(_ key: String) -> String { (bundle.object(forInfoDictionaryKey: key) as? String).flatMap { $0.isEmpty ? nil : $0 } ?? t("field_absent") }
    var body: some View {
        UI.section(t("runtime_host"))
        VStack(spacing: 0) {
            row("runtime.mode", "runtime_mode", t(screen.owner.policy == nil ? "runtime_embedded" : "runtime_standalone")); UI.rule
            row("runtime.appVersion", "runtime_app_version", info("CFBundleShortVersionString")); UI.rule
            row("runtime.appBuild", "runtime_app_build", info("CFBundleVersion"))
        }.toolPanel()
        UI.section(t("runtime_sdk"))
        VStack(spacing: 0) {
            row("locationVersion", "runtime_location_sdk", locationVersion ?? t(screen.owner.runtime.hasConsent ? "runtime_read_failed" : "runtime_consent_needed")); UI.rule
            row("runtime.mapVersion", "runtime_map_sdk", BMKGetMapApiVersion())
        }.toolPanel()
        if let error { UI.receipt(error).padding(.top, 12) }
        UI.section(t("runtime_integration"))
        VStack(spacing: 0) {
            row("runtime.key", "ak", t(screen.owner.runtime.accessKey == nil ? "missing" : "configured")); UI.rule
            row("runtime.background", "runtime_background", t((bundle.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String])?.contains("location") == true ? "runtime_declared" : "runtime_not_declared")); UI.rule
            row("runtime.precisionPurpose", "runtime_precision_purpose", t(screen.owner.hasTemporaryPrecisionPurpose ? "configured" : "missing"))
        }.toolPanel()
        Text(t("runtime_key_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 8)
        .onAppear(perform: readVersion)
        .onChange(of: screen.owner.runtime.hasConsent) { _ in readVersion() }
    }
    private func readVersion() {
        locationVersion = nil; error = nil
        guard screen.owner.runtime.hasConsent else { return }
        do { locationVersion = try screen.owner.runtime.operations.sdkVersion() }
        catch let problem as LocationProblem { error = t.problem(problem) }
        catch { self.error = error.localizedDescription }
    }
    private func row(_ id: String, _ title: String, _ value: String) -> some View {
        UI.row(t(title), value: value).accessibilityElement(children: .combine)
            .accessibilityIdentifier("puntivia." + id).accessibilityValue(value)
    }
}
