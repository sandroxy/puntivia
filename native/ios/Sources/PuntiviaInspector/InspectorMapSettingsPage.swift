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
            if !error.isEmpty { UI.receipt(error) }
            UI.section(t("map_startup"))
            VStack(spacing: 0) {
                editRow(.zoom, title: "default_zoom", value: String(format: "%g", preferences.zoom))
                UI.rule
                editRow(.center, title: "initial_center", value: centerLabel)
            }.toolPanel()
            UI.section(t("map_display"))
            VStack(spacing: 0) {
                editRow(.basemap, title: "basemap_choice", value: t(preferences.satellite ? "base_satellite" : "base_standard"))
                UI.rule
                toggles([.buildings, .places, .traffic, .trafficEvents])
            }.toolPanel()
            UI.section(t("map_gestures"))
            toggles([.scroll, .zoom, .rotate, .tilt]).toolPanel()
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
    enum Field: String, Identifiable { case zoom, center, basemap, floor; var id: String { rawValue } }
    unowned let screen: InspectorToolsScreen
    let field: Field
    let floor: PuntiviaMap.IndoorFloor?
    let close: () -> Void
    @State private var specified = false
    @State private var latitude = ""
    @State private var longitude = ""
    @State private var zoom = ""
    @State private var selectedFloor = ""
    @State private var satellite = false
    @State private var submitted = false
    @State private var error = ""
    private var preferences: InspectorMapPreferences { screen.owner.mapPreferences }
    private var map: PuntiviaMap? { screen.owner.mapScreen.map }
    private var t: InspectorText { screen.t }
    private var title: String { t(field == .zoom ? "default_zoom" : field == .center ? "initial_center" : field == .basemap ? "basemap_choice" : "shown_floor") }

    var body: some View {
        InspectorSheet(t: t, title: title, close: close, confirm: confirm) {
            switch field {
            case .zoom:
                input("default_zoom", text: $zoom, id: "map.zoomInput", placeholder: "input_zoom")
                note("default_zoom_hint")
            case .center:
                InspectorChoiceOptions(names: [t("center_unspecified"), t("specify_center")],
                    ids: ["map.center.none", "map.center.specified"], index: specified ? 1 : 0) { specified = $0 == 1 }
                if specified {
                    input("latitude", text: $latitude, id: "map.latitude", placeholder: "input_latitude")
                    input("longitude", text: $longitude, id: "map.longitude", placeholder: "input_longitude")
                    Text(t("center_coordinate_hint") + " " + screen.owner.runtime.coordinateSystem.displayName)
                        .font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                }
                note("startup_center_hint")
            case .basemap:
                InspectorChoiceOptions(names: [t("base_standard"), t("base_satellite")],
                    ids: ["basemap.standard", "basemap.satellite"], index: satellite ? 1 : 0) { satellite = $0 == 1 }
            case .floor:
                if let floor {
                    InspectorChoiceOptions(names: floor.availableFloors, ids: floor.availableFloors.map { "floor." + $0 },
                        index: floor.availableFloors.firstIndex(of: selectedFloor) ?? -1) { selectedFloor = floor.availableFloors[$0] }
                }
            }
            if !error.isEmpty { UI.receipt(error) }
        }.onAppear {
            satellite = preferences.satellite; zoom = String(format: "%g", preferences.zoom)
            specified = preferences.hasCenter; selectedFloor = floor?.displayedFloor ?? ""
            do {
                if let point = try preferences.startupCenter(in: screen.owner.runtime) {
                    latitude = String(point.latitude); longitude = String(point.longitude)
                }
            } catch { self.error = t("startup_center_context") }
        }
    }
    private func note(_ key: String) -> some View {
        Text(t(key)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.vertical, 8)
    }
    private func problem(_ key: String, _ raw: String) -> String? {
        let range: ClosedRange<Double> = key == "latitude" ? -90...90 : key == "longitude" ? -180...180 : 4...21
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
            case .basemap: try preferences.setSatellite(satellite, map: map)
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
