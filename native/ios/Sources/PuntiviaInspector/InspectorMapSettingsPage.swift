import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor struct InspectorMapSettingsPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject private var preferences: InspectorMapPreferences
    @State private var editing: InspectorMapSettingsSheet.Field?
    @State private var floor: PuntiviaMap.IndoorFloor?
    @State private var error = ""
    private var t: InspectorText { screen.t }
    private var map: PuntiviaMap? { screen.owner.mapScreen.map }

    init(screen: InspectorToolsScreen) {
        self.screen = screen; preferences = screen.owner.mapPreferences
    }
    var body: some View {
        InspectorReadingView(screen: screen) {
            if !error.isEmpty { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.top, 9) }
            UI.section(t("map_startup"))
            VStack(spacing: 0) {
                editRow(.zoom, title: "default_zoom", value: zoomLabel)
                UI.rule
                editRow(.center, title: "initial_center", value: centerLabel)
            }.inspectorReadingFace()
            UI.section(t("map_display"))
            VStack(spacing: 0) {
                editRow(.basemap, title: "basemap_choice", value: t(preferences.basemap == .blank ? "base_blank" : preferences.basemap == .satellite ? "base_satellite" : "base_standard"))
                UI.rule
                toggles([.buildings, .places, .traffic, .trafficEvents])
                UI.rule
                detail(.urbanHeat, title: "urban_heat", hint: "urban_heat_hint")
                UI.rule
                editRow(.poi, title: "poi_categories", value: "")
                UI.rule
                editRow(.traffic, title: "traffic_colors", value: "")
                UI.rule
                InspectorLayerControls(screen: screen, drawings: screen.owner.drawings)
            }.toolPanel()
            UI.section(t("map_gestures"))
            VStack(spacing: 0) {
                toggles([.scroll, .zoom, .rotate, .tilt])
                UI.rule
                detail(.tapZoom, title: "tap_zoom")
                UI.rule
                detail(.holdZoom, title: "hold_zoom")
            }.toolPanel()
            UI.section(t("map_controls"))
            toggles([.scale]).toolPanel()
            UI.section(t("map_indoor"))
            VStack(spacing: 0) {
                toggles([.indoor])
                if preferences.enabled(.indoor) {
                    UI.rule
                    if let floor, !floor.availableFloors.isEmpty {
                        editRow(.floor, title: "shown_floor", value: floor.displayedFloor ?? t("unknown"))
                    } else { UI.row(t("indoor_no_floor"), hint: t("indoor_map_hint")) }
                }
            }.toolPanel()
        } action: {
            InspectorNavigationActions(t: t, secondary: [.init(id: "resetMapPreferences", title: t("restore_preferred"), perform: {
                restorePreferred()
            })])
        }
        .onAppear(perform: refreshFloor)
        .sheet(item: $editing) { field in
            InspectorMapSettingsSheet(screen: screen, field: field, floor: floor) {
                editing = nil; refreshFloor()
            }
        }
    }
    private var zoomLabel: String {
        String(format: "%g", preferences.zoom) + (preferences.zoom > 21 ? " · " + t("indoor_zoom_limit") : "")
    }
    private func detail(_ detail: InspectorMapPreferences.Detail, title: String, hint: String? = nil) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            InspectorToggleRow(title: t(title), hint: hint.map { t($0) }, id: "map_" + detail.rawValue,
                isOn: Binding(get: { preferences.enabled(detail) }, set: { value in
                    perform { try preferences.setDetail(detail, enabled: value, map: map) }
                }))
        }
    }
    private var centerLabel: String {
        do { return try preferences.center().map(t.point) ?? t("center_unspecified") }
        catch { return t("invalid_viewport") }
    }
    private func editRow(_ field: InspectorMapSettingsSheet.Field, title: String, value: String) -> some View {
        Button { editing = field } label: { UI.row(t(title), value: value, icon: "down") }
            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.map." + field.rawValue)
            .accessibilityValue(value)
    }
    private func toggles(_ layers: [PuntiviaMap.Layer]) -> some View {
        VStack(spacing: 0) {
            ForEach(layers, id: \.rawValue) { layer in
                if layer != layers.first { UI.rule }
                InspectorToggleRow(title: t(layer == .indoor ? "show_indoor_map" : "map_" + layer.rawValue), id: "map_" + layer.rawValue,
                    isOn: Binding(get: { preferences.enabled(layer) }, set: { value in
                        perform { try preferences.setLayer(layer, enabled: value, map: map); refreshFloor() }
                    }))
            }
        }
    }
    private func refreshFloor() {
        perform { floor = preferences.enabled(.indoor) ? try map?.indoorFloor() : nil }
    }
    private func restorePreferred() {
        let unchanged = preferences.matchesPreferred
        do {
            try preferences.restore(map: map)
            screen.owner.mapScreen.mapPreferencesDidChange(); refreshFloor()
            screen.notification.show(t(unchanged ? "preferences_unchanged" : "preferences_restored"), kind: unchanged ? .info : .success)
        } catch let problem as LocationProblem {
            error = t.problem(problem); screen.notification.show(t("preferences_restore_failed"), kind: .error)
        } catch {
            self.error = error.localizedDescription; screen.notification.show(t("preferences_restore_failed"), kind: .error)
        }
    }
    private func perform(_ action: () throws -> Void) {
        do { try action(); error = "" } catch let problem as LocationProblem { error = t.problem(problem) }
        catch { self.error = error.localizedDescription }
    }
}

