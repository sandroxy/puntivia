import PuntiviaMap
import SwiftUI

@MainActor struct InspectorMapAccess: View {
    let screen: InspectorToolsScreen
    var id = "grant"

    var body: some View {
        VStack(spacing: 8) {
            HStack {
                Text(screen.t("map_consent_gate")).font(InspectorToolComponents.font(16))
                    .frame(maxWidth: .infinity, alignment: .leading)
                InspectorEngraving(kind: .grid).frame(width: 72, height: 72)
            }
            Button { screen.owner.accessAction() } label: { InspectorToolComponents.action(screen.t("grant")) }
                .accessibilityIdentifier("puntivia." + id)
        }.inspectorReadingFace()
    }
}

@MainActor struct InspectorMapLabPage: View {
    unowned let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    @ObservedObject var drawings: InspectorDrawing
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
            InspectorMapAccess(screen: screen)
        } else {
            if !state.message.isEmpty && (!([.mapSearch, .routes].contains(screen.page)) || state.queryPhase != .loading && state.queryPhase != .loaded && state.message != t("query_failed")) { InspectorToolComponents.receipt(state.message)
                .accessibilityIdentifier("puntivia.mapOutcome").padding(.bottom, 8) }
            switch screen.page {
            case .mapLab: objects
            case .routes: routes
            default: EmptyView()
            }
            if screen.page == .routes, state.queryPhase == .failed, !state.queryTechnical.isEmpty {
                InspectorToolComponents.section(t("request_details"))
                InspectorToolComponents.receipt(state.queryTechnical).accessibilityIdentifier("puntivia.queryTechnical")
            }
        }
    }
    private var objects: some View { InspectorDrawingList(screen: screen, state: state, drawings: drawings, stars: screen.owner.stars) }
    @ViewBuilder var routeInputs: some View {
        InspectorPlaceEndpoints(
            first: InspectorPlaceRow(screen: screen, title: t("input_start"), id: "routeOrigin", place: state.originPlace, pickerTitle: t("choose_start")) { place in
                state.perform { try state.setEndpoint(start: true, place: place) }
            },
            second: InspectorPlaceRow(screen: screen, title: t("input_end"), id: "routeDestination", place: state.destinationPlace, pickerTitle: t("choose_end")) { place in
                state.perform { try state.setEndpoint(start: false, place: place) }
            },
            id: "routeSwap", swap: state.swapEndpoints)
        InspectorChoiceField(t: t, title: t("route_mode"), id: "routeMode", names: InspectorMapLab.routeModes.map(t.callAsFunction), ids: InspectorMapLab.routeModes, index: state.routeMode, taskSwitch: true) { state.routeMode = $0 }.padding(.top, 14)
    }
    @ViewBuilder private var routes: some View {
        routeInputs
        if state.routePlans.isEmpty { results("view_routes") }
        else { InspectorToolComponents.section(t("view_routes"), aside: String(state.routePlans.count)); InspectorRouteCards(screen: screen, state: state) }
        if state.routeVisible {
            if state.queryPhase == .idle { Text(t("route_stale")).font(InspectorToolComponents.font(12)).foregroundColor(InspectorToolComponents.color(.pvSub)).padding(.top, 12) }
            commandButton("remove_route") { try state.removeRoute() }.padding(.top, 14)
            action("nav_conditions") { screen.openWorkspace(.navConditions) }.padding(.top, 12)
        }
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
                                icon: screen.page == .mapSearch ? "pin" : "chevron")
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
