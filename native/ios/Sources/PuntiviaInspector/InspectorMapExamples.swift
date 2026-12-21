import BaiduMapAPI_Map
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorMapExamples: NSObject, BMKTraceOverlayAnimationDelegate {
    private unowned let state: InspectorMapLab
    private let map: PuntiviaMap
    private var points = [String: GeoPoint]()
    private var groups = [String]()
    private(set) var activeOperation: String?
    private(set) var message = "" { didSet { state.objectWillChange.send() } }
    private var trace: BMKTraceOverlay?
    private var clustering = false
    private var lastZoom = -1
    init(state: InspectorMapLab, map: PuntiviaMap) throws {
        self.state = state; self.map = map
    }
    private func seed() throws {
        points.removeAll()
        for i in 0..<12 {
            points["p\(i)"] = try state.example(Double(i / 4) * 0.00065 + Double(i % 4) * 0.000003,
                                               Double(i / 4) * 0.0013 + Double(i % 4) * 0.000005)
        }
    }
    private var t: InspectorText { state.t }
    private var path: [CLLocationCoordinate2D] {
        (0..<12).compactMap { points["p\($0)"] }.map { CLLocationCoordinate2D(latitude: $0.latitude, longitude: $0.longitude) }
    }
    func run(_ operation: String) throws {
        if ["map_check_grid", "map_heat_toggle", "map_run_trace"].contains(operation) { try seed() }
        switch operation {
        case "map_check_grid":
            try clear(); clustering = true; try focus(); try renderGrid()
        case "map_heat_toggle":
            try clear()
            try showHeat()
            try focus()
            message = t("map_data_points") + " · \(points.count)"
        case "map_run_trace": try showTrace()
        case "map_hide_render": try clear(); message = ""
        default: break
        }
        if operation != "map_hide_render" { activeOperation = operation }
        state.objectWillChange.send()
    }
    private func showHeat() throws {
        let heat = BMKHeatMap()
        heat.mData = path.map { coordinate in
            let node = BMKHeatMapNode(); node.pt = coordinate; node.intensity = 1; return node
        }
        try map.setHeatmap(heat)
    }
    func reviewing(_ active: Bool) throws {
        guard activeOperation == "map_heat_toggle" else { return }
        if active { try map.setHeatmap(nil) } else { try showHeat() }
    }
    private func focus() throws {
        if let center = points["p5"] { state.focusExample(center, zoom: 16) }
    }
    func cameraChanged() {
        guard clustering, let zoom = map.zoomLevel, Int(floor(zoom)) != lastZoom else { return }
        state.perform { try renderGrid() }
    }
    private func renderGrid() throws {
        guard let zoom = map.zoomLevel else { return }
        lastZoom = Int(floor(zoom))
        for id in groups { try map.removeObject(id) }
        groups.removeAll()
        let clusters = try PointClusters.group(points, zoom: zoom, cellSize: 52)
        for cluster in clusters {
            let id = "group-" + cluster.id
            try map.putObject(id, .text(cluster.center, String(cluster.members.count), color: state.owner.display.accent, size: 18), order: 6)
            groups.append(id)
        }
        message = t("map_data_points") + " · \(points.count)\n" + t("map_groups_count") + " · \(clusters.count)"
    }
    private func showTrace() throws {
        try clear()
        var coordinates = path
        let option = BMKTraceOverlayOption(); option.animate = true; option.duration = 2.2
        guard let trace = BMKTraceOverlay(coordinates: &coordinates, count: UInt(coordinates.count), option: option) else {
            throw LocationProblem("providerFailed", stage: "trace")
        }
        self.trace = trace; trace.delegate = self
        let color = state.owner.display.accent
        try map.putProviderOverlay("reference-trace", overlay: trace, order: 5) { overlay in
            guard let path = overlay as? BMKTraceOverlay, let view = BMKTraceOverlayView(traceOverlay: path) else { return nil }
            view.strokeColor = color; view.lineWidth = 4
            return view
        }
        try focus(); message = t("map_trace") + " · \(points.count)"
    }
    nonisolated func traceOverlay(_ traceOverlay: BMKTraceOverlay, animationDidEnd flag: Bool) {
        let id = ObjectIdentifier(traceOverlay)
        DispatchQueue.main.async { [weak self] in
            guard let self, let trace = self.trace, ObjectIdentifier(trace) == id, flag else { return }
            self.message = self.t("map_finish_trace")
        }
    }
    func clear() throws {
        clustering = false; lastZoom = -1; activeOperation = nil
        for id in groups { try map.removeObject(id) }
        groups.removeAll()
        trace?.delegate = nil; trace = nil
        try map.removeObject("reference-trace"); try map.setHeatmap(nil)
    }
    func close() {
        trace?.delegate = nil; trace = nil
        clustering = false
    }
}
