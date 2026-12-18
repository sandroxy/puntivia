import BaiduMapAPI_Map
import Foundation
import PuntiviaLocation
import PuntiviaMap

/// Conservative geometry bounds also keep lines crossing, and polygons enclosing, the viewport.
struct InspectorStarBounds: Sendable {
    let south, north, west, east: Double
    init(latitudes: [Double], longitudes: [Double], viewport: Bool = false) {
        south = latitudes.min()!; north = latitudes.max()!
        let low = longitudes.min()!, high = longitudes.max()!
        west = viewport && high - low > 180 ? high : low
        east = viewport && high - low > 180 ? low : high
    }
    func intersects(_ viewport: Self) -> Bool {
        guard north >= viewport.south, south <= viewport.north else { return false }
        if viewport.west > viewport.east { return east >= viewport.west || west <= viewport.east }
        return east >= viewport.west && west <= viewport.east
    }
}

/// Restores persistent geometry without owning camera, selection, list filters or location requests.
@MainActor final class InspectorStarMap {
    private struct Entry: Sendable {
        let item: InspectorStar
        let points: [GeoPoint]
        let bounds: InspectorStarBounds
    }
    private struct Preparation: Sendable {
        let item: InspectorStar
        let conversions: [InspectorPlace.MapConversion]
        func convert() throws -> Entry {
            let points = try conversions.map { try $0.convert() }
            let radius = item.kind == 3 ? item.radiusMeters : item.kind == 0 && item.presentation.rangeEnabled ? item.presentation.rangeMeters.map(Double.init) : nil
            let bounds = radius.map { InspectorGeometryValidation.circleBounds(points[0], radius: $0) } ?? points
            return Entry(item: item, points: points, bounds: InspectorStarBounds(
                latitudes: bounds.map(\.latitude), longitudes: bounds.map(\.longitude)))
        }
    }
    private unowned let owner: PuntiviaInspectorController
    private weak var map: PuntiviaMap?
    private let protectedIDs: () -> Set<String>
    private let report: (String) -> Void
    private var entries = [Entry]()
    private var generation = 0
    private var loaded = false
    private var lastError: String?
    private var preparation: Task<Void, Never>?, display: Task<Void, Never>?

    init(owner: PuntiviaInspectorController, protectedIDs: @escaping () -> Set<String>, report: @escaping (String) -> Void) {
        self.owner = owner; self.protectedIDs = protectedIDs; self.report = report
        owner.stars.mapChanged = { [weak self] in self?.reload() }
    }
    func connect(_ map: PuntiviaMap) {
        if self.map !== map { self.map = map; reload() }
        else { update() }
    }
    func close() {
        generation += 1; preparation?.cancel(); display?.cancel()
        preparation = nil; display = nil; map = nil; entries = []; loaded = false
    }
    private func reload() {
        generation += 1; preparation?.cancel(); display?.cancel(); loaded = false
        lastError = nil
        guard map != nil, owner.runtime.hasConsent else { return }
        let token = generation
        owner.stars.snapshot { [weak self] result in
            guard let self, self.generation == token, self.map != nil else { return }
            switch result {
            case .failure(let error): self.reportFailure(error.localizedDescription)
            case .success(let items): self.prepare(items, token: token)
            }
        }
    }
    private func prepare(_ items: [InspectorStar], token: Int) {
        preparation = Task { [weak self] in
            guard let self else { return }
            var result = [Entry](), offset = 0
            var failure: String?
            while offset < items.count {
                guard !Task.isCancelled, generation == token else { return }
                var batch = [Preparation]()
                let start = Date.timeIntervalSinceReferenceDate
                repeat {
                    let item = items[offset]; offset += 1
                    do {
                        guard let kind = InspectorDrawing.Kind(rawValue: item.kind), item.points.count >= kind.minimumPoints, kind != .circle || item.radiusMeters.map({ $0.isFinite && $0 > 0 }) == true else {
                            throw LocationProblem("invalidGeometry", stage: "star")
                        }
                        batch.append(Preparation(item: item, conversions: try item.points.map { try $0.mapConversion(owner.runtime) }))
                    } catch { failure = error.localizedDescription }
                } while offset < items.count && batch.count < 32 && Date.timeIntervalSinceReferenceDate - start < 0.004
                let work = batch
                let converted = await Task.detached(priority: .userInitiated) { work.map { value in Result { try value.convert() } } }.value
                for value in converted {
                    switch value { case .success(let entry): result.append(entry); case .failure(let error): failure = error.localizedDescription }
                }
                await Task.yield()
            }
            guard !Task.isCancelled, generation == token, map != nil else { return }
            entries = result; loaded = true
            if let failure { reportFailure(failure) }
            update()
        }
    }
    func update() {
        display?.cancel()
        guard loaded, let map, map.isReady else { return }
        let snapshot = entries, token = generation
        display = Task { [weak self, weak map] in
            do { try await Task.sleep(nanoseconds: 60_000_000) } catch { return }
            guard let self, let map, generation == token, let native = map.view as? BMKMapView,
                  native.bounds.width > 0, native.bounds.height > 0 else { return }
            // Coalesce camera callbacks before reading the provider's settled projection.
            let rect = native.bounds.insetBy(dx: -48, dy: -48)
            let corners = [CGPoint(x: rect.minX, y: rect.minY), CGPoint(x: rect.maxX, y: rect.minY),
                           CGPoint(x: rect.minX, y: rect.maxY), CGPoint(x: rect.maxX, y: rect.maxY)]
                .map { native.convert($0, toCoordinateFrom: native) }
            guard corners.allSatisfy({ $0.latitude.isFinite && $0.longitude.isFinite }) else { return }
            let viewport = InspectorStarBounds(latitudes: corners.map(\.latitude), longitudes: corners.map(\.longitude), viewport: true)
            let visible = await Task.detached(priority: .userInitiated) { snapshot.filter { $0.bounds.intersects(viewport) } }.value
            guard !Task.isCancelled, generation == token else { return }
            let wanted = Set(visible.map { "star." + $0.item.id })
            let rendered = Set(map.objectIdentifiers)
            let removals = owner.drawings.objects.filter { $0.starID != nil && !wanted.contains($0.id) }.map(\.id)
            var step = 0
            for id in removals {
                guard !Task.isCancelled, generation == token else { return }
                do {
                    if !protectedIDs().contains(id) && !owner.drawings.changing.contains(id) {
                        try owner.drawings.remove(id, on: map, undoable: false)
                    }
                } catch { reportFailure(error.localizedDescription) }
                step += 1; if step.isMultiple(of: 16) { await Task.yield() }
            }
            for entry in visible {
                guard !Task.isCancelled, generation == token else { return }
                let id = "star." + entry.item.id
                do {
                    if !protectedIDs().contains(id) && !owner.drawings.changing.contains(id) {
                        let current = owner.drawings.objects.first { $0.id == id }
                        let layer = InspectorDrawing.Layer(kind: entry.item.kind, starred: true)
                        let shown = !entry.item.presentation.hidden && owner.drawings.visible(layer)
                        if current?.saved != entry.item || rendered.contains(id) != shown {
                            let shape = try owner.drawings.importStar(entry.item, points: entry.points)
                            try owner.drawings.draw(shape, on: map)
                        }
                    }
                } catch { reportFailure(error.localizedDescription) }
                step += 1; if step.isMultiple(of: 16) { await Task.yield() }
            }
        }
    }
    private func reportFailure(_ message: String) {
        guard message != lastError else { return }
        lastError = message; report(message)
    }
}
