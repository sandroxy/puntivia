import Foundation
import PuntiviaLocation
import SwiftUI

/// One explicit monitoring session owns registrations independently of tools navigation.
@MainActor final class InspectorGeofences: ObservableObject {
    private unowned let owner: PuntiviaInspectorController
    let journal = InspectorFenceJournal()
    @Published private(set) var regions = [InspectorFenceRegion]()
    @Published var selected = Set<String>()
    @Published private(set) var running = false
    @Published private(set) var states = [String: String]()
    @Published private(set) var latest = [String: InspectorFenceEvent]()
    @Published private(set) var error: String?
    @Published private(set) var locationEvidence = [String: String]()
    private var monitor: GeofenceMonitor?
    private var active = [String: InspectorFenceRegion]()
    private var requests = [String: String]()
    private var observations = [String: String]()
    private var transitions = [String: [Int64]]()
    private var generation = 0
    private var session = ""
    init(owner: PuntiviaInspectorController) { self.owner = owner }
    deinit {
        let monitor = monitor
        Task { @MainActor in monitor?.close() }
    }
    var statusTitle: String {
        guard running else { return "fence_stopped" }
        if states.values.contains("fence_starting") { return "fence_starting" }
        if states.values.contains("fence_failed") { return registeredCount > 0 ? "fence_partial" : "fence_no_registration" }
        return "fence_running"
    }
    var registeredCount: Int { states.values.filter { $0 == "fence_registered" }.count }
    func protects(_ id: String) -> Bool { running && active[id] != nil }
    func reload() {
        owner.stars.snapshot { [weak self] result in
            guard let self else { return }
            do {
                let stars = try result.get().filter { [2, 3].contains($0.kind) || ($0.kind == 0 && $0.presentation.rangeMeters != nil) }
                var values = self.owner.drawings.unsavedObjects.filter {
                    $0.kind == .polygon || $0.kind == .circle || ($0.kind == .point && $0.display.rangeMeters != nil)
                }.map {
                    InspectorFenceRegion(id: $0.regionID, name: $0.name, kind: $0.kind == .point ? 3 : $0.kind.rawValue,
                        points: $0.sourcePoints ?? $0.points.map { InspectorPlace($0) },
                        radiusMeters: $0.kind == .point ? $0.display.rangeMeters.map(Double.init) : $0.radiusMeters, source: "fence_drawn")
                }
                values += stars.map { InspectorFenceRegion(id: $0.regionID ?? $0.id, name: $0.title, kind: $0.kind == 0 ? 3 : $0.kind,
                    points: $0.points, radiusMeters: $0.kind == 0 ? $0.presentation.rangeMeters.map(Double.init) : $0.radiusMeters, source: "fence_starred") }
                var seen = Set<String>()
                self.regions = values.filter { seen.insert($0.id).inserted }
                if !self.running { self.selected.formIntersection(seen) }
            } catch { self.error = error.localizedDescription }
        }
    }
    func start() {
        guard !running, !selected.isEmpty else { return }
        guard owner.runtime.hasConsent else { owner.accessAction(); return }
        generation += 1; let token = generation
        session = UUID().uuidString; observations = [:]; transitions = [:]; states = [:]; latest = [:]; requests = [:]; error = nil; locationEvidence = [:]
        active = Dictionary(uniqueKeysWithValues: regions.filter { selected.contains($0.id) }.map { ($0.id, $0) })
        guard !active.isEmpty else { return }
        running = true
        active.keys.forEach { states[$0] = "fence_starting" }
        let requested = Self.now()
        record(InspectorFenceEvent(session: session, region: nil, kind: "start", received: requested))
        for region in active.values {
            record(InspectorFenceEvent(session: session, region: region.id, kind: "requested", received: requested))
        }
        do {
            monitor = try owner.runtime.openGeofences(authenticationTimeoutMs: 15_000) { [weak self] event in
                guard let self, self.generation == token, self.running else { return }
                self.receive(event)
            }
            monitor?.onLocation = { [weak self] observation in
                guard let self, self.generation == token, self.running else { return }
                self.locationEvidence = InspectorFenceEvidence.location(observation)
            }
        } catch { fail(error) }
    }
    private func register() {
        guard let monitor else { return }
        do {
            try monitor.setActions([.enter, .exit, .stay])
            let background = (Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location")
            try monitor.setBackground(background)
            for region in active.values {
                do {
                    let points = try region.points.map { try $0.mapPoint(owner.runtime) }
                    let request: String
                    if region.kind == 3, let center = points.first, let radius = region.radiusMeters {
                        request = try monitor.circle(label: region.name, center: center, radiusMeters: radius)
                    } else {
                        guard InspectorGeometryValidation.valid(points, polygon: true) else { throw LocationProblem("invalidPolygon", stage: "geofence") }
                        request = try monitor.polygon(label: region.name, vertices: points)
                    }
                    requests[request] = region.id
                } catch {
                    states[region.id] = "fence_failed"
                    record(InspectorFenceEvent(session: session, region: region.id, kind: "failed", received: Self.now(), problem: error.localizedDescription))
                }
            }
        } catch { fail(error) }
    }
    private func receive(_ event: GeofenceMonitor.Event) {
        if event.stage == .ready { register(); return }
        let id = event.requestID.flatMap { requests[$0] }
        var kind = "unknown"
        switch event.stage {
        case .created: kind = "registered"; if let id { states[id] = "fence_registered" }
        case .state:
            switch event.providerStatus { case 1: kind = id.flatMap { observations[$0] } == nil ? "initialInside" : "enter"; case 2: kind = id.flatMap { observations[$0] } == nil ? "initialOutside" : "exit"; case 4: kind = "stay"; case 0: kind = "interrupted"; default: break }
        case .failed, .authorizationRequired:
            kind = "failed"; if let id { states[id] = "fence_failed" }
        default: break
        }
        let providerTime = event.providerRegion.map { $0.lastEventTime }.flatMap { $0.isFinite && $0 > 0 ? $0 : nil }
        var value = InspectorFenceEvent(session: session, region: id, kind: kind, received: Int64(event.receivedAt.timeIntervalSince1970 * 1000),
            providerTime: providerTime, nativeStatus: event.providerStatus, nativeID: event.fenceID,
            problem: event.problem.map { owner.copy.problem($0) })
        value.evidence = InspectorFenceEvidence.geometry(event.providerRegion)
            .merging(InspectorFenceEvidence.location(event.recentLocation)) { _, new in new }
        record(value)
        if id == nil && kind == "failed" {
            error = value.problem; running = false; monitor?.close(); monitor = nil
            active.keys.forEach { states[$0] = "fence_failed" }
        }
    }
    private func fail(_ failure: Error) {
        error = (failure as? LocationProblem).map { owner.copy.problem($0) } ?? failure.localizedDescription
        record(InspectorFenceEvent(session: session, region: nil, kind: "failed", received: Self.now(), problem: error))
        monitor?.close(); monitor = nil; running = false
        active.keys.forEach { states[$0] = "fence_failed" }
    }
    private func record(_ event: InspectorFenceEvent) {
        if event.region == nil && ["failed", "interrupted", "stop"].contains(event.kind) { observations.removeAll() }
        if let id = event.region {
            latest[id] = event
            if ["enter", "exit", "stay", "initialInside", "initialOutside"].contains(event.kind) {
                let next = ["exit", "initialOutside"].contains(event.kind) ? "outside" : "inside"
                var times = transitions[id, default: []].filter { $0 >= event.received - 60_000 }
                if let previous = observations[id], previous != next { times.append(event.received) }
                transitions[id] = times; observations[id] = next
            } else if ["failed", "interrupted"].contains(event.kind) { observations.removeValue(forKey: id) }
        }
        journal.append(event, region: event.region.flatMap { active[$0] })
    }
    func stop(reason: String = "manualStop") {
        guard running || monitor != nil else { return }
        generation += 1; monitor?.close(); monitor = nil; running = false
        var evidence = locationEvidence; evidence["reason"] = reason
        record(InspectorFenceEvent(session: session, region: nil, kind: reason == "manualStop" ? "stop" : "interrupted", received: Self.now(), evidence: evidence))
        active.keys.forEach { states[$0] = "fence_stopped" }; active = [:]; requests = [:]
    }
    func burst(_ id: String) -> Int { let now = Self.now(); return transitions[id, default: []].filter { $0 <= now && $0 >= now - 60_000 }.count }
    private static func now() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
}
