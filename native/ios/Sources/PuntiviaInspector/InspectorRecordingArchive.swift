import Foundation
import SQLite3

/// Independent of ordinary history retention. One serial worker owns each connection.
final class InspectorRecordingArchive {
    static let maxBytes = 128 * 1024 * 1024
    enum Kind: String, Codable { case open, report, pause, background, enterBackground, returnForeground, failure, full, end }
    struct Event: Codable {
        let kind: Kind
        let wall, active: Int64
        var row: InspectorHistoryRecord?
        var inherited = false

        init(_ kind: Kind, _ wall: Int64, _ active: Int64, _ row: InspectorHistoryRecord? = nil) {
            self.kind = kind
            self.wall = wall
            self.active = active
            self.row = row
        }

        mutating func settings(from previous: InspectorHistoryRecord?) {
            guard let r = row else { return }
            row = .init(
                id: r.id, receivedAtMs: r.receivedAtMs, outcome: r.outcome, fields: r.fields,
                arguments: previous?.arguments ?? [:], actual: previous?.actual ?? [:])
        }
    }

    private let savedPath: String
    private var attached = false
    private var db: OpaquePointer?
    private let capacity: Int
    private var lastID: UUID?
    private var lastReport: InspectorHistoryRecord?
    private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)

    init(url: URL?, bytes: Int = maxBytes) throws {
        savedPath = url?.appendingPathExtension("saved").path ?? ":memory:"
        capacity = bytes
        if let url {
            var directory = url.deletingLastPathComponent()
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            var values = URLResourceValues()
            values.isExcludedFromBackup = true
            try directory.setResourceValues(values)
        }
        let result = sqlite3_open_v2(url?.path ?? ":memory:", &db, SQLITE_OPEN_CREATE | SQLITE_OPEN_READWRITE, nil)
        do {
            guard result == SQLITE_OK else { throw failure(result) }
            sqlite3_busy_timeout(db, 3000)
            try run("PRAGMA auto_vacuum=INCREMENTAL")
            try run("PRAGMA max_page_count=\(bytes / (try scalar("PRAGMA page_size")))")
            try run("PRAGMA journal_mode=DELETE")
            try run(
                """
                CREATE TABLE IF NOT EXISTS recordings(id TEXT PRIMARY KEY,started INTEGER NOT NULL,name TEXT,
                state TEXT NOT NULL,updated INTEGER NOT NULL,active INTEGER NOT NULL,entries INTEGER NOT NULL)
                """)
            try run(
                """
                CREATE TABLE IF NOT EXISTS events(recording TEXT NOT NULL,ordinal INTEGER NOT NULL,
                payload BLOB NOT NULL,PRIMARY KEY(recording,ordinal))
                """)
        } catch {
            sqlite3_close(db)
            db = nil
            throw error
        }
    }

    deinit { sqlite3_close(db) }

    private func failure(_ code: Int32) -> NSError {
        NSError(
            domain: "SQLite", code: Int(code),
            userInfo: [
                NSLocalizedDescriptionKey: String(cString: db.map { sqlite3_errmsg($0) } ?? sqlite3_errstr(code))
            ])
    }

    private func run(_ sql: String) throws {
        let code = sqlite3_exec(db, sql, nil, nil, nil)
        guard code == SQLITE_OK else { throw failure(code) }
    }

    private func statement(_ sql: String, _ args: [String] = []) throws -> OpaquePointer {
        var output: OpaquePointer?
        let code = sqlite3_prepare_v2(db, sql, -1, &output, nil)
        guard code == SQLITE_OK, let output else { throw failure(code) }
        for (i, arg) in args.enumerated() {
            let status = sqlite3_bind_text(output, Int32(i + 1), arg, -1, transient)
            guard status == SQLITE_OK else {
                sqlite3_finalize(output)
                throw failure(status)
            }
        }
        return output
    }

    private func scalar(_ sql: String, _ args: [String] = []) throws -> Int {
        let query = try statement(sql,args)
        defer { sqlite3_finalize(query) }
        let code = sqlite3_step(query)
        guard code == SQLITE_ROW else { throw failure(code) }
        return Int(sqlite3_column_int64(query, 0))
    }

    private func write(_ sql: String, _ args: [String]) throws {
        let query = try statement(sql, args)
        defer { sqlite3_finalize(query) }
        try step(query)
    }

    private func step(_ statement: OpaquePointer) throws {
        let code = sqlite3_step(statement)
        guard code == SQLITE_DONE else { throw failure(code) }
    }

    func usedBytes() throws -> Int {
        try (scalar("PRAGMA page_count") - scalar("PRAGMA freelist_count")) * scalar("PRAGMA page_size")
    }

    func nearLimit() throws -> Bool { try usedBytes() >= capacity * 9 / 10 }

    /// Read the new usage inside the transaction so a committed batch is never retried.
    @discardableResult func append(_ id: UUID, _ events: [Event]) throws -> Bool {
        guard let first = events.first, let last = events.last else { return try nearLimit() }
        var previous = lastID == id ? lastReport : nil
        try run("BEGIN IMMEDIATE")
        do {
            let key = id.uuidString
            if first.kind == .open {
                try write(
                    "INSERT OR IGNORE INTO recordings VALUES(?,?,NULL,?,?,0,0)",
                    [key, String(first.wall), first.kind.rawValue, String(first.wall)])
            }
            let query = try statement("SELECT entries,state FROM recordings WHERE id=?", [key])
            defer { sqlite3_finalize(query) }
            let status = sqlite3_step(query)
            guard status == SQLITE_ROW else {
                if status == SQLITE_DONE { throw CocoaError(.fileNoSuchFile) }
                throw failure(status)
            }
            guard let kind = Kind(rawValue: String(cString: sqlite3_column_text(query, 1))),
                kind != .end && kind != .full
            else { throw CocoaError(.fileWriteNoPermission) }
            var ordinal = sqlite3_column_int64(query, 0)
            let insert = try statement("INSERT INTO events VALUES(?,?,?)", [key])
            defer { sqlite3_finalize(insert) }
            let encoder = JSONEncoder()
            for var event in events {
                // Inherit parameters only from the preceding observation in this same recording.
                if event.kind == .report {
                    guard let row = event.row else { throw CocoaError(.fileWriteUnknown) }
                    if let previous, row.arguments == previous.arguments && row.actual == previous.actual {
                        event.settings(from: nil)
                        event.inherited = true
                    }
                    previous = row
                }
                ordinal += 1
                let payload = try encoder.encode(event)
                sqlite3_reset(insert)
                let binding = sqlite3_bind_int64(insert, 2, ordinal)
                guard binding == SQLITE_OK else { throw failure(binding) }
                let code = payload.withUnsafeBytes {
                    sqlite3_bind_blob(insert, 3, $0.baseAddress, Int32($0.count), transient)
                }
                guard code == SQLITE_OK else { throw failure(code) }
                try step(insert)
            }
            try write(
                "UPDATE recordings SET updated=?,active=?,state=?,entries=? WHERE id=?",
                [String(last.wall), String(last.active), last.kind.rawValue, String(ordinal), key])
            let near = try nearLimit()
            try run("COMMIT")
            lastID = id
            lastReport = previous
            return near
        } catch {
            if sqlite3_get_autocommit(db) == 0 { try run("ROLLBACK") }
            throw error
        }
    }

    func rename(_ id: UUID, _ name: String) throws {
        try write("UPDATE recordings SET name=? WHERE id=?", [name, id.uuidString])
        guard sqlite3_changes(db) == 1 else { throw CocoaError(.fileNoSuchFile) }
    }

    static let pageSize = 24
    struct Item: Identifiable {
        let id: UUID
        let started, updated, active: Int64
        var name: String?
        let kind: Kind?
        let entries: Int
        var saved: InspectorSavedHistory.Summary?
        var match: String?
        var pinned = false
        var pinPosition: Int?
        var shortcut: InspectorPinFocus?
        var showSavedTime = false
        var showMilliseconds = false
    }
    struct Page {
        let items: [Item]
        let index, pages, used, capacity: Int
        let savedBytes: Int
    }

    /// Search headers only. An unfinished recording owned by this session is never an interrupted archive.
    func page(excluding id: UUID?, search: String, from: Int64, until: Int64, page: Int,
              section: InspectorSavedHistory.Section = .all, t: InspectorText = .init(locale:nil)) throws -> Page {
        try attachHistory()
        let filter = """
             FROM (
               SELECT id,started,updated,active,name,state,entries,NULL AS summary,1 AS section,rowid AS ordinal FROM recordings
               UNION ALL
               SELECT id,started,stored,0,name,NULL,entries,summary,section,rowid FROM saved.files
            ) WHERE id<>? AND started>=? AND started<? AND (\(section.rawValue)=0 OR section=\(section.rawValue))
            """
        let args = [id?.uuidString ?? "",String(from),String(until)]
        let sql = "SELECT id,started,updated,active,name,state,entries,summary"+filter+" ORDER BY started DESC,ordinal DESC,id DESC"
        let term = search.trimmingCharacters(in:.whitespacesAndNewlines)
        if !term.isEmpty {
            let matcher = InspectorArchiveSearch(term,t:t)
            let q = try statement(sql,args)
            defer { sqlite3_finalize(q) }
            var count = 0, chosen = [Item](), tail = [Item]()
            let target = max(0,page)
            while true {
                let rc = sqlite3_step(q)
                if rc == SQLITE_DONE { break }
                guard rc == SQLITE_ROW else { throw failure(rc) }
                var item = try sqlite3_column_type(q,7) == SQLITE_NULL ? header(q) : savedHeader(q)
                guard matcher.matches(&item) else { continue }
                if count.isMultiple(of:Self.pageSize) { tail.removeAll(keepingCapacity:true) }
                tail.append(item)
                if count/Self.pageSize == target { chosen.append(item) }
                count += 1
            }
            let pages = (count+Self.pageSize-1)/Self.pageSize
            let index = max(0,min(target,pages-1))
            return Page(items:try markPins(target == index ? chosen:tail),index:index,pages:pages,used:try usedBytes(),
                        capacity:capacity,savedBytes:try savedUsage())
        }
        let total = try scalar("SELECT count(*)"+filter,args)
        let pages = (total+Self.pageSize-1)/Self.pageSize
        let index = max(0,min(page,pages-1))
        let query = try statement(sql+" LIMIT \(Self.pageSize) OFFSET \(index*Self.pageSize)",args)
        defer { sqlite3_finalize(query) }
        var items = [Item]()
        while true {
            let code = sqlite3_step(query)
            if code == SQLITE_DONE { break }
            guard code == SQLITE_ROW else { throw failure(code) }
            if sqlite3_column_type(query,7) == SQLITE_NULL {
                items.append(try header(query))
            } else {
                items.append(try savedHeader(query))
            }
        }
        return Page(items:try markPins(items),index:index,pages:pages,used:try usedBytes(),capacity:capacity,savedBytes:try savedUsage())
    }

    private var boundaries = [UUID:InspectorCaptureLinks.Index]()

    private func header(_ query: OpaquePointer) throws -> Item {
        guard let id = UUID(uuidString:String(cString:sqlite3_column_text(query,0))),
              let kind = Kind(rawValue:String(cString:sqlite3_column_text(query,5))) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return Item(id:id,started:sqlite3_column_int64(query,1),updated:sqlite3_column_int64(query,2),
                    active:sqlite3_column_int64(query,3),name:sqlite3_column_text(query,4).map { String(cString:$0) },
                    kind:kind,entries:Int(sqlite3_column_int64(query,6)))
    }

    private func captureLinks(_ item: Item) throws -> InspectorCaptureLinks {
        var index = boundaries[item.id] ?? .init()
        if index.checked > item.entries { index = .init() }
        if index.checked < item.entries {
            let query = try statement("""
                SELECT ordinal,payload FROM events WHERE recording=? AND ordinal>?
                AND json_extract(CAST(payload AS TEXT),'$.kind') IS NOT 'report' ORDER BY ordinal
                """,[item.id.uuidString,String(index.checked)])
            defer { sqlite3_finalize(query) }
            let decoder = JSONDecoder()
            while true {
                let code = sqlite3_step(query)
                if code == SQLITE_DONE { break }
                guard code == SQLITE_ROW else { throw failure(code) }
                let payload = Data(bytes:sqlite3_column_blob(query,1),count:Int(sqlite3_column_bytes(query,1)))
                try index.add(decoder.decode(Event.self,from:payload),ordinal:Int(sqlite3_column_int64(query,0)))
            }
            index.checked = item.entries
            boundaries[item.id] = index
        }
        return try index.snapshot(item)
    }

    private static let headers = "SELECT id,started,updated,active,name,state,entries FROM recordings"

    func captureLinks(_ id: UUID) throws -> InspectorCaptureLinks {
        let query = try statement(Self.headers+" WHERE id=?",[id.uuidString])
        defer { sqlite3_finalize(query) }
        let code = sqlite3_step(query)
        if code == SQLITE_DONE { throw CocoaError(.fileNoSuchFile) }
        guard code == SQLITE_ROW else { throw failure(code) }
        return try captureLinks(header(query))
    }

    func associations(_ requests: Set<String>, receipt: String?) throws -> [String: InspectorCaptureLinks.Match] {
        guard !requests.isEmpty else { return [:] }
        var result = [String:InspectorCaptureLinks.Match]()
        let query = try statement(Self.headers)
        defer { sqlite3_finalize(query) }
        while true {
            let code = sqlite3_step(query)
            if code == SQLITE_DONE { break }
            guard code == SQLITE_ROW else { throw failure(code) }
            let links = try captureLinks(header(query))
            for (i, part) in links.parts.enumerated() {
                guard let key = part.request, requests.contains(key) else { continue }
                guard result[key] == nil else { throw CocoaError(.fileReadCorruptFile) }
                var retained = false
                if let receipt { retained = try contains(links.item.id,part,receipt) }
                result[key] = .init(capture:links,index:i,retained:retained)
            }
        }
        return result
    }

    private func contains(_ id: UUID, _ part: InspectorCaptureLinks.Part, _ receipt: String) throws -> Bool {
        guard let key = part.request else { return false }
        let query = try statement("""
            SELECT 1 FROM events WHERE recording=? AND ordinal>? AND ordinal<?
              AND json_extract(CAST(payload AS TEXT),'$.kind')='report'
              AND json_extract(CAST(payload AS TEXT),'$.row.id')=?
              AND instr(char(10)||json_extract(CAST(payload AS TEXT),'$.row.fields.requestIDs')||char(10),char(10)||?||char(10))>0 LIMIT 1
            """,[id.uuidString,String(part.ordinal),String(part.limit),receipt,key])
        defer { sqlite3_finalize(query) }
        let code = sqlite3_step(query)
        if code == SQLITE_DONE { return false }
        guard code == SQLITE_ROW else { throw failure(code) }
        return true
    }

    // Full archives must remain readable and manageable even with no room for a new index.
    private var indexed = false
    private func hasIndex() throws -> Bool {
        if !indexed {
            indexed = try scalar("SELECT count(*) FROM sqlite_master WHERE type='table' AND name='previews'") > 0
        }
        return indexed
    }

    func preview(_ item: Item) throws -> InspectorRecordingPreview {
        try cachedPreview(item) ?? index(read(item.id))
    }

    func cachedPreview(_ item: Item) throws -> InspectorRecordingPreview? {
        if try hasIndex() {
            let query = try statement("SELECT distance,marks FROM previews WHERE id=? AND entries=?",
                                      [item.id.uuidString,String(item.entries)])
            defer { sqlite3_finalize(query) }
            let code = sqlite3_step(query)
            if code == SQLITE_ROW {
                guard let blob = sqlite3_column_blob(query,1) else { throw CocoaError(.fileReadCorruptFile) }
                let data = UnsafeRawBufferPointer(start:blob,count:Int(sqlite3_column_bytes(query,1)))
                return try InspectorRecordingPreview(
                    distance:sqlite3_column_type(query,0) == SQLITE_NULL ? nil : sqlite3_column_double(query,0),
                    data:Array(data))
            }
            guard code == SQLITE_DONE else { throw failure(code) }
        }
        return nil
    }

    func index(_ capture: InspectorRecording.Capture) throws -> InspectorRecordingPreview {
        let preview = InspectorRecordingPreview(capture)
        guard try !nearLimit() else { return preview }
        if try !hasIndex() {
            try run("CREATE TABLE previews(id TEXT PRIMARY KEY,entries INTEGER NOT NULL,distance REAL,marks BLOB NOT NULL)")
            indexed = true
        }
        let query = try statement("INSERT OR REPLACE INTO previews SELECT id,entries,?2,?3 FROM recordings WHERE id=?1",
                                  [capture.id.uuidString])
        defer { sqlite3_finalize(query) }
        if let distance = preview.distance {
            let result = sqlite3_bind_double(query,2,distance)
            guard result == SQLITE_OK else { throw failure(result) }
        }
        let code = preview.data.withUnsafeBytes { sqlite3_bind_blob(query,3,$0.baseAddress,Int32($0.count),transient) }
        guard code == SQLITE_OK else { throw failure(code) }
        try step(query)
        return preview
    }

    /// Check the selected prefix in the same transaction that removes its journal and preview.
    @discardableResult func delete(_ id: UUID, entries: Int, protecting active: UUID?) throws -> Bool {
        guard id != active else { throw CocoaError(.fileWriteNoPermission) }
        try run("BEGIN IMMEDIATE")
        do {
            try write("DELETE FROM recordings WHERE id=? AND entries=?", [id.uuidString,String(entries)])
            guard sqlite3_changes(db) == 1 else { throw CocoaError(.fileNoSuchFile) }
            try removePin(id,recording:true)
            try clearMarks(.init(id:id,recording:true))
            try write("DELETE FROM events WHERE recording=?", [id.uuidString])
            if try hasIndex() { try write("DELETE FROM previews WHERE id=?", [id.uuidString]) }
            let near = try nearLimit()
            try run("COMMIT")
            boundaries[id] = nil
            if lastID == id { lastID = nil; lastReport = nil }
            return near
        } catch {
            if sqlite3_get_autocommit(db) == 0 { try run("ROLLBACK") }
            throw error
        }
    }

    func latest() throws -> InspectorRecording.Capture? {
        let query = try statement("SELECT id FROM recordings ORDER BY rowid DESC LIMIT 1")
        defer { sqlite3_finalize(query) }
        let code = sqlite3_step(query)
        if code == SQLITE_DONE { return nil }
        guard code == SQLITE_ROW else { throw failure(code) }
        guard let id = UUID(uuidString: String(cString: sqlite3_column_text(query, 0))) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return try read(id)
    }

    func read(_ id: UUID) throws -> InspectorRecording.Capture {
        let header = try statement("SELECT name,entries FROM recordings WHERE id=?", [id.uuidString])
        defer { sqlite3_finalize(header) }
        let status = sqlite3_step(header)
        guard status == SQLITE_ROW else {
            if status == SQLITE_DONE { throw CocoaError(.fileNoSuchFile) }
            throw failure(status)
        }
        let capture = try InspectorRecording.Capture(capacity: InspectorRecording.limit, id: id)
        if let title = sqlite3_column_text(header, 0) { capture.name = String(cString: title) }
        var index = 0
        try visit(id) { event in
            guard index != 0 || event.kind == .open else { throw CocoaError(.fileReadCorruptFile) }
            try capture.restore(event)
            index += 1
        }
        guard index > 0, index == Int(sqlite3_column_int64(header, 1)) else { throw CocoaError(.fileReadCorruptFile) }
        return capture
    }

    func verify(_ index: InspectorRecordingIndex) throws {
        guard try scalar("SELECT entries FROM recordings WHERE id=?", [index.id.uuidString]) == index.count else {
            throw CocoaError(.fileReadCorruptFile)
        }
    }

    private func report(_ id: UUID, ordinal: Int) throws -> Event {
        let query = try statement("SELECT payload FROM events WHERE recording=? AND ordinal=?", [id.uuidString, String(ordinal)])
        defer { sqlite3_finalize(query) }
        let status = sqlite3_step(query)
        guard status == SQLITE_ROW else {
            if status == SQLITE_DONE { throw CocoaError(.fileNoSuchFile) }
            throw failure(status)
        }
        guard let bytes = sqlite3_column_blob(query,0) else { throw CocoaError(.fileReadCorruptFile) }
        let payload = Data(bytes:bytes,count:Int(sqlite3_column_bytes(query,0)))
        let event = try JSONDecoder().decode(Event.self,from:payload)
        guard event.kind == .report, event.row != nil else { throw CocoaError(.fileReadCorruptFile) }
        return event
    }

    func observation(_ index: InspectorRecordingIndex, number: Int, expected: String) throws -> InspectorHistoryRecord {
        let address = index.address(number)
        var event = try report(index.id,ordinal:address.ordinal)
        if event.inherited {
            let settings = try report(index.id,ordinal:address.settings)
            guard !settings.inherited else { throw CocoaError(.fileReadCorruptFile) }
            event.settings(from:settings.row)
        }
        guard let row = event.row, row.id == expected else { throw CocoaError(.fileReadCorruptFile) }
        return row
    }

    func visit(_ id: UUID, _ handle: (Event) throws -> Void) throws {
        let query = try statement(
            "SELECT ordinal,payload FROM events WHERE recording=? ORDER BY ordinal", [id.uuidString])
        defer { sqlite3_finalize(query) }
        var previous: InspectorHistoryRecord?
        let decoder = JSONDecoder()
        var code = sqlite3_step(query)
        var n: Int64 = 0
        while code == SQLITE_ROW {
            n += 1
            guard sqlite3_column_int64(query, 0) == n, let bytes = sqlite3_column_blob(query, 1) else {
                throw CocoaError(.fileReadCorruptFile)
            }
            let payload = Data(bytes: bytes, count: Int(sqlite3_column_bytes(query, 1)))
            var event = try decoder.decode(Event.self, from: payload)
            if event.kind == .report {
                guard event.row != nil else { throw CocoaError(.fileReadCorruptFile) }
                if event.inherited {
                    guard let previous else { throw CocoaError(.fileReadCorruptFile) }
                    event.settings(from: previous)
                }
                previous = event.row
            }
            try handle(event)
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
    }
}

