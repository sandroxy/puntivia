import Foundation
import struct Combine.Published
import protocol Combine.ObservableObject
import PuntiviaLocation

/// One foreground recording can own several watches. No controller, camera or view is retained here.
@MainActor final class InspectorRecording: ObservableObject {
    enum State { case ready, running, paused, background, failed, full, ended }
    static let limit = 10_000

    final class Capture {
        let id = UUID()
        private(set) var path = [InspectorTrack.Vertex]()
        var reports: [InspectorTrackReports.Entry] { reader.entries }
        private var reader: InspectorTrack.Reader
        private(set) var pauses = [ClosedRange<Int64>]()
        private(set) var discarded = 0, errors = 0, since = 0
        private(set) var accumulated: TimeInterval = 0, opened: TimeInterval = 0
        private(set) var frozen: Int64 = 0
        private(set) var latest: InspectorTrackReports.Entry?
        private var staleAfter: Int?

        init(capacity: Int) throws { reader = try InspectorTrack.Reader(capacity: capacity) }

        func begin(_ now: TimeInterval, wall: Int64, timeout: Int?) {
            if frozen != 0, wall > frozen {
                pauses.removeAll { $0.upperBound < wall-60_000 }
                pauses.append(frozen...wall)
            }
            since = reports.count
            latest = nil
            staleAfter = timeout
            opened = now
            reader.startSection()
        }

        func pause(_ now: TimeInterval, wall: Int64) {
            accumulated += max(0, now - opened)
            frozen = wall
        }

        func append(_ row: InspectorHistoryRecord) throws {
            let entry = try reader.append(row, to: &path)
            switch entry.category {
            case "accepted": latest = entry
            case "discarded": discarded += 1
            default: errors += 1
            }
        }

        func fresh(_ now: Int64) -> Bool {
            guard let latest else { return false }
            return staleAfter.map { now - (latest.sampled ?? latest.received) < Int64($0) } ?? true
        }
    }

    @Published private(set) var state = State.ready
    private(set) var capture: Capture?
    private(set) var error: Error?
    var changed: (() -> Void)?
    private var observer, watch: Subscription?
    private var generation = 0
    var running: Bool { state == .running }
    static var now: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    var elapsed: TimeInterval {
        guard let capture else { return 0 }
        return capture.accumulated + (running ? max(0, ProcessInfo.processInfo.systemUptime - capture.opened) : 0)
    }

    func start(_ runtime: PuntiviaLocation, policy: InspectorRequestPolicy) {
        guard !running else { return }
        generation += 1
        let token = generation
        error = nil
        do {
            if capture == nil || state == .ended || state == .full { capture = try Capture(capacity: Self.limit) }
            guard let capture else { return }
            capture.begin(ProcessInfo.processInfo.systemUptime, wall: Self.now, timeout: policy.staleAfterMs)
            state = .running
            observer = runtime.observeProviderObservations { [weak self] sample, _ in
                guard let self, self.generation == token, let request = self.watch?.requestID,
                      sample.requestIDs.contains(request) else { return }
                var fields = InspectorHistory.observationFields(sample)
                let session = InspectorHistory.session
                fields["session"] = session
                fields["speedMetersPerSecond"] = sample.details?.speedMetersPerSecond.map(String.init(describing:))
                let row = InspectorHistoryRecord(id: "\(session):\(sample.attempt):\(sample.sequence)",
                    receivedAtMs: Int64(sample.receivedAt.timeIntervalSince1970 * 1000), outcome: sample.outcome,
                    fields: fields, arguments: [:], actual: [:])
                do {
                    let waiting = capture.latest == nil
                    try capture.append(row)
                    if waiting, capture.latest != nil { self.objectWillChange.send() }
                    if capture.reports.count >= Self.limit { self.stop(.full) }
                    else { self.changed?() }
                } catch { self.fail(token, error) }
            }
            // Only the observation stream carries the exact request membership and rejected callbacks.
            watch = try runtime.watch(firstFixTimeoutMs: policy.firstFixTimeoutMs) { [weak self] result in
                if case .failure(let error) = result {
                    DispatchQueue.main.async { self?.fail(token, error) }
                }
            }
            guard watch?.requestID != nil else { throw LocationProblem("invalidRequest", stage: "recording") }
            changed?()
        } catch { fail(token, error) }
    }

    private func fail(_ token: Int, _ problem: Error) {
        guard generation == token else { return }
        error = problem
        stop(.failed)
    }

    func stop(_ next: State) {
        guard running || next == .ended || next == .failed else { return }
        if running { capture?.pause(ProcessInfo.processInfo.systemUptime, wall: Self.now) }
        generation += 1
        state = next
        release()
        changed?()
    }

    func clear() {
        generation += 1
        release()
        capture = nil
        error = nil
        state = .ready
        changed?()
    }

    private func release() {
        observer?.close()
        watch?.close()
        observer = nil
        watch = nil
    }
}
