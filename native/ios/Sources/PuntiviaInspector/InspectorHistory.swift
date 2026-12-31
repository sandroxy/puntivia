import Foundation
import PuntiviaLocation
import SwiftUI

/// SQLite is confined to this worker's serial queue, including first open and final release.
private final class InspectorHistoryWorker: @unchecked Sendable {
    let queue = DispatchQueue(label: "puntivia.inspector.history", qos: .utility)
    private let url: URL?
    private var database: InspectorHistoryDatabase?
    func close() {
        dispatchPrecondition(condition: .onQueue(queue))
        database = nil
    }
    init(url: URL?) { self.url = url }
    func open() throws -> InspectorHistoryDatabase {
        dispatchPrecondition(condition: .onQueue(queue))
        if let database { return database }
        let value = try InspectorHistoryDatabase(url: url); database = value; return value
    }
}

/// The standalone inspector persists observations. Embedded inspectors own only an in-memory connection.
@MainActor final class InspectorHistory {
    nonisolated static let session = UUID().uuidString
    let persistent: Bool
    lazy var all = query()
    lazy var requests = query(requests: true)
    private struct Reader { weak var value: InspectorHistoryQuery? }
    private var readers = [Reader]()
    private let worker: InspectorHistoryWorker
    var taskForObservation: ((ProviderObservation) -> String?)?
    private(set) var writeError: String?
    private var observer: Subscription?, requestObserver: Subscription?, eventObserver: Subscription?
    private var pendingRequests = [String:InspectorHistoryRecord](), pendingEvents = [String:InspectorHistoryRecord]()
    private var seenEvents = [String](), firstDelivered = [Int:Int64](), attempts = [Int:Set<Int>]()
    private var journalWork: DispatchWorkItem?
    private var transientExtras = [(String,[String:String])]()
    func extras(_ id: String) -> [String:String] { transientExtras.first { $0.0 == id }?.1 ?? [:] }
    private var closed = false
    private var pending = [InspectorHistoryRecord]()
    private var saving = false
    init(runtime: PuntiviaLocation, persistent: Bool) {
        self.persistent = persistent
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        worker = InspectorHistoryWorker(url: persistent ? folder.appendingPathComponent("Puntivia/InspectorHistory.sqlite") : nil)
        observer = runtime.observeProviderObservations { [weak self, weak runtime] observation, configuration in
            let indoor = runtime.map { $0.indoorRequested ? "indoorRequested" : $0.indoorAvailability }
            self?.append(observation, configuration, indoorState: indoor)
        }
        requestObserver = runtime.observeRequests { [weak self] in self?.capture($0) }
        eventObserver = runtime.observeDiagnostics { [weak self, weak runtime] in
            guard let runtime, runtime.hasConsent else { return }; self?.capture(runtime.recentDiagnostics)
        }
        if runtime.hasConsent { runtime.requestHistory.forEach(capture); capture(runtime.recentDiagnostics) }
    }
    /// Independent readers share one connection, retention policy and observation subscription.
    func query(task: String? = nil, title: String? = nil, request: String? = nil, requests: Bool = false,
               initial: InspectorHistoryFilter? = nil) -> InspectorHistoryQuery {
        let reader = InspectorHistoryQuery(source: self, task: task, title: title,request: request,requests: requests)
        readers.removeAll { $0.value == nil }
        readers.append(Reader(value: reader))
        if let initial { reader.begin(initial) } else { reader.reload() }
        return reader
    }
    func clear() {
        pending.removeAll();pendingRequests.removeAll();pendingEvents.removeAll();transientExtras.removeAll()
        readers.forEach { $0.value?.resetPage() }
        perform { try $0.clear() }
    }
    func read(filter: InspectorHistoryFilter,offset: Int,metadataOnly: Bool,requestOffset: Int?,
              previous: InspectorRequestReading?,completion: @escaping (Result<InspectorHistoryDatabase.Page,Error>) -> Void) {
        guard !closed else { return }; let worker = worker
        worker.queue.async { [weak self] in
            let result = Result { try worker.open().read(filter: filter,offset: offset,now: Self.now(),metadataOnly: metadataOnly,
                                                      requestOffset: requestOffset,previous: previous) }
            DispatchQueue.main.async { guard let self, !self.closed else { return }; completion(result) }
        }
    }
    func activity(_ filter: InspectorHistoryFilter, completion: @escaping (Result<InspectorHistoryActivity,Error>) -> Void) {
        readSnapshot({ try $0.activity(filter,now:$1) },completion)
    }

    func observation(id: String, completion: @escaping (Result<InspectorHistoryRecord?,Error>) -> Void) {
        guard !closed else { return }
        let worker = worker
        worker.queue.async { [weak self] in
            let result = Result { try worker.open().observation(id:id,now:Self.now()) }
            DispatchQueue.main.async { guard let self, !self.closed else { return }; completion(result) }
        }
    }
    func requestSummary(_ id: String, completion: @escaping (Result<InspectorHistoryRecord?,Error>) -> Void) {
        readSnapshot({ try $0.requestSummary(id,now:$1) },completion)
    }