extension InspectorRecordingArchive {
    // A full snapshot store must never consume the recorder's reserved pages.
    static let savedCapacity = 64 * 1024 * 1024
    private func attachHistory() throws {
        if !attached {
            try write("ATTACH DATABASE ? AS saved",[savedPath])
            attached = true
            do {
                try run("PRAGMA saved.auto_vacuum=INCREMENTAL")
                try run("PRAGMA saved.max_page_count=\(Self.savedCapacity / (try scalar("PRAGMA saved.page_size")))")
                try run("""
                    CREATE TABLE IF NOT EXISTS saved.files(id TEXT PRIMARY KEY,source TEXT NOT NULL,
                    section INTEGER NOT NULL,started INTEGER NOT NULL,stored INTEGER NOT NULL,name TEXT,
                    entries INTEGER NOT NULL,summary BLOB NOT NULL,root BLOB NOT NULL);
                    CREATE INDEX IF NOT EXISTS saved.source ON files(source);
                    CREATE TABLE IF NOT EXISTS saved.receipts(file TEXT NOT NULL,ordinal INTEGER NOT NULL,
                    payload BLOB NOT NULL,PRIMARY KEY(file,ordinal));
                    """)
            } catch {
                try run("DETACH DATABASE saved")
                attached = false
                throw error
            }
        }
    }

