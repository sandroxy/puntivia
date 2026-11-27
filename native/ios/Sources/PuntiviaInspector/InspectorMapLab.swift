import BaiduMapAPI_Base
import BaiduMapAPI_Map
import BaiduMapAPI_Search
import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorMapLab: ObservableObject {
    struct Row: Identifiable {
        let id, title, detail: String
        let action: () -> Void
    }
    struct City: Identifiable {
        let id: Int32
        let name: String
        let installed: Bool
    }

    unowned let screen: InspectorToolsScreen
    var t: InspectorText { screen.t }
    var runtime: PuntiviaLocation { screen.owner.runtime }
    @Published private(set) var map: PuntiviaMap?
    @Published private(set) var ready = false
    @Published var message = ""
    @Published private(set) var rows = [Row]()
    @Published private(set) var floor: PuntiviaMap.IndoorFloor?
    @Published var selectedCity: City?
    @Published var term = "公园"
    @Published var city = "北京"
    @Published var origin = ""
    @Published var destination = ""
    let drawings = InspectorDrawing()
    weak var parent: InspectorMapLab?
    var objectID: String?
    @Published var objectName = ""
    @Published var kind = InspectorDrawing.Kind.point
    @Published var vertices = [GeoPoint]()
    var routePath = [GeoPoint](), routeSummary = ""
    private var fittedRoute = false
    @Published var chosenRoute: Int?
    private(set) var examples: InspectorMapExamples?
    private var search: PuntiviaSearch?, request: Subscription?, packages: OfflineMaps?

    init(screen: InspectorToolsScreen) { self.screen = screen }
    func perform(_ action: () throws -> Void) {
        guard runtime.hasConsent else { screen.owner.accessAction(); return }
        do { try action() }
        catch let e as LocationProblem { message = t.problem(e) }
        catch { message = error.localizedDescription }
    }
    func open() {
        guard runtime.hasConsent, map == nil, packages == nil else { return }
        perform {
            if screen.page == .offline {
                packages = try OfflineMaps(runtime: runtime) { [weak self] e in
                    guard let self else { return }
                    self.message = "\(self.t.clock(e.receivedAt)) · \(e.type) · \(e.state)"
                }
                return
            }
            let surface = try PuntiviaMap(runtime: runtime, onTap: { [weak self] point in
                guard let self else { return }
                    if self.screen.page == .draw { self.vertex(point); return }
                    self.message = self.t("map_tap_coordinate") + " · " + self.t.point(point)
                }, onError: { [weak self] e in
                guard let self else { return }
                self.message = self.t.problem(e)
            })
            surface.onReady = { [weak self] in self?.noteReady() }
            surface.onObject = { [weak self] id in
                guard let self else { return }
                self.message = self.t("object_id") + " · " + id
            }
            surface.onPlace = { [weak self] place in
                guard let self else { return }
                if self.screen.page == .draw { self.vertex(place.coordinate); return }
                self.message = [self.t("map_place"), place.name, place.id, self.t.point(place.coordinate)]
                    .compactMap { $0 }.joined(separator: " · ")
            }
            map = surface
            if screen.page == .mapLab {
                examples = try InspectorMapExamples(state: self, map: surface)
                surface.onCameraChanged = { [weak self] in self?.examples?.cameraChanged() }
            }
            surface.setDarkAppearance(screen.traitCollection.userInterfaceStyle == .dark)
            surface.appear()
            ready = surface.isReady
            surface.setLabelLanguage(t.usesChineseLabels ? .chinese : .english)
            if [.routes, .mapSearch].contains(screen.page) { search = try PuntiviaSearch(runtime: runtime) }
            if screen.page == .draw {
                if let base = parent?.map, let center = base.centerPoint {
                    try surface.moveCamera(to: center, zoom: base.zoomLevel)
                }
                paintDraft()
            }
            if screen.page == .routeDetail, routePath.count >= 2 {
                try surface.putObject("route", .line(routePath, color: .pvSuccess, width: 4), order: 5)
                message = routeSummary
                fitVisibleRoute()
            }
            if screen.page == .routes && origin.isEmpty {
                origin = try coordinates(example(39.90882, 116.39747))
                destination = try coordinates(example(39.9150, 116.4095))
            }
        }
    }
    func changeKind(_ selected: InspectorDrawing.Kind) {
        kind = selected
        if selected == .point, let first = vertices.first { vertices = [first] }
        paintDraft()
    }
    func vertex(_ point: GeoPoint) {
        if kind == .point { vertices = [point] } else { vertices.append(point) }
        paintDraft()
    }
    func undoVertex() { if !vertices.isEmpty { vertices.removeLast(); paintDraft() } }
    private func paintDraft() {
        guard let map else { return }
        perform {
            let id = "puntivia.editor.preview"
            if vertices.isEmpty {
                try map.removeObject(id)
            } else {
                try InspectorDrawing.Shape(id: id, name: objectName, kind: kind, points: vertices).draw(
                    on: map, preview: true)
            }
        }
    }
    func fitVisibleRoute() {
        guard screen.page == .routeDetail, !fittedRoute, let map, map.isReady,
            map.view.bounds.width > 48, map.view.bounds.height > 48, routePath.count >= 2
        else { return }
        do { try map.fit(routePath, padding: 24); fittedRoute = true } catch let e as LocationProblem {
            message = t.problem(e)
        } catch {}
    }
    private func noteReady() { if map != nil { ready = true; fitVisibleRoute() } }
    func example(_ latitude: Double, _ longitude: Double) throws -> GeoPoint {
        let point = try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: .gcj02)
        return runtime.coordinateSystem == .gcj02 ? point : try runtime.operations.convert(point, to: runtime.coordinateSystem)
    }
    private func coordinates(_ p: GeoPoint) -> String {
        String(format: "%.6f, %.6f", locale: Locale(identifier: "en_US_POSIX"), p.latitude, p.longitude)
    }
    private func node(_ input: String) throws -> BMKPlanNode {
        let pieces = input.components(separatedBy: ",").map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
        guard pieces.count == 2, let lat = Double(pieces[0]), let lon = Double(pieces[1]) else {
            throw LocationProblem("invalidCoordinate", stage: "route")
        }
        let point = try GeoPoint(latitude: lat, longitude: lon, coordinateSystem: runtime.coordinateSystem)
        let node = BMKPlanNode()
        node.pt = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        return node
    }
    func draw(update: Bool) throws {
        guard let map else { return }
        let a = try example(39.90882, 116.39747), b = try example(update ? 39.9106 : 39.9098, 116.3985)
        let c = try example(39.9093, 116.4000), path = [a, b, c]
        try map.putObject("area", .polygon(path, fill: .systemGreen.withAlphaComponent(0.18), stroke: .systemGreen, width: 2), order: 1)
        try map.putObject("path", .line(path, color: .pvAccent, width: 3), order: 2)
        try map.putObject("origin", .marker(a, title: t("input_start")), order: 3)
        try map.putObject("destination", .marker(c, title: t("input_end")), order: 4)
        try map.moveCamera(to: b, zoom: 16)
        message = map.objectIdentifiers.joined(separator: " · ")
    }
    func clearObjects() throws {
        drawings.clear()
        try map?.clearObjects()
        message = t("map_objects") + " · 0"
    }
    func toggle(_ layer: PuntiviaMap.Layer) throws {
        guard let map else { return }
        try map.setLayer(layer, enabled: !map.layerEnabled(layer))
        message = t("map_" + layer.rawValue) + " · " + t(try map.layerEnabled(layer) ? "on_label" : "off_label")
    }
    func readFloor() throws {
        floor = try map?.indoorFloor()
        message = t("shown_floor") + " · " + (floor?.displayedFloor ?? "—") + "\n"
            + t("device_floor") + " · " + (screen.owner.mapScreen.fix?.details.floor ?? "—")
    }
    func switchFloor(_ name: String) throws {
        guard let id = floor?.buildingID, let map else { return }
        message = name + " · " + String(try map.switchFloor(buildingID: id, floor: name))
    }
    func places() throws {
        let options = BMKPOICitySearchOption()
        options.keyword = term
        options.city = city
        try submit(MapQueries.placesInCity(options)) { [weak self] result in
            guard let self else { return [] }
            return (result.poiInfoList ?? []).enumerated().map { index, item in
                Row(id: "place\(index)", title: item.name ?? "—", detail: item.address ?? "") { [weak self] in
                    guard let self, let map = self.map, let search = self.search else { return }
                    self.perform {
                        let point = try search.coordinate(of: item.pt)
                        try map.setPoint(point, center: true)
                        self.message = [self.t("place_results"), item.name, item.uid, self.t.point(point)].compactMap { $0 }.joined(separator: " · ")
                    }
                }
            }
        }
    }
    func route(_ kind: String) throws {
        let from = try node(origin), to = try node(destination)
        chosenRoute = nil
        routeSummary = ""
        routePath = []
        try map?.removeObject("route")
        switch kind {
        case "plan_walk":
            let opt = BMKWalkingRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.walking(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_cycle":
            let opt = BMKRidingRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.cycling(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_transit":
            let opt = BMKTransitRoutePlanOption(); opt.city = city; opt.from = from; opt.to = to
            try submit(MapQueries.transit(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_intercity":
            let opt = BMKMassTransitRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.intercity(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        default:
            let opt = BMKDrivingRouteSearchOption(); opt.origin = from; opt.destination = to
            try submit(MapQueries.driving(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        }
    }
    private func alternatives(_ lines: [BMKRouteLine]) -> [Row] {
        lines.enumerated().map { index, line in
            var detail = "\(line.distance) m"
            if let d = line.duration as BMKTime? {
                let seconds = ((Int(d.dates) * 24 + Int(d.hours)) * 60 + Int(d.minutes)) * 60 + Int(d.seconds)
                detail += " · \(seconds) s"
            }
            return Row(id: "route\(index + 1)", title: t("map_select_route") + " \(index + 1)", detail: detail) { [weak self] in
                guard let self else { return }
                self.perform { try self.preview(line, index + 1) }
            }
        }
    }
    private func preview(_ line: BMKRouteLine, _ index: Int) throws {
        guard let search else { return }
        var path = [GeoPoint]()
        let steps: [BMKRouteStep]
        if let groups = line.steps as? [BMKMassTransitStep] {
            steps = groups.flatMap { group -> [BMKRouteStep] in
                let legs = group.steps ?? []
                return group.isSubStep ? legs : Array(legs.prefix(1))
            }
        } else {
            steps = line.steps as? [BMKRouteStep] ?? []
        }
        for step in steps where step.pointsCount > 0 {
            guard let segment = BMKPolyline(points: step.points, count: UInt(step.pointsCount)) else { continue }
            var out = [CLLocationCoordinate2D](repeating: CLLocationCoordinate2D(), count: Int(segment.pointCount))
            segment.getCoordinates(&out, range: NSRange(location: 0, length: out.count))
            path.append(contentsOf: try out.map { try search.coordinate(of: $0) })
        }
        guard path.count >= 2 else { throw LocationProblem("missingGeometry", stage: "route") }
        routePath = path
        chosenRoute = index
        routeSummary = t("preview_route") + " \(index) · \(line.distance) m"
        message = routeSummary
        screen.openWorkspace(.routeDetail)
    }
    private func submit<T>(_ query: MapQuery<T>, rows makeRows: @escaping (T) -> [Row]) throws {
        guard let search else { return }
        request?.close()
        rows = []; message = t("request_pending")
        request = try search.submit(query, timeoutMs: 30000) { [weak self] result in
            guard let self else { return }
            switch result {
            case .failure(let e): self.message = self.t.problem(e)
            case .success(let r):
                self.rows = r.value.map(makeRows) ?? []
                self.message = "\(query.operation) · \(r.providerCode) · \(self.rows.count)"
            }
        }
    }
    func catalog(installed: Bool) throws {
        guard let packages else { return }
        if installed {
            rows = try packages.installed().map { cityRow($0.cityID, $0.cityName, "\($0.ratio)%", true) }
        } else {
            rows = try packages.cities(named: city).map { cityRow($0.cityID, $0.cityName, "\($0.cityID)", false) }
        }
        message = t(installed ? "packages_installed" : "run_catalog") + " · \(rows.count)"
    }
    private func cityRow(_ id: Int32, _ name: String?, _ detail: String, _ installed: Bool) -> Row {
        let record = City(id: id, name: name ?? "—", installed: installed)
        return Row(id: "city\(id)", title: record.name, detail: detail) { [weak self] in self?.selectedCity = record }
    }
    func applyPackage(_ action: OfflineMaps.Action, to city: City) throws {
        guard let packages else { return }
        let accepted = try packages.apply(action, cityID: city.id)
        message = city.name + " · " + String(accepted)
    }
    func close() {
        examples?.close(); examples = nil
        request?.close(); request = nil
        search?.close(); search = nil
        packages?.close(); packages = nil
        map?.disappear(); map?.close(); map = nil
        rows = []; floor = nil; ready = false; message = ""; selectedCity = nil
    }
}
