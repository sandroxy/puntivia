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
    @State private var expandedPlace: String?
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
        if screen.page == .navConditions {
            Text(t("nav_notice")).font(InspectorToolComponents.font(14))
            if !state.routeSummary.isEmpty {
                InspectorToolComponents.row(t("selected_route"), hint: state.routeSummary).toolPanel()
            }
        } else if !screen.owner.runtime.hasConsent {
            Button(t("grant")) { screen.owner.accessAction() }.accessibilityIdentifier("puntivia.grant")
        } else {
            Text(state.message.isEmpty ? " " : state.message).font(InspectorToolComponents.font(12))
                .foregroundColor(InspectorToolComponents.color(.pvSub)).fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("puntivia.mapOutcome").padding(.bottom, 8)
            if let map = state.map {
                Text(t(state.ready ? "sdk_ready" : "awaiting_map")).font(InspectorToolComponents.font(11))
                    .foregroundColor(InspectorToolComponents.color(.pvMuted)).accessibilityIdentifier("puntivia.labReady")
                LabSurface(map: map).background(
                    GeometryReader { proxy in
                        Color.clear.onAppear { DispatchQueue.main.async { state.fitVisibleRoute() } }
                            .onChange(of: proxy.size) { _ in DispatchQueue.main.async { state.fitVisibleRoute() } }
                    }
                ).frame(height: [.draw, .routeDetail].contains(screen.page) ? 270 : 206).clipShape(
                    RoundedRectangle(cornerRadius: 15))
            }
            switch screen.page {
            case .draw: InspectorDrawingPage(screen: screen, state: state)
            case .routeDetail:
                InspectorToolComponents.row(t("selected_route"), hint: state.routeSummary).toolPanel()
                action("nav_conditions") { screen.openWorkspace(.navConditions) }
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
            Button {
                screen.openWorkspace(.draw)
            } label: {
                InspectorToolComponents.row(t("new_object"), icon: "pin")
            }.accessibilityIdentifier("puntivia.drawNew")
            ForEach(state.drawings.objects) { shape in
                InspectorToolComponents.rule
                Button {
                    screen.openWorkspace(.draw, shape: shape)
                } label: {
                    InspectorToolComponents.row(shape.name, value: shape.id, icon: "chevron")
                }.accessibilityIdentifier("puntivia.object." + shape.id)
            }
            if let removed = state.drawings.removed {
                Button {
                    state.perform {
                        if let map = state.map { try state.drawings.undo(on: map); screen.refreshValues() }
                    }
                } label: {
                    InspectorToolComponents.row(t("restore_object"), hint: removed.name, icon: "back")
                }
                .accessibilityIdentifier("puntivia.restoreObject")
            }
        }.toolPanel().padding(.bottom, 12)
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
                InspectorChoiceField(t: t, title: t("floor_change"), id: "floorChoice",
                    names: floor.availableFloors, ids: floor.availableFloors.map { "floor." + $0 },
                    index: floor.availableFloors.firstIndex(of: floor.displayedFloor ?? "") ?? -1) { index in
                        state.perform { try state.switchFloor(floor.availableFloors[index]) }
                    }
            }
        }.toolPanel()
    }
    @ViewBuilder private var placeSearch: some View {
        let map = screen.owner.mapScreen
        let attached = map.fix?.details.nearbyPlaces ?? []
        let address = map.inspectedAddress
        VStack(spacing: 0) {
            InspectorToolComponents.row(
                t("source_attach"), value: String(attached.count),
                hint: attached.isEmpty ? t("recent_none") : attached.joined(separator: " · "));
            InspectorToolComponents.rule
            InspectorToolComponents.row(
                t("source_reverse"), value: address.map { String($0.nearby.count) } ?? "—",
                hint: address?.nearby.map { $0.name }.joined(separator: " · "));
            InspectorToolComponents.rule
            InspectorToolComponents.row(
                t("source_tap"), value: map.selectedPlace?.name ?? "—", hint: map.selectedPlace?.id)
        }.toolPanel()
        InspectorToolComponents.section(t("source_search"))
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
            ForEach(["plan_walk", "plan_cycle", "plan_drive", "plan_transit", "plan_intercity"], id: \.self) { kind in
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
            .sheet(isPresented: Binding(get: { state.selectedCity != nil }, set: { if !$0 { state.selectedCity = nil } })) {
                if let city = state.selectedCity {
                    InspectorSheet(t: t, title: city.name, close: { state.selectedCity = nil }) {
                        VStack(spacing: 0) {
                            if city.installed {
                                packageAction("update_package", .update, city)
                                InspectorToolComponents.rule
                                packageAction("pause_package", .pause, city)
                                InspectorToolComponents.rule
                                packageAction("remove_package", .remove, city)
                            } else { packageAction("download_package", .download, city) }
                        }.toolPanel()
                    }
                }
            }
    }
    private func packageAction(_ key: String, _ operation: OfflineMaps.Action, _ city: InspectorMapLab.City) -> some View {
        Button {
            state.selectedCity = nil
            state.perform { try state.applyPackage(operation, to: city) }
        } label: { InspectorToolComponents.row(t(key)).foregroundColor(InspectorToolComponents.color(key == "remove_package" ? .pvBad : .pvInk)) }
            .buttonStyle(.plain).accessibilityIdentifier("puntivia." + key)
    }
    @ViewBuilder private func results(_ label: String) -> some View {
        InspectorToolComponents.section(t(label))
        if state.rows.isEmpty {
            InspectorToolComponents.row(t("not_registered")).toolPanel()
        } else {
            VStack(spacing: 0) {
                ForEach(state.rows) { row in
                    Button {
                        if screen.page == .mapSearch {
                            if expandedPlace == row.id { expandedPlace = nil; return }
                            expandedPlace = row.id
                        }
                        row.action()
                    } label: {
                        InspectorToolComponents.row(
                            row.title, hint: row.detail,
                            icon: screen.page == .mapSearch ? "down" : "chevron")
                    }
                    .accessibilityIdentifier("puntivia." + row.id)
                    if screen.page == .mapSearch, expandedPlace == row.id {
                        InspectorToolComponents.row(t("source_search"), hint: state.message).toolPanel(.pvWash)
                    }
                    if row.id != state.rows.last?.id { InspectorToolComponents.rule }
                }
            }.toolPanel()
        }
    }
}
