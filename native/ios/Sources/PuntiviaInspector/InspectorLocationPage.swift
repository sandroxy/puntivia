import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorLocationPage: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorLocationServices
    private var t: InspectorText { screen.t }
    private func action(_ key: String, id: String? = nil, _ operation: @escaping () throws -> Void) -> some View {
        Button { state.perform(operation) } label: { InspectorToolComponents.command(t(key)) }
            .buttonStyle(InspectorRowStyle())
            .accessibilityIdentifier("puntivia." + (id ?? key))
    }
    private func fields(_ key: String, _ data: [String: String]) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            InspectorToolComponents.section(t(key))
            VStack(spacing: 0) {
                if data.isEmpty { InspectorToolComponents.row(t("field_absent")) }
                ForEach(data.keys.sorted(), id: \.self) { name in
                    InspectorToolComponents.row(name, hint: data[name])
                }
            }.toolPanel()
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            switch screen.page {
            case .attached: attached
            case .queries: queries
            case .indoor, .weak, .components: evidence
            default: services
            }
            if [.queries, .services].contains(screen.page) {
                InspectorToolComponents.section(t("events_service"))
                InspectorToolComponents.receipt(state.events.isEmpty ? t("none") : state.events.joined(separator: "\n"))
                    .accessibilityIdentifier("puntivia.serviceEvents")
            }
        }
    }
    @ViewBuilder private var attached: some View {
        InspectorToolComponents.section(t("latest_map_sample"))
        if let fix = state.fix {
            let extra = fix.details.supplement
            InspectorToolComponents.row(t.point(fix.coordinate), hint: t.clock(Date(timeIntervalSince1970: Double(fix.receivedAtMs)/1000)))
                .toolPanel().accessibilityIdentifier("puntivia.attachedSample")
            Text(t("sample_attached_hint")).font(InspectorToolComponents.font(12)).padding(.top, 8)
            fields("attached_address", extra.address)
            if let description = fix.details.locationDescription { Text(description).font(InspectorToolComponents.font(12)) }
            fields("attached_region", extra.region)
            InspectorToolComponents.section(t("attached_places"))
            VStack(spacing: 0) {
                if extra.places.isEmpty { InspectorToolComponents.row(t("field_absent")) }
                ForEach(extra.places.indices, id: \.self) { index in
                    let place = extra.places[index]
                    InspectorToolComponents.row(place.name ?? t("field_absent"), hint: [place.id, place.tags, place.address].compactMap { $0 }.joined(separator: " · "))
                }
            }.toolPanel()
            fields("vendor_fields", extra.providerFields)
            fields("vendor_extras", extra.extras)
        } else { InspectorToolComponents.row(t("no_fix")).toolPanel() }
    }
    @ViewBuilder private var queries: some View {
        Text(t("operation_client_hint")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub))
        let sources = ["sample_scope", "beijing_input", "tokyo_input"]
        InspectorChoiceField(t: t, title: t("query_input"), id: "query_input",
            names: sources.map { t($0) }, ids: sources,
            index: state.input == nil ? 0 : state.input?.coordinateSystem == .wgs84 ? 2 : 1,
            hint: state.point.map(t.point)) { index in state.perform { try state.select(sources[index]) } }.padding(.top, 14)
        VStack(spacing: 0) {
            ForEach(["coverage_query", "project_query", "hotspot_query", "risk_query"], id: \.self) { key in
                if key != "coverage_query" { InspectorToolComponents.rule }
                action(key) { try state.query(key) }
            }
        }.toolPanel().padding(.top, 10)
    }
    @ViewBuilder private var services: some View {
        Text(t("background_task_hint")).font(InspectorToolComponents.font(13)).foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.bottom, 12)
        VStack(spacing: 0) {
            action(state.preparingBackground ? "cancel_preparation" : state.background == nil ? "open_background" : "stop_background", id: "backgroundService") { try state.toggleBackground() }
        }.toolPanel()
    }
    @ViewBuilder private var evidence: some View {
        if screen.page == .weak {
            Text(t("ios_offline_notice")).font(InspectorToolComponents.font(13))
            InspectorToolComponents.row(t("device_location"), hint: t.sample(state.fix)).toolPanel()
        } else {
            InspectorToolComponents.row(t("component_build"), value: "BMKLocationKit 2.1.4").toolPanel()
            action("version_read") { try state.query("version_read") }
            if screen.page == .indoor {
                InspectorToolComponents.row(
                    t("indoor_mode"),
                    value: t(
                        screen.owner.runtime.indoorRequested
                            ? "indoorRequested" : screen.owner.runtime.indoorAvailability)
                ).toolPanel()
                InspectorToolComponents.row(t("device_floor"), value: state.fix?.details.floor ?? t("unknown"))
                    .toolPanel()
                InspectorToolComponents.row(
                    t("capability_building"), hint: state.fix?.details.buildingName ?? t("no_indoor_evidence")
                ).toolPanel()
            }
            if !state.events.isEmpty {
                InspectorToolComponents.receipt(state.events.joined(separator: "\n"))
            }
        }
    }
}
@MainActor struct InspectorTemporaryPrecision: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorLocationServices
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button { state.precision() } label: {
                InspectorToolComponents.command(screen.t("precision_temporary"), icon: "target")
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.precision_temporary").toolPanel()
            if let result = state.events.first {
                Text(result).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub))
            }
        }
    }
}
