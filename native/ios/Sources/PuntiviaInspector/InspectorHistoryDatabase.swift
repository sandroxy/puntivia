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
        var count = 2000
        var bytes = 4 * 1024 * 1024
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
            try execute("PRAGMA max_page_count=\(8 * 1024 * 1024 / (try scalar("PRAGMA page_size")))")
            try execute("PRAGMA journal_mode=DELETE")
            try execute("CREATE TABLE IF NOT EXISTS observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)")
            try execute("CREATE INDEX IF NOT EXISTS observation_time ON observations(received DESC, id)")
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
    private func prune(now: Int64) throws {
        try execute("DELETE FROM observations WHERE received < \(now - limits.ageMs)")
        try execute("DELETE FROM observations WHERE id IN (SELECT id FROM observations ORDER BY received DESC, id DESC LIMIT -1 OFFSET \(limits.count))")
    }
    func append(_ record: InspectorHistoryRecord, now: Int64) throws {
        guard record.receivedAtMs >= now - limits.ageMs else { try prune(now: now); return }
        let payload = try JSONEncoder().encode(record)
        guard payload.count <= limits.bytes else { throw Failure(code: SQLITE_TOOBIG, message: "Observation exceeds the history quota") }
        try execute("BEGIN IMMEDIATE")
        do {
            try prune(now: now)
            let existing = try statement("SELECT 1 FROM observations WHERE id = ?")
            sqlite3_bind_text(existing, 1, record.id, -1, transient)
            let found = sqlite3_step(existing)
            sqlite3_finalize(existing)
            guard found == SQLITE_ROW || found == SQLITE_DONE else { throw failure(found) }
            let duplicate = found == SQLITE_ROW
            if !duplicate {
                let insert = try statement("INSERT INTO observations VALUES (?, ?, ?, ?, ?)")
                defer { sqlite3_finalize(insert) }
                sqlite3_bind_text(insert, 1, record.id, -1, transient)
                sqlite3_bind_int64(insert, 2, record.receivedAtMs)
                sqlite3_bind_text(insert, 3, record.category, -1, transient)
                sqlite3_bind_int64(insert, 4, Int64(payload.count))
                sqlite3_bind_text(insert, 5, String(decoding: payload, as: UTF8.self), -1, transient)
                let code = sqlite3_step(insert)
                guard code == SQLITE_DONE else { throw failure(code) }
            }
            try prune(now: now)
            while try scalar("SELECT COALESCE(SUM(bytes),0) FROM observations") > limits.bytes {
                try execute("DELETE FROM observations WHERE id = (SELECT id FROM observations ORDER BY received, id LIMIT 1)")
            }
            try execute("COMMIT")
        } catch { try? execute("ROLLBACK"); throw error }
    }
    func read(category: String?, limit: Int, offset: Int = 0, now: Int64) throws -> Page {
        try prune(now: now)
        var counts = [String: Int]()
        let summary = try statement("SELECT category, COUNT(*) FROM observations GROUP BY category")
        defer { sqlite3_finalize(summary) }
        var summaryCode = sqlite3_step(summary)
        while summaryCode == SQLITE_ROW {
            counts[String(cString: sqlite3_column_text(summary, 0))] = Int(sqlite3_column_int64(summary, 1))
            summaryCode = sqlite3_step(summary)
        }
        guard summaryCode == SQLITE_DONE else { throw failure(summaryCode) }
        let query = try statement("SELECT payload FROM observations \(category == nil ? "" : "WHERE category = ?") ORDER BY received DESC, id DESC LIMIT ? OFFSET \(max(0, offset))")
        defer { sqlite3_finalize(query) }
        if let category { sqlite3_bind_text(query, 1, category, -1, transient) }
        sqlite3_bind_int(query, category == nil ? 1 : 2, Int32(min(max(1, limit), limits.count)))
        var records = [InspectorHistoryRecord]()
        var code = sqlite3_step(query)
        while code == SQLITE_ROW {
            let text = String(cString: sqlite3_column_text(query, 0))
            records.append(try JSONDecoder().decode(InspectorHistoryRecord.self, from: Data(text.utf8)))
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
        return Page(records: records, counts: counts, bytes: try scalar("SELECT COALESCE(SUM(bytes),0) FROM observations"))
    }
    func clear() throws { try execute("DELETE FROM observations"); try execute("PRAGMA incremental_vacuum") }
}
