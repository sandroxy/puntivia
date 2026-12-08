import Foundation
import PuntiviaLocation
import SwiftUI

private final class InspectorHistoryWorker {
    let url: URL?
    var database: InspectorHistoryDatabase?
    init(url: URL?) { self.url = url }
    func open() throws -> InspectorHistoryDatabase {
        if let database { return database }
        let value = try InspectorHistoryDatabase(url: url); database = value; return value
    }
}

/// The standalone inspector persists observations. Embedded inspectors own only an in-memory connection.
@MainActor final class InspectorHistory {
    private static let session = UUID().uuidString
    let persistent: Bool
    lazy var all = query()
    private struct Reader { weak var value: InspectorHistoryQuery? }
    private var readers = [Reader]()
    private let queue = DispatchQueue(label: "puntivia.inspector.history", qos: .utility)
    private let worker: InspectorHistoryWorker
    var taskForObservation: ((ProviderObservation, ProviderConfiguration?) -> String?)?
    private(set) var writeError: String?
    private var observer: Subscription?
    private var closed = false
    private var pending = [InspectorHistoryRecord]()
    private var saving = false
    init(runtime: PuntiviaLocation, persistent: Bool) {
        self.persistent = persistent
        let folder = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first!
        worker = InspectorHistoryWorker(url: persistent ? folder.appendingPathComponent("Puntivia/InspectorHistory.sqlite") : nil)
        observer = runtime.observeProviderObservations { [weak self] observation, configuration in
            self?.append(observation, configuration)
        }
    }
    /// Independent readers share one connection, retention policy and observation subscription.
    func query(task: String? = nil, title: String? = nil) -> InspectorHistoryQuery {
        let reader = InspectorHistoryQuery(source: self, task: task, title: title)
        readers.removeAll { $0.value == nil }
        readers.append(Reader(value: reader)); reader.reload()
        return reader
    }
    func clear() {
        pending.removeAll()
        readers.forEach { $0.value?.resetPage() }
        perform { try $0.clear() }
    }
    func read(category: String?, offset: Int, task: String?, completion: @escaping (Result<InspectorHistoryDatabase.Page, Error>) -> Void) {
        guard !closed else { return }
        let worker = worker
        queue.async { [weak self] in
            let result = Result { try worker.open().read(category: category, limit: 50, offset: offset, now: Self.now(), task: task) }
            DispatchQueue.main.async { guard let self, !self.closed else { return }; completion(result) }
        }
    }
    private func append(_ sample: ProviderObservation, _ configuration: ProviderConfiguration?) {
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
        if let configuration {
            fields["profile"] = configuration.single ? "single" : "watch"
            fields["configurationSystem"] = configuration.coordinateSystem.rawValue
            fields["configuredAtMs"] = String(Int64(configuration.configuredAt.timeIntervalSince1970 * 1000))
            fields["processID"] = String(configuration.processID); fields["providerVersion"] = configuration.providerVersion
        }
        fields["backgroundTaskID"] = taskForObservation?(sample, configuration)
        let record = InspectorHistoryRecord(id: "\(Self.session):\(sample.attempt):\(sample.sequence)",
            receivedAtMs: Int64(sample.receivedAt.timeIntervalSince1970 * 1000), outcome: sample.outcome,
            fields: fields, arguments: configuration?.arguments ?? [:], actual: configuration?.values ?? [:])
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
        queue.async { [weak self] in
            let result = Result { try operation(worker.open()) }
            DispatchQueue.main.async {
                guard let self, !self.closed else { return }
                switch result {
                case .success: self.writeError = nil
                case .failure(let error): self.writeError = Self.describe(error)
                }
                finished?()
                self.readers.removeAll { $0.value == nil }
                self.readers.forEach { $0.value?.reload() }
            }
        }
    }
    static func describe(_ error: Error) -> String {
        (error as? InspectorHistoryDatabase.Failure).map { "SQLite \($0.code): \($0.message)" } ?? error.localizedDescription
    }
    func close() {
        guard !closed else { return }
        observer?.close(); observer = nil; closed = true
        let worker = worker, remaining = pending; pending.removeAll()
        queue.async {
            if !remaining.isEmpty {
                do { let database = try worker.open(); try database.append(remaining, now: Self.now()) }
                catch { NSLog("Puntivia history close: %@", String(describing: error)) }
            }
            worker.database = nil
        }
    }
}
