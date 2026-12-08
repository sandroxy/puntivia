import Foundation
import PuntiviaLocation
import UIKit

/// The host owns the task; navigation and foreground transitions do not end it.
@MainActor final class InspectorBackgroundTask: ObservableObject {
    struct Run: Codable, Identifiable {
        var id = UUID().uuidString
        var started = Date().timeIntervalSince1970 * 1000
        var ended: Double?
        var lastReceived: Double?
        var accepted = 0, discarded = 0, errors = 0, background = 0
        var state = "background_preparing"
        var problem: String?
        var total: Int { accepted + discarded + errors }
    }
    unowned let owner: PuntiviaInspectorController
    @Published private(set) var runs = [Run]()
    @Published private(set) var storageError: String?
    private var watch: Subscription?, service: Subscription?, readiness: Subscription?
    private var storageReadable = true
    private var generation = 0
    private var lastSaved = Date.distantPast
    private let key = "Puntivia.BackgroundTasks"
    private var defaults: UserDefaults? { owner.history.persistent ? .standard : nil }
    var active: Bool { watch != nil || runs.first?.state == "background_preparing" }
    init(owner: PuntiviaInspectorController) {
        self.owner = owner
        if let data = defaults?.data(forKey: key) {
            do { runs = try JSONDecoder().decode([Run].self, from: data) }
            catch { storageError = error.localizedDescription; storageReadable = false }
        }
        let retained = Array(runs.filter { $0.started >= Date().timeIntervalSince1970 * 1000 - 7 * 86400000 }.prefix(100))
        if retained.count != runs.count { runs = retained; save(force: true) }
        if let state = runs.first?.state, ["background_preparing", "background_running"].contains(state) {
            runs[0].state = "background_process_ended"
            // A terminated process cannot supply an honest completion timestamp.
            runs[0].ended = nil
            save(force: true)
        }
    }
    func start() {
        guard !active else { return }
        guard owner.ready else { owner.accessAction(); return }
        runs.insert(Run(), at: 0)
        runs = Array(runs.filter { $0.started >= Date().timeIntervalSince1970 * 1000 - 7 * 86400000 }.prefix(100))
        generation += 1
        let token = generation
        do {
            let created = try owner.runtime.watch(firstFixTimeoutMs: owner.requestPolicy.firstFixTimeoutMs) { [weak self] result in
                guard let self, token == self.generation else { return }
                if case .failure(let problem) = result { self.stop(reason: "background_failed", problem: self.owner.copy.problem(problem)) }
            }
            guard token == generation else { created.close(); return }
            watch = created
            readiness = owner.runtime.observeDiagnostics { [weak self] in self?.activate(token) }
            activate(token)
        } catch let problem as LocationProblem { stop(reason: "background_failed", problem: owner.copy.problem(problem)) }
        catch { stop(reason: "background_failed", problem: error.localizedDescription) }
        save(force: true)
    }
    private func activate(_ token: Int) {
        guard token == generation, watch != nil, service == nil, owner.runtime.lastConfiguration?.single == false else { return }
        do {
            service = try owner.runtime.operations.startBackground()
            readiness?.close(); readiness = nil
            runs[0].state = "background_running"
            save(force: true)
        } catch let problem as LocationProblem { stop(reason: "background_failed", problem: owner.copy.problem(problem)) }
        catch { stop(reason: "background_failed", problem: error.localizedDescription) }
    }
    func stop(reason: String = "background_finished", problem: String? = nil) {
        guard active else { return }
        generation += 1
        runs[0].state = reason; runs[0].problem = problem; runs[0].ended = Date().timeIntervalSince1970 * 1000
        readiness?.close(); readiness = nil
        service?.close(); service = nil
        watch?.close(); watch = nil
        save(force: true)
    }
    /// Tag the single history record instead of storing another copy of the location.
    func observe(_ sample: ProviderObservation, configuration: ProviderConfiguration?) -> String? {
        guard configuration?.single == false, let run = runs.first else { return nil }
        let received = sample.receivedAt.timeIntervalSince1970 * 1000
        guard received >= run.started, active || run.ended.map({ received <= $0 }) == true else { return nil }
        runs[0].lastReceived = sample.receivedAt.timeIntervalSince1970 * 1000
        if sample.outcome == "fixAccepted" { runs[0].accepted += 1 }
        else if ["coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder"].contains(sample.outcome) { runs[0].discarded += 1 }
        else { runs[0].errors += 1 }
        if UIApplication.shared.applicationState == .background { runs[0].background += 1 }
        save(force: false)
        return runs[0].id
    }
    func save(force: Bool) {
        guard storageReadable, force || Date().timeIntervalSince(lastSaved) >= 5 else { return }
        do { defaults?.set(try JSONEncoder().encode(runs), forKey: key); storageError = nil; lastSaved = Date() }
        catch { storageError = error.localizedDescription }
    }
}
