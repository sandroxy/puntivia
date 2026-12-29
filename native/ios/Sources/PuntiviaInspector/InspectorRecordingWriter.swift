import Foundation

/// Keep the SQLite connection and pending writes on a single queue, including retry and final release.
final class InspectorRecordingWriter: @unchecked Sendable {
    typealias Event = InspectorRecordingArchive.Event
    private static let queue = DispatchQueue(label: "puntivia.inspector.recordings", qos: .utility)
    private let url: URL?
    private var archive: InspectorRecordingArchive?
    private var pending = [Event]()
    private var scheduled = false, blocked = false, near = false
    @MainActor private weak var owner: InspectorRecording?

    @MainActor init(_ url: URL?, _ owner: InspectorRecording) {
        self.url = url
        self.owner = owner
    }

    private func open() throws -> InspectorRecordingArchive {
        dispatchPrecondition(condition: .onQueue(Self.queue))
        if let archive { return archive }
        let db = try InspectorRecordingArchive(url: url)
        archive = db
        return db
    }

    func perform<T>(_ work: @escaping (InspectorRecordingArchive) throws -> T,
                    then completion: @escaping @MainActor (Result<T,Error>) -> Void) {
        Self.queue.async { [self] in
            let result = Result { try work(open()) }
            DispatchQueue.main.async { completion(result) }
        }
    }

    func latest() {
        Self.queue.async { [self] in
            do {
                let db = try open()
                let result = try db.latest()
                let warning = try db.nearLimit()
                near = warning
                DispatchQueue.main.async { self.owner?.loaded(self, result, warning, nil) }
            } catch { DispatchQueue.main.async { self.owner?.loaded(self, nil, false, error) } }
        }
    }

    func submit(_ id: UUID, _ event: Event) {
        Self.queue.async { [self] in
            pending.append(event)
            guard !blocked, !scheduled else { return }
            scheduled = true
            Self.queue.async { self.flush(id, retry: false) }
        }
    }

    func retry(_ id: UUID) { Self.queue.async { self.flush(id, retry: true) } }

    private func flush(_ id: UUID, retry: Bool) {
        scheduled = false
        guard let last = pending.last, !blocked || retry else { return }
        do {
            let db = try open()
            let warning = try db.append(id, pending)
            pending.removeAll(keepingCapacity: true)
            blocked = false
            if retry || warning != near || last.kind == .end || last.kind == .full {
                near = warning
                DispatchQueue.main.async {
                    self.owner?.written(self, id, warning, last.kind == .end || last.kind == .full, nil)
                }
            }
        } catch {
            blocked = true
            DispatchQueue.main.async { self.owner?.written(self, id, false, false, error) }
        }
    }

    func delete(_ db: InspectorRecordingArchive, _ item: InspectorRecordingArchive.Item, protecting id: UUID?) throws -> Bool {
        dispatchPrecondition(condition: .onQueue(Self.queue))
        near = try db.delete(item.id,entries:item.entries,protecting:id)
        return near
    }

    func rename(_ id: UUID, _ name: String) {
        Self.queue.async { [self] in
            do {
                try open().rename(id, name)
                DispatchQueue.main.async { self.owner?.renamed(self, id, name, nil) }
            } catch { DispatchQueue.main.async { self.owner?.renamed(self, id, name, error) } }
        }
    }

    func release(_ id: UUID?) {
        Self.queue.async { [self] in
            if let id { flush(id, retry: false) }
            pending.removeAll()
            archive = nil
        }
    }
}
