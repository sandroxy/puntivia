import SwiftUI

@MainActor struct InspectorTaskMenu: View {
    unowned let screen: InspectorToolsScreen
    private var t: InspectorText { screen.t }
    private func link(_ page: InspectorToolsScreen.Page, _ title: String? = nil, id: String? = nil, hint: String? = nil) -> some View {
        Button { screen.open(page) } label: {
            InspectorToolComponents.row(t(title ?? page.rawValue), hint: hint.map(t.callAsFunction), icon: "chevron")
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + (id ?? page.rawValue))
    }
    @ViewBuilder var body: some View {
        if screen.page == .home {
            InspectorToolComponents.section(t("parameter_configuration"))
            VStack(spacing: 0) {
                link(.settings, "location_parameters", id: "settings", hint: "location_config_hint"); InspectorToolComponents.rule
                link(.mapSettings, id: "mapSettings", hint: "map_config_hint")
            }.toolPanel()
            InspectorToolComponents.section(t("address_coordinates"))
            VStack(spacing: 0) {
                link(.geocoding, hint: "geocoding_hint"); InspectorToolComponents.rule
                link(.reverseGeocoding, hint: "reverse_geocoding_hint"); InspectorToolComponents.rule
                link(.coordinateConversion, hint: "coordinate_conversion_hint"); InspectorToolComponents.rule
                link(.twoPointDistance, hint: "distance_hint")
            }.toolPanel()
            InspectorToolComponents.section(t("places_routes"))
            VStack(spacing: 0) {
                link(.mapSearch, hint: "hint_places"); InspectorToolComponents.rule
                link(.routes, "routes_planning", hint: "hint_routes")
            }.toolPanel()
            InspectorToolComponents.section(t("map_markup"))
            VStack(spacing: 0) {
                link(.mapLab, hint: "objects_hint"); InspectorToolComponents.rule
                link(.stars, hint: "stars_hint")
            }.toolPanel()
            InspectorToolComponents.section(t("long_tasks"))
            VStack(spacing: 0) {
                link(.fences, hint: "fence_hint"); InspectorToolComponents.rule
                link(.services, hint: "background_entry_hint")
            }.toolPanel()
            InspectorToolComponents.section(t("map_resources"))
            link(.offline, hint: "offline_entry_hint").toolPanel()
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