    private func savedUsage() throws -> Int {
        try (scalar("PRAGMA saved.page_count")-scalar("PRAGMA saved.freelist_count")) * scalar("PRAGMA saved.page_size")
    }

    private struct Root: Codable {
        let record: InspectorHistoryRecord
        let events: [InspectorHistoryRecord]
        let shared: [String]
    }

    private func bytes(_ query: OpaquePointer, _ column: Int32) throws -> Data {
        guard let ptr = sqlite3_column_blob(query,column) else { throw CocoaError(.fileReadCorruptFile) }
        return Data(bytes:ptr,count:Int(sqlite3_column_bytes(query,column)))
    }

    private func bind(_ data: Data, _ query: OpaquePointer, _ index: Int32) throws {
        let rc = data.withUnsafeBytes { sqlite3_bind_blob(query,index,$0.baseAddress,Int32($0.count),transient) }
        guard rc == SQLITE_OK else { throw failure(rc) }
    }

    private func matches(_ id: String, _ reports: [Data]) throws -> Bool {
        let query = try statement("SELECT ordinal,payload FROM saved.receipts WHERE file=? ORDER BY ordinal",[id])
        defer { sqlite3_finalize(query) }
        for (i,data) in reports.enumerated() {
            let rc = sqlite3_step(query)
            guard rc != SQLITE_DONE else { throw CocoaError(.fileReadCorruptFile) }
            guard rc == SQLITE_ROW else { throw failure(rc) }
            guard sqlite3_column_int(query,0) == i+1 else { throw CocoaError(.fileReadCorruptFile) }
            guard try bytes(query,1) == data else { return false }
        }
        try step(query)
        return true
    }

