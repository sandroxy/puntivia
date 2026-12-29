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
    @Published private(set) var routePlans = [InspectorRoutePlan]()
    private var routeSegments = [InspectorRouteRenderer.Segment]()
    @Published var city = "" { didSet { if oldValue != city { invalidateQuery() } } }
    static let routeModes = ["plan_walk", "plan_cycle", "plan_drive", "plan_transit"]
    @Published var routeMode = 0 { didSet { if oldValue != routeMode { invalidateQuery() } } }
    @Published var originSource = 0
    @Published var destinationSource = 0
    private var capturedOrigin: GeoPoint?, capturedDestination: GeoPoint?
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
    @Published var circleRadius: Double?
    @Published var editingDrawing = false
    @Published var editingVertex: Int?
    @Published private(set) var insertion: Int?
    private var vertexSources: [InspectorPlace?] = []
    private var movedCursor = false
    func cursorMoved() { movedCursor = true }
    private enum VertexChange {
        case insert(Int, GeoPoint, InspectorPlace?), remove(Int), replace(Int, GeoPoint), radius(Double?)
    }
    private var vertexHistory = [VertexChange]()
    var canUndoDrawing: Bool { !vertexHistory.isEmpty }
    var routePath = [GeoPoint](), routeSummary = ""
    private let routeRenderer = InspectorRouteRenderer()
    private var selectedRoutePlan: InspectorRoutePlan?
    @Published private(set) var routeVisible = false
    @Published var chosenRoute: Int?
    private(set) var examples: InspectorMapExamples?
    private var search: PuntiviaSearch?, request: Subscription?
    private var queryRevision = 0
    var canQuery: Bool {
        guard page == .routes else { return false }
        let from = originSource == 0 ? (try? InspectorCoordinateText.parse(origin, system: runtime.coordinateSystem)) : capturedOrigin
        let to = destinationSource == 0 ? (try? InspectorCoordinateText.parse(destination, system: runtime.coordinateSystem)) : capturedDestination
        return from != nil && to != nil
    }
    private func invalidateQuery() {
        guard [.mapSearch, .routes].contains(page) else { return }
        queryRevision += 1; request?.close(); request = nil
        rows = []; routePlans = []; queryPhase = .idle; queryTechnical = ""; message = ""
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
        if let map, examples == nil, page.isMapSample {
            perform { examples = try InspectorMapExamples(state: self, map: map) }
        }
    }
    private func open() {
        guard runtime.hasConsent, map == nil else { return }
        perform {
            let surface = try owner.mapScreen.toolSurface(for: self)
            map = surface
            if page.isMapSample { examples = try InspectorMapExamples(state: self, map: surface) }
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
    func clearOrigin() {
        originPlace = nil; origin = ""; capturedOrigin = nil; originSource = 0
        invalidateQuery()
    }
    func swapEndpoints() {
        owner.swapPlaceDrafts("routeOrigin", "routeDestination")
        (originPlace, destinationPlace) = (destinationPlace, originPlace)
        (origin, destination) = (destination, origin)
        (originSource, destinationSource) = (destinationSource, originSource)
        (capturedOrigin, capturedDestination) = (capturedDestination, capturedOrigin)
        invalidateQuery()
    }
    func useEndpoint(start: Bool, source: Int) throws {
        if let place = source == 1 ? owner.mapScreen.currentPlace : owner.mapScreen.resolvedSelectedPlace { try setEndpoint(start: start, place: place); owner.placeDraft(start ? "routeOrigin" : "routeDestination", place: place).usesCurrentLocation = source == 1; return }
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
    func slotTitle(_ slot: Int) -> String {
        slot == 0 ? t("vertex_prepend") : String(format: t("vertex_between"), slot, slot == vertices.count ? 1 : slot + 1)
    }
    var insertionNeighbors: [GeoPoint] {
        guard let slot = insertion, !vertices.isEmpty else { return [] }
        return slot == 0 ? [vertices[0]] : [vertices[slot-1], vertices[slot % vertices.count]]
    }
    func beginInsertion(_ slot: Int) {
        guard !savingDrawing, !vertices.isEmpty, (0...vertices.count).contains(slot) else { return }
        perform {
            let next = vertices[slot % vertices.count]
            var target = next
            if slot > 0 {
                let previous = vertices[slot - 1]
                let delta = (next.longitude - previous.longitude + 540).truncatingRemainder(dividingBy: 360) - 180
                let middle = (previous.longitude + delta / 2 + 540).truncatingRemainder(dividingBy: 360) - 180
                target = try GeoPoint(latitude: (next.latitude + previous.latitude) / 2, longitude: middle, coordinateSystem: next.coordinateSystem)
            }
            insertion = slot
            editingVertex = nil
            movedCursor = false
            paintDraft()
            owner.mapScreen.focusWorkspace(target)
        }
    }
    func vertex(_ coordinate: GeoPoint) {
        guard !savingDrawing else { return }
        var point = coordinate
        if let slot = insertion {
            guard !insertionNeighbors.contains(where: { InspectorGeometryValidation.same($0, point) }) else {
                owner.mapScreen.showNotification(t("drawing_duplicate_vertex"), kind: .error); return
            }
            vertexHistory.append(.remove(slot))
            vertices.insert(point, at: slot)
            vertexSources.insert(nil, at: slot)
            insertion = nil
            paintDraft()
            return
        }
        if kind == .circle {
            if let old = vertices.first { vertexHistory.append(.replace(0, old)); vertices = [point] }
            else { vertexHistory.append(.remove(0)); vertices = [point]; vertexSources = [nil] }
            paintDraft(); return
        }
        if !movedCursor, let index = editingVertex, vertices.indices.contains(index) { point = vertices[index] }
        if let index = editingVertex, vertices.indices.contains(index), InspectorGeometryValidation.same(vertices[index], point) { editingVertex = nil; paintDraft(); return }
        if editingVertex == nil, let last = vertices.last, InspectorGeometryValidation.same(last, point) {
            owner.mapScreen.showNotification(t("drawing_duplicate_vertex"), kind: .error); return
        }
        if let index = editingVertex, vertices.indices.contains(index) {
            vertexHistory.append(.replace(index, vertices[index])); vertices[index] = point; editingVertex = nil
        } else { vertexHistory.append(.remove(vertices.count)); vertices.append(point); vertexSources.append(nil) }
        paintDraft()
    }
    func undoVertex() {
        guard !savingDrawing, insertion == nil, let change = vertexHistory.popLast() else { return }
        switch change {
        case .insert(let index, let point, let source):
            vertices.insert(point, at: index); vertexSources.insert(source, at: index)
        case .remove(let index):
            vertices.remove(at: index); vertexSources.remove(at: index)
        case .replace(let index, let point): vertices[index] = point
        case .radius(let radius): circleRadius = radius
        }
        editingVertex = nil; paintDraft()
    }
    func removeVertex(_ index: Int) {
        guard !savingDrawing, insertion == nil, vertices.indices.contains(index) else { return }
        vertexHistory.append(.insert(index, vertices[index], vertexSources.remove(at: index))); vertices.remove(at: index); editingVertex = nil; paintDraft()
    }
    func selectVertex(_ index: Int) {
        guard !savingDrawing, insertion == nil, vertices.indices.contains(index) else { return }
        editingVertex = index
        movedCursor = false
        paintDraft()
        owner.mapScreen.focusWorkspace(vertices[index])
    }
    func editDrawing(_ shape: InspectorDrawing.Shape? = nil, kind: InspectorDrawing.Kind = .point) {
        if let shape, owner.fences.protects(shape.regionID) { geometryNotice(t("fence_locked"), error: true); return }
        guard !editingDrawing else { beginDrawing(); owner.mapScreen.showNotification(t("drawing_finish_first"), kind: .error); return }
        objectID = shape?.id; starID = shape?.starID; savedStar = shape?.saved
        objectName = shape?.saved?.name ?? shape?.name ?? ""; self.kind = shape?.kind ?? kind; vertices = shape?.points ?? []
        vertexSources = vertices.indices.map { index in
            guard let sources = shape?.sourcePoints, sources.indices.contains(index) else { return nil }
            return sources[index]
        }
        insertion = nil
        circleRadius = shape?.radiusMeters
        vertexHistory = []; editingVertex = nil; editingDrawing = true
        movedCursor = false
        beginDrawing()
        if let shape { owner.mapScreen.focusGeometry(shape.bounds) }
    }
    func paintDraft() {
        owner.mapScreen.refreshWorkspace()
        guard let map else { return }
        perform {
            try InspectorGeometryRenderer.draft(vertices, kind: kind, active: editingVertex, radius: circleRadius, on: map, accent: owner.display.accent)
        }
    }
    private func paintRoute() throws {
        guard let map else { return }
        try routeRenderer.draw(routeSegments, on: map, t: t)
    }
    func fitVisibleRoute() {
        guard routePath.count >= 2 else { return }
        perform {
            try paintRoute()
            routeVisible = true
            if let route = selectedRoutePlan { owner.mapScreen.fitWorkspace(routePath, route: route) }
        }
    }
    func surfaceClosed() { examples?.close(); examples = nil; routeRenderer.release(); map = nil; ready = false }
    func mapReady() {
        if map == nil {
            open()
            perform {
                if page == .mapLab, let map { try drawings.render(on: map) }
                if routeVisible && routePath.count >= 2 { try paintRoute() }
            }
        }
        ready = true; examples?.cameraChanged()
    }
    func focusExample(_ point: GeoPoint, zoom: Double) {
        owner.mapScreen.focusWorkspace(point, zoom: zoom)
    }
    func cameraChanged() { examples?.cameraChanged(); if routeVisible, let map { routeRenderer.updateLabels(map) } }
    func objectSelected(_ id: String) {
        if editingDrawing, id.hasPrefix(InspectorGeometryRenderer.draftID + ".vertex."), let index = Int(id.split(separator: ".").last ?? ""), vertices.indices.contains(index) {
            if insertion != nil { owner.mapScreen.showNotification(t("drawing_duplicate_vertex"), kind: .error) }
            else { selectVertex(index) }
        }
    }
    var displayName: String { objectName.isEmpty ? savedStar?.title ?? drawings.defaultName(kind: kind, id: objectID, text: t) : objectName }
    func editCircleRadius() {
        let alert = UIAlertController(title: t("circle_radius"), message: nil, preferredStyle: .alert)
        alert.addTextField { field in
            field.text = self.circleRadius.map { String($0) }; field.placeholder = self.t("input_positive_number")
            field.keyboardType = .decimalPad; field.clearButtonMode = .whileEditing
            field.accessibilityIdentifier = "puntivia.circleRadiusInput"
        }
        alert.addAction(UIAlertAction(title: t("cancel"), style: .cancel))
        let confirm = UIAlertAction(title: t("confirm"), style: .default) { [weak self, weak alert] _ in
            guard let self, let value = Double(alert?.textFields?.first?.text ?? ""), value.isFinite, value > 0 else { return }
            if self.circleRadius != value { self.vertexHistory.append(.radius(self.circleRadius)) }
            self.circleRadius = value; self.paintDraft()
        }
        confirm.isEnabled = circleRadius != nil; alert.addAction(confirm); alert.preferredAction = confirm
        alert.textFields?.first?.addAction(UIAction { [weak alert] _ in
            confirm.isEnabled = Double(alert?.textFields?.first?.text ?? "").map { $0.isFinite && $0 > 0 } ?? false
        }, for: .editingChanged)
        alert.view.tintColor = owner.display.accent; alert.view.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
        owner.mapScreen.present(alert, animated: true) { [weak alert] in
            guard let alert else { return }; (alert.presentationController?.containerView ?? alert.view).addGestureRecognizer(InspectorKeyboardDismissGesture())
        }
    }
    func renameDrawing() {
        InspectorNamePrompt.show(on: owner.mapScreen, t: t, value: objectName, accent: owner.display.accent) { self.objectName = $0; self.owner.mapScreen.refreshWorkspace() }
    }
    func drawingSurface() throws -> PuntiviaMap {
        let surface = try owner.mapScreen.toolSurface(for: self)
        map = surface
        return surface
    }
    func beginDrawing() {
        open()
        if let objectID { perform { try InspectorGeometryRenderer.remove(objectID, on: map) } }
        owner.mapScreen.beginDrawing(self); paintDraft()
    }
    private func preservedVertices() -> [InspectorPlace] {
        vertices.enumerated().map { index, point in
            if vertexSources.indices.contains(index), let source = vertexSources[index],
               let old = try? source.mapPoint(runtime), old.latitude == point.latitude, old.longitude == point.longitude { return source }
            return InspectorPlace(point)
        }
    }
    func starDrawing(_ shape: InspectorDrawing.Shape) {
        guard shape.starID == nil, drawings.changing.insert(shape.id).inserted else { return }
        let identity = shape.id.hasPrefix("star.") ? String(shape.id.dropFirst(5)) : UUID().uuidString
        let item = InspectorStar(id: identity, name: shape.name, kind: shape.kind.rawValue, points: shape.sourcePoints ?? shape.points.map { InspectorPlace($0) }, radiusMeters: shape.radiusMeters, regionID: shape.regionID, display: shape.display)
        owner.stars.save(item) { [weak self] okay in
            guard let self else { return }
            defer { self.drawings.changing.remove(shape.id) }
            guard okay else { self.geometryNotice(self.owner.stars.error ?? self.t("star_error"), error: true); return }
            self.perform {
                let selected = self.drawings.selectedID == shape.id
                try self.drawings.remove(shape.id, on: self.map, undoable: false)
                let saved = try self.drawings.importStar(item, runtime: self.runtime)
                if let map = self.map { try self.drawings.draw(saved, on: map) }
                if selected { try self.owner.mapScreen.replaceDrawingSelection(saved) }
                self.owner.mapScreen.refreshObjects()
                self.geometryNotice(self.t("star_saved"))
            }
        }
    }
    func updateDisplay(id: String, star: InspectorStar?, value: InspectorObjectDisplay, dismiss: Bool = false) {
        guard drawings.changing.insert(id).inserted else { return }
        func finish(_ updated: InspectorStar?) {
            drawings.changing.remove(id)
            if objectID == id { savedStar = updated }
            drawings.updateDisplay(id: id, display: value, star: updated)
            owner.mapScreen.displayChanged(id: dismiss ? id : nil)
        }
        guard let star else { finish(nil); return }
        owner.stars.updateDisplay(star.id, value) { [self] result in
            switch result {
            case .success(let updated): finish(updated)
            case .failure(let error):
                drawings.changing.remove(id)
                geometryNotice(error.localizedDescription, error: true)
                owner.mapScreen.refreshObjects()
            }
        }
    }
    func renameStar(_ item: InspectorStar, on screen: InspectorToolsScreen) {
        InspectorNamePrompt.show(on: screen, t: t, value: item.name, accent: owner.display.accent) { [weak self] name in
            guard let self else { return }
            var value = item; value.name = name
            self.owner.stars.save(value) { okay in
                guard okay else { self.geometryNotice(self.owner.stars.error ?? self.t("star_error"), error: true); return }
                self.perform {
                    if self.drawings.objects.contains(where: { $0.starID == item.id }) {
                        _ = try self.drawings.importStar(value, runtime: self.runtime)
                        self.owner.mapScreen.refreshObjects()
                    }
                    self.geometryNotice(self.t("star_renamed"))
                }
            }
        }
    }
    func unstarDrawing(_ item: InspectorStar) {
        let key = "star." + item.id
        guard drawings.changing.insert(key).inserted else { return }
        do { _ = try drawings.importStar(item, runtime: runtime) }
        catch { drawings.changing.remove(key); geometryNotice(error.localizedDescription, error: true); return }
        owner.stars.remove(item) { [weak self] okay in
            guard let self else { return }
            defer { self.drawings.changing.remove(key) }
            guard okay else { self.geometryNotice(self.owner.stars.error ?? self.t("star_error"), error: true); return }
            self.drawings.detachStar(item.id)
            self.owner.mapScreen.refreshObjects()
            self.geometryNotice(self.t("star_removed"))
        }
    }
    func deleteDrawing(_ shape: InspectorDrawing.Shape) {
        guard !owner.fences.protects(shape.regionID) else { geometryNotice(t("fence_locked"), error: true); return }
        if let item = shape.saved { confirmDeleteStar(item); return }
        perform {
            try drawings.remove(shape.id, on: map)
            owner.mapScreen.refreshObjects()
            geometryNotice(t("object_removed"))
        }
    }
    func confirmDeleteStar(_ item: InspectorStar) {
        guard !owner.fences.protects(item.regionID ?? item.id) else { geometryNotice(t("fence_locked"), error: true); return }
        let alert = UIAlertController(title: t("remove_object"), message: t("star_delete_confirm"), preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: t("cancel"), style: .cancel))
        alert.addAction(UIAlertAction(title: t("remove_object"), style: .destructive) { [weak self] _ in self?.deleteStar(item) })
        alert.view.tintColor = owner.display.accent
        alert.view.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
        (owner.selectedViewController ?? owner).present(alert, animated: true)
    }
    private func deleteStar(_ item: InspectorStar) {
        let key = "star." + item.id
        guard drawings.changing.insert(key).inserted else { return }
        owner.stars.remove(item) { [weak self] okay in
            guard let self else { return }
            defer { self.drawings.changing.remove(key) }
            guard okay else { self.geometryNotice(self.owner.stars.error ?? self.t("star_error"), error: true); return }
            self.perform {
                try self.drawings.remove(key, on: self.map, undoable: false)
                self.owner.mapScreen.refreshObjects()
                self.geometryNotice(self.t("object_removed"))
            }
        }
    }
    private func geometryNotice(_ message: String, error: Bool = false) {
        if let navigation = owner.selectedViewController as? UINavigationController,
           let screen = navigation.topViewController as? InspectorToolsScreen {
            screen.notification.show(message, kind: error ? .error : .success)
        } else { owner.mapScreen.showNotification(message, kind: error ? .error : .success) }
    }
    func saveDrawing() {
        if let objectID, let shape = drawings.objects.first(where: { $0.id == objectID }), owner.fences.protects(shape.regionID) {
            geometryNotice(t("fence_locked"), error: true); return
        }
        guard !savingDrawing, insertion == nil else { return }
        if kind == .point {
            if vertices.isEmpty || movedCursor {
                guard let point = owner.mapScreen.drawingCoordinate() else { return }
                vertices = [point]
            }
        }
        if kind != .point, editingVertex != nil {
            guard let point = owner.mapScreen.drawingCoordinate() else { return }
            vertex(point)
        }
        guard vertices.count >= kind.minimumPoints, kind != .circle || circleRadius != nil else { return }
        if kind == .line || kind == .polygon, !InspectorGeometryValidation.valid(vertices, polygon: kind == .polygon) {
            owner.mapScreen.showNotification(t("drawing_invalid_geometry"), kind: .error); return
        }
        if let starID {
            savingDrawing = true
            let item = InspectorStar(id: starID, name: objectName, kind: kind.rawValue, points: preservedVertices(), radiusMeters: circleRadius, regionID: savedStar?.regionID ?? savedStar?.id, display: savedStar?.display)
            owner.stars.save(item) { [weak self] okay in
                guard let self else { return }
                self.savingDrawing = false
                if okay { self.savedStar = item; self.finishDrawing() }
                else { self.owner.mapScreen.showNotification(self.owner.stars.error ?? self.t("star_error"), kind: .error) }
            }
        } else { finishDrawing() }
    }
    private func finishDrawing() {
        perform {
            guard let map else { throw LocationProblem("closed", stage: "drawing") }
            var shape = try drawings.save(id: objectID, starID: starID, name: savedStar?.title ?? objectName, unnamed: t(kind.label), kind: kind, points: vertices, sources: preservedVertices(), radiusMeters: circleRadius, map: map)
            if let savedStar { shape = try drawings.importStar(savedStar, runtime: runtime) }
            try InspectorGeometryRenderer.clearDraft(on: map)
            editingDrawing = false; editingVertex = nil; vertexHistory = []; vertexSources = []
            owner.mapScreen.endDrawing(self); owner.mapScreen.showDrawing(shape, focus: false)
            page = .mapLab; screen?.refreshValues(); owner.mapScreen.showNotification(t("drawing_saved"), kind: .success)
        }
    }
    func hideDraft() {
        guard let map else { return }
        try? InspectorGeometryRenderer.clearDraft(on: map)
        if let objectID, let object = drawings.objects.first(where: { $0.id == objectID }) { perform { try drawings.draw(object, on: map) } }
    }
    func cancelDrawing() {
        guard !savingDrawing else { return }
        if insertion != nil { insertion = nil; paintDraft(); return }
        vertexSources = []
        hideDraft(); editingDrawing = false; editingVertex = nil; vertexHistory = []; owner.mapScreen.endDrawing(self); screen?.refreshValues() }
    func leave(_ page: InspectorToolsScreen.Page) {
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
        if let map { try routeRenderer.clear(map) }
        routeVisible = false
        owner.mapScreen.endRouteContext()
        message = t("route_removed")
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
    func clearObjects() throws {
        guard !drawings.unsavedObjects.contains(where: { owner.fences.protects($0.regionID) }) else { geometryNotice(t("fence_locked"), error: true); return }
        try drawings.clearUnsaved(on: map)
        owner.mapScreen.refreshObjects()
        message = ""
        screen?.notification.show(t("drawings_cleared"), kind: .success)
    }

    func route(_ kind: String) throws {
        if let value = try owner.resolvedPlace("routeOrigin", fallback: originPlace) { try setEndpoint(start: true, place: value) }
        if let value = try owner.resolvedPlace("routeDestination", fallback: destinationPlace) { try setEndpoint(start: false, place: value) }
        let from = try node(origin, captured: originSource == 0 ? nil : capturedOrigin)
        let to = try node(destination, captured: destinationSource == 0 ? nil : capturedDestination)
        if let uid = originPlace?.uid, !uid.isEmpty { from.uid = uid }
        if let uid = destinationPlace?.uid, !uid.isEmpty { to.uid = uid }
        chosenRoute = nil
        routeVisible = false
        owner.mapScreen.endRouteContext()
        routeSummary = ""
        routePath = []
        if let map { try routeRenderer.clear(map) }
        switch kind {
        case "plan_walk":
            let opt = BMKWalkingRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.walking(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_cycle":
            let opt = BMKRidingRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.cycling(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        case "plan_transit":
            let opt = BMKMassTransitRoutePlanOption(); opt.from = from; opt.to = to
            try submit(MapQueries.intercity(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        default:
            let opt = BMKDrivingRouteSearchOption(); opt.origin = from; opt.destination = to
            opt.alternatives = BMKDrivingRouteSearchAlternatives(rawValue: 1)!
            opt.stepsInfo = 1
            try submit(MapQueries.driving(opt)) { [weak self] in self?.alternatives($0.routes ?? []) ?? [] }
        }
    }
    private func alternatives(_ lines: [BMKRouteLine]) -> [Row] {
        routePlans = lines.enumerated().map { InspectorRoutePlan(id: $0.offset + 1, line: $0.element, mode: Self.routeModes[routeMode], t: t) }
        return routePlans.map { route in
            Row(id: "route\(route.id)", title: route.title, detail: route.summary(t)) { [weak self] in self?.previewRoute(route) }
        }
    }
    func previewRoute(_ route: InspectorRoutePlan) {
        guard let search else { return }
        do {
            let segments = try InspectorRouteRenderer.segments(route, search: search)
            let points = segments.flatMap(\.points)
            guard points.count >= 2 else { throw LocationProblem("missingGeometry", stage: "route") }
            var steps = Array(repeating: [GeoPoint](), count: route.legs.count)
            for segment in segments { steps[segment.sourceIndex] = segment.points }
            let sections = try RoutePath.sections(steps)
            let length = sections.reduce(0.0) { $0 + $1.path.lengthMeters }
            var route = route
            route.measuredGeometry = sections.isEmpty ? t("route_no_measured_edge")
                : String(format: t("route_measured_geometry"), sections.count, t.distance(length))
            routeSegments = segments
            routePath = points
            chosenRoute = route.id; selectedRoutePlan = route
            routeSummary = (route.duration.map(t.duration).map { $0 + " · " } ?? "") + route.summary(t)
            try paintRoute()
            routeVisible = true
            owner.mapScreen.fitWorkspace(routePath, route: route)
            if segments.count < route.legs.count { owner.mapScreen.showNotification(t("route_partial_geometry"), kind: .error) }
        } catch {
            let description = (error as? LocationProblem).map(t.problem) ?? error.localizedDescription
            screen?.notification.show(t("route_preview_failed") + " · " + description, kind: .error)
        }
    }
    private func submit<T>(_ query: MapQuery<T>, rows makeRows: @escaping (T) -> [Row]) throws {
        guard let search else { return }
        queryRevision += 1; let revision = queryRevision
        request?.close()
        rows = []; routePlans = []; queryPhase = .loading; queryTechnical = ""; message = t("query_loading")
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
    func close() {
        examples?.close(); examples = nil
        request?.close(); request = nil
        search?.close(); search = nil
        if editingDrawing, runtime.hasConsent, let map {
            try? InspectorGeometryRenderer.clearDraft(on: map)
            if let objectID, let object = drawings.objects.first(where: { $0.id == objectID }) { perform { try drawings.draw(object, on: map) } }
        }
        owner.mapScreen.releaseWorkspace(self)
        map = nil
        rows = []; ready = false; message = ""
        queryPhase = .idle; queryTechnical = ""
        editingDrawing = false; editingVertex = nil; vertexHistory = []; routePlans = []; routeSegments = []
        objectID = nil; objectName = ""; vertices = []; kind = .point
        routePath = []; routeSummary = ""; chosenRoute = nil; selectedRoutePlan = nil; routeVisible = false; routeRenderer.release()
        city = ""; origin = ""; destination = ""
        originSource = 0; destinationSource = 0; capturedOrigin = nil; capturedDestination = nil
    }
}
