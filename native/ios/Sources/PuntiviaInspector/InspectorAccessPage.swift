import CoreLocation
import SwiftUI

/// Consent, authorization and service availability are independent, live system conditions.
@MainActor struct InspectorAccessPage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorLocationServices
    private var owner: PuntiviaInspectorController { screen.owner }
    private var t: InspectorText { screen.t }
    private var scope: String {
        switch owner.authorization {
        case .notDetermined: return "not_requested"
        case .restricted: return "access_restricted"
        case .denied: return "denied"
        case .authorizedWhenInUse: return "access_foreground"
        case .authorizedAlways: return "access_always"
        @unknown default: return "unknown"
        }
    }
    var body: some View {
        UI.section(t("privacy_section"))
        row("consent", title: "privacy_services", value: t(owner.runtime.hasConsent ? "privacy_agreed" : "privacy_not_agreed")).toolPanel()
        if owner.policy != nil {
            Button(action: screen.privacy) {
                UI.action(t(owner.runtime.hasConsent ? "withdraw" : "grant"), destructive: owner.runtime.hasConsent)
            }.accessibilityIdentifier("puntivia.grant").padding(.top, 12)
        } else {
            Text(t("privacy_host_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 8)
        }
        UI.section(t("system_location"))
        VStack(spacing: 0) {
            row("access", title: "access_scope", value: t(scope)); UI.rule
            row("access.precision", title: "system_precision", value: t(owner.authorized ? (owner.precise ? "precise" : "approx") : "precision_no_access")); UI.rule
            row("service", title: "service", value: t(owner.services.map { $0 ? "on" : "service_off" } ?? "unknown"))
        }.toolPanel()
        Button(action: owner.settings) { UI.action(t("open_app_settings")) }
            .accessibilityIdentifier("puntivia.settings").padding(.top, 12)
        if owner.authorized && !owner.precise && owner.runtime.hasConsent {
            if owner.hasTemporaryPrecisionPurpose {
                Button { state.precision() } label: {
                    UI.action(t("precision_temporary"), icon: "target")
                }.disabled(state.precisionBusy).accessibilityIdentifier("puntivia.precision_temporary").padding(.top, 12)
                Text(t("precision_temporary_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 8)
            } else {
                Text(t("precision_host_unavailable")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 8)
            }
        }
        if let error = state.precisionError { UI.receipt(error).padding(.top, 12) }
    }
    private func row(_ id: String, title: String, value: String) -> some View {
        UI.row(t(title), value: value).accessibilityElement(children: .combine)
            .accessibilityIdentifier("puntivia." + id).accessibilityValue(value)
    }
}