    struct SavedResult {
        let id: UUID
        let created: Bool
    }

    /// Name is user metadata. Compare all reports, including skipped ones, and the original run evidence.
    private struct Snapshot {
        let root, descriptor: Data
        let batch: InspectorSavedHistory.Batch

        init(_ batch: InspectorSavedHistory.Batch) throws {
            guard batch.reports.count == batch.draft.summary.count else { throw InspectorHistoryDatabase.ReceiptsChanged() }
            self.batch = batch
            let encoder = JSONEncoder()
            encoder.outputFormatting = .sortedKeys
            root = try encoder.encode(Root(record:batch.draft.record,events:batch.events,shared:batch.shared))
            descriptor = try encoder.encode(batch.draft.summary)
        }
    }

    func matching(_ batch: InspectorSavedHistory.Batch) throws -> UUID? {
        try attachHistory()
        return try matching(Snapshot(batch))
    }

    private func matching(_ snapshot: Snapshot) throws -> UUID? {
        let batch = snapshot.batch, row = batch.draft.record, count = batch.reports.count
        let root = snapshot.root, descriptor = snapshot.descriptor
        let candidates = try statement("SELECT id,root,summary FROM saved.files WHERE source=? AND entries=?",
                                       [row.id,String(count)])
        defer { sqlite3_finalize(candidates) }
        while true {
            let rc = sqlite3_step(candidates)
            if rc == SQLITE_DONE { break }
            guard rc == SQLITE_ROW else { throw failure(rc) }
            let key = String(cString:sqlite3_column_text(candidates,0))
            if try bytes(candidates,1) == root, try bytes(candidates,2) == descriptor,
               try matches(key,batch.reports), let id = UUID(uuidString:key) {
                return id
            }
        }
        return nil
    }