    func backgroundSnapshot(_ run: InspectorBackgroundTask.Run,
                            completion: @escaping (Result<InspectorBackgroundSnapshot, Error>) -> Void) {
        readSnapshot({ try $0.backgroundSnapshot(run, captured: $1) }, completion)
    }

    func backgroundSnapshots(_ runs: [InspectorBackgroundTask.Run],
                             completion: @escaping (Result<[String: InspectorBackgroundSnapshot], Error>) -> Void) {
        readSnapshot({ try $0.backgroundSnapshots(runs, captured: $1) }, completion)
    }

    func backgroundTrack(_ data: InspectorBackgroundSnapshot, part: InspectorBackgroundSnapshot.Period,
                         completion: @escaping (Result<InspectorTrack, Error>) -> Void) {
        readSnapshot({ try $0.backgroundTrack(data, part: part, now: $1) }, completion)
    }

    private func readSnapshot<T>(_ read: @escaping (InspectorHistoryDatabase, Int64) throws -> T,
                                   _ completion: @escaping (Result<T, Error>) -> Void) {
        guard !closed else { return }
        let worker = worker, captured = Self.now()
        // A write may already be in flight. Queue its pending tail before freezing the read.
        if !pending.isEmpty {
            let batch = pending
            pending.removeAll(keepingCapacity: true)
            perform { try $0.append(batch, now: captured) }
        }
        worker.queue.async { [weak self] in
            let result = Result { try read(worker.open(), captured) }
            DispatchQueue.main.async {
                guard let self, !self.closed else { return }
                completion(result)
            }
        }
    }

    func evidence(_ record: InspectorHistoryRecord, link: InspectorHistoryLink,
                  completion: @escaping (Result<[InspectorRequestEvidence],Error>) -> Void) {
        readSnapshot({ try $0.evidence(record,link:link,now:$1) },completion)
    }

    func track(_ evidence: InspectorRequestEvidence, completion: @escaping (Result<InspectorTrack,Error>) -> Void) {
        guard !closed else { return }
        let worker = worker
        worker.queue.async { [weak self] in
            let result = Result { try worker.open().track(evidence, now: Self.now()) }
            DispatchQueue.main.async { guard let self, !self.closed else { return }; completion(result) }
        }
    }
    func runs(_ request: InspectorHistoryRecord, open: [String:InspectorHistoryRecord],
              completion: @escaping (Result<[InspectorServiceRun],Error>) -> Void) {
        if let work = journalWork { work.cancel(); flushJournal() }
        readSnapshot({ try $0.runs(request,open:open,now:$1) }, completion)
    }

