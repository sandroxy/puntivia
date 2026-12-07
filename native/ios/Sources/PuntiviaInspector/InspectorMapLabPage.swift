import PuntiviaMap
import SwiftUI

@MainActor struct InspectorMapLabPage: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    @ObservedObject var drawings: InspectorDrawing
    @State private var packageToRemove: InspectorMapLab.City?
    @State private var confirmsPackageRemoval = false
    @State private var clearsDrawings = false
    init(screen: InspectorToolsScreen, state: InspectorMapLab) {
        self.screen = screen; self.state = state; drawings = state.drawings
    }
    private var t: InspectorText { screen.t }
    private func action(_ key: String, _ command: @escaping () throws -> Void) -> some View {
        Button { state.perform(command) } label: {
            if key == "nav_conditions" {
                InspectorToolComponents.row(t(key), icon: "chevron")
            } else {
                InspectorToolComponents.command(t(key), icon: key == "show_on_map" ? "map" : nil,
                    destructive: ["clear_objects", "map_delete_saved"].contains(key))
            }
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + key)
    }
    private func commandButton(_ key: String, _ command: @escaping () throws -> Void) -> some View {
        Button { state.perform(command) } label: {
            InspectorToolComponents.action(t(key), destructive: key == "clear_objects")
        }
            .accessibilityIdentifier("puntivia." + key)
    }
    private func field(_ key: String, _ value: Binding<String>, embedded: Bool = false, next: Bool = false) -> some View {
        InspectorInputField(t: t, title: t(key),
            placeholder: key == "edit_coordinates" ? t("input_coordinate") : key == "search_term" ? t("place_keyword_placeholder") : String(format: t("input_enter"), t(key)),
            id: key, text: value, kind: key == "edit_coordinates" ? .coordinate : .text,
            helper: key == "edit_coordinates" ? t("input_coordinates_hint") : "", embedded: embedded, next: next)
    }
    @ViewBuilder var body: some View {
        if screen.page == .navConditions {
            Text(t("nav_notice")).font(InspectorToolComponents.font(14))
            if !state.routeSummary.isEmpty {
                InspectorToolComponents.row(t("selected_route"), hint: state.routeSummary).toolPanel()
            }
        } else if !screen.owner.runtime.hasConsent {
            Button { screen.owner.accessAction() } label: { InspectorToolComponents.primary(t("grant")) }.accessibilityIdentifier("puntivia.grant")
        } else {
            if !state.message.isEmpty && (!([.mapSearch, .routes].contains(screen.page)) || state.queryPhase != .loading && state.queryPhase != .loaded && state.message != t("query_failed")) { InspectorToolComponents.receipt(state.message)
                .accessibilityIdentifier("puntivia.mapOutcome").padding(.bottom, 8) }
            switch screen.page {
            case .draw: InspectorDrawingPage(screen: screen, state: state)
            case .mapLab: objects
            case .mapExamples: examples
            case .routes: routes
            default: offline
            }
            if screen.page == .routes, !state.queryTechnical.isEmpty {
                InspectorToolComponents.section(t("history_technical"))
                InspectorToolComponents.receipt(state.queryTechnical).accessibilityIdentifier("puntivia.queryTechnical")
            }
        }
    }
    @ViewBuilder private var objects: some View {
        InspectorToolComponents.section(t("drawn_objects"))
        VStack(spacing: 0) {
            Button {
                screen.openWorkspace(.draw)
            } label: {
                InspectorToolComponents.row(t("new_object"), icon: "chevron")
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.drawNew")
            ForEach(drawings.objects) { shape in
                InspectorToolComponents.rule
                Button {
                    screen.openWorkspace(.draw, shape: shape)
                } label: {
                    InspectorToolComponents.row(shape.name, hint: t(shape.kind.label) + " · " + String(format: t("geometry_point_count"), shape.points.count), icon: "chevron")
                }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.object." + shape.id)
            }
            if let removed = drawings.removed {
                Button {
                    state.perform {
                        if let map = state.map { try state.drawings.undo(on: map); screen.refreshValues() }
                    }
                } label: {
                    InspectorToolComponents.command(t("restore_object"), icon: "back", hint: removed.name)
                }
                .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.restoreObject")
            }
        }.toolPanel().padding(.bottom, 12)
        Button { clearsDrawings = true } label: { InspectorToolComponents.action(t("clear_objects"), destructive: true) }.disabled(drawings.objects.isEmpty)
            .accessibilityIdentifier("puntivia.clear_objects")
            .alert(t("clear_objects"), isPresented: $clearsDrawings) {
                Button(t("clear_objects"), role: .destructive) { state.perform { try state.clearObjects() } }.accessibilityIdentifier("puntivia.confirmClearObjects")
                Button(t("cancel"), role: .cancel) {}
            } message: { Text(t("drawings_clear_confirm")) }

    }
    @ViewBuilder private var examples: some View {
        Text(t("examples_current_hint")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.bottom, 10)
        VStack(spacing: 0) {
            action("draw_sample") { try state.draw(update: false) }
            InspectorToolComponents.rule
            action("replace_sample") { try state.draw(update: true) }
            InspectorToolComponents.rule
            action("clear_example") { try state.clearExampleObjects() }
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
    }
    @ViewBuilder private var routes: some View {
        InspectorPlaceRow(screen: screen, title: t("choose_start"), id: "routeOrigin", place: state.originPlace) { place in state.perform { try state.setEndpoint(start: true, place: place) } }
        Button { state.swapEndpoints() } label: { Label(t("swap_endpoints"), systemImage: "arrow.up.arrow.down").font(InspectorToolComponents.font(14, .semibold)).frame(maxWidth: .infinity, minHeight: 44) }.accessibilityIdentifier("puntivia.routeSwap")
        InspectorPlaceRow(screen: screen, title: t("choose_end"), id: "routeDestination", place: state.destinationPlace) { place in state.perform { try state.setEndpoint(start: false, place: place) } }
        InspectorChoiceField(t: t, title: t("route_mode"), id: "routeMode", names: InspectorMapLab.routeModes.map(t.callAsFunction), ids: InspectorMapLab.routeModes, index: state.routeMode) { state.routeMode = $0 }.padding(.top, 14)
        if state.routeMode == 3 { field("search_region", $state.city).padding(.top, 10) }
        results("view_routes")
        if state.routeVisible {
            if state.queryPhase == .idle { Text(t("route_stale")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.top, 12) }
            commandButton("remove_route") { try state.removeRoute() }.padding(.top, 14)
            action("nav_conditions") { screen.openWorkspace(.navConditions) }.padding(.top, 12)
        }
    }
    @ViewBuilder private var offline: some View {
        VStack(spacing: 12) {
            field("search_region", $state.city)
            Button { state.perform { try state.catalog(installed: false) } } label: {
                InspectorToolComponents.primary(t("run_catalog"))
            }.buttonStyle(InspectorPressStyle()).frame(minHeight: 48)
                .accessibilityIdentifier("puntivia.run_catalog")
            Button { state.perform { try state.catalog(installed: true) } } label: {
                InspectorToolComponents.action(t("packages_installed"), icon: "layer")
            }.buttonStyle(InspectorPressStyle()).frame(minHeight: 48)
                .accessibilityIdentifier("puntivia.packages_installed")
        }.fixedSize(horizontal: false, vertical: true)
        results("featured_result")
            .sheet(isPresented: Binding(get: { state.selectedCity != nil }, set: { if !$0 { state.selectedCity = nil } }), onDismiss: {
                confirmsPackageRemoval = packageToRemove != nil
            }) {
                if let city = state.selectedCity {
                    InspectorSheet(t: t, title: city.name, close: { state.selectedCity = nil }) {
                        VStack(spacing: 10) {
                            if city.installed {
                                packageAction("update_package", .update, city)
                                packageAction("pause_package", .pause, city)
                                packageAction("remove_package", .remove, city).padding(.top, 6)
                            } else { packageAction("download_package", .download, city) }
                        }
                    }
                }
            }
            .alert(t("remove_package"), isPresented: $confirmsPackageRemoval, presenting: packageToRemove) { city in
                Button(t("remove_package"), role: .destructive) {
                    packageToRemove = nil
                    state.perform { try state.applyPackage(.remove, to: city) }
                }.accessibilityIdentifier("puntivia.confirmRemovePackage")
                Button(t("cancel"), role: .cancel) { packageToRemove = nil }
            } message: { city in
                Text(city.name + "\n\n" + t("remove_package_confirm"))
            }
    }
    private func packageAction(_ key: String, _ operation: OfflineMaps.Action, _ city: InspectorMapLab.City) -> some View {
        Button {
            if operation == .remove { packageToRemove = city }
            state.selectedCity = nil
            if operation != .remove { state.perform { try state.applyPackage(operation, to: city) } }
        } label: {
            Text(t(key)).font(InspectorToolComponents.font(14, .semibold)).multilineTextAlignment(.center)
                .padding(.horizontal, 16).padding(.vertical, 12).frame(maxWidth: .infinity, minHeight: 48)
                .modifier(InspectorButtonSurface(primary: operation == .download, destructive: operation == .remove, elevation: .navigation))
        }
            .buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia." + key)
    }
    @ViewBuilder private func results(_ label: String) -> some View {
        if ![.mapSearch, .routes].contains(screen.page) || state.queryPhase != .idle {
            InspectorToolComponents.section(t(label), aside: state.rows.isEmpty ? nil : String(state.rows.count))
            if state.rows.isEmpty {
                Text(t(state.queryPhase == .loading ? "query_loading" : state.queryPhase == .failed ? "query_failed" : state.queryPhase == .idle && screen.page == .routes ? "routes_empty_hint" : state.queryPhase == .idle && screen.page == .mapSearch ? "search_empty_hint" : screen.page == .routes ? "routes_no_result" : screen.page == .mapSearch ? "places_no_result" : "not_registered")).font(InspectorToolComponents.font(13)).foregroundColor(InspectorToolComponents.color(.pvSub))
                    .frame(maxWidth: .infinity, alignment: .leading).padding(13).toolPanel()
            } else {
                VStack(spacing: 0) {
                    ForEach(state.rows) { row in
                        Button {
                            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                            row.action()
                        } label: {
                            InspectorToolComponents.row(
                                row.title, hint: row.detail,
                                icon: screen.page == .offline ? "more" : screen.page == .mapSearch ? "pin" : "chevron")
                        }
                        .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + row.id)
                        if row.id != state.rows.last?.id { InspectorToolComponents.rule }
                    }
                }.toolPanel()
            }
        }
    }
}

@MainActor struct InspectorMapTaskActions: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    var body: some View {
        InspectorNavigationActions(t: screen.t, primary: .init(
            id: screen.page == .routes ? "planRoute" : "run_places",
            title: screen.t(screen.page == .routes ? "plan_route" : "search_action"), enabled: state.canQuery, loading: state.queryPhase == .loading
        ) {
            state.perform {
                try state.route(InspectorMapLab.routeModes[state.routeMode])
            }
        })
    }
}
