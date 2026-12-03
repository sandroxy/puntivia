import SwiftUI

@MainActor struct InspectorTaskMenu: View {
    unowned let screen: InspectorToolsScreen
    private var t: InspectorText { screen.t }
    private func link(_ page: InspectorToolsScreen.Page, _ title: String? = nil, id: String? = nil, hint: String? = nil) -> some View {
        Button { screen.open(page) } label: {
            InspectorToolComponents.row(t(title ?? page.rawValue), hint: hint.map(t.callAsFunction), icon: "chevron")
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + (id ?? page.rawValue))
    }
    private func profile(_ single: Bool) -> some View {
        Button {
            screen.owner.configurationEditor.select(single, runtime: screen.owner.runtime)
            screen.open(.settings)
        } label: {
            InspectorToolComponents.row(t(single ? "recenter_settings" : "live_settings"),
                hint: t(single ? "recenter_settings_hint" : "live_settings_hint"), icon: "chevron")
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + (single ? "recenterSettings" : "settings"))
    }
    @ViewBuilder var body: some View {
        if screen.page == .home {
            InspectorToolComponents.section(t("parameter_configuration"))
            VStack(spacing: 0) {
                profile(false); InspectorToolComponents.rule
                profile(true); InspectorToolComponents.rule
                link(.viewport, id: "mapSettings", hint: "map_config_hint")
            }.toolPanel()
            InspectorToolComponents.section(t("map_tasks"))
            VStack(spacing: 0) {
                link(.mapSearch, hint: "hint_places"); InspectorToolComponents.rule
                link(.routes, "routes_planning", hint: "hint_routes"); InspectorToolComponents.rule
                link(.mapLab, hint: "objects_hint")
            }.toolPanel()
            InspectorToolComponents.section(t("long_tasks"))
            VStack(spacing: 0) {
                link(.fences); InspectorToolComponents.rule
                link(.services); InspectorToolComponents.rule
                link(.offline)
            }.toolPanel()
            InspectorToolComponents.section(t("specialized_checks"))
            link(.locationLab, hint: "advanced_hint").toolPanel()
        } else {
            InspectorToolComponents.section(t("location_checks"))
            VStack(spacing: 0) {
                link(.queries, hint: "hint_query"); InspectorToolComponents.rule
                link(.indoor, hint: "hint_indoor"); InspectorToolComponents.rule
                link(.weak)
                if screen.owner.policy == nil {
                    InspectorToolComponents.rule
                    link(.requests, hint: "embedded_request_hint")
                }
            }.toolPanel()
            InspectorToolComponents.section(t("map_checks"))
            link(.mapExamples, hint: "examples_hint").toolPanel()
        }
    }
}
