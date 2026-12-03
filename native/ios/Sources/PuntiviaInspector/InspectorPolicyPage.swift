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
    @ObservedObject var timingPolicy: InspectorRequestPolicy
    @State private var centerSpecified = false
    @State private var zoomSpecified = false
    @State private var ringEnabled = false
    @State private var latitude = ""
    @State private var longitude = ""
    @State private var zoom = ""
    @State private var radius = ""
    @State private var deadline = ""
    @State private var silence = ""
    @State private var customSilence = false
    @State private var error = ""
    @State private var satellite = false
    @State private var initialized = false
    @State private var submitted = false
    private var t: InspectorText { screen.t }
    private var map: InspectorMapScreen { screen.owner.mapScreen }
    init(screen: InspectorToolsScreen) {
        self.screen = screen
        policy = screen.owner.viewportPolicy
        timingPolicy = screen.owner.requestPolicy
    }
    var body: some View {
        InspectorReadingView(screen: screen) {
            if screen.page == .viewport { viewport } else { timing }
        } action: {
            InspectorNavigationActions(t: t, primary: .init(
                id: screen.page == .viewport ? "saveViewport" : "saveTiming", title: t("apply"),
                perform: screen.page == .viewport ? apply : applyTiming))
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
        deadline = String(Double(timingPolicy.firstFixTimeoutMs) / 1000)
        customSilence = timingPolicy.staleAfterMs != nil
        silence = timingPolicy.staleAfterMs.map { String(Double($0) / 1000) } ?? ""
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
    @ViewBuilder private var timing: some View {
        UI.section(t("applied_timing"))
        VStack(spacing: 0) {
            UI.row(t("new_fix_deadline"), value: "\(timingPolicy.firstFixTimeoutMs) ms")
            UI.rule
            UI.row(t("stale_interval"), value: timingPolicy.staleAfterMs.map { "\($0) ms" } ?? t("off_label"))
        }.toolPanel().accessibilityIdentifier("puntivia.appliedTiming")
        Text(t("timing_scope")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.vertical, 10)
        UI.section(t("new_fix_deadline"))
        field("seconds_unit", $deadline, "firstDeadline")
        choice("stale_interval", $customSilence, "unset_value", "explicit_write", "staleMode")
        if customSilence { field("seconds_unit", $silence, "staleSeconds") }
        UI.section(t("recovery"))
        UI.row(t("recovery_observe"), hint: t("recovery_explain")).toolPanel()
        if !error.isEmpty { Text(error).foregroundColor(UI.color(.pvBad)) }
    }
    private func applyTiming() {
        submitted = true
        guard let first = millis(deadline), !customSilence || millis(silence) != nil else {
            error = t("apply_error")
            return
        }
        timingPolicy.firstFixTimeoutMs = first
        timingPolicy.staleAfterMs = customSilence ? millis(silence) : nil
        error = ""
    }
    private func millis(_ text: String) -> Int? {
        guard let seconds = Double(text), seconds.isFinite, (0.001...2147483.647).contains(seconds) else { return nil }
        return Int((seconds * 1000).rounded())
    }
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