/// Choice and text edits stay local until Confirm. Startup choices never move an already visible camera.
@MainActor struct InspectorMapSettingsSheet: View {
    typealias UI = InspectorToolComponents
    enum Field: String, Identifiable {
        case zoom, center, basemap, floor, poi
        case traffic = "trafficColors"
        var id: String { rawValue }
    }
    unowned let screen: InspectorToolsScreen
    let field: Field
    let floor: PuntiviaMap.IndoorFloor?
    let close: () -> Void
    @State private var specified = false
    @State private var latitude = ""
    @State private var longitude = ""
    @State private var zoom = ""
    @State private var selectedFloor = ""
    @State private var basemap: PuntiviaMap.Basemap = .standard
    @State private var categories = [true, true, true, true]
    @State private var customTraffic = false
    @State private var colors = InspectorMapPreferences.trafficColors
    @State private var submitted = false
    @State private var error = ""
    private var preferences: InspectorMapPreferences { screen.owner.mapPreferences }
    private var map: PuntiviaMap? { screen.owner.mapScreen.map }
    private var t: InspectorText { screen.t }
    private var title: String { t(field == .zoom ? "default_zoom" : field == .center ? "initial_center" : field == .basemap ? "basemap_choice" : field == .poi ? "poi_categories" : field == .traffic ? "traffic_colors" : "shown_floor") }

