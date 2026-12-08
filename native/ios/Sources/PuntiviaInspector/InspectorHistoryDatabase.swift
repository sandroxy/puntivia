import Foundation
import SQLite3

struct InspectorHistoryRecord: Codable, Identifiable {
    let id: String
    let receivedAtMs: Int64
    let outcome: String
    let fields: [String: String]
    let arguments: [String: String]
    let actual: [String: String]
    var category: String {
        if outcome == "fixAccepted" { return "accepted" }
        return ["coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder"].contains(outcome)
            ? "discarded" : "error"
    }
}

/// A connection belongs to one worker queue. Quotas apply to payload bytes, independently of SQLite page overhead.
final class InspectorHistoryDatabase {
    struct Limits {
        var count = 10000
        var bytes = 32 * 1024 * 1024
        var ageMs: Int64 = 7 * 24 * 60 * 60 * 1000
    }
    struct Page {
        let records: [InspectorHistoryRecord]
        let counts: [String: Int]
        let bytes: Int
        var total: Int { counts.values.reduce(0, +) }
    }
    struct Failure: Error { let code: Int32; let message: String }
    private var connection: OpaquePointer?
    private var counts = [String: Int]()
    private var retainedCount = 0
    private var retainedBytes = 0
    private var oldest = Int64.max
    private let limits: Limits
    private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
    init(url: URL?, limits: Limits = Limits()) throws {
        precondition(limits.count > 0 && limits.bytes > 0 && limits.ageMs > 0)
        self.limits = limits
        if let url {
            try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            var parent = url.deletingLastPathComponent()
            var values = URLResourceValues(); values.isExcludedFromBackup = true
            try parent.setResourceValues(values)
        }
        let code = sqlite3_open_v2(url?.path ?? ":memory:", &connection, SQLITE_OPEN_CREATE | SQLITE_OPEN_READWRITE, nil)
        guard code == SQLITE_OK else { let error = failure(code); sqlite3_close(connection); connection = nil; throw error }
        do {
            try execute("PRAGMA auto_vacuum=INCREMENTAL")
            sqlite3_busy_timeout(connection, 3000)
            try execute("PRAGMA max_page_count=\(96 * 1024 * 1024 / (try scalar("PRAGMA page_size")))")
            try execute("PRAGMA journal_mode=DELETE")
            try execute("CREATE TABLE IF NOT EXISTS observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)")
            try execute("CREATE INDEX IF NOT EXISTS observation_order ON observations(received DESC, id DESC)")
            try execute("CREATE INDEX IF NOT EXISTS observation_category_order ON observations(category, received DESC, id DESC)")
            let columns = try statement("PRAGMA table_info(observations)")
            var hasTask = false
            while sqlite3_step(columns) == SQLITE_ROW { if String(cString: sqlite3_column_text(columns, 1)) == "task" { hasTask = true } }
            sqlite3_finalize(columns)
            if !hasTask { try execute("ALTER TABLE observations ADD COLUMN task TEXT") }
            try execute("CREATE INDEX IF NOT EXISTS observation_task_order ON observations(task, received DESC, id DESC)")
            let summary = try statement("SELECT category, COUNT(*), SUM(bytes), MIN(received) FROM observations GROUP BY category")
            defer { sqlite3_finalize(summary) }
            var code = sqlite3_step(summary)
            while code == SQLITE_ROW {
                let count = Int(sqlite3_column_int64(summary, 1))
                counts[String(cString: sqlite3_column_text(summary, 0))] = count
                retainedCount += count; retainedBytes += Int(sqlite3_column_int64(summary, 2))
                oldest = min(oldest, sqlite3_column_int64(summary, 3))
                code = sqlite3_step(summary)
            }
            guard code == SQLITE_DONE else { throw failure(code) }
        } catch { sqlite3_close(connection); connection = nil; throw error }
    }
    deinit { sqlite3_close(connection) }
    private func failure(_ code: Int32) -> Failure {
        Failure(code: code, message: connection.map { String(cString: sqlite3_errmsg($0)) } ?? "Unable to open history")
    }
    private func statement(_ sql: String) throws -> OpaquePointer {
        var value: OpaquePointer?
        let code = sqlite3_prepare_v2(connection, sql, -1, &value, nil)
        guard code == SQLITE_OK, let value else { throw failure(code) }
        return value
    }
    private func execute(_ sql: String) throws {
        let code = sqlite3_exec(connection, sql, nil, nil, nil)
        guard code == SQLITE_OK else { throw failure(code) }
    }
    private func scalar(_ sql: String) throws -> Int {
        let query = try statement(sql); defer { sqlite3_finalize(query) }
        let code = sqlite3_step(query)
        guard code == SQLITE_ROW else { throw failure(code) }
        return Int(sqlite3_column_int64(query, 0))
    }
    private func transaction(_ work: () throws -> Void) throws {
        let before = (counts, retainedCount, retainedBytes, oldest)
        try execute("BEGIN IMMEDIATE")
        do { try work(); try execute("COMMIT") }
        catch {
            (counts, retainedCount, retainedBytes, oldest) = before
            try execute("ROLLBACK")
            throw error
        }
    }
    private func needsPruning(now: Int64) -> Bool {
        retainedCount > limits.count || retainedBytes > limits.bytes || oldest < now - limits.ageMs
    }
    /// Read only the expired/over-quota prefix; the worker never scans retained payloads to total them.
    private func prune(now: Int64) throws {
        guard needsPruning(now: now) else { return }
        let query = try statement("SELECT id, category, bytes, received FROM observations ORDER BY received, id")
        var removed = [String]()
        oldest = Int64.max
        var code = sqlite3_step(query)
        while code == SQLITE_ROW {
            let time = sqlite3_column_int64(query, 3)
            if retainedCount <= limits.count && retainedBytes <= limits.bytes && time >= now - limits.ageMs {
                oldest = time; break
            }
            removed.append(String(cString: sqlite3_column_text(query, 0)))
            let category = String(cString: sqlite3_column_text(query, 1))
            let count = counts[category, default: 0] - 1
            if count == 0 { counts.removeValue(forKey: category) } else { counts[category] = count }
            retainedCount -= 1; retainedBytes -= Int(sqlite3_column_int64(query, 2))
            code = sqlite3_step(query)
        }
        sqlite3_finalize(query)
        guard code == SQLITE_ROW || code == SQLITE_DONE else { throw failure(code) }
        let delete = try statement("DELETE FROM observations WHERE id = ?")
        defer { sqlite3_finalize(delete) }
        for id in removed {
            sqlite3_reset(delete); sqlite3_bind_text(delete, 1, id, -1, transient)
            let code = sqlite3_step(delete)
            guard code == SQLITE_DONE else { throw failure(code) }
        }
    }
    func append(_ record: InspectorHistoryRecord, now: Int64) throws { try append([record], now: now) }
    func append(_ records: [InspectorHistoryRecord], now: Int64) throws {
        try transaction {
            try prune(now: now)
            let insert = try statement("INSERT OR IGNORE INTO observations (id, received, category, bytes, payload, task) VALUES (?, ?, ?, ?, ?, ?)")
            defer { sqlite3_finalize(insert) }
            let encoder = JSONEncoder()
            for record in records where record.receivedAtMs >= now - limits.ageMs {
                let payload = try encoder.encode(record)
                guard payload.count <= limits.bytes else { throw Failure(code: SQLITE_TOOBIG, message: "Observation exceeds the history quota") }
                sqlite3_reset(insert)
                sqlite3_bind_text(insert, 1, record.id, -1, transient)
                sqlite3_bind_int64(insert, 2, record.receivedAtMs)
                sqlite3_bind_text(insert, 3, record.category, -1, transient)
                sqlite3_bind_int64(insert, 4, Int64(payload.count))
                sqlite3_bind_text(insert, 5, String(decoding: payload, as: UTF8.self), -1, transient)
                if let task = record.fields["backgroundTaskID"] { sqlite3_bind_text(insert, 6, task, -1, transient) }
                else { sqlite3_bind_null(insert, 6) }
                let code = sqlite3_step(insert)
                guard code == SQLITE_DONE else { throw failure(code) }
                guard sqlite3_changes(connection) > 0 else { continue }
                counts[record.category, default: 0] += 1
                retainedCount += 1; retainedBytes += payload.count; oldest = min(oldest, record.receivedAtMs)
                try prune(now: now)
            }
        }
    }
    func read(category: String?, limit: Int, offset: Int = 0, now: Int64, task: String? = nil) throws -> Page {
        if needsPruning(now: now) { try transaction { try prune(now: now) } }
        var clauses = [String](), bindings = [String]()
        if let category { clauses.append("category = ?"); bindings.append(category) }
        if let task { clauses.append("task = ?"); bindings.append(task) }
        let predicate = clauses.isEmpty ? "" : "WHERE " + clauses.joined(separator: " AND ")
        let query = try statement("SELECT payload FROM observations \(predicate) ORDER BY received DESC, id DESC LIMIT ? OFFSET \(max(0, offset))")
        defer { sqlite3_finalize(query) }
        for (index, value) in bindings.enumerated() { sqlite3_bind_text(query, Int32(index + 1), value, -1, transient) }
        sqlite3_bind_int(query, Int32(bindings.count + 1), Int32(min(max(1, limit), limits.count)))
        var selectedCounts = counts, selectedBytes = retainedBytes
        if let task {
            selectedCounts = [:]; selectedBytes = 0
            let totals = try statement("SELECT category, COUNT(*), SUM(bytes) FROM observations WHERE task = ? GROUP BY category")
            defer { sqlite3_finalize(totals) }
            sqlite3_bind_text(totals, 1, task, -1, transient)
            var code = sqlite3_step(totals)
            while code == SQLITE_ROW {
                selectedCounts[String(cString: sqlite3_column_text(totals, 0))] = Int(sqlite3_column_int64(totals, 1))
                selectedBytes += Int(sqlite3_column_int64(totals, 2)); code = sqlite3_step(totals)
            }
            guard code == SQLITE_DONE else { throw failure(code) }
        }
        var records = [InspectorHistoryRecord]()
        var code = sqlite3_step(query)
        while code == SQLITE_ROW {
            let text = String(cString: sqlite3_column_text(query, 0))
            records.append(try JSONDecoder().decode(InspectorHistoryRecord.self, from: Data(text.utf8)))
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
        return Page(records: records, counts: selectedCounts, bytes: selectedBytes)
    }
    func clear() throws {
        try execute("DELETE FROM observations")
        counts.removeAll(); retainedCount = 0; retainedBytes = 0; oldest = .max
        try execute("PRAGMA incremental_vacuum")
    }
}
