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

    unowned let owner: PuntiviaInspectorController
    private weak var screen: InspectorToolsScreen?
    private var page = InspectorToolsScreen.Page.mapLab
    var t: InspectorText { owner.copy }
    var runtime: PuntiviaLocation { owner.runtime }
    @Published private(set) var map: PuntiviaMap?
    @Published private(set) var ready = false
    enum QueryPhase { case idle, loading, loaded, failed }
    @Published var queryPhase = QueryPhase.idle
    @Published var queryTechnical = ""
    @Published var message = ""
    @Published private(set) var rows = [Row]()
    @Published var selectedCity: City?
    @Published var city = "" { didSet { if oldValue != city { invalidateQuery() } } }
    static let routeModes = ["plan_walk", "plan_cycle", "plan_drive", "plan_transit", "plan_intercity"]
    @Published var routeMode = 0 { didSet { if oldValue != routeMode { invalidateQuery() } } }
    @Published var originSource = 0
    @Published var destinationSource = 0
    private var capturedOrigin: GeoPoint?, capturedDestination: GeoPoint?
    func endpointSystem(start: Bool) -> String {
        let captured = start ? capturedOrigin : capturedDestination
        let source = start ? originSource : destinationSource
        return (source == 0 ? runtime.coordinateSystem : captured?.coordinateSystem ?? runtime.coordinateSystem).displayName
    }
    @Published var origin = "" { didSet { if oldValue != origin { invalidateQuery() } } }
    @Published var destination = "" { didSet { if oldValue != destination { invalidateQuery() } } }
    var drawings: InspectorDrawing { owner.drawings }
    var objectID: String?
    var starID: String?
    var savedStar: InspectorStar?
    @Published private(set) var savingDrawing = false
    @Published var originPlace: InspectorPlace?
    @Published var destinationPlace: InspectorPlace?
    @Published var objectName = ""
    @Published var kind = InspectorDrawing.Kind.point
    @Published var vertices = [GeoPoint]()
    var routePath = [GeoPoint](), routeSummary = ""
    @Published private(set) var routeVisible = false
    @Published var chosenRoute: Int?
    private(set) var examples: InspectorMapExamples?
    private var search: PuntiviaSearch?, request: Subscription?, packages: OfflineMaps?
    private var queryRevision = 0
    var canQuery: Bool {
        guard page == .routes else { return false }
        let from = originSource == 0 ? (try? InspectorCoordinateText.parse(origin, system: runtime.coordinateSystem)) : capturedOrigin
        let to = destinationSource == 0 ? (try? InspectorCoordinateText.parse(destination, system: runtime.coordinateSystem)) : capturedDestination
        return from != nil && to != nil && (routeMode != 3 || !city.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }
    private func invalidateQuery() {
        guard [.mapSearch, .routes].contains(page) else { return }
        queryRevision += 1; request?.close(); request = nil
        rows = []; queryPhase = .idle; queryTechnical = ""; message = ""
    }


    init(owner: PuntiviaInspectorController) { self.owner = owner }
    func perform(_ action: () throws -> Void) {
        guard runtime.hasConsent else { owner.accessAction(); return }
        do { try action() }
        catch let e as LocationProblem {
            if [.routes, .mapSearch].contains(page) { queryPhase = .failed; queryTechnical = t.problem(e); message = t("query_failed") }
            else { message = e.code == "missingInput" ? t("endpoint_missing") : t.problem(e) }
        }
        catch { message = error.localizedDescription }
    }
    func open(on screen: InspectorToolsScreen) {
        self.screen = screen; self.page = screen.page
        open()
        if let map, examples == nil, [.mapLab, .mapExamples].contains(page) {
            perform { examples = try InspectorMapExamples(state: self, map: map) }
        }
    }
    private func open() {
        guard runtime.hasConsent, map == nil, packages == nil else { return }
        perform {
            if page == .offline {
                packages = try OfflineMaps(runtime: runtime) { [weak self] e in
                    guard let self else { return }
                    self.message = "\(self.t.clock(e.receivedAt)) · \(e.type) · \(e.state)"
                }
                return
            }
            let surface = try owner.mapScreen.toolSurface(for: self)
            map = surface
            if [.mapLab, .mapExamples].contains(page) { examples = try InspectorMapExamples(state: self, map: surface) }
            ready = surface.isReady
            if page == .routes { search = try PuntiviaSearch(runtime: runtime) }
            if page == .routes && origin.isEmpty {
                if owner.mapScreen.fix != nil { try useEndpoint(start: true, source: 1) }
                if owner.mapScreen.selectedCoordinate != nil { try useEndpoint(start: false, source: 2) }
            }
        }
    }
    func setEndpoint(start: Bool, place: InspectorPlace) throws {
        let point = try place.mapPoint(runtime)
        if start { originPlace = place; origin = coordinates(point); capturedOrigin = point; originSource = 1 }
        else { destinationPlace = place; destination = coordinates(point); capturedDestination = point; destinationSource = 1 }
        invalidateQuery()
    }
    func swapEndpoints() {
        (originPlace, destinationPlace) = (destinationPlace, originPlace)
        (origin, destination) = (destination, origin)
        (originSource, destinationSource) = (destinationSource, originSource)
        (capturedOrigin, capturedDestination) = (capturedDestination, capturedOrigin)
        invalidateQuery()
    }
    func useEndpoint(start: Bool, source: Int) throws {
        if let place = source == 1 ? owner.mapScreen.currentPlace : owner.mapScreen.resolvedSelectedPlace { try setEndpoint(start: start, place: place); return }
        if source != 0 {
            guard let point = source == 1 ? owner.mapScreen.fix?.coordinate : owner.mapScreen.selectedCoordinate else {
                message = t("endpoint_missing"); return
            }
            let value = coordinates(point)
            if start { origin = value; capturedOrigin = point } else { destination = value; capturedDestination = point }
        }
        if start { originSource = source } else { destinationSource = source }
        invalidateQuery()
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
    func paintDraft() {
        owner.mapScreen.refreshWorkspace()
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
    private func paintRoute() throws {
        guard let map, let first = routePath.first, let last = routePath.last else { return }
        try map.putObject("puntivia.route", .line(routePath, color: .pvSuccess, width: 4), order: 5)
        for (id, point, title, color) in [("start", first, t("route_start_marker"), UIColor.pvSuccess), ("end", last, t("route_end_marker"), UIColor.pvBad)] {
            try map.putObject("puntivia.route." + id, .marker(point, title: title), order: 8)
            try map.putObject("puntivia.route." + id + ".label", .text(point, title, color: color, size: 16), order: 9)
        }
    }
    func fitVisibleRoute() {
        guard routePath.count >= 2 else { return }
        perform {
            try paintRoute()
            routeVisible = true
            owner.mapScreen.fitWorkspace(routePath, title: t("map_select_route") + " \(chosenRoute ?? 1)", summary: routeSummary)
        }
    }
    func surfaceClosed() { examples?.close(); examples = nil; map = nil; ready = false }
    func mapReady() {
        if page == .offline { return }
        if map == nil {
            open()
            perform {
                if [.mapLab, .draw].contains(page), let map { for object in drawings.objects { try object.draw(on: map) } }
                if routeVisible && routePath.count >= 2 { try paintRoute() }
            }
        }
        ready = true; examples?.cameraChanged()
    }
    func focusExample(_ point: GeoPoint, zoom: Double) {
        owner.mapScreen.stageWorkspace { try $0.moveCamera(to: point, zoom: zoom) }
    }
    func cameraChanged() { examples?.cameraChanged() }
    func objectSelected(_ id: String) {
        if let object = drawings.objects.first(where: { $0.id == id }) { message = object.name }
    }
    func beginDrawing() {
        open()
        if let objectID { perform { try map?.removeObject(objectID) } }
        owner.mapScreen.beginDrawing(self); paintDraft()
    }
    private func preservedVertices() -> [InspectorPlace] {
        vertices.enumerated().map { index, point in
            if let savedStar, index < savedStar.points.count,
               let old = try? savedStar.points[index].mapPoint(runtime),
               old.latitude == point.latitude && old.longitude == point.longitude { return savedStar.points[index] }
            return InspectorPlace(point)
        }
    }
    func saveDrawing() {
        guard !savingDrawing else { return }
        if let starID {
            savingDrawing = true
            let item = InspectorStar(id: starID, name: objectName, kind: kind.rawValue, points: preservedVertices())
            owner.stars.save(item) { [weak self] okay in
                guard let self else { return }
                self.savingDrawing = false
                if okay { self.savedStar = item; self.finishDrawing() } else { self.message = self.owner.stars.error ?? self.t("star_error") }
            }
        } else { finishDrawing() }
    }
    func starDrawing() {
        guard !savingDrawing, vertices.count >= kind.rawValue + 1 else { return }
        savingDrawing = true
        let id = starID ?? UUID().uuidString
        let item = InspectorStar(id: id, name: objectName.isEmpty ? t(kind.label) : objectName, kind: kind.rawValue, points: preservedVertices())
        owner.stars.save(item) { [weak self] okay in
            guard let self else { return }
            self.savingDrawing = false
            if okay { self.starID = id; self.savedStar = item; self.finishDrawing() }
            else { self.message = self.owner.stars.error ?? self.t("star_error") }
        }
    }
    private func finishDrawing() {
        perform {
            guard let map else { throw LocationProblem("closed", stage: "drawing") }
            try drawings.save(id: objectID, starID: starID, name: objectName, unnamed: t(kind.label), kind: kind, points: vertices, map: map)
            if let savedStar { _ = try drawings.importStar(savedStar, runtime: runtime) }
            try map.removeObject("puntivia.editor.preview")
            owner.mapScreen.endDrawing(self); page = .mapLab; screen?.back()
        }
    }
    func hideDraft() {
        guard let map else { return }
        try? map.removeObject("puntivia.editor.preview")
        if let objectID, let object = drawings.objects.first(where: { $0.id == objectID }) { try? object.draw(on: map) }
    }
    func cancelDrawing() { hideDraft(); owner.mapScreen.endDrawing(self); page = .mapLab; screen?.back() }
    func leave(_ page: InspectorToolsScreen.Page) {
        if page == .draw { hideDraft(); owner.mapScreen.endDrawing(self) }
        if [.mapSearch, .routes].contains(page) {
            queryRevision += 1; request?.close(); request = nil
            if queryPhase == .loading { queryPhase = .idle; queryTechnical = ""; message = "" }
        }
        if self.page == page { screen = nil }
    }
    func example(_ latitudeOffset: Double, _ longitudeOffset: Double) throws -> GeoPoint {
        guard let anchor = owner.mapScreen.selectedCoordinate ?? owner.mapScreen.fix?.coordinate else {
            throw LocationProblem("missingInput", stage: "mapExample")
        }
        return try GeoPoint(latitude: anchor.latitude + latitudeOffset, longitude: anchor.longitude + longitudeOffset,
            coordinateSystem: anchor.coordinateSystem)
    }
    func removeRoute() throws {
        for id in ["puntivia.route", "puntivia.route.start", "puntivia.route.end", "puntivia.route.start.label", "puntivia.route.end.label"] { try map?.removeObject(id) }
        routeVisible = false
        owner.mapScreen.endRouteContext()
        message = t("route_removed")
    }
    func clearExampleObjects() throws {
        for id in ["area", "path", "origin", "destination"] { try map?.removeObject(id) }
        try examples?.clear()
        message = t("clear_example")
    }
    private func coordinates(_ p: GeoPoint) -> String {
        InspectorCoordinateText.format(p)
    }
    private func node(_ input: String, captured: GeoPoint?) throws -> BMKPlanNode {
        let point = try captured ?? InspectorCoordinateText.parse(input, system: runtime.coordinateSystem)
        try runtime.requireSupportedPoint(point)
        let node = BMKPlanNode()
        node.pt = CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        return node
    }
    func draw(update: Bool) throws {
        guard let map else { return }
        let a = try example(0, 0), b = try example(update ? 0.00178 : 0.00098, 0.00103)
        let c = try example(0.00048, 0.00253), path = [a, b, c]
        try map.putObject("area", .polygon(path, fill: .systemGreen.withAlphaComponent(0.18), stroke: .systemGreen, width: 2), order: 1)
        try map.putObject("path", .line(path, color: owner.display.accent, width: 3), order: 2)
        try map.putObject("origin", .marker(a, title: t("input_start")), order: 3)
        try map.putObject("destination", .marker(c, title: t("input_end")), order: 4)
        try map.moveCamera(to: b, zoom: 16)
        focusExample(b, zoom: 16)
        message = map.objectIdentifiers.joined(separator: " · ")
    }
    func clearObjects() throws {
        if let map {
            for id in drawings.objects.map(\.id) { try map.removeObject(id) }
        }
        drawings.clear()
        message = ""
        screen?.notification.show(t("drawings_cleared"), kind: .success)
    }

    func route(_ kind: String) throws {
        let from = try node(origin, captured: originSource == 0 ? nil : capturedOrigin)
        let to = try node(destination, captured: destinationSource == 0 ? nil : capturedDestination)
        chosenRoute = nil
        routeVisible = false
        owner.mapScreen.endRouteContext()
        routeSummary = ""
        routePath = []
        for id in ["puntivia.route", "puntivia.route.start", "puntivia.route.end", "puntivia.route.start.label", "puntivia.route.end.label"] { try map?.removeObject(id) }
        switch kind {
        case "plan_walk":
            let opt = BMKWalkingRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.walking(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_cycle":
            let opt = BMKRidingRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.cycling(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_transit":
            let opt = BMKTransitRoutePlanOption(); opt.city = city.trimmingCharacters(in: .whitespacesAndNewlines); opt.from = from; opt.to = to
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
            var detail = t.distance(Double(line.distance))
            if let d = line.duration as BMKTime? {
                let seconds = ((Int(d.dates) * 24 + Int(d.hours)) * 60 + Int(d.minutes)) * 60 + Int(d.seconds)
                detail += " · " + t.duration(seconds)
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
                let legs = group.steps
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
        let seconds: Int?
        if let time = line.duration as BMKTime? {
            let days = Int(time.dates), hours = Int(time.hours)
            let minutes = Int(time.minutes), remainder = Int(time.seconds)
            seconds = days * 86400 + hours * 3600 + minutes * 60 + remainder
        } else { seconds = nil }
        routeSummary = t.distance(Double(line.distance)) + (seconds.map { " · " + t.duration($0) } ?? "")
        message = routeSummary
        fitVisibleRoute()
    }
    private func submit<T>(_ query: MapQuery<T>, rows makeRows: @escaping (T) -> [Row]) throws {
        guard let search else { return }
        queryRevision += 1; let revision = queryRevision
        request?.close()
        rows = []; queryPhase = .loading; queryTechnical = ""; message = t("query_loading")
        request = try search.submit(query, timeoutMs: 30000) { [weak self] result in
            guard let self, self.queryRevision == revision else { return }
            self.request = nil
            switch result {
            case .failure(let e):
                self.queryPhase = .failed; self.message = self.t("query_failed"); self.queryTechnical = self.t.problem(e)
            case .success(let r):
                self.rows = r.value.map(makeRows) ?? []
                self.queryPhase = r.providerCode == 0 ? .loaded : .failed
                self.message = r.providerCode == 0 ? String(format: self.t("query_count"), self.rows.count) : self.t("query_failed")
                self.queryTechnical = "\(query.operation) · \(r.providerCode) · \(self.rows.count)"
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
        if page == .draw, let map {
            try? map.removeObject("puntivia.editor.preview")
            if let objectID, let object = drawings.objects.first(where: { $0.id == objectID }) { try? object.draw(on: map) }
        }
        owner.mapScreen.releaseWorkspace(self)
        map = nil
        rows = []; ready = false; message = ""; selectedCity = nil
        queryPhase = .idle; queryTechnical = ""
        objectID = nil; objectName = ""; vertices = []; kind = .point
        routePath = []; routeSummary = ""; chosenRoute = nil; routeVisible = false
        city = ""; origin = ""; destination = ""
        originSource = 0; destinationSource = 0; capturedOrigin = nil; capturedDestination = nil
    }
}