    var body: some View {
        InspectorSheet(t: t, title: title, close: close, confirm: confirm) {
            switch field {
            case .zoom:
                input("default_zoom", text: $zoom, id: "map.zoomInput", placeholder: "input_zoom")
                note("default_zoom_hint"); note("zoom_limits")
            case .center:
                InspectorChoiceOptions(names: [t("center_unspecified"), t("specify_center")],
                    ids: ["map.center.none", "map.center.specified"], index: specified ? 1 : 0) { specified = $0 == 1 }
                if specified {
                    input("longitude", text: $longitude, id: "map.longitude", placeholder: "input_longitude")
                    input("latitude", text: $latitude, id: "map.latitude", placeholder: "input_latitude")
                    Text(t("center_coordinate_hint") + " " + screen.owner.runtime.coordinateSystem.displayName)
                        .font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                }
                note("startup_center_hint")
            case .basemap:
                InspectorChoiceOptions(names: [t("base_standard"), t("base_satellite"), t("base_blank")],
                    ids: ["basemap.standard", "basemap.satellite", "basemap.blank"], index: basemap == .blank ? 2 : basemap == .satellite ? 1 : 0) {
                        basemap = [.standard, .satellite, .blank][$0]
                    }
                note("basemap_hint")
            case .poi:
                InspectorToggleRow(title: t("poi_all"), id: "map.poi.0", isOn: $categories[0])
                if categories[0] {
                    ForEach(1..<4) { index in
                        UI.rule
                        InspectorToggleRow(title: t(["poi_all", "poi_epidemic", "poi_travel", "poi_shop"][index]),
                            id: "map.poi.\(index)", isOn: $categories[index])
                    }
                }
                note("poi_hint")
            case .traffic:
                InspectorToggleRow(title: t("custom_traffic"), id: "map.customTraffic", isOn: $customTraffic)
                if customTraffic {
                    ForEach(0..<4) { index in
                        InspectorInputField(t: t, title: t(["traffic_smooth", "traffic_slow", "traffic_congested", "traffic_severe"][index]),
                            placeholder: "#RRGGBB", id: "map.trafficColor.\(index)", text: $colors[index],
                            error: submitted ? colorProblem(colors[index]) : nil, validation: colorProblem).padding(.top, 12)
                    }
                }
                note("traffic_colors_hint")
            case .floor:
                if let floor {
                    InspectorChoiceOptions(names: floor.availableFloors, ids: floor.availableFloors.map { "floor." + $0 },
                        index: floor.availableFloors.firstIndex(of: selectedFloor) ?? -1) { selectedFloor = floor.availableFloors[$0] }
                }
            }
            if !error.isEmpty { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.top, 9) }
        }.onAppear {
            basemap = preferences.basemap; zoom = String(format: "%g", preferences.zoom)
            categories = preferences.poiCategories; colors = preferences.trafficColors; customTraffic = preferences.customTraffic
            specified = preferences.hasCenter; selectedFloor = floor?.displayedFloor ?? ""
            if field == .center {
                do {
                    if let point = try preferences.startupCenter(in: screen.owner.runtime) {
                        latitude = String(point.latitude); longitude = String(point.longitude)
                    }
                } catch { self.error = t("startup_center_context") }
            }
        }
    }
    private func colorProblem(_ value: String) -> String? {
        InspectorMapPreferences.color(value.trimmingCharacters(in: .whitespacesAndNewlines)) == nil ? t("color_format") : nil
    }
    private func note(_ key: String) -> some View {
        Text(t(key)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.vertical, 8)
    }
    private func problem(_ key: String, _ raw: String) -> String? {
        let range: ClosedRange<Double> = key == "latitude" ? -90...90 : key == "longitude" ? -180...180 : 4...22
        return Double(raw.trimmingCharacters(in: .whitespacesAndNewlines)).map { $0.isFinite && range.contains($0) } == true
            ? nil : t(key == "default_zoom" ? "input_zoom" : "input_" + key)
    }
    private func input(_ key: String, text: Binding<String>, id: String, placeholder: String) -> some View {
        InspectorInputField(t: t, title: t(key), placeholder: t(placeholder), id: id, text: text,
            kind: .number, unit: key == "default_zoom" ? "" : "°",
            error: submitted ? problem(key, text.wrappedValue) : nil, showsLabel: key != "default_zoom",
            validation: { problem(key, $0) }).padding(.top, key == "default_zoom" ? 0 : 12)
    }
    private func confirm() {
        submitted = true
        do {
            switch field {
            case .zoom:
                guard problem("default_zoom", zoom) == nil, let value = Double(zoom.trimmingCharacters(in: .whitespacesAndNewlines)) else { return }
                try preferences.setZoom(value)
            case .center:
                if specified {
                    guard problem("latitude", latitude) == nil, problem("longitude", longitude) == nil,
                          let lat = Double(latitude.trimmingCharacters(in: .whitespacesAndNewlines)),
                          let lon = Double(longitude.trimmingCharacters(in: .whitespacesAndNewlines)) else { return }
                    preferences.setCenter(try screen.owner.runtime.mapPoint(latitude: lat, longitude: lon))
                } else { preferences.setCenter(nil) }
            case .basemap: try preferences.setBasemap(basemap, map: map)
            case .poi: try preferences.setPoi(categories, map: map)
            case .traffic:
                guard !customTraffic || colors.allSatisfy({ colorProblem($0) == nil }) else { return }
                try preferences.setTraffic(enabled: customTraffic, colors: colors.map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }, map: map)
            case .floor:
                guard let map, let id = floor?.buildingID, !selectedFloor.isEmpty else { error = t("indoor_no_floor"); return }
                let result = try map.switchFloor(buildingID: id, floor: selectedFloor)
                guard result == 0 else {
                    error = t(result == 2 ? "floor_not_focused" : result == 3 ? "floor_not_found" : "floor_switch_failed") + " · \(result)"
                    return
                }
            }
            screen.owner.mapScreen.mapPreferencesDidChange()
            close()
        } catch let problem as LocationProblem { error = t.problem(problem) }
        catch { self.error = error.localizedDescription }
    }
}