    func save(_ batch: InspectorSavedHistory.Batch, name: String,
              stored: Int64 = Int64(Date().timeIntervalSince1970*1000), pin: Bool = false,
              mark: InspectorReviewMark? = nil) throws -> SavedResult {
        try attachHistory()
        if let mark {
            guard let ids = batch.draft.evidence?.identities, mark.first > 0, mark.last >= mark.first,
                  mark.last <= ids.count, mark.period == nil,
                  mark.trial.map({ mark.span.contains($0.report) && ids[$0.report-1] == $0.identity }) ?? true,
                  ids[mark.first-1] == mark.startID, ids[mark.last-1] == mark.endID
            else { throw InspectorHistoryDatabase.ReceiptsChanged() }
        }
        let snapshot = try Snapshot(batch)
        let row = batch.draft.record, count = batch.reports.count
        try run("BEGIN IMMEDIATE")
        do {
            let existing = try matching(snapshot)
            let id = existing ?? UUID()
            if existing == nil {
                let section: InspectorSavedHistory.Section = row.isRequest ? .requests : .receipts
                let insert = try statement("INSERT INTO saved.files VALUES(?,?,?,?,?,NULLIF(?,''),?,?,?)",
                                           [id.uuidString,row.id,String(section.rawValue),String(row.receivedAtMs),
                                            String(stored),
                                            name.trimmingCharacters(in:.whitespacesAndNewlines),String(count)])
                defer { sqlite3_finalize(insert) }
                try bind(snapshot.descriptor,insert,8)
                try bind(snapshot.root,insert,9)
                try step(insert)
                let q = try statement("INSERT INTO saved.receipts VALUES(?,?,?)",[id.uuidString])
                defer { sqlite3_finalize(q) }
                for (i,data) in batch.reports.enumerated() {
                    sqlite3_reset(q)
                    let rc = sqlite3_bind_int(q,2,Int32(i+1))
                    guard rc == SQLITE_OK else { throw failure(rc) }
                    try bind(data,q,3)
                    try step(q)
                }
            }
            if pin { try addPin(id,recording:false) }
            if let mark { try insertMark(.init(id:id,recording:false),mark,name:mark.name) }
            try run("COMMIT")
            return .init(id:id,created:existing == nil)
        } catch {
            if sqlite3_get_autocommit(db) == 0 { try run("ROLLBACK") }
            throw error
        }
    }

    func saved(_ item: Item) throws -> InspectorSavedHistory {
        try attachHistory()
        let key = item.id.uuidString
        let q = try statement("SELECT root FROM saved.files WHERE id=? AND entries=?",[key,String(item.entries)])
        defer { sqlite3_finalize(q) }
        let rc = sqlite3_step(q)
        guard rc != SQLITE_DONE else { throw CocoaError(.fileNoSuchFile) }
        guard rc == SQLITE_ROW else { throw failure(rc) }
        let decoder = JSONDecoder()
        let root = try decoder.decode(Root.self,from:bytes(q,0))
        guard let summary = item.saved, summary.request == root.record.isRequest, item.entries == summary.count
        else { throw CocoaError(.fileReadCorruptFile) }
        var track: InspectorTrack?
        if item.entries > 0 {
            let query = try statement("SELECT ordinal,payload FROM saved.receipts WHERE file=? ORDER BY ordinal",[key])
            defer { sqlite3_finalize(query) }
            var reader = try InspectorTrack.Reader(capacity:item.entries)
            for i in 1...item.entries {
                let rc = sqlite3_step(query)
                guard rc != SQLITE_DONE else { throw CocoaError(.fileReadCorruptFile) }
                guard rc == SQLITE_ROW else { throw failure(rc) }
                guard sqlite3_column_int(query,0) == i else { throw CocoaError(.fileReadCorruptFile) }
                try reader.accept(decoder.decode(InspectorHistoryRecord.self,from:bytes(query,1)))
            }
            try step(query)
            track = try reader.finish()
        }
        return .init(item:item,record:root.record,events:root.events,shared:root.shared,track:track)
    }

    func savedReport(_ id: UUID, number: Int, expected: String) throws -> InspectorHistoryRecord {
        try attachHistory()
        let q = try statement("SELECT payload FROM saved.receipts WHERE file=? AND ordinal=?",[id.uuidString,String(number)])
        defer { sqlite3_finalize(q) }
        let rc = sqlite3_step(q)
        guard rc != SQLITE_DONE else { throw CocoaError(.fileNoSuchFile) }
        guard rc == SQLITE_ROW else { throw failure(rc) }
        let row = try JSONDecoder().decode(InspectorHistoryRecord.self,from:bytes(q,0))
        guard row.id == expected else { throw CocoaError(.fileReadCorruptFile) }
        return row
    }

    private func savedHeader(_ q: OpaquePointer) throws -> Item {
        guard let id = UUID(uuidString:String(cString:sqlite3_column_text(q,0))) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        return Item(id:id,started:sqlite3_column_int64(q,1),updated:sqlite3_column_int64(q,2),active:0,
                    name:sqlite3_column_text(q,4).map { String(cString:$0) },kind:nil,
                    entries:Int(sqlite3_column_int64(q,6)),
                    saved:try JSONDecoder().decode(InspectorSavedHistory.Summary.self,from:bytes(q,7)))
    }

    func renameSaved(_ id: UUID, name: String) throws {
        try attachHistory()
        try write("UPDATE saved.files SET name=NULLIF(?,'') WHERE id=?",
                  [name.trimmingCharacters(in:.whitespacesAndNewlines),id.uuidString])
        guard sqlite3_changes(db) == 1 else { throw CocoaError(.fileNoSuchFile) }
    }

    func related(_ row: InspectorHistoryRecord) throws -> [Item] {
        try attachHistory()
        let section: InspectorSavedHistory.Section = row.isRequest ? .requests : .receipts
        let q = try statement("""
            SELECT id,started,stored,0,name,NULL,entries,summary FROM saved.files
            WHERE source=? AND section=? ORDER BY stored DESC,rowid DESC
            """,[row.id,String(section.rawValue)])
        defer { sqlite3_finalize(q) }
        var files = [Item]()
        while true {
            let rc = sqlite3_step(q)
            if rc == SQLITE_DONE { return try markPins(files) }
            guard rc == SQLITE_ROW else { throw failure(rc) }
            files.append(try savedHeader(q))
        }
    }

