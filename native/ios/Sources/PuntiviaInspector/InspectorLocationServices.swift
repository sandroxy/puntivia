import CoreLocation
import PuntiviaLocation
import SwiftUI

@MainActor final class InspectorLocationServices: ObservableObject {
    unowned let screen: InspectorToolsScreen
    private var runtime: PuntiviaLocation { screen.owner.runtime }
    var t: InspectorText { screen.t }
    @Published var events = [String]()
    @Published private(set) var sample: LocationFix?
    @Published private(set) var input: GeoPoint?
    @Published var watch: Subscription?
    @Published var background: Subscription?
    @Published private(set) var preparingBackground = false
    private var readiness: Subscription?
    private var pendingOperation: (() throws -> Void)?
    @Published var monitor: GeofenceMonitor?
    @Published var label = ""
    @Published var coordinates = ""
    @Published var radius = ""
    @Published var polygon = false
    private var network: Subscription?
    private var revision = 0
    init(screen: InspectorToolsScreen) { self.screen = screen }

    var fix: LocationFix? { runtime.hasConsent ? sample ?? screen.owner.mapScreen.fix : nil }
    var point: GeoPoint? { input ?? fix?.coordinate }
    func perform(_ action: () throws -> Void) {
        guard runtime.hasConsent else { screen.owner.accessAction(); return }
        do { try action() }
        catch let problem as LocationProblem { record(t.problem(problem)) }
        catch { record(error.localizedDescription) }
    }
    func record(_ value: String, at date: Date = Date()) {
        events.insert(t.clock(date) + "   " + value, at: 0)
        if events.count > 12 { events.removeLast() }
    }
    @discardableResult private func ensureWatch() throws -> Bool {
        if watch != nil { return true }
        guard screen.owner.ready else { screen.owner.accessAction(); return false }
        revision += 1
        let generation = revision
        watch = try runtime.watch(firstFixTimeoutMs: screen.owner.requestPolicy.firstFixTimeoutMs) { [weak self] result in
            guard let self, self.revision == generation else { return }
            switch result {
            case .success(let value):
                self.sample = value
                if self.background != nil || self.events.isEmpty {
                    let lifecycle = UIApplication.shared.applicationState == .background ? "background" : "foreground"
                    self.record(lifecycle + " · " + value.details.source.rawValue + " · " + self.t.accuracy(value))
                }
            case .failure(let error): self.stopServices(); self.record(self.t.problem(error))
            }
        }
        return watch != nil
    }
    // Creating a subscription precedes the asynchronous permission/authentication and manager setup.
    // Use the captured configuration as readiness evidence; cancellation invalidates the pending operation.
    private func withActiveWatch(_ operation: @escaping () throws -> Void) throws {
        guard try ensureWatch() else { return }
        if runtime.lastConfiguration != nil { try operation(); return }
        readiness?.close()
        pendingOperation = operation
        let generation = revision
        readiness = runtime.observeDiagnostics { [weak self] in self?.runPending(generation: generation) }
        record(t("preparing_service"))
        runPending(generation: generation)
    }
    private func runPending(generation: Int) {
        guard generation == revision, watch != nil, runtime.lastConfiguration != nil, let operation = pendingOperation else { return }
        pendingOperation = nil; readiness?.close(); readiness = nil
        do { try operation() }
        catch let error as LocationProblem { stopServices(); record(t.problem(error)) }
        catch { stopServices(); record(error.localizedDescription) }
    }
    func query(_ key: String) throws {
        let ops = runtime.operations
        switch key {
        case "version_read": record(try ops.sdkVersion())
        case "hotspot_query":
            try withActiveWatch { [weak self] in
                guard let self else { return }
                self.network?.close()
                self.network = try ops.observeNetwork { [weak self] result in
                    guard let self else { return }
                    switch result {
                    case .success(let value): self.record(self.t(key) + " · " + String(value.providerState), at: value.receivedAt)
                    case .failure(let problem): self.record(self.t.problem(problem))
                    }
                }
            }
        case "risk_query": record(t(key) + " · " + (fix?.details.supplement.providerFields["mockProbability"] ?? t("field_absent")))
        default:
            guard let point else { throw LocationProblem("missingInput", stage: "coordinate") }
            let value: String
            switch key {
            case "coverage_query": value = try ops.covers(point) ? t("coverage_yes") : t("coverage_no")
            case "convert_query": value = t.point(try ops.convert(point, to: .bd09ll))
            default:
                let metres = try ops.project(point)
                value = String(format: "BD-09MC %.1f, %.1f m", metres.easting, metres.northing)
            }
            record(t.point(point) + " → " + value)
        }
    }
    func select(_ key: String) throws {
        switch key {
        case "sample_scope": input = nil
        case "tokyo_input": input = try GeoPoint(latitude: 35.68124, longitude: 139.76712, coordinateSystem: .wgs84)
        default: input = try GeoPoint(latitude: 39.90882, longitude: 116.39747, coordinateSystem: .gcj02)
        }
        if let point { record(t.point(point)) }
    }
    func toggleBackground() throws {
        if background != nil || preparingBackground { stopServices(); record(t("stop_background")); return }
        do {
            preparingBackground = true
            try withActiveWatch { [weak self] in
                guard let self else { return }
                self.background = try self.runtime.operations.startBackground()
                self.preparingBackground = false
                self.record(self.t("open_background"))
            }
            if watch == nil { preparingBackground = false }
        } catch { stopServices(); throw error }
    }
    func precision() {
        guard let key = screen.owner.policy?.temporaryPrecisionPurposeKey else { record(t("services_unavailable")); return }
        let generation = revision
        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let status = try await self.runtime.operations.requestTemporaryPrecision(purposeKey: key)
                if self.revision == generation { self.record(self.t(status == .fullAccuracy ? "precise" : "approx")) }
            } catch let error as LocationProblem { if self.revision == generation { self.record(self.t.problem(error)) } }
            catch { if self.revision == generation { self.record(error.localizedDescription) } }
        }
    }
    func toggleMonitor() throws {
        if let monitor { monitor.close(); self.monitor = nil; record(t("close_monitor")); return }
        monitor = try runtime.openGeofences(authenticationTimeoutMs: 15000) { [weak self] event in
            guard let self else { return }
            if event.requestID == self.pendingFenceRequest && event.stage == .created {
                self.createdFenceID = event.fenceID
            }
            self.record([event.stage.rawValue, event.label, event.fenceID ?? event.requestID,
                         event.providerStatus.map(String.init), event.problem.map(self.t.problem)].compactMap { $0 }.joined(separator: " · "), at: event.receivedAt)
        }
    }
    @Published var createdFenceID: String?
    private var pendingFenceRequest: String?
    @Published var formSubmitted = false
    func fieldProblem(_ field: String) -> String? {
        if field == "name" { return label.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? t("input_required") : nil }
        if field == "radius" { return Double(radius).map { $0.isFinite && $0 > 0 } == true ? nil : t("input_positive_number") }
        if let error = (polygon ? InspectorInputKind.vertices : .coordinate).problem(coordinates, t: t) { return error }
        if polygon && coordinates.components(separatedBy: .newlines).filter({ !$0.isEmpty }).count < 3 { return t("input_vertices_hint") }
        return nil
    }
    func beginForm() {
        label = ""; coordinates = ""; radius = ""; polygon = false; formSubmitted = false; createdFenceID = nil; pendingFenceRequest = nil
    }
    func create() throws {
        formSubmitted = true
        guard fieldProblem("name") == nil, fieldProblem("coordinates") == nil, polygon || fieldProblem("radius") == nil
        else { throw LocationProblem("invalidGeometry", stage: "geofence") }
        guard let monitor else { throw LocationProblem("closed", stage: "geofence") }
        let points = try coordinates.components(separatedBy: .newlines).filter { !$0.isEmpty }.map { line -> GeoPoint in
            let parts = line.components(separatedBy: ",").map { $0.trimmingCharacters(in: .whitespaces) }
            guard parts.count == 2, let latitude = Double(parts[0]), let longitude = Double(parts[1]) else {
                throw LocationProblem("invalidCoordinate", stage: "geofence")
            }
            return try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: runtime.coordinateSystem)
        }
        let id: String
        if polygon { id = try monitor.polygon(label: label, vertices: points) }
        else {
            guard let center = points.first, points.count == 1, let metres = Double(radius) else { throw LocationProblem("invalidGeometry", stage: "geofence") }
            id = try monitor.circle(label: label, center: center, radiusMeters: metres)
        }
        pendingFenceRequest = id
        if let registered = monitor.fences.first(where: { $0.requestID == id }) { createdFenceID = registered.id }
        record(t("request_pending") + " · " + id)
    }
    func seedGeometry() {
        if let point = fix?.coordinate { coordinates = String(format: "%.6f, %.6f", locale: Locale(identifier: "en_US_POSIX"), point.latitude, point.longitude) }
    }
    func startTransitions() throws { try monitor?.setActions([.enter, .exit, .stay]); record(t("actions_fences")) }
    func remove(_ id: String) throws { if try monitor?.remove(id) == true { record(t("remove_fence") + " · " + id) } }

    private func stopServices() {
        revision += 1
        pendingOperation = nil; readiness?.close(); readiness = nil; preparingBackground = false
        background?.close(); background = nil
        network?.close(); network = nil
        watch?.close(); watch = nil
    }
    func releaseForeground() { if background == nil { stopServices() } }
    func leave() { stopServices(); monitor?.close(); monitor = nil; events.removeAll(); input = nil }
    func clear() { leave(); sample = nil; coordinates = ""; label = ""; radius = "" }
}
