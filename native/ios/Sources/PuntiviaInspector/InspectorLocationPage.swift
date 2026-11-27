import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorLocationPage: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorLocationServices
    private var t: InspectorText { screen.t }
    private func action(_ key: String, id: String? = nil, _ operation: @escaping () throws -> Void) -> some View {
        Button { state.perform(operation) } label: { InspectorToolComponents.row(t(key), icon: "chevron") }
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
            if screen.page != .fences {
                action(state.watch == nil ? "active_client" : "stop_client", id: "active_client") { try state.toggleWatch() }.toolPanel()
            }
            switch screen.page {
            case .attached: attached
            case .queries: queries
            case .fences: fences
            default: services
            }
            if screen.page != .attached {
                InspectorToolComponents.section(t("events_service"))
                Text(state.events.isEmpty ? t("none") : state.events.joined(separator: "\n"))
                    .font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub))
                    .fixedSize(horizontal: false, vertical: true).accessibilityIdentifier("puntivia.serviceEvents")
            }
        }
    }
    @ViewBuilder private var attached: some View {
        InspectorToolComponents.section(t("sample_input"))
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
        InspectorToolComponents.section(t("query_input"))
        Menu {
            ForEach(["sample_scope", "beijing_input", "tokyo_input"], id: \.self) { input in
                Button(t(input)) { state.perform { try state.select(input) } }.accessibilityIdentifier("puntivia." + input)
            }
        } label: {
            InspectorToolComponents.row(t("query_input"), hint: state.point.map(t.point), icon: "chevron")
        }.accessibilityIdentifier("puntivia.query_input").toolPanel()
        VStack(spacing: 0) {
            ForEach(["coverage_query", "convert_query", "project_query", "hotspot_query", "risk_query"], id: \.self) { key in
                action(key) { try state.query(key) }
            }
        }.toolPanel().padding(.top, 10)
    }
    @ViewBuilder private var services: some View {
        InspectorToolComponents.section(t("provider_services"))
        VStack(spacing: 0) {
            action(state.background == nil ? "open_background" : "stop_background", id: "backgroundService") { try state.toggleBackground() }
            action("version_read") { try state.query("version_read") }
            action("precision_temporary") { state.precision() }
        }.toolPanel()
    }
    @ViewBuilder private var fences: some View {
        action(state.monitor == nil ? "open_monitor" : "close_monitor") { try state.toggleMonitor() }.toolPanel()
        if let monitor = state.monitor {
            InspectorToolComponents.section(t("fence_geometry"))
            VStack(alignment: .leading, spacing: 10) {
                Picker(t("fence_geometry"), selection: $state.polygon) {
                    Text(t("circle_fence")).tag(false)
                    Text(t("polygon_fence")).tag(true)
                }.pickerStyle(.segmented)
                TextField(t("fence_name"), text: $state.label).accessibilityIdentifier("puntivia.fenceName")
                Text(t(state.polygon ? "vertices" : "edit_coordinates")).font(InspectorToolComponents.font(12))
                TextEditor(text: $state.coordinates).frame(minHeight: state.polygon ? 75 : 44).accessibilityIdentifier("puntivia.fenceCoordinates")
                Button(t("sample_scope")) { state.seedGeometry() }.accessibilityIdentifier("puntivia.fenceUseSample")
                if !state.polygon {
                    TextField(t("radius_metres"), text: $state.radius).keyboardType(.decimalPad).accessibilityIdentifier("puntivia.fenceRadius")
                }
            }.font(InspectorToolComponents.font(14)).padding(13).toolPanel()
            VStack(spacing: 0) {
                action(state.polygon ? "polygon_fence" : "circle_fence", id: "submitFence") {
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    try state.create()
                }.disabled(!monitor.isReady)
                action("actions_fences") { try state.startTransitions() }.disabled(!monitor.isReady)
            }.toolPanel().padding(.top, 10)
            InspectorToolComponents.section(t("list_fences"))
            VStack(spacing: 0) {
                if monitor.fences.isEmpty { InspectorToolComponents.row(t("none")) }
                ForEach(monitor.fences, id: \.id) { fence in
                    Button { state.perform { try state.remove(fence.id) } } label: {
                        InspectorToolComponents.row(fence.label, hint: fence.id + " · " + t("remove_fence"), icon: "stop")
                    }.accessibilityIdentifier("puntivia.removeFence")
                }
            }.toolPanel()
        }
    }
}