    /// Shared bin boundaries require the receipt clocks, not the independently scaled thumbnails.
    func timelines(_ files: [Item]) throws -> [InspectorSnapshotTimeline] {
        struct Clock: Decodable { let receivedAtMs: Int64; let outcome: String }
        try attachHistory()
        var start = Int64.max, end = Int64.min
        let decoder = JSONDecoder()
        let groups = try files.map { item -> [InspectorRequestEvidence.Receipt] in
            start = min(start,item.started)
            end = max(end,item.started,item.saved?.end ?? item.started)
            let q = try statement("SELECT ordinal,payload FROM saved.receipts WHERE file=? AND ordinal>0 ORDER BY ordinal",
                                  [item.id.uuidString])
            defer { sqlite3_finalize(q) }
            var reports = [InspectorRequestEvidence.Receipt]()
            while true {
                let rc = sqlite3_step(q)
                if rc == SQLITE_DONE { break }
                guard rc == SQLITE_ROW else { throw failure(rc) }
                guard sqlite3_column_int64(q,0) == reports.count+1 else { throw CocoaError(.fileReadCorruptFile) }
                let value = try decoder.decode(Clock.self,from:bytes(q,1))
                start = min(start,value.receivedAtMs)
                end = max(end,value.receivedAtMs)
                reports.append(.init(time:value.receivedAtMs,kind:InspectorHistoryRecord.observationCategory(value.outcome),
                                     match:false,anchor:false))
            }
            guard reports.count == item.entries else { throw CocoaError(.fileReadCorruptFile) }
            return reports
        }
        return zip(files,groups).map { InspectorSnapshotTimeline($0,$1,from:start,until:end) }
    }

    func deleteSaved(_ id: UUID) throws {
        try attachHistory()
        try run("BEGIN IMMEDIATE")
        do {
            try write("DELETE FROM saved.files WHERE id=?",[id.uuidString])
            guard sqlite3_changes(db) == 1 else { throw CocoaError(.fileNoSuchFile) }
            try removePin(id,recording:false)
            try clearMarks(.init(id:id,recording:false))
            try write("DELETE FROM saved.receipts WHERE file=?",[id.uuidString])
            try run("COMMIT")
        } catch {
            if sqlite3_get_autocommit(db) == 0 { try run("ROLLBACK") }
            throw error
        }
    }
}

extension InspectorRecordingArchive {
    /// Store each reference with its target. An older, full archive remains readable without migration.
    private func hasPins(_ recording: Bool) throws -> Bool {
        let file = recording ? "main" : "saved"
        return try scalar("SELECT count(*) FROM \(file).sqlite_master WHERE type='table' AND name='home_pins'") != 0
    }

    private func containsPin(_ id: UUID, recording: Bool) throws -> Bool {
        let file = recording ? "main" : "saved"
        return try scalar("SELECT count(*) FROM \(file).home_pins WHERE target=?",[id.uuidString]) != 0
    }

    func pinned(_ id: UUID, recording: Bool) throws -> Bool {
        if !recording { try attachHistory() }
        return try hasPins(recording) && containsPin(id,recording:recording)
    }

    private func markPins(_ items: [Item]) throws -> [Item] {
        guard !items.isEmpty else { return [] }
        let records = try hasPins(true), files = try hasPins(false)
        return try items.map { value in
            var item = value
            let recording = item.saved == nil
            if recording ? records : files {
                item.pinned = try containsPin(item.id,recording:recording)
            }
            return item
        }
    }

    private func removePin(_ id: UUID, recording: Bool) throws {
        guard try hasPins(recording) else { return }
        let file = recording ? "main" : "saved"
        try clearFocus(.init(id:id,recording:recording))
        try write("DELETE FROM \(file).home_pins WHERE target=?",[id.uuidString])
    }

    struct PinSelection {
        let pinned: Bool
        let focus: InspectorPinFocus?
    }

    func selection(_ target: InspectorReviewMark.Target) throws -> PinSelection {
        let exists = try pinned(target.id,recording:target.recording)
        return PinSelection(pinned:exists,focus:exists ? try pinFocus(target) : nil)
    }

    private func hasFocus(_ file: String) throws -> Bool {
        try scalar("SELECT count(*) FROM \(file).sqlite_master WHERE type='table' AND name='pin_focus'") != 0
    }

    private func pinFocus(_ target: InspectorReviewMark.Target) throws -> InspectorPinFocus? {
        let file = target.recording ? "main":"saved"
        guard try hasFocus(file) else { return nil }
        let q = try statement("SELECT mark,preview FROM \(file).pin_focus WHERE target=?",[target.id.uuidString])
        defer { sqlite3_finalize(q) }
        let rc = sqlite3_step(q)
        if rc == SQLITE_DONE { return nil }
        guard rc == SQLITE_ROW else { throw failure(rc) }
        guard let id = UUID(uuidString:String(cString:sqlite3_column_text(q,0))) else {
            throw CocoaError(.fileReadCorruptFile)
        }
        // A client predating shortcuts can remove a mark but leave its link.
        // Keep the archive visible without opening another mark in its place.
        guard let mark = try marks(target,id:id).first else { return nil }
        return InspectorPinFocus(mark:mark,preview:String(cString:sqlite3_column_text(q,1)))
    }

    private func clearFocus(_ target: InspectorReviewMark.Target, mark: UUID? = nil) throws {
        let file = target.recording ? "main":"saved"
        guard try hasFocus(file) else { return }
        let id = target.id.uuidString
        try write("DELETE FROM \(file).pin_focus WHERE target=?"+(mark == nil ? "" : " AND mark=?"),
                  mark.map { [id,$0.uuidString] } ?? [id])
    }

    /// Only allocate the optional relationship during an explicit write.
    private func link(_ target: InspectorReviewMark.Target, _ value: InspectorPinFocus) throws {
        let table = (target.recording ? "main" : "saved")+".pin_focus"
        try run("CREATE TABLE IF NOT EXISTS \(table)(target TEXT PRIMARY KEY,mark TEXT NOT NULL,preview TEXT NOT NULL)")
        try write("INSERT INTO \(table)(target,mark,preview) VALUES(?,?,?)",
                  [target.id.uuidString,value.mark.id.uuidString,value.preview])
    }

    func choose(_ target: InspectorReviewMark.Target, previous: PinSelection, next: InspectorPinFocus?,
                protecting active: UUID?) throws {
        try mutateArchiveItem(target.id,recording:target.recording,protecting:active,orderingPins:true) {
            let current = try selection(target)
            guard current.pinned == previous.pinned, current.focus?.mark.id == previous.focus?.mark.id else {
                throw CocoaError(.fileWriteFileExists)
            }
            if let next {
                guard let stored = try marks(target,id:next.mark.id).first, next.mark.matches(stored) else {
                    throw CocoaError(.fileNoSuchFile)
                }
                if !current.pinned { try addPin(target.id,recording:target.recording) }
            }
            try clearFocus(target)
            if let next { try link(target,next) }
        }
    }

    /// Positions are allocated by the single archive writer, independent of wall-clock changes.
    private func addPin(_ id: UUID, recording: Bool) throws {
        let file = recording ? "main" : "saved"
        try run("CREATE TABLE IF NOT EXISTS \(file).home_pins(position INTEGER PRIMARY KEY,target TEXT NOT NULL UNIQUE)")
        if try containsPin(id,recording:recording) { return }
        try write("INSERT INTO \(file).home_pins(position,target) VALUES(?,?)",[String(try nextPinPosition()),id.uuidString])
    }

