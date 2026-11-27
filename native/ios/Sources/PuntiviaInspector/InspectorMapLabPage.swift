import PuntiviaMap
import SwiftUI

private struct LabSurface: UIViewRepresentable {
    let map: PuntiviaMap
    func makeUIView(context: Context) -> UIView { map.view }
    func updateUIView(_ uiView: UIView, context: Context) {}
}

@MainActor struct InspectorMapLabPage: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    private var t: InspectorText { screen.t }
    private func action(_ key: String, _ command: @escaping () throws -> Void) -> some View {
        Button { state.perform(command) } label: {
            InspectorToolComponents.row(t(key), icon: "chevron")
        }.accessibilityIdentifier("puntivia." + key)
    }
    private func field(_ key: String, _ value: Binding<String>) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(t(key)).font(InspectorToolComponents.font(11)).foregroundColor(InspectorToolComponents.color(.pvMuted))
            TextField(t(key), text: value).font(InspectorToolComponents.font(15))
                .textInputAutocapitalization(.never).disableAutocorrection(true).accessibilityIdentifier("puntivia." + key)
        }.padding(.horizontal, 14).padding(.vertical, 10)
    }
    @ViewBuilder var body: some View {
        if !screen.owner.runtime.hasConsent {
            Button(t("grant")) { screen.owner.accessAction() }.accessibilityIdentifier("puntivia.grant")
        } else {
            Text(state.message.isEmpty ? " " : state.message).font(InspectorToolComponents.font(12))
                .foregroundColor(InspectorToolComponents.color(.pvSub)).fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("puntivia.mapOutcome").padding(.bottom, 8)
            if let map = state.map {
                Text(t(state.ready ? "sdk_ready" : "awaiting_map")).font(InspectorToolComponents.font(11))
                    .foregroundColor(InspectorToolComponents.color(.pvMuted)).accessibilityIdentifier("puntivia.labReady")
                LabSurface(map: map).frame(height: 206).clipShape(RoundedRectangle(cornerRadius: 15))
            }
            switch screen.page {
            case .mapLab: layers
            case .mapSearch: placeSearch
            case .routes: routes
            default: offline
            }
        }
    }
    @ViewBuilder private var layers: some View {
        InspectorToolComponents.section(t("map_objects"))
        VStack(spacing: 0) {
            action("draw_sample") { try state.draw(update: false) }
            InspectorToolComponents.rule
            action("replace_sample") { try state.draw(update: true) }
            InspectorToolComponents.rule
            action("clear_objects") { try state.clearObjects() }
        }.toolPanel()
        InspectorToolComponents.section(t("map_assets"))
        VStack(spacing: 0) {
            ForEach(["map_check_grid", "map_heat_toggle", "map_run_trace", "map_hide_render"], id: \.self) { key in
                action(key) { try state.examples?.run(key) }
                if key != "map_hide_render" { InspectorToolComponents.rule }
            }
        }.toolPanel()
        InspectorToolComponents.section(t("map_utilities"))
        VStack(spacing: 0) {
            ForEach(["map_measure", "map_favorites", "map_store_point", "map_delete_saved"], id: \.self) { key in
                action(key) { try state.examples?.run(key) }
                if key != "map_delete_saved" { InspectorToolComponents.rule }
            }
        }.toolPanel()
        InspectorToolComponents.section(t("map_layers"))
        VStack(spacing: 0) {
            ForEach(PuntiviaMap.Layer.allCases, id: \.rawValue) { layer in
                Button { state.perform { try state.toggle(layer) } } label: {
                    let enabled = try? state.map?.layerEnabled(layer)
                    InspectorToolComponents.row(t("map_" + layer.rawValue),
                        value: t(enabled.map { $0 ? "on_label" : "off_label" } ?? "value_unknown"))
                }.accessibilityIdentifier("puntivia.map_" + layer.rawValue)
                InspectorToolComponents.rule
            }
            action("check_floor") { try state.readFloor() }
            if let floor = state.floor, !floor.availableFloors.isEmpty {
                Menu {
                    ForEach(floor.availableFloors, id: \.self) { name in
                        Button(name) { state.perform { try state.switchFloor(name) } }
                    }
                } label: { InspectorToolComponents.row(t("floor_change"), value: floor.displayedFloor ?? "—", icon: "chevron") }
            }
        }.toolPanel()
    }
    @ViewBuilder private var placeSearch: some View {
        VStack(alignment: .leading, spacing: 0) {
            field("search_term", $state.term)
            InspectorToolComponents.rule
            field("search_region", $state.city)
            action("run_places") { try state.places() }
        }.toolPanel().padding(.top, 12)
        results("place_results")
    }
    @ViewBuilder private var routes: some View {
        VStack(alignment: .leading, spacing: 0) {
            field("input_start", $state.origin)
            InspectorToolComponents.rule
            field("input_end", $state.destination)
            ForEach(["plan_walk", "plan_cycle", "plan_drive"], id: \.self) { kind in
                InspectorToolComponents.rule
                action(kind) { try state.route(kind) }
            }
        }.toolPanel().padding(.top, 12)
        results("view_routes")
    }
    @ViewBuilder private var offline: some View {
        VStack(alignment: .leading, spacing: 0) {
            field("search_region", $state.city)
            action("run_catalog") { try state.catalog(installed: false) }
            InspectorToolComponents.rule
            action("packages_installed") { try state.catalog(installed: true) }
        }.toolPanel()
        results("featured_result")
            .confirmationDialog(state.selectedCity?.name ?? "", isPresented: Binding(
                get: { state.selectedCity != nil }, set: { if !$0 { state.selectedCity = nil } }),
                titleVisibility: .visible, presenting: state.selectedCity) { city in
                    if city.installed {
                        Button(t("update_package")) { state.perform { try state.applyPackage(.update, to: city) } }
                        Button(t("pause_package")) { state.perform { try state.applyPackage(.pause, to: city) } }
                        Button(t("remove_package"), role: .destructive) { state.perform { try state.applyPackage(.remove, to: city) } }
                    } else {
                        Button(t("download_package")) { state.perform { try state.applyPackage(.download, to: city) } }
                    }
                }
    }
    @ViewBuilder private func results(_ label: String) -> some View {
        InspectorToolComponents.section(t(label))
        if state.rows.isEmpty {
            InspectorToolComponents.row(t("not_registered")).toolPanel()
        } else {
            VStack(spacing: 0) {
                ForEach(state.rows) { row in
                    Button(action: row.action) { InspectorToolComponents.row(row.title, hint: row.detail, icon: "chevron") }
                        .accessibilityIdentifier("puntivia." + row.id)
                    if row.id != state.rows.last?.id { InspectorToolComponents.rule }
                }
            }.toolPanel()
        }
    }
}
