import PuntiviaLocation
import SwiftUI

@MainActor final class InspectorViewportPolicy: ObservableObject {
    @Published var center: GeoPoint?
    @Published var zoom: Double?
}

@MainActor struct InspectorPolicyPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var policy: InspectorViewportPolicy
    @ObservedObject var editor: InspectorConfigurationEditor
    @State private var centerSpecified = false
    @State private var zoomSpecified = false
    @State private var ringEnabled = false
    @State private var latitude = ""
    @State private var longitude = ""
    @State private var zoom = ""
    @State private var radius = ""
    @State private var error = ""
    @State private var satellite = false
    @State private var initialized = false
    @State private var submitted = false
    private var t: InspectorText { screen.t }
    private var map: InspectorMapScreen { screen.owner.mapScreen }
    init(screen: InspectorToolsScreen) {
        self.screen = screen
        policy = screen.owner.viewportPolicy
        editor = screen.owner.configurationEditor
    }
    var body: some View {
        InspectorReadingView(screen: screen) {
            if screen.page == .viewport { viewport } else { timing }
        } action: {
            if screen.page == .viewport {
                InspectorNavigationActions(t: t, primary: .init(id: "saveViewport", title: t("apply"), perform: apply))
            }
        }.onAppear {
            guard !initialized else { return }
            initialized = true
            load()
        }
    }
    private func load() {
        centerSpecified = policy.center != nil
        zoomSpecified = policy.zoom != nil
        ringEnabled = map.showsReferenceArea
        satellite = map.showsSatellite
        latitude = policy.center.map { String($0.latitude) } ?? ""
        longitude = policy.center.map { String($0.longitude) } ?? ""
        zoom = policy.zoom.map { String($0) } ?? ""
        radius = map.referenceRadiusMeters.map(String.init) ?? ""
        editor.loadTiming(screen.owner.requestPolicy)
    }
    @ViewBuilder private var viewport: some View {
        UI.section(t("immediate_map_settings"))
        InspectorChoiceField(t: t, title: t("basemap_choice"), id: "basemap", names: [t("base_standard"), t("base_satellite")],
            ids: ["basemap.standard", "basemap.satellite"], index: satellite ? 1 : 0) { index in
                if map.showsSatellite != (index == 1) { map.toggleSatellite() }
                satellite = map.showsSatellite
            }
        Button { screen.open(.mapLayers) } label: { UI.row(t("map_layers"), icon: "chevron") }
            .accessibilityIdentifier("puntivia.map_layers").toolPanel().padding(.top, 10)

        UI.section(t("applied_map"))
        VStack(spacing: 0) {
            UI.row(t("initial_center"), value: policy.center.map(t.point) ?? t("center_unspecified"))
            UI.rule
            UI.row(t("camera_zoom"), value: policy.zoom.map { String($0) } ?? t("keep_zoom"))
            UI.rule
            UI.row(t("ring_policy"), value: map.showsReferenceArea ? map.radiusLabel : t("off_label"))
            UI.rule
            UI.row(t("map_actual"), value: map.viewportReadback)
                .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.viewportReadback")
        }.toolPanel()
        UI.section(t("edit_viewport"))
        choice("initial_center", $centerSpecified, "center_unspecified", "host_center", "centerMode")
        if centerSpecified {
            field("latitude", $latitude, "viewport.0")
            field("longitude", $longitude, "viewport.1")
        }
        choice("camera_zoom", $zoomSpecified, "keep_zoom", "custom_zoom", "zoomMode")
        if zoomSpecified { field("camera_zoom", $zoom, "viewport.2") }
        choice("ring_policy", $ringEnabled, "off_label", "on_label", "ringMode")
        if ringEnabled { field("target_range", $radius, "viewport.3") }
        if !error.isEmpty { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)) }
        VStack(spacing: 0) {
            Button {
                policy.center = nil
                policy.zoom = nil
                map.applyReferenceRing(nil)
                error = ""
                load()
            } label: {
                UI.command(t("reset_map"), icon: "back")
            }
            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.resetViewport")
            UI.rule
            Button {
                do { try map.showViewport(policy.center, zoom: policy.zoom) } catch {
                    self.error = t("invalid_viewport")
                }
            } label: {
                UI.command(t("show_viewport"), icon: "map")
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.applyViewport")
        }.toolPanel()
    }
    private func apply() {
        submitted = true
        guard !centerSpecified || (problem("latitude", latitude) == nil && problem("longitude", longitude) == nil),
              !zoomSpecified || problem("camera_zoom", zoom) == nil,
              !ringEnabled || problem("target_range", radius) == nil else { return }
        do {
            var point: GeoPoint?
            if centerSpecified {
                guard let lat = Double(latitude), let lon = Double(longitude) else {
                    throw LocationProblem("invalidCoordinate", stage: "camera")
                }
                point = try GeoPoint(
                    latitude: lat, longitude: lon, coordinateSystem: screen.owner.runtime.coordinateSystem)
            }
            let z = zoomSpecified ? Double(zoom) : nil
            let r = ringEnabled ? Int(radius) : nil
            guard !zoomSpecified || z.map({ $0.isFinite && (4...21).contains($0) }) == true,
                !ringEnabled || r.map({ (1...Int(Int32.max)).contains($0) }) == true
            else {
                error = t("invalid_viewport")
                return
            }
            policy.center = point
            policy.zoom = z
            map.applyReferenceRing(r)
            error = ""
            screen.refreshValues()
        } catch { self.error = t("invalid_viewport") }
    }
    private var timing: some View {
        VStack(alignment: .leading, spacing: 16) {
            field("new_fix_deadline", $editor.deadline, "firstDeadline")
            Text(t("first_wait_help")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
            InspectorToggleRow(title: t("stale_interval"), hint: t("stale_help"), id: "staleMode", isOn: $editor.checksStale).toolPanel()
            if editor.checksStale { field("stale_duration", $editor.stale, "staleSeconds") }
        }
    }
    private func millis(_ text: String) -> Int? { InspectorConfigurationEditor.millis(text) }
    private func choice(_ name: String, _ value: Binding<Bool>, _ off: String, _ on: String, _ id: String) -> some View
    {
        InspectorToggleRow(title: t(name), hint: t(value.wrappedValue ? on : off), id: id, isOn: value)
            .toolPanel().padding(.vertical, 5)
    }

    private func field(_ key: String, _ binding: Binding<String>, _ id: String) -> some View {
        let hint = key == "latitude" ? "input_latitude" : key == "longitude" ? "input_longitude" :
            key == "camera_zoom" ? "input_zoom" : key == "target_range" ? "input_positive_integer" : "input_seconds_value"
        let suffix = key == "latitude" || key == "longitude" ? "°" : key == "target_range" ? t("input_metres") :
            key == "camera_zoom" ? "" : t("input_seconds")
        return InspectorInputField(t: t, title: t(key), placeholder: t(hint), id: id, text: binding,
            kind: key == "target_range" ? .integer : .number, unit: suffix,
            error: submitted ? problem(key, binding.wrappedValue) : nil,
            validation: { problem(key, $0) }).padding(.bottom, 12)
    }
    private func problem(_ key: String, _ value: String) -> String? {
        switch key {
        case "latitude", "longitude":
            let limit = key == "latitude" ? 90.0 : 180.0
            return Double(value).map { $0.isFinite && (-limit...limit).contains($0) } == true ? nil : t("input_" + key)
        case "camera_zoom":
            return Double(value).map { $0.isFinite && (4...21).contains($0) } == true ? nil : t("input_zoom")
        case "target_range":
            return Int(value).map { (1...Int(Int32.max)).contains($0) } == true ? nil : t("input_positive_integer")
        default: return millis(value) == nil ? t("input_seconds_value") : nil
        }
    }
}