    private func nextPinPosition() throws -> Int {
        let records = try hasPins(true) ? try scalar("SELECT coalesce(max(position),0) FROM main.home_pins") : 0
        let files = try hasPins(false) ? try scalar("SELECT coalesce(max(position),0) FROM saved.home_pins") : 0
        let latest = max(records,files)
        guard latest < Int.max else { throw CocoaError(.fileWriteOutOfSpace) }
        return latest+1
    }

    enum PinChange { case promote, unpin, restore }

    func changePin(_ item: Item, _ change: PinChange, protecting active: UUID?) throws {
        guard let position = item.pinPosition else { throw CocoaError(.fileNoSuchFile) }
        let recording = item.saved == nil
        let table = recording ? "main.home_pins" : "saved.home_pins"
        try mutateArchiveItem(item.id,recording:recording,protecting:active,orderingPins:true) {
            let target = InspectorReviewMark.Target(id:item.id,recording:recording)
            if change == .restore {
                for source in [true,false] where try hasPins(source) {
                    let file = source ? "main" : "saved"
                    guard try scalar("SELECT count(*) FROM \(file).home_pins WHERE position=?",[String(position)]) == 0
                    else { throw CocoaError(.fileWriteFileExists) }
                }
                try write("INSERT INTO \(table)(position,target) VALUES(?,?)",[String(position),item.id.uuidString])
                if let focus = item.shortcut, try !marks(target,id:focus.mark.id).isEmpty { try link(target,focus) }
            } else {
                let key = [String(position),item.id.uuidString]
                if change == .promote {
                    try write("UPDATE \(table) SET position=? WHERE position=? AND target=?",[String(try nextPinPosition())]+key)
                } else {
                    guard try selection(target).focus?.mark.id == item.shortcut?.mark.id else { throw CocoaError(.fileWriteFileExists) }
                    try clearFocus(target)
                    try write("DELETE FROM \(table) WHERE position=? AND target=?",key)
                }
                guard sqlite3_changes(db) == 1 else { throw CocoaError(.fileNoSuchFile) }
            }
        }
    }

    func setPin(_ id: UUID, recording: Bool, pinned: Bool, protecting active: UUID?) throws {
        try mutateArchiveItem(id,recording:recording,protecting:active,orderingPins:true) {
            if pinned { try addPin(id,recording:recording) }
            else { try removePin(id,recording:recording) }
        }
    }

    private func mutateArchiveItem(_ id: UUID, recording: Bool, protecting active: UUID?,
                                   orderingPins: Bool = false, _ change: () throws -> Void) throws {
        guard !recording || id != active else { throw CocoaError(.fileWriteNoPermission) }
        // Pin positions span both files. A recording mark needs only the recording archive.
        if orderingPins || !recording { try attachHistory() }
        let source = recording ? "recordings" : "saved.files"
        try run("BEGIN IMMEDIATE")
        do {
            guard try scalar("SELECT count(*) FROM \(source) WHERE id=?",[id.uuidString]) == 1
            else { throw CocoaError(.fileNoSuchFile) }
            try change()
            try run("COMMIT")
        } catch {
            if sqlite3_get_autocommit(db) == 0 { try run("ROLLBACK") }
            throw error
        }
    }

    struct PinnedPage {
        let items: [Item]
        let total, index: Int
        var pages: Int { total == 0 ? 0 : max(1,total/2) }
    }

    /// Limit before looking up headers. Only the visible items need thumbnails.
    func pins(page: Int, excluding active: UUID?, anchor: Item? = nil, neighbours: Int = 2) throws -> PinnedPage {
        try attachHistory()
        var sources = [String](), args = [String]()
        if try hasPins(true) {
            sources.append("SELECT position,target,1 FROM main.home_pins WHERE target<>?")
            args.append(active?.uuidString ?? "")
        }
        if try hasPins(false) { sources.append("SELECT position,target,0 FROM saved.home_pins") }
        guard !sources.isEmpty else { return .init(items:[],total:0,index:0) }
        let sql = sources.joined(separator:" UNION ALL ")
        let count = try scalar("SELECT count(*) FROM ("+sql+")",args)
        guard count > 0 else { return .init(items:[],total:0,index:0) }
        var current = page
        if let anchor, try pinned(anchor.id,recording:anchor.saved == nil) {
            let file = anchor.saved == nil ? "main" : "saved"
            let position = try scalar("SELECT position FROM \(file).home_pins WHERE target=?",[anchor.id.uuidString])
            let ahead = try scalar("SELECT count(*) FROM ("+sql+") WHERE position>\(position)",args)
            current = max(0,ahead-1)/2
        }
        let index = max(0,min(current,count/2-1))
        let ordered = sql+" ORDER BY position DESC"
        var items = try pinHeaders(ordered+" LIMIT 1",args)
        items += try pinHeaders(ordered+" LIMIT \(neighbours) OFFSET \(1+index*2)",args)
        if count>1 && items.contains(where:{ $0.saved?.request == true }) {
            try distinguishSnapshots(&items)
        }
        return .init(items:items,total:count,index:index)
    }

    /// Compare the visible start second and report count even when the copies are on different pages.
    private func distinguishSnapshots(_ items: inout [Item]) throws {
        let rows = try statement("""
            SELECT f.started/1000,f.entries,f.stored FROM saved.home_pins p CROSS JOIN saved.files f
            WHERE f.id=p.target AND f.section=\(InspectorSavedHistory.Section.requests.rawValue)
            """)
        defer { sqlite3_finalize(rows) }
        while true {
            let rc = sqlite3_step(rows)
            if rc == SQLITE_DONE { return }
            guard rc == SQLITE_ROW else { throw failure(rc) }
            let started = sqlite3_column_int64(rows,0), count = Int(sqlite3_column_int64(rows,1))
            let stored = sqlite3_column_int64(rows,2)
            for i in items.indices where items[i].saved?.request == true && items[i].started/1000 == started
                && items[i].entries == count && items[i].updated != stored {
                items[i].showSavedTime = true
                if items[i].updated/1000 == stored/1000 { items[i].showMilliseconds = true }
            }
        }
    }

    func pinPreviews(_ page: PinnedPage) throws -> [UUID:InspectorRecordingPreview] {
        var marks = [UUID:InspectorRecordingPreview]()
        for item in page.items where item.saved == nil { marks[item.id] = try cachedPreview(item) }
        return marks
    }

    private func pinHeaders(_ sql: String, _ args: [String]) throws -> [Item] {
        let query = try statement(sql,args)
        defer { sqlite3_finalize(query) }
        var items = [Item]()
        while true {
            let rc = sqlite3_step(query)
            if rc == SQLITE_DONE { return items }
            guard rc == SQLITE_ROW else { throw failure(rc) }
            let recording = sqlite3_column_int(query,2) != 0
            let target = String(cString:sqlite3_column_text(query,1))
            let lookup = recording ? "SELECT id,started,updated,active,name,state,entries,NULL FROM recordings WHERE id=?"
                : "SELECT id,started,stored,0,name,NULL,entries,summary FROM saved.files WHERE id=?"
            let row = try statement(lookup,[target])
            defer { sqlite3_finalize(row) }
            let found = sqlite3_step(row)
            guard found != SQLITE_DONE else { throw CocoaError(.fileNoSuchFile) }
            guard found == SQLITE_ROW else { throw failure(found) }
            var item = try recording ? header(row) : savedHeader(row)
            item.pinned = true
            item.pinPosition = Int(sqlite3_column_int64(query,0))
            item.shortcut = try pinFocus(.init(id:item.id,recording:recording))
            items.append(item)
        }
    }
}

