import Foundation
import SQLite3
import SwiftUI

private final class FenceDatabase {
    private var db: OpaquePointer?
    private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
    private(set) var projection = InspectorFenceProjection()
    private(set) var regions = [String: InspectorFenceRegion]()
    private var count = 0
    deinit { sqlite3_close(db) }
    private func error() -> NSError {
        NSError(domain: "PuntiviaFenceJournal", code: Int(sqlite3_errcode(db)), userInfo: [NSLocalizedDescriptionKey: String(cString: sqlite3_errmsg(db))])
    }
    private func exec(_ sql: String) throws { guard sqlite3_exec(db, sql, nil, nil, nil) == SQLITE_OK else { throw error() } }
    private func statement(_ sql: String) throws -> OpaquePointer {
        var query: OpaquePointer?; guard sqlite3_prepare_v2(db, sql, -1, &query, nil) == SQLITE_OK, let query else { throw error() }; return query
    }
    func open() throws {
        guard db == nil else { return }
        let folder = try FileManager.default.url(for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true).appendingPathComponent("Puntivia")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        guard sqlite3_open(folder.appendingPathComponent("FenceJournal.sqlite").path, &db) == SQLITE_OK else { let failure = error(); sqlite3_close(db); db = nil; throw failure }
        do {
            try exec("PRAGMA journal_mode=WAL; CREATE TABLE IF NOT EXISTS regions(id TEXT PRIMARY KEY,payload BLOB NOT NULL); CREATE TABLE IF NOT EXISTS events(seq INTEGER PRIMARY KEY AUTOINCREMENT,id TEXT UNIQUE NOT NULL,region TEXT,payload BLOB NOT NULL);")
            try replay()
            for event in projection.restorationEvents() { try append(event, region: nil) }
        } catch { sqlite3_close(db); db = nil; throw error }
    }
    private func read(_ query: OpaquePointer) -> Data { Data(bytes: sqlite3_column_blob(query, 0), count: Int(sqlite3_column_bytes(query, 0))) }
    private func replay() throws {
        var next = InspectorFenceProjection(), snapshots = [String: InspectorFenceRegion]()
        let regionsQuery = try statement("SELECT id,payload FROM regions"); defer { sqlite3_finalize(regionsQuery) }
        var code = sqlite3_step(regionsQuery)
        while code == SQLITE_ROW {
            let key = String(cString: sqlite3_column_text(regionsQuery, 0))
            let data = Data(bytes: sqlite3_column_blob(regionsQuery, 1), count: Int(sqlite3_column_bytes(regionsQuery, 1)))
            snapshots[key] = try JSONDecoder().decode(InspectorFenceRegion.self, from: data); code = sqlite3_step(regionsQuery)
        }
        guard code == SQLITE_DONE else { throw error() }
        let query = try statement("SELECT payload,seq FROM events ORDER BY seq"); defer { sqlite3_finalize(query) }
        code = sqlite3_step(query); var total = 0
        while code == SQLITE_ROW {
            if total == 0 { next.historyStartsMidSession = sqlite3_column_int64(query, 1) > 1 }
            next.consume(try JSONDecoder().decode(InspectorFenceEvent.self, from: read(query))); total += 1; code = sqlite3_step(query) }
        guard code == SQLITE_DONE else { throw error() }
        projection = next; regions = snapshots; count = total
    }
    private func blob(_ data: Data, to index: Int32, in query: OpaquePointer) { _ = data.withUnsafeBytes { sqlite3_bind_blob(query, index, $0.baseAddress, Int32(data.count), transient) } }
    func append(_ event: InspectorFenceEvent, region: InspectorFenceRegion?) throws {
        try open()
        guard projection.events[event.id] == nil else { return }
        if let region {
            let key = event.session + ":" + region.id
            let query = try statement("INSERT OR IGNORE INTO regions(id,payload) VALUES(?,?)"); defer { sqlite3_finalize(query) }
            sqlite3_bind_text(query, 1, key, -1, transient); blob(try JSONEncoder().encode(region), to: 2, in: query)
            guard sqlite3_step(query) == SQLITE_DONE else { throw error() }; regions[key] = regions[key] ?? region
        }
        let query = try statement("INSERT OR IGNORE INTO events(id,region,payload) VALUES(?,?,?)"); defer { sqlite3_finalize(query) }
        sqlite3_bind_text(query, 1, event.id, -1, transient)
        if let region = event.region { sqlite3_bind_text(query, 2, event.session + ":" + region, -1, transient) }
        blob(try JSONEncoder().encode(event), to: 3, in: query)
        guard sqlite3_step(query) == SQLITE_DONE else { throw error() }
        projection.consume(event); count += 1
        if count > 10_000 {
            try exec("DELETE FROM events WHERE seq NOT IN (SELECT seq FROM events ORDER BY seq DESC LIMIT 9500); DELETE FROM regions WHERE id NOT IN (SELECT region FROM events WHERE region IS NOT NULL)")
            try replay()
        }
    }
}

