import Foundation
import struct Combine.Published
import protocol Combine.ObservableObject
import PuntiviaLocation

/// One recording can own several watches. No controller, camera or view is retained here.
@MainActor final class InspectorRecording: ObservableObject {
    enum State { case ready, running, paused, background, failed, full, ended, interrupted }
    nonisolated static let limit = 10_000

    final class Capture {
        let id: UUID
        var name: String?
        private(set) var lastEvent: InspectorRecordingArchive.Kind?
        private(set) var started: Int64 = 0, openedWall: Int64 = 0
        private(set) var pauseCount = 0
        private(set) var backgroundAllowed = false
        private(set) var backgroundSpans = [Range<Int64>]()
        private(set) var hiddenSince: Int64?
        private var receiptCount: Int?

        // Count on demand once per closed interval. Late observations retain their original receipt time.
        var lastBackgroundReceipts: Int {
            guard let span = backgroundSpans.last else { return 0 }
            if let receiptCount { return receiptCount }
            let count = reports.reduce(0) { $0 + (span.contains($1.received) ? 1 : 0) }
            receiptCount = count
            return count
        }

        // Legacy .background is an automatic pause. Visibility alone never splits a track.
        func visibility(_ hidden: Bool, wall: Int64) {
            index.event(hidden ? .enterBackground : .returnForeground, wall:wall)
            if hidden { hiddenSince = wall } else { closeBackground(wall) }
        }

        private func closeBackground(_ wall: Int64) {
            if let hiddenSince, wall >= hiddenSince {
                backgroundSpans.append(hiddenSince..<wall)
                receiptCount = nil
            }
            hiddenSince = nil
        }
        private var paused = false
        var sections: Int { reader.sections(in:path) }
        private(set) var path = [InspectorTrack.Vertex]()
        var reports: [InspectorTrackReports.Entry] { reader.entries }
        private var reader: InspectorTrack.Reader
        private var index: InspectorRecordingIndex

        private var knownVisibility = true

        func distribution(_ archive: InspectorRecordingArchive) throws -> InspectorBackgroundSnapshot {
            try archive.verify(index)
            return InspectorBackgroundSnapshot(index, reports:reports, knownVisibility:knownVisibility)
        }

        func review(_ archive: InspectorRecordingArchive, period: InspectorBackgroundSnapshot.Period? = nil) throws -> InspectorTrack {
            try archive.verify(index)
            if let period { return try reader.slice(period.range,recording:index) }
            return try reader.finish(recording:index)
        }
        private(set) var pauses = [ClosedRange<Int64>]()
        private(set) var discarded = 0, errors = 0, since = 0
        private(set) var accumulated: TimeInterval = 0, opened: TimeInterval = 0
        private(set) var frozen: Int64 = 0
        private(set) var latest: InspectorTrackReports.Entry?
        private var staleAfter: Int?

        init(capacity: Int, id: UUID = UUID()) throws {
            self.id = id
            index = InspectorRecordingIndex(id)
            reader = try InspectorTrack.Reader(capacity: capacity)
        }

        func restore(_ event: InspectorRecordingArchive.Event) throws {
            switch event.kind {
            case .open:
                if event.row?.fields["continueInBackground"] == nil { knownVisibility = false }
                begin(0,wall:event.wall,timeout:nil,background:event.row?.fields["continueInBackground"] == "true")
            case .enterBackground, .returnForeground:
                visibility(event.kind == .enterBackground,wall:event.wall)
            case .report:
                guard let row = event.row else { throw CocoaError(.fileReadCorruptFile) }
                try append(row)
            default: mark(event.kind,wall:event.wall,issue:event.row)
            }
            accumulated = TimeInterval(event.active)/1000
            frozen = event.wall
            lastEvent = event.kind
        }

        // Subscription failures are independent of the provider report count.
        private(set) var interruptions = [InspectorRecordingArchive.Event]()

        func mark(_ kind: InspectorRecordingArchive.Kind, wall: Int64, issue: InspectorHistoryRecord?) {
            closeBackground(wall)
            if kind == .failure { interruptions.append(.init(kind,wall,Int64(accumulated*1000),issue)) }
            index.event(kind,wall:wall)
            if kind == .end || kind == .full {
                if paused, wall > frozen { pauses.append(frozen...wall) }
                paused = false
            } else if !paused {
                if kind != .failure { pauseCount += 1 }
                paused = true
            }
            frozen = wall
            lastEvent = kind
        }