extension InspectorRecordingArchive {
    private func hasMarks(_ file: String) throws -> Bool {
        try scalar("SELECT count(*) FROM \(file).sqlite_master WHERE type='table' AND name='review_marks'") > 0
    }

    private func clearMarks(_ target: InspectorReviewMark.Target) throws {
        let file = target.recording ? "main" : "saved"
        if try hasMarks(file) {
            try write("DELETE FROM \(file).review_marks WHERE target=?",[target.id.uuidString])
        }
    }

    private func hasTrialColumn(_ file: String) throws -> Bool {
        let q = try statement("PRAGMA \(file).table_info(review_marks)")
        defer { sqlite3_finalize(q) }
        while true {
            let status = sqlite3_step(q)
            if status == SQLITE_DONE { return false }
            guard status == SQLITE_ROW else { throw failure(status) }
            if String(cString:sqlite3_column_text(q,1)) == "trial" { return true }
        }
    }

    func marks(_ target: InspectorReviewMark.Target, id: UUID? = nil) throws -> [InspectorReviewMark] {
        if !target.recording { try attachHistory() }
        let file = target.recording ? "main" : "saved"
        guard try hasMarks(file) else { return [] }
        let payload = try hasTrialColumn(file) ? "trial" : "NULL"
        let q = try statement("""
            SELECT id,reading,first,last,start_id,end_id,frame,name,\(payload) FROM \(file).review_marks
            WHERE target=?
            """+(id == nil ? " ORDER BY first,last,rowid" : " AND id=?"),
            id.map { [target.id.uuidString,$0.uuidString] } ?? [target.id.uuidString])
        defer { sqlite3_finalize(q) }
        var result = [InspectorReviewMark]()
        while true {
            let status = sqlite3_step(q)
            if status == SQLITE_DONE {
                return target.recording ? result.sorted { $0.directoryPosition < $1.directoryPosition } : result
            }
            guard status == SQLITE_ROW else { throw failure(status) }
            func text(_ i: Int32) -> String { String(cString:sqlite3_column_text(q,i)) }
            let key = text(1).split(separator:"/",maxSplits:1,omittingEmptySubsequences:false)
            let period = key.count == 2 ? InspectorPeriodKey(key:String(key[1])) : nil
            guard let id = UUID(uuidString:text(0)), let raw = key.first,
                  let kind = raw.split(separator:"@",maxSplits:1).first,
                  let reading = InspectorReviewMark.Reading(rawValue:String(kind)),
                  key.count == 1 ? reading != .period : (target.recording && period != nil) else {
                throw CocoaError(.fileReadCorruptFile)
            }
            let frame = sqlite3_column_int64(q,6)
            let trial = try sqlite3_column_type(q,8) == SQLITE_NULL ? nil :
                JSONDecoder().decode(InspectorTrial.self,from:Data(text(8).utf8))
            if let trial { _ = try trial.rules.policy() }
            let item = InspectorReviewMark(id:id,reading:reading,first:Int(sqlite3_column_int64(q,2)),last:Int(sqlite3_column_int64(q,3)),
                                           startID:text(4),endID:text(5),frame:frame == -1 ? nil : frame,name:text(7),period:period,trial:trial)
            guard item.readingKey == text(1), (reading == .rules || reading == .line) == (trial != nil) else {
                throw CocoaError(.fileReadCorruptFile)
            }
            result.append(item)
        }
    }

    /// A matching reading is unique within its owner. Compare the previous name so a
    /// stale editor cannot replace a later edit, recreate a deletion, or remove another mark.
    func editMark(_ target: InspectorReviewMark.Target, _ mark: InspectorReviewMark,
                  replacing previous: InspectorReviewMark?, name: String?, protecting active: UUID?) throws {
        let file = target.recording ? "main" : "saved"
        let table = file+".review_marks"
        try mutateArchiveItem(target.id,recording:target.recording,protecting:active) {
            let title = name?.trimmingCharacters(in:.whitespacesAndNewlines)
            if let previous {
                guard mark.matches(previous), try hasMarks(file) else { throw CocoaError(.fileNoSuchFile) }
                let args = [target.id.uuidString,previous.id.uuidString,previous.name]
                let predicate = " WHERE target=? AND id=? AND name=?"
                if let title { try write("UPDATE \(table) SET name=?"+predicate,[title]+args) }
                else {
                    try clearFocus(target,mark:previous.id)
                    try write("DELETE FROM \(table)"+predicate,args)
                }
                guard sqlite3_changes(db) == 1 else { throw CocoaError(.fileNoSuchFile) }
                return
            }
            guard let title else { throw CocoaError(.fileNoSuchFile) }
            try insertMark(target,mark,name:title)
        }
    }

    /// Share the caller's transaction with a newly archived request.
    private func insertMark(_ target: InspectorReviewMark.Target,_ mark: InspectorReviewMark,name: String) throws {
        guard target.recording || mark.period == nil else { throw CocoaError(.fileWriteUnknown) }
        let table = (target.recording ? "main" : "saved")+".review_marks"
        let title = name.trimmingCharacters(in:.whitespacesAndNewlines)
        try run("""
            CREATE TABLE IF NOT EXISTS \(table)(
            target TEXT NOT NULL,id TEXT PRIMARY KEY,reading TEXT NOT NULL,first INTEGER NOT NULL,last INTEGER NOT NULL,
            start_id TEXT NOT NULL,end_id TEXT NOT NULL,frame INTEGER NOT NULL,name TEXT NOT NULL,
            UNIQUE(target,first,last,reading,frame))
            """)
        var fields = "target,id,reading,first,last,start_id,end_id,frame,name"
        var args = [target.id.uuidString,mark.id.uuidString,mark.readingKey,String(mark.first),
                    String(mark.last),mark.startID,mark.endID,String(mark.frame ?? -1),title]
        if let trial = mark.trial {
            if try !hasTrialColumn(target.recording ? "main" : "saved") {
                try run("ALTER TABLE \(table) ADD COLUMN trial TEXT")
            }
            fields += ",trial"
            args.append(String(decoding:try JSONEncoder().encode(trial),as:UTF8.self))
        }
        let values = Array(repeating:"?",count:args.count).joined(separator:",")
        try write("INSERT INTO \(table)(\(fields)) VALUES(\(values))",args)
    }
}
