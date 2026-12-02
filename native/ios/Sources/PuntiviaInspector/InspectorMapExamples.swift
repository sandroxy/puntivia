import BaiduMapAPI_Map
import BaiduMapAPI_Utils
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorMapExamples: NSObject, BMKTraceOverlayAnimationDelegate {
    private unowned let state: InspectorMapLab
    private let map: PuntiviaMap
    private var tools: MapUtilities?
    private var points = [String: GeoPoint]()
    private var groups = [String]()
    private var favoriteID: String?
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
    private func utilities() throws -> MapUtilities {
        if let tools { return tools }
        let value = try MapUtilities(runtime: state.runtime)
        tools = value
        return value
    }
    func run(_ operation: String) throws {
        if ["map_check_grid", "map_heat_toggle", "map_run_trace", "map_store_point"].contains(operation) { try seed() }
        switch operation {
        case "map_check_grid":
            try clear(); clustering = true; try focus(); try renderGrid()
        case "map_heat_toggle":
            try clear()
            let heat = BMKHeatMap()
            heat.mData = path.map { coordinate in
                let node = BMKHeatMapNode(); node.pt = coordinate; node.intensity = 1; return node
            }
            try map.setHeatmap(heat); try focus()
            state.message = t("map_heat") + " · \(points.count)"
        case "map_run_trace": try showTrace()
        case "map_hide_render": try clear(); state.message = t(operation)
        case "map_measure": try measure()
        case "map_favorites": state.message = t(operation) + " · \(try utilities().favorites().count)"
        case "map_store_point": try save()
        case "map_delete_saved":
            let removed = try favoriteID.map { try utilities().removeFavorite($0) } ?? false
            if removed { favoriteID = nil }
            state.message = t(operation) + " · \(removed)"
        default: break
        }
    }
    private func focus() throws {
        if let center = points["p5"] { try map.moveCamera(to: center, zoom: 16); state.focusExample(center, zoom: 16) }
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
        state.message = t("map_data_points") + " · \(points.count)\n" + t("map_groups_count") + " · \(clusters.count)"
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
        try focus(); state.message = t("map_trace") + " · \(points.count)"
    }
    nonisolated func traceOverlay(_ traceOverlay: BMKTraceOverlay, animationDidEnd flag: Bool) {
        let id = ObjectIdentifier(traceOverlay)
        DispatchQueue.main.async { [weak self] in
            guard let self, let trace = self.trace, ObjectIdentifier(trace) == id, flag else { return }
            self.state.message = self.t("map_finish_trace")
        }
    }
    func clear() throws {
        clustering = false; lastZoom = -1
        for id in groups { try map.removeObject(id) }
        groups.removeAll()
        trace?.delegate = nil; trace = nil
        try map.removeObject("reference-trace"); try map.setHeatmap(nil)
    }
    private func measure() throws {
        let u = try utilities()
        let a = try state.example(0,0), b = try state.example(0.01,0), c = try state.example(0,0.01)
        let distance = Int(try u.distanceMeters(a,b).rounded())
        let area = Int(try u.areaSquareMeters([a,b,c]).rounded())
        let inside = try u.contains([a,b,c], point: state.example(0.002,0.002))
        state.message = t("distance_m") + " · \(distance)\n" + t("map_area_m2") + " · \(area)\n" + t("map_contains") + " · \(inside)"
    }
    private func save() throws {
        let u = try utilities()
        if let favoriteID, try u.favorite(favoriteID) != nil { state.message = favoriteID; return }
        guard let coordinate = path.first else { return }
        let item = BMKFavPoiInfo()
        let name = "Puntivia " + UUID().uuidString.prefix(8)
        item.poiName = name; item.pt = coordinate
        let result = try u.addFavorite(item)
        favoriteID = try u.favorites().first { $0.poiName == name }?.favId
        state.message = t("map_store_point") + " · \(result)" + (favoriteID.map { " · " + $0 } ?? "")
    }
    func close() {
        trace?.delegate = nil; trace = nil
        clustering = false; tools?.close(); tools = nil
    }
}