    func journal(_ completion: @escaping (Result<InspectorEventJournal,Error>) -> Void) {
        if let work = journalWork { work.cancel(); flushJournal() }
        readSnapshot({ try $0.journal(now:$1) },completion)
    }
    static func observationFields(_ sample: ProviderObservation) -> [String: String] {
        var fields = ["attempt": String(sample.attempt), "sequence": String(sample.sequence),
            "source": sample.source.rawValue, "permission": String(describing: sample.permission)]
        if let value = sample.sampledAt { fields["sampledAtMs"] = String(Int64(value.timeIntervalSince1970 * 1000)) }
        if let value = sample.accuracyMeters { fields["accuracyMeters"] = String(value) }
        if let value = sample.nativeCode { fields["nativeCode"] = String(value) }
        if let value = sample.coordinate {
            fields["latitude"] = String(value.latitude); fields["longitude"] = String(value.longitude)
            fields["coordinateSystem"] = value.coordinateSystem.rawValue
        }
        fields["buildingID"] = sample.buildingID
        fields["floor"] = sample.floor; fields["buildingName"] = sample.buildingName
        fields["simulatedBySoftware"] = sample.simulatedBySoftware.map(String.init)
        fields["producedByAccessory"] = sample.producedByAccessory.map(String.init)
        return fields
    }
    static func snapshot(_ sample: ProviderObservation, _ configuration: ProviderConfiguration?,
                         indoorState: String?, task: String? = nil) -> InspectorHistoryRecord {
        var fields = Self.observationFields(sample)
        fields["indoorState"] = indoorState
        if let configuration {
            fields["profile"] = configuration.single ? "single" : "watch"
            fields["configurationSystem"] = configuration.coordinateSystem.rawValue
            fields["configuredAtMs"] = String(Int64(configuration.configuredAt.timeIntervalSince1970 * 1000))
            fields["processID"] = String(configuration.processID); fields["providerVersion"] = configuration.providerVersion
        }
        fields["backgroundTaskID"] = task
        InspectorHistorySnapshot.sample(sample,session: Self.session,fields: &fields)
        return InspectorHistoryRecord(id: "\(Self.session):\(sample.attempt):\(sample.sequence)",
            receivedAtMs: Int64(sample.receivedAt.timeIntervalSince1970 * 1000), outcome: sample.outcome,
            fields: fields, arguments: configuration?.arguments ?? [:], actual: configuration?.values ?? [:])
    }
    private func append(_ sample: ProviderObservation, _ configuration: ProviderConfiguration?, indoorState: String?) {
        let record = Self.snapshot(sample,configuration,indoorState:indoorState,task:taskForObservation?(sample))
        if let extras = sample.details?.supplement.extras, !extras.isEmpty {
            transientExtras.append((record.id,extras)); if transientExtras.count > 8 { transientExtras.removeFirst() }
        }
        pending.append(record)
        if pending.count > 2000 { pending.removeFirst(pending.count - 2000) }
        flushSamples()
    }
    private func flushSamples() {
        guard !saving && !pending.isEmpty && !closed else { return }
        saving = true
        let batch = pending; pending.removeAll(keepingCapacity: true)
        perform({ database in
            let now = Self.now()
            try database.append(batch, now: now)
        }, finished: { [weak self] in self?.saving = false; self?.flushSamples() })
    }
    private nonisolated static func now() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    private func perform(_ operation: @escaping (InspectorHistoryDatabase) throws -> Void, finished: (() -> Void)? = nil) {
        guard !closed else { return }
        let worker = worker
        worker.queue.async { [weak self] in
            let result = Result { try operation(worker.open()) }
            DispatchQueue.main.async {
                guard let self, !self.closed else { return }
                switch result {
                case .success: self.writeError = nil
                case .failure(let error): self.writeError = Self.describe(error)
                }
                finished?()
                self.readers.removeAll { $0.value == nil }
                self.readers.forEach { if $0.value?.visible == true { if $0.value?.scope.ceiling == nil { if $0.value?.loading == false { $0.value?.reload() } } else { $0.value?.poll() } } }
            }
        }
    }
    static func describe(_ error: Error) -> String {
        (error as? InspectorHistoryDatabase.Failure).map { "SQLite \($0.code): \($0.message)" } ?? error.localizedDescription
    }
    private func capture(_ request: LocationRequestSnapshot) {
        if request.attempt > 0 { attempts[request.id,default: []].insert(request.attempt) }
        if firstDelivered[request.id] == nil, request.deliveredCount == 1, let sample = request.lastDelivered { firstDelivered[request.id] = Int64(sample.receivedAt.timeIntervalSince1970*1000) }
        let record = InspectorHistorySnapshot.request(request,session: Self.session,first: firstDelivered[request.id],attempts: attempts[request.id] ?? [])
        pendingRequests[record.id] = record
        if request.endedAt != nil { attempts[request.id] = nil; firstDelivered[request.id] = nil }
        scheduleJournal()
    }
    private func capture(_ events: [DiagnosticEvent]) {
        for event in events where !["providerCallback","fixAccepted","sampleTimeRepeated","sampleOutOfOrder","networkCacheReplay"].contains(event.stage) {
            let record = InspectorHistorySnapshot.event(event,session: Self.session)
            if !seenEvents.contains(record.id) { seenEvents.append(record.id); pendingEvents[record.id] = record }
        }
        if seenEvents.count > 128 { seenEvents.removeFirst(seenEvents.count-128) }
        if !pendingEvents.isEmpty { scheduleJournal() }
    }
    private func scheduleJournal() {
        guard journalWork == nil else { return }
        let work = DispatchWorkItem { [weak self] in self?.flushJournal() }; journalWork = work
        DispatchQueue.main.asyncAfter(deadline: .now()+0.1,execute: work)
    }
    private func flushJournal() {
        journalWork = nil
        guard !closed, !pendingRequests.isEmpty || !pendingEvents.isEmpty else { return }
        let records = Array(pendingRequests.values), events = Array(pendingEvents.values)
        pendingRequests.removeAll(); pendingEvents.removeAll()
        perform { try $0.saveRequests(records,events: events,now: Self.now()) }
    }
    func close() {
        guard !closed else { return }
        observer?.close(); observer = nil; requestObserver?.close(); eventObserver?.close(); journalWork?.cancel(); flushJournal(); closed = true
        let worker = worker, remaining = pending; pending.removeAll()
        worker.queue.async {
            if !remaining.isEmpty {
                do { let database = try worker.open(); try database.append(remaining, now: Self.now()) }
                catch { NSLog("Puntivia history close: %@", String(describing: error)) }
            }
            worker.close()
        }
    }
}

extension InspectorHistory {
    func collect(_ draft: InspectorSavedHistory.Draft,
                 completion: @escaping (Result<InspectorSavedHistory.Batch,Error>) -> Void) {
        if let work = journalWork { work.cancel(); flushJournal() }
        readSnapshot({ try $0.collect(draft,now:$1) },completion)
    }
}