/// Latest retained snapshot and run count for one region.
struct InspectorFenceHistoryRegion: Identifiable {
    let regionID: String?
    var snapshot: InspectorFenceRegion?
    var updated: Int64
    var count = 1
    var id: String { regionID ?? "unassociated" }
}

/// One serial worker owns the bounded event journal; UI queries return pages, never the full log.
@MainActor final class InspectorFenceJournal: ObservableObject {
    @Published private(set) var rows = [InspectorFenceRun]()
    @Published private(set) var snapshots = [String: InspectorFenceRegion]()
    @Published private(set) var details = [InspectorFenceEvent]()
    @Published private(set) var visits = [InspectorFenceRecord]()
    @Published private(set) var archive = [InspectorFenceHistoryRegion]()
    @Published private(set) var selected: InspectorFenceRun?
    @Published private(set) var more = false
    @Published private(set) var total = 0
    @Published private(set) var error: String?
    @Published private(set) var loading = false
    private let queue = DispatchQueue(label: "puntivia.fence.records", qos: .utility)
    private let database = FenceDatabase()
    private var filter: String?, recordID: String?, page = 0, revision = 0
    private var pages = [String: Int]()
    init() { reload() }
    func append(_ event: InspectorFenceEvent, region: InspectorFenceRegion?) {
        queue.async { [database, weak self] in
            do { try database.append(event, region: region); Task { @MainActor in self?.reload() } }
            catch { let message = error.localizedDescription; Task { @MainActor in self?.error = message } }
        }
    }
    func select(region: String? = nil, record: String? = nil) {
        filter = region; recordID = record; page = pages[region ?? "", default: 0]; reload()
    }
    func move(_ step: Int) { page = max(0, page + step); pages[filter ?? ""] = page; reload() }
    var canPrevious: Bool { page > 0 }
    var pageIndex: Int { page }
    var pageCount: Int { max(1,(total+29)/30) }
    func jump(_ index: Int) { guard !loading else { return }; page = max(0,min(pageCount-1,index)); pages[filter ?? ""] = page; reload() }
    func reload() {
        revision += 1; let token = revision, filter = filter, record = recordID, offset = page * 30
        loading = true
        queue.async { [database, weak self] in
            do {
                try database.open()
                let runs = database.projection.runs.records
                let all = runs.reversed().filter { $0.region == filter }
                let rows = Array(all.dropFirst(offset).prefix(30)), more = all.count > offset + 30
                let selected = record.flatMap { id in runs.first { $0.id == id } }
                let details = selected.map { item in item.events.compactMap { database.projection.events[$0] } } ?? []
                let visits = selected.map { run in database.projection.records.filter {
                    $0.session == run.session && $0.region == run.region
                        && ["enter", "initialInside", "stay"].contains(database.projection.events[$0.id]?.kind ?? "")
                }} ?? []
                var snapshots = [String: InspectorFenceRegion]()
                for row in rows + (selected.map { [$0] } ?? []) { if let id = row.region { let key = row.session + ":" + id; snapshots[key] = database.regions[key] } }
                var areas = [String: InspectorFenceHistoryRegion]()
                for run in runs.reversed() {
                    let key = run.region ?? ""
                    if areas[key] != nil { areas[key]!.count += 1 }
                    else { areas[key] = InspectorFenceHistoryRegion(regionID: run.region,
                        snapshot: run.region.flatMap { database.regions[run.session + ":" + $0] }, updated: run.updated) }
                }
                let archive = areas.values.sorted { $0.updated == $1.updated ? $0.id < $1.id : $0.updated > $1.updated }
                Task { @MainActor in
                    guard let self, self.revision == token else { return }
                    self.total = all.count
                    self.selected = selected; self.rows = rows; self.more = more; self.snapshots = snapshots; self.details = details
                    self.visits = visits; self.archive = archive
                    self.error = nil; self.loading = false
                }
            } catch {
                let message = error.localizedDescription
                Task { @MainActor in guard let self, self.revision == token else { return }; self.error = message; self.loading = false }
            }
        }
    }
}