        func begin(_ now: TimeInterval, wall: Int64, timeout: Int?, background: Bool = false) {
            backgroundAllowed = background
            index.event(.open,wall:wall)
            openedWall = wall
            if started == 0 { started = wall }
            paused = false
            if frozen != 0, wall > frozen {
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
            index.report(row)
            if backgroundSpans.last?.contains(entry.received) == true { receiptCount? += 1 }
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
    var limitReached: (() -> Void)?
    private var observer, watch, deliveryLease: Subscription?
    private(set) var backgroundAllowed = false
    private(set) var deliveryReady = false
    var backgroundFailure: Bool { state == .failed && (error as? LocationProblem)?.stage == "background" }

    func selectBackground(_ enabled: Bool) {
        guard state == .ready || backgroundFailure else { return }
        backgroundAllowed = enabled
        notifyStatus()
    }

    func visibility(hidden: Bool) {
        guard running, let capture else { return }
        guard backgroundAllowed else {
            if hidden { stop(.background) }
            return
        }
        guard hidden != (capture.hiddenSince != nil) else { return }
        let wall = Self.now
        capture.visibility(hidden,wall:wall)
        writer?.submit(capture.id,.init(hidden ? .enterBackground : .returnForeground,wall,Int64(elapsed*1000)))
        if !hidden { notifyStatus() }
    }

    func accessLost(authorized: Bool) {
        guard running else { return }
        fail(generation, LocationProblem(authorized ? "servicesDisabled" : "permissionDenied",stage:"recording"))
    }

    // Include device sleep, like Android elapsedRealtime. Wall-clock changes cannot alter this duration.
    private static let secondsPerTick: Double = {
        var info = mach_timebase_info_data_t()
        mach_timebase_info(&info)
        return Double(info.numer) / Double(info.denom) / 1_000_000_000
    }()
    private static var continuousTime: TimeInterval { Double(mach_continuous_time()) * secondsPerTick }
    private var generation = 0
    var running: Bool { state == .running }
    static var now: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    var elapsed: TimeInterval {
        guard let capture else { return 0 }
        return capture.accumulated + (running ? max(0, Self.continuousTime - capture.opened) : 0)
    }

    let persistent: Bool
    private var writer: InspectorRecordingWriter?
    private var loaded = false
    private var pendingName: String?
    var renameFailed: Bool { storageError != nil && pendingName != nil }
    private(set) var storageError: Error?
    private(set) var loading = false, saving = false, nearLimit = false
    var ended: Bool { state == .ended || state == .full || state == .interrupted }

    init(persistent: Bool = false) { self.persistent = persistent }

    private var libraryOwner: InspectorRecording?
    private var archived: InspectorRecordingArchive.Item?
    // Navigation context only. Never change the capture or restrict what is played.
    var sourceSection: InspectorCaptureLinks.Match?
    @Published private(set) var revision = 0
    var browsing: Bool { archived != nil }

    // A summary borrows the existing renderer and archive, never the active recorder's capture.
    func snapshot(_ item: InspectorRecordingArchive.Item, data: Capture) -> InspectorRecording {
        let model = InspectorRecording(persistent:persistent)
        model.libraryOwner = self
        model.archived = item
        model.loaded = true
        model.capture = data
        model.state = Self.finalState(data)
        return model
    }

    private static func finalState(_ data: Capture) -> State {
        data.lastEvent == .end ? .ended : data.lastEvent == .full ? .full : .interrupted
    }

    // Keep outstanding saves reachable, but never promote a rename or a library snapshot.
    var hasTask: Bool { !browsing && pendingName == nil && protectedID != nil }

    var protectedID: UUID? {
        state != .ready && (!ended || saving || storageError != nil) ? capture?.id : nil
    }

    private func storage() -> InspectorRecordingWriter {
        if writer == nil {
            let dir = FileManager.default.urls(for:.applicationSupportDirectory,in:.userDomainMask).first!
            writer = InspectorRecordingWriter(persistent ? dir.appendingPathComponent("Puntivia/Recordings/archive.sqlite") : nil,self)
        }
        return writer!
    }

    func access<T>(_ work: @escaping (InspectorRecordingArchive) throws -> T,
                   then completion: @escaping @MainActor (Result<T,Error>) -> Void) {
        let source = storage()
        source.perform(work) { [weak self] result in
            guard self?.writer === source else { return }
            completion(result)
        }
    }

    private func libraryChanged() {
        revision += 1
    }

    func delete(_ completion: @escaping (Error?) -> Void) {
        guard let archived, let owner = libraryOwner, !saving else { return }
        let active = owner.protectedID
        saving = true
        notifyStatus()
        let store = owner.storage()
        owner.access({ db in
            try store.delete(db,archived,protecting:active)
        }) { [self] result in
            saving = false
            switch result {
            case .success(let near):
                owner.nearLimit = near
                if owner.capture?.id == archived.id {
                    owner.newRecording()
                    owner.loaded = false
                    owner.prepare()
                }
                owner.libraryChanged()
                completion(nil)
            case .failure(let error): notifyStatus(); completion(error)
            }
        }
    }

    func prepare() {
        guard !loaded, !loading, !browsing else { return }
        loading = true
        storageError = nil
        storage().latest()
        notifyStatus()
    }

    private func notifyStatus() {
        objectWillChange.send()
        changed?()
    }

    func loaded(_ source: InspectorRecordingWriter, _ result: Capture?, _ near: Bool, _ failure: Error?) {
        guard source === writer else { return }
        loading = false
        loaded = failure == nil
        storageError = failure
        nearLimit = near
        if let result {
            capture = result
            state = Self.finalState(result)
        }
        notifyStatus()
    }

    func written(_ source: InspectorRecordingWriter, _ id: UUID, _ near: Bool, _ finished: Bool, _ failure: Error?) {
        guard writer === source, capture?.id == id else { return }
        if finished || failure != nil { saving = false }
        storageError = failure
        nearLimit = near
        if finished, failure == nil, let sealed = capture {
            access({ try $0.index(sealed) }) { result in
                if case .failure(let issue) = result { NSLog("Cannot index recording: %@",issue.localizedDescription) }
            }
            libraryChanged()
        }
        if failure != nil, !ended { stop(.ended) }
        else { notifyStatus() }
    }

    func rename(_ name: String) {
        let title = name.trimmingCharacters(in:.whitespacesAndNewlines)
        guard ended, let capture, !saving, !title.isEmpty, storageError == nil || pendingName != nil else { return }
        saving = true
        pendingName = title
        storageError = nil
        if let owner = libraryOwner {
            let id = capture.id
            owner.access({ try $0.rename(id,title) }) { [self] result in
                switch result {
                case .success: renamed(nil,id,title,nil)
                case .failure(let error): renamed(nil,id,title,error)
                }
            }
        } else { writer?.rename(capture.id,title) }
        notifyStatus()
    }

    func renamed(_ source: InspectorRecordingWriter?, _ id: UUID, _ title: String, _ failure: Error?) {
        guard writer === source, capture?.id == id else { return }
        if failure == nil {
            capture?.name = title
            pendingName = nil
            if let owner = libraryOwner, owner.capture?.id == id {
                owner.capture?.name = title
                owner.notifyStatus()
            }
            (libraryOwner ?? self).libraryChanged()
        }
        saving = false
        storageError = failure
        notifyStatus()
    }

    func retryStorage() {
        if !loaded { prepare() }
        else if let pendingName { rename(pendingName) }
        else if let capture {
            saving = true
            storageError = nil
            writer?.retry(capture.id)
            notifyStatus()
        }
    }

    func newRecording() {
        guard !browsing, ended, !saving, storageError == nil else { return }
        capture = nil
        backgroundAllowed = false
        state = .ready
        error = nil
        notifyStatus()
    }

    func start(_ runtime: PuntiviaLocation, policy: InspectorRequestPolicy, delivery: InspectorBackgroundDelivery) {
        guard loaded, !running, !ended, !saving, storageError == nil else { return }
        generation += 1
        let token = generation
        error = nil
        do {
            if capture == nil { capture = try Capture(capacity: Self.limit) }
            guard let capture else { return }
            capture.begin(Self.continuousTime, wall: Self.now, timeout: policy.staleAfterMs, background:backgroundAllowed)
            state = .running
            observer = runtime.observeProviderObservations { [weak self, weak runtime] sample, configuration in
                guard let self, self.generation == token, let request = self.watch?.requestID,
                      sample.requestIDs.contains(request) else { return }
                let indoor = runtime.map { $0.indoorRequested ? "indoorRequested" : $0.indoorAvailability }
                let row = InspectorHistory.snapshot(sample,configuration,indoorState:indoor)
                do {
                    let waiting = capture.latest == nil
                    try capture.append(row)
                    self.writer?.submit(capture.id,.init(.report,row.receivedAtMs,Int64(self.elapsed*1000),row))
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
            openSpan(policy)
            if backgroundAllowed {
                deliveryLease = delivery.join { [weak self] issue in
                    guard let self, self.generation == token, self.running else { return }
                    if let issue { self.fail(token,issue); return }
                    self.deliveryReady = true
                    self.notifyStatus()
                }
                delivery.activate(runtime)
            }
            changed?()
        } catch {
            guard running else { self.error = error; notifyStatus(); return }
            openSpan(policy)
            fail(token, error)
        }
    }

    private func openSpan(_ policy: InspectorRequestPolicy) {
        guard let capture else { return }
        var fields = ["session": InspectorHistory.session, "firstFixTimeoutMs": String(policy.firstFixTimeoutMs)]
        fields["continueInBackground"] = String(backgroundAllowed)
        if let stale = policy.staleAfterMs { fields["staleAfterMs"] = String(stale) }
        if let request = watch?.requestID { fields["request"] = "\(InspectorHistory.session):request:\(request)" }
        let config = watch?.configuration
        let row = InspectorHistoryRecord(id:capture.id.uuidString,receivedAtMs:capture.openedWall,outcome:"open",
            fields:fields,arguments:config?.arguments ?? [:],actual:config?.values ?? [:])
        writer?.submit(capture.id,.init(.open,capture.openedWall,Int64(capture.accumulated*1000),row))
    }

    private func fail(_ token: Int, _ problem: Error) {
        guard generation == token, running else { return }
        error = problem
        stop(.failed)
    }

    func stop(_ next: State) {
        guard let capture, !ended, state != .ready, running || next == .ended else { return }
        let wall = Self.now
        if running { capture.pause(Self.continuousTime,wall:wall) }
        let kind: InspectorRecordingArchive.Kind = next == .ended ? .end : next == .full ? .full :
            next == .failed ? .failure : next == .background ? .background : .pause
        var row: InspectorHistoryRecord?
        if next == .failed, let error {
            var fields = [String:String]()
            if let issue = error as? LocationProblem {
                fields["stage"] = issue.stage
                fields["nativeDomain"] = issue.nativeDomain
                fields["nativeCode"] = issue.nativeCode.map(String.init(describing:))
            }
            row = InspectorHistoryRecord(id:capture.id.uuidString,receivedAtMs:wall,
                outcome:(error as? LocationProblem)?.code ?? error.localizedDescription,fields:fields,arguments:[:],actual:[:])
        }
        capture.mark(kind,wall:wall,issue:row)
        saving = (next == .ended || next == .full) && storageError == nil
        writer?.submit(capture.id,.init(kind,wall,Int64(capture.accumulated*1000),row))
        generation += 1
        state = next
        release()
        changed?()
        if next == .full { limitReached?() }
    }

    func clear() {
        generation += 1
        release()
        writer?.release(capture?.id)
        writer = nil
        libraryChanged()
        loading = false
        loaded = false
        nearLimit = false
        saving = false
        storageError = nil
        pendingName = nil
        capture = nil
        backgroundAllowed = false
        error = nil
        state = .ready
        changed?()
    }

    private func release() {
        deliveryLease?.close()
        deliveryLease = nil
        deliveryReady = false
        observer?.close()
        watch?.close()
        observer = nil
        watch = nil
    }
}
