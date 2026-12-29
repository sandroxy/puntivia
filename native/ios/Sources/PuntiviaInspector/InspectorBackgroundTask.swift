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
        var request: String?
        var visibility: InspectorBackgroundTimeline.Visibility?

        static func owner(in runs: [Run], session: String, requests: [Int]) -> Int? {
            guard !runs.isEmpty, !requests.isEmpty else { return nil }
            let keys = requests.map { "\(session):request:\($0)" }
            return runs.firstIndex { run in run.request.map(keys.contains) == true }
        }

        mutating func receive(_ receipt: Double, outcome: String) -> String {
            lastReceived = max(receipt, lastReceived ?? receipt)
            let category = InspectorHistoryRecord.observationCategory(outcome)
            switch category {
            case "accepted": accepted += 1
            case "discarded": discarded += 1
            default: errors += 1
            }
            if visibility?.hidden(at: Int64(receipt)) == true { background += 1 }
            return category
        }
        var total: Int { accepted + discarded + errors }
    }
    private(set) var timeline: InspectorBackgroundTimeline?
    unowned let owner: PuntiviaInspectorController
    @Published private(set) var runs = [Run]()
    @Published private(set) var storageError: String?
    private var watch, lease: Subscription?
    let delivery: InspectorBackgroundDelivery
    private var storageReadable = true
    private var generation = 0
    private var lastSaved = Date.distantPast
    private let key = "Puntivia.BackgroundTasks"
    private var defaults: UserDefaults? { owner.history.persistent ? .standard : nil }
    var active: Bool { watch != nil || runs.first?.state == "background_preparing" }
    init(owner: PuntiviaInspectorController) {
        self.owner = owner
        delivery = InspectorBackgroundDelivery { [runtime = owner.runtime] in
            try runtime.operations.startBackground()
        }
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
        var current = Run()
        current.visibility = .init(start: Int64(current.started))
        timeline = .init(start: Int64(current.started))
        runs.insert(current, at: 0)
        runs = Array(runs.filter { $0.started >= Date().timeIntervalSince1970 * 1000 - 7 * 86400000 }.prefix(100))
        generation += 1
        let token = generation
        do {
            let created = try owner.runtime.watch(firstFixTimeoutMs: owner.requestPolicy.firstFixTimeoutMs) { [weak self] result in
                guard let self, token == self.generation else { return }
                if case .failure(let problem) = result { self.fail(problem) }
            }
            guard token == generation else { created.close(); return }
            watch = created
            guard let request = created.requestID else { throw LocationProblem("invalidRequest", stage: "background") }
            runs[0].request = "\(InspectorHistory.session):request:\(request)"
            lease = delivery.join { [weak self] error in
                guard let self, token == self.generation else { return }
                if let error {
                    self.fail(error)
                    return
                }
                self.runs[0].state = "background_running"
                self.save(force:true)
            }
            delivery.activate(owner.runtime)
        } catch { fail(error) }
        save(force: true)
    }
    deinit {
        let watch = watch, lease = lease
        Task { @MainActor in lease?.close(); watch?.close() }
    }

    // A watch can fail synchronously before the host observes an access change.
    private func fail(_ error: Error) {
        guard let problem = error as? LocationProblem else {
            stop(reason: "background_failed", problem: error.localizedDescription)
            return
        }
        let reason: String
        switch problem.code {
        case "consentRequired": reason = "background_consent_ended"
        case "servicesDisabled": reason = "background_services_ended"
        case "permissionDenied": reason = "background_access_ended"
        default: reason = "background_failed"
        }
        stop(reason: reason, problem: owner.copy.problem(problem))
    }
    func stop(reason: String = "background_finished", problem: String? = nil) {
        guard active else { return }
        generation += 1
        runs[0].state = reason; runs[0].problem = problem; runs[0].ended = Date().timeIntervalSince1970 * 1000
        lease?.close(); lease = nil
        watch?.close(); watch = nil
        save(force: true)
    }
    func visibility(hidden: Bool) {
        if hidden { delivery.enteredBackground() }
        guard active else { return }
        runs[0].visibility?.set(hidden: hidden, at: Int64(Date().timeIntervalSince1970 * 1000))
        save(force: true)
    }

    /// A queued observation can arrive after a restart. Its captured subscription is authoritative.
    func observe(_ sample: ProviderObservation) -> String? {
        guard owner.runtime.hasConsent,
              let index = Run.owner(in: runs, session: InspectorHistory.session, requests: sample.requestIDs)
        else { return nil }
        let receipt = sample.receivedAt.timeIntervalSince1970 * 1000
        let category = runs[index].receive(receipt, outcome: sample.outcome)
        if index == 0 { timeline?.append(Int64(receipt), category: category) }
        save(force: index != 0 || !active)
        return runs[index].id
    }
    func save(force: Bool) {
        guard storageReadable, force || Date().timeIntervalSince(lastSaved) >= 5 else { return }
        do { defaults?.set(try JSONEncoder().encode(runs), forKey: key); storageError = nil; lastSaved = Date() }
        catch { storageError = error.localizedDescription }
    }
}
