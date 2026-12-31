import Foundation
import SQLite3

struct InspectorHistoryRecord: Codable, Identifiable, Equatable {
    let id: String
    let receivedAtMs: Int64
    let outcome: String
    let fields: [String: String]
    let arguments: [String: String]
    let actual: [String: String]
    var isRequest: Bool { fields["recordKind"] == "request" }
    var category: String {
        if isRequest { return outcome }
        return Self.observationCategory(outcome)
    }
    static func observationCategory(_ outcome: String) -> String {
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
        var ceiling: Int64 = 0, earliest: Int64 = 0, latest: Int64 = 0
        var newer = 0
        var reading: InspectorRequestReading?
        var distribution: ObservationDistribution?
        var selectionExpired=false
        var retentionRevision:Int64=0
        var journalRevision = 0
        var total: Int { counts.values.reduce(0, +) }
    }
    struct Failure: Error { let code: Int32; let message: String }
    private var connection: OpaquePointer?
    // The worker owns one bounded aggregate, independent of the visible list page.
    private var overview:(scope:ObservationScope,distribution:ObservationDistribution)?
    private var observationSequence:Int64=0
    private var retentionRevision:Int64=0
    private func invalidateOverview() {overview=nil;retentionRevision+=1}
    private var counts = [String: Int]()
    private var journalRevision = 0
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
            if try scalar("PRAGMA user_version") < 1 {
                try transaction {
                    try indexHistoryFields()
                    try execute("PRAGMA user_version=1")
                }
            }
            try execute("CREATE INDEX IF NOT EXISTS observation_source_order ON observations(source,received DESC,id DESC)")
            try execute("CREATE TABLE IF NOT EXISTS observation_requests(observation TEXT NOT NULL,request TEXT NOT NULL,PRIMARY KEY(observation,request))")
            try execute("CREATE INDEX IF NOT EXISTS observation_request_scope ON observation_requests(request,observation)")
            try execute("CREATE TABLE IF NOT EXISTS requests(id TEXT PRIMARY KEY,received INTEGER NOT NULL,category TEXT NOT NULL,bytes INTEGER NOT NULL,payload TEXT NOT NULL)")
            try execute("CREATE INDEX IF NOT EXISTS request_order ON requests(received DESC,id DESC)")
            try execute("CREATE TABLE IF NOT EXISTS request_events(id TEXT PRIMARY KEY,attempt TEXT NOT NULL,received INTEGER NOT NULL,payload TEXT NOT NULL,bytes INTEGER NOT NULL)")
            try execute("CREATE INDEX IF NOT EXISTS request_event_attempt ON request_events(attempt,received)")
            observationSequence=Int64(try scalar("SELECT COALESCE(MAX(rowid),0) FROM observations"))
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
        let before = (counts, retainedCount, retainedBytes, oldest, retentionRevision)
        try execute("BEGIN IMMEDIATE")
        do { try work(); try execute("COMMIT") }
        catch {
            (counts, retainedCount, retainedBytes, oldest, retentionRevision) = before
            try execute("ROLLBACK")
            throw error
        }
    }
    /// Atomically recover old or partially indexed databases without changing saved payloads.
    private func indexHistoryFields() throws {
        let columns = try statement("PRAGMA table_info(observations)")
        var names = Set<String>()
        while sqlite3_step(columns) == SQLITE_ROW { names.insert(String(cString: sqlite3_column_text(columns, 1))) }
        sqlite3_finalize(columns)
        for name in ["source", "outcome"] where !names.contains(name) {
            try execute("ALTER TABLE observations ADD COLUMN \(name) TEXT")
        }
        let rows = try statement("SELECT id,payload FROM observations")
        defer { sqlite3_finalize(rows) }
        var code = sqlite3_step(rows)
        while code == SQLITE_ROW {
            let id = String(cString: sqlite3_column_text(rows, 0))
            let payload = Data(String(cString: sqlite3_column_text(rows, 1)).utf8)
            let record = try JSONDecoder().decode(InspectorHistoryRecord.self, from: payload)
            try bound("UPDATE observations SET source=?,outcome=? WHERE id=?", [record.fields["source"]?.lowercased(), record.outcome, id])
            code = sqlite3_step(rows)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
    }
    private func bound(_ sql: String, _ values: [String?]) throws {
        let query = try statement(sql); defer { sqlite3_finalize(query) }
        for (index,value) in values.enumerated() {
            if let value { sqlite3_bind_text(query,Int32(index+1),value,-1,transient) }
            else { sqlite3_bind_null(query,Int32(index+1)) }
        }
        let code = sqlite3_step(query); guard code == SQLITE_DONE else { throw failure(code) }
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
        if !removed.isEmpty {invalidateOverview()}
        let delete = try statement("DELETE FROM observations WHERE id = ?")
        defer { sqlite3_finalize(delete) }
        for id in removed {
            sqlite3_reset(delete); sqlite3_bind_text(delete, 1, id, -1, transient)
            let code = sqlite3_step(delete)
            guard code == SQLITE_DONE else { throw failure(code) }
            try bound("DELETE FROM observation_requests WHERE observation=?",[id])
        }
    }
    func append(_ record: InspectorHistoryRecord, now: Int64) throws { try append([record], now: now) }
    func append(_ records: [InspectorHistoryRecord], now: Int64) throws {
        try transaction {
            try prune(now: now)
            let insert = try statement("""
                INSERT OR IGNORE INTO observations (id, received, category, bytes, payload, task, source, outcome, rowid)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, MAX(?,(SELECT COALESCE(MAX(rowid),0) FROM observations))+1)
                """)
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
                if let source = record.fields["source"]?.lowercased() { sqlite3_bind_text(insert,7,source,-1,transient) } else { sqlite3_bind_null(insert,7) }
                sqlite3_bind_text(insert,8,record.outcome,-1,transient)
                // Prevent reuse after the last retained observation expires during this presentation.
                sqlite3_bind_int64(insert, 9, observationSequence)
                let code = sqlite3_step(insert)
                guard code == SQLITE_DONE else { throw failure(code) }
                guard sqlite3_changes(connection) > 0 else { continue }
                observationSequence = sqlite3_last_insert_rowid(connection)
                for request in record.fields["requestIDs"]?.split(separator: "\n") ?? [] {
                    try bound("INSERT OR IGNORE INTO observation_requests(observation,request) VALUES(?,?)",[record.id,String(request)])
                }
                counts[record.category, default: 0] += 1
                retainedCount += 1; retainedBytes += payload.count; oldest = min(oldest, record.receivedAtMs)
                try prune(now: now)
            }
        }
    }
    // Overview, request evidence and drill-down must agree even for unknown sources and sub-second intervals.
    private func conditions(_ filter: InspectorHistoryFilter, includeSelection: Bool) -> ([String],[String]) {
        var clauses = [String](), bindings = [String]()
        if let task = filter.task, !filter.requests { clauses.append("task=?"); bindings.append(task) }
        if let source = filter.source, !filter.requests { clauses.append("source=?"); bindings.append(source) }
        if let request = filter.request, !filter.requests { clauses.append("id IN (SELECT observation FROM observation_requests WHERE request=?)"); bindings.append(request) }
        if let from = filter.from { clauses.append("received>=?"); bindings.append(String(from)) }
        if let until = filter.until { clauses.append("received<?"); bindings.append(String(until)) }

        guard includeSelection else { return (clauses,bindings) }
        if let focus = filter.focus, !filter.requests {
            switch focus {
            case .source(let key):
                if key.isEmpty { clauses.append("(source IS NULL OR source='')") }
                else { clauses.append("source=?"); bindings.append(key) }
            case .interval(let from, let until):
                clauses.append("received>=? AND received<?")
                bindings += [String(from),String(until)]
            }
        }
        if let outcome = filter.outcome, !filter.requests { clauses.append("outcome=?"); bindings.append(outcome) }
        return (clauses,bindings)
    }

    func read(category: String?, limit: Int, offset: Int = 0, now: Int64, task: String? = nil) throws -> Page {
        try read(filter: InspectorHistoryFilter(category: category, task: task), limit: limit, offset: offset, now: now)
    }
    func read(filter: InspectorHistoryFilter, limit: Int = 50, offset: Int = 0, now: Int64, metadataOnly: Bool = false,
              requestOffset: Int? = nil, previous: InspectorRequestReading? = nil) throws -> Page {
        if needsPruning(now: now) { try transaction { try prune(now: now) } }
        if filter.requests || (requestOffset != nil && !metadataOnly) { try expireJournal("requests", now: now) }
        let table = filter.requests ? "requests" : "observations"
        let ceiling = try filter.ceiling ?? Int64(scalar("SELECT COALESCE(MAX(rowid),0) FROM \(table)"))
        var (clauses,bindings) = conditions(filter, includeSelection: false)
        func query(_ sql: String) throws -> OpaquePointer {
            let q = try statement(sql)
            for (index,value) in bindings.enumerated() { sqlite3_bind_text(q,Int32(index+1),value,-1,transient) }
            return q
        }
        var distribution: ObservationDistribution?
        var selectionExpired=false
        if !metadataOnly && !filter.requests && filter.task == nil && filter.request == nil {
            let scope=ObservationScope(filter,ceiling:ceiling)
            if overview?.scope != scope {
                let predicate = clauses.isEmpty ? "1" : clauses.joined(separator: " AND ")
                let rows = try query("SELECT received,category,outcome,source FROM observations WHERE " + predicate + " AND rowid<=\(ceiling) ORDER BY received")
                defer { sqlite3_finalize(rows) }
                var graph = ObservationDistribution()
                var state = sqlite3_step(rows)
                while state == SQLITE_ROW {
                    func value(_ i: Int32) -> String { sqlite3_column_text(rows,i).map { String(cString:$0) } ?? "" }
                    try graph.add(sqlite3_column_int64(rows,0),value(1),value(2),value(3))
                    state = sqlite3_step(rows)
                }
                guard state == SQLITE_DONE else { throw failure(state) }
                graph.finish(zone:scope.zone)
                overview=(scope,graph)
            }
            distribution=overview?.distribution.selecting(filter.focus)
            selectionExpired=distribution==nil && filter.focus != nil
        }
        (clauses,bindings) = conditions(filter, includeSelection: true)
        let scope = clauses.isEmpty ? "1" : clauses.joined(separator: " AND ")
        let summary = try query("SELECT category,COUNT(*),SUM(bytes),MIN(received),MAX(received) FROM \(table) WHERE \(scope) AND rowid<=\(ceiling) GROUP BY category")
        var counts = [String:Int](), bytes = 0, earliest: Int64 = 0, latest: Int64 = 0
        var code = sqlite3_step(summary)
        while code == SQLITE_ROW {
            counts[String(cString: sqlite3_column_text(summary,0))] = Int(sqlite3_column_int64(summary,1))
            bytes += Int(sqlite3_column_int64(summary,2)); let first = sqlite3_column_int64(summary,3)
            earliest = earliest == 0 ? first : min(earliest,first); latest = max(latest,sqlite3_column_int64(summary,4)); code = sqlite3_step(summary)
        }
        sqlite3_finalize(summary); guard code == SQLITE_DONE else { throw failure(code) }
        if let category = filter.category { clauses.append("category=?"); bindings.append(category) }
        let predicate = clauses.isEmpty ? "1" : clauses.joined(separator: " AND ")
        let newerQuery = try query("SELECT COUNT(*) FROM \(table) WHERE \(predicate) AND rowid>\(ceiling)")
        code = sqlite3_step(newerQuery); let newer = Int(sqlite3_column_int64(newerQuery,0)); sqlite3_finalize(newerQuery)
        guard code == SQLITE_ROW else { throw failure(code) }
        var records = [InspectorHistoryRecord]()
        if !metadataOnly {
            let rows = try query("SELECT payload FROM \(table) WHERE \(predicate) AND rowid<=\(ceiling) ORDER BY received DESC,id DESC LIMIT \(min(50,max(1,limit))) OFFSET \(max(0,offset))")
            defer { sqlite3_finalize(rows) }; code = sqlite3_step(rows)
            while code == SQLITE_ROW {
                records.append(try JSONDecoder().decode(InspectorHistoryRecord.self,from: Data(String(cString: sqlite3_column_text(rows,0)).utf8)))
                code = sqlite3_step(rows)
            }
            guard code == SQLITE_DONE else { throw failure(code) }
        }
        var reading: InspectorRequestReading?
        if let requestOffset, !metadataOnly {
            var latestReport = records.first
            if offset > 0 {
                let q = try query("SELECT payload FROM observations WHERE \(predicate) AND rowid<=\(ceiling) ORDER BY received DESC,id DESC LIMIT 1")
                defer { sqlite3_finalize(q) }
                code = sqlite3_step(q)
                if code == SQLITE_ROW {
                    latestReport = try JSONDecoder().decode(InspectorHistoryRecord.self,from: Data(String(cString: sqlite3_column_text(q,0)).utf8))
                } else if code != SQLITE_DONE { throw failure(code) }
            }
            reading = try requestReading(filter, predicate: predicate, bindings: bindings, ceiling: ceiling,
                                         limit: min(50,max(1,limit)), requested: requestOffset, now: now,
                                         previous: filter.ceiling == nil ? nil : previous, latest: latestReport)
        }
        return Page(records: records,counts: counts,bytes: bytes,ceiling: ceiling,earliest: earliest,latest: latest,newer: newer,reading: reading,distribution: distribution,selectionExpired:selectionExpired,retentionRevision:retentionRevision,journalRevision: journalRevision)
    }

    func activity(_ filter: InspectorHistoryFilter, now: Int64) throws -> InspectorHistoryActivity {
        if needsPruning(now: now) { try transaction { try prune(now: now) } }
        try expireJournal("requests", now:now)
        var args = [String]()
        var sql = """
            SELECT o.received,group_concat(r.request,char(10)) FROM observations o
            LEFT JOIN observation_requests r ON r.observation=o.id WHERE 1
            """
        if let category = filter.category { sql += " AND o.category=?"; args.append(category) }
        if let source = filter.source { sql += " AND o.source=?"; args.append(source) }
        if let outcome = filter.outcome { sql += " AND o.outcome=?"; args.append(outcome) }
        var result = InspectorHistoryActivity(captured:now,age:limits.ageMs,byReport:!args.isEmpty)
        try readRows("SELECT payload FROM requests",[]) { q in result.request(try decodeRecord(q,0)) }
        try readRows(sql+" GROUP BY o.rowid ORDER BY o.received",args) { q in
            let ids = sqlite3_column_text(q,1).map { String(cString:$0) }
            result.receipt(sqlite3_column_int64(q,0),requests:ids)
        }
        result.finish()
        return result
    }

    private let recordDecoder = JSONDecoder()
    private func readRows(_ sql: String, _ args: [String], _ each: (OpaquePointer) throws -> Void) throws {
        let q = try statement(sql)
        defer { sqlite3_finalize(q) }
        for (index, arg) in args.enumerated() { sqlite3_bind_text(q,Int32(index+1),arg,-1,transient) }
        var code = sqlite3_step(q)
        while code == SQLITE_ROW { try each(q); code = sqlite3_step(q) }
        guard code == SQLITE_DONE else { throw failure(code) }
    }
    private func decodeRecord(_ q: OpaquePointer, _ i: Int32) throws -> InspectorHistoryRecord {
        try recordDecoder.decode(InspectorHistoryRecord.self,from: Data(bytes: sqlite3_column_blob(q,i),count: Int(sqlite3_column_bytes(q,i))))
    }

    private func requestReading(_ f: InspectorHistoryFilter, predicate: String, bindings: [String],
                                ceiling: Int64, limit: Int, requested: Int, now: Int64,
                                previous: InspectorRequestReading?, latest: InspectorHistoryRecord?) throws -> InspectorRequestReading {
        var directory = previous?.directory ?? InspectorRequestReading.Directory(revision: journalRevision)
        if previous == nil {
            let lower = f.from ?? Int64.min
            try readRows("""
                SELECT id,received,CASE WHEN category IN ('waiting','active') OR received<? THEN payload END
                FROM requests ORDER BY received DESC,id DESC
                """,[String(lower)]) { q in
                let id = String(cString:sqlite3_column_text(q,0)), start = sqlite3_column_int64(q,1)
                directory.ordered.append(id)
                if let until = f.until, start >= until { directory.outside.insert(id) }
                if sqlite3_column_type(q,2) != SQLITE_NULL {
                    let r = try decodeRecord(q,2)
                    let end = r.fields["endedAtMs"].flatMap(Int64.init)
                    if end == nil { directory.open[id] = r }
                    if start < lower {
                        if let end { if end < lower { directory.outside.insert(id) } }
                        else if r.fields["session"] != InspectorHistory.session || now < lower { directory.outside.insert(id) }
                    }
                }
            }
        }
        let byReport = f.category != nil || f.source != nil || f.outcome != nil || f.focus != nil
        let narrowed = byReport || f.from != nil || f.until != nil
        var matches = [String: Int]()
        if narrowed {
            try readRows("""
                SELECT request,COUNT(*) FROM observation_requests WHERE observation IN
                (SELECT id FROM observations WHERE \(predicate) AND rowid<=\(ceiling)) GROUP BY request
                """,bindings) { q in
                matches[String(cString: sqlite3_column_text(q,0))] = Int(sqlite3_column_int64(q,1))
            }
        }
        // Receipts are direct evidence even when the process never wrote an end time.
        let ids = directory.ordered.filter { matches[$0] != nil || (!byReport && !directory.outside.contains($0)) }
        let offset = min(requested,max(0,ids.count-1)/limit*limit)
        var result = InspectorRequestReading(matches: matches, narrowed: narrowed, total: ids.count, offset: offset,
                                             latest: latest, directory: directory, retention: retentionRevision)
        result.from = f.from
        result.until = f.until
        if case let .interval(a,b) = f.focus {
            result.from = max(a,f.from ?? a)
            result.until = min(b,f.until ?? b)
        }
        guard !ids.isEmpty else { return result }
        let slice = Array(ids.dropFirst(offset).prefix(limit))
        let slots = Array(repeating: "?",count: slice.count).joined(separator: ",")
        try readRows("SELECT id,payload FROM requests WHERE id IN (\(slots)) ORDER BY received DESC,id DESC",slice) { q in
            let key = String(cString:sqlite3_column_text(q,0))
            result.rows.append(try directory.open[key] ?? decodeRecord(q,1))
        }
        for request in result.rows {
            if let previous, previous.retention == retentionRevision, let card = previous.cards[request.id] {
                result.cards[request.id] = card
                continue
            }
            // All retained observations, even when only one of them matched the chart.
            var reader = try InspectorTrack.Reader(capacity: limits.count)
            var path = [InspectorTrack.Vertex]()
            try readRows("""
                SELECT o.payload FROM observations o JOIN observation_requests r ON r.observation=o.id
                WHERE r.request=? AND o.rowid<=? ORDER BY o.rowid
                """,[request.id,String(ceiling)]) { q in
                _ = try reader.append(decodeRecord(q,0),to: &path)
            }
            result.cards[request.id] = .init(request,reader: reader,path: path)
        }
        return result
    }

    func saveRequests(_ requests: [InspectorHistoryRecord], events: [InspectorHistoryRecord], now: Int64) throws {
        try transaction {
            let encoder = JSONEncoder()
            for record in requests {
                let data = try encoder.encode(record), json = String(decoding: data,as: UTF8.self)
                try bound("UPDATE requests SET received=?,category=?,bytes=?,payload=? WHERE id=?",[String(record.receivedAtMs),record.outcome,String(data.count),json,record.id])
                if sqlite3_changes(connection) == 0 {
                    try bound("INSERT INTO requests(id,received,category,bytes,payload) VALUES(?,?,?,?,?)",[record.id,String(record.receivedAtMs),record.outcome,String(data.count),json])
                }
            }
            for event in events {
                let data = try encoder.encode(event)
                try bound("INSERT OR IGNORE INTO request_events(id,attempt,received,payload,bytes) VALUES(?,?,?,?,?)",[event.id,event.fields["attemptKey"],String(event.receivedAtMs),String(decoding: data,as: UTF8.self),String(data.count)])
            }
            try pruneJournal("requests",count: 1000,bytes: 8*1024*1024,now: now)
            try pruneJournal("request_events",count: 2000,bytes: 4*1024*1024,now: now)
        }
        journalRevision += 1
    }
    private func expireJournal(_ table: String, now: Int64) throws {
        try execute("DELETE FROM \(table) WHERE received<\(now-limits.ageMs)")
    }
    private func pruneJournal(_ table: String, count: Int, bytes: Int, now: Int64) throws {
        try expireJournal(table, now: now)
        var total = try scalar("SELECT COALESCE(SUM(bytes),0) FROM \(table)"), rows = try scalar("SELECT COUNT(*) FROM \(table)")
        guard rows > count || total > bytes else { return }
        let query = try statement("SELECT id,bytes FROM \(table) ORDER BY received,id")
        var remove = [String]()
        while sqlite3_step(query) == SQLITE_ROW && (rows > count || total > bytes) {
            remove.append(String(cString: sqlite3_column_text(query,0))); rows -= 1; total -= Int(sqlite3_column_int64(query,1))
        }
        sqlite3_finalize(query)
        for id in remove { try bound("DELETE FROM \(table) WHERE id=?",[id]) }
    }
    func requestSummary(_ id: String, now: Int64) throws -> InspectorHistoryRecord? {
        var result: InspectorHistoryRecord?
        try readRows("SELECT payload FROM requests WHERE id=? AND received>=?",[id,String(now-limits.ageMs)]) {
            result = try decodeRecord($0,0)
        }
        return result
    }

    // Resolve only this immutable observation. A list offset can change during playback.
    func observation(id: String, now: Int64) throws -> InspectorHistoryRecord? {
        let query = try statement("SELECT payload FROM observations WHERE id=? AND received>=?")
        defer { sqlite3_finalize(query) }
        sqlite3_bind_text(query, 1, id, -1, transient)
        sqlite3_bind_int64(query, 2, now - limits.ageMs)
        let code = sqlite3_step(query)
        if code == SQLITE_DONE { return nil }
        guard code == SQLITE_ROW else { throw failure(code) }
        return try JSONDecoder().decode(InspectorHistoryRecord.self, from: Data(String(cString: sqlite3_column_text(query,0)).utf8))
    }

    func backgroundSnapshot(_ run: InspectorBackgroundTask.Run, captured: Int64) throws -> InspectorBackgroundSnapshot {
        let rows = try backgroundReceipts([run.id], captured: captured)
        return InspectorBackgroundSnapshot(run, captured: captured, rows: rows[run.id] ?? [])
    }

    // The task archive is bounded. Load only identities, receipt times and outcomes in a single pass.
    func backgroundSnapshots(_ runs: [InspectorBackgroundTask.Run], captured: Int64) throws -> [String: InspectorBackgroundSnapshot] {
        guard !runs.isEmpty else { return [:] }
        let rows = try backgroundReceipts(runs.map { $0.id }, captured: captured)
        var values = [String: InspectorBackgroundSnapshot]()
        for run in runs { values[run.id] = InspectorBackgroundSnapshot(run, captured: captured, rows: rows[run.id] ?? []) }
        return values
    }

    private func backgroundReceipts(_ ids: [String], captured: Int64) throws -> [String: [InspectorBackgroundSnapshot.Receipt]] {
        let slots = Array(repeating: "?", count: ids.count).joined(separator: ",")
        let query = try statement("""
            SELECT task,id,received,category FROM observations
            WHERE received>=? AND task IN (\(slots)) ORDER BY rowid
            """)
        defer { sqlite3_finalize(query) }
        sqlite3_bind_int64(query, 1, captured - limits.ageMs)
        for (i, id) in ids.enumerated() { sqlite3_bind_text(query, Int32(i + 2), id, -1, transient) }
        var rows = [String: [InspectorBackgroundSnapshot.Receipt]]()
        var code = sqlite3_step(query)
        while code == SQLITE_ROW {
            let task = String(cString: sqlite3_column_text(query, 0))
            rows[task, default: []].append(.init(id: String(cString: sqlite3_column_text(query, 1)),
                time: sqlite3_column_int64(query, 2), category: String(cString: sqlite3_column_text(query, 3))))
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
        return rows
    }

    struct ReceiptsChanged: Error {}

    /// Receipt identity breaks ties at both ends. Never silently shorten a selection after retention advances.
    func backgroundTrack(_ data: InspectorBackgroundSnapshot, part: InspectorBackgroundSnapshot.Period, now: Int64) throws -> InspectorTrack {
        var reader = try InspectorTrack.Reader(capacity: limits.count)
        guard let first = part.range.first, let last = part.range.last else { return try reader.finish() }
        let query = try statement("""
            SELECT payload FROM observations WHERE task=? AND received>=?
              AND rowid BETWEEN (SELECT rowid FROM observations WHERE id=?)
              AND (SELECT rowid FROM observations WHERE id=?) ORDER BY rowid
            """)
        defer { sqlite3_finalize(query) }
        sqlite3_bind_text(query, 1, data.id, -1, transient)
        sqlite3_bind_int64(query, 2, now - limits.ageMs)
        sqlite3_bind_text(query, 3, data.rows[first].id, -1, transient)
        sqlite3_bind_text(query, 4, data.rows[last].id, -1, transient)
        let decoder = JSONDecoder()
        var next = first
        var code = sqlite3_step(query)
        while code == SQLITE_ROW {
            let payload = Data(String(cString: sqlite3_column_text(query, 0)).utf8)
            let row = try decoder.decode(InspectorHistoryRecord.self, from: payload)
            guard next <= last, data.rows[next].id == row.id, data.rows[next].time == row.receivedAtMs,
                  data.rows[next].category == row.category else { throw ReceiptsChanged() }
            try reader.accept(row)
            next += 1
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
        guard next == part.range.upperBound else { throw ReceiptsChanged() }
        return try reader.finish()
    }

    func track(_ evidence: InspectorRequestEvidence, now: Int64) throws -> InspectorTrack {
        let data = try track(request:evidence.id,now:now,ceiling:evidence.link.filter.ceiling)
        guard data.retained == evidence.identities.count,
              evidence.identities.indices.allSatisfy({ data.reports[$0+1].id == evidence.identities[$0] })
        else { throw ReceiptsChanged() }
        return data
    }

    func track(request: String, now: Int64, ceiling: Int64? = nil) throws -> InspectorTrack {
        let query = try statement("""
            SELECT o.payload FROM observations o JOIN observation_requests r ON r.observation=o.id
            WHERE r.request=? AND o.received>=? AND o.rowid<=? ORDER BY o.rowid
            """)
        defer { sqlite3_finalize(query) }
        sqlite3_bind_text(query, 1, request, -1, transient)
        sqlite3_bind_int64(query, 2, now - limits.ageMs)
        sqlite3_bind_int64(query, 3, ceiling ?? Int64.max)
        var reader = try InspectorTrack.Reader(capacity: limits.count)
        let decoder = JSONDecoder()
        var code = sqlite3_step(query)
        while code == SQLITE_ROW {
            let payload = Data(String(cString: sqlite3_column_text(query, 0)).utf8)
            try reader.accept(decoder.decode(InspectorHistoryRecord.self, from: payload))
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }
        return try reader.finish()
    }

    // The request ID prefix is process-local. Only the explicit attempt keys establish membership.
    func runs(_ request: InspectorHistoryRecord, open: [String:InspectorHistoryRecord], now: Int64) throws -> [InspectorServiceRun] {
        let keys = InspectorServiceRun.keys(request)
        guard !keys.isEmpty, let session = request.fields["session"] else { return [] }
        try expireJournal("requests",now:now)
        try expireJournal("request_events",now:now)
        var peers = [InspectorHistoryRecord](), log = [InspectorHistoryRecord]()
        try readRows("SELECT id,payload FROM requests WHERE id>=? AND id<?",[session+":",session+";"]) { row in
            let id = String(cString:sqlite3_column_text(row,0))
            if id != request.id { peers.append(try open[id] ?? decodeRecord(row,1)) }
        }
        for i in stride(from:0,to:keys.count,by:256) {
            let slice = Array(keys[i..<min(i+256,keys.count)])
            let slots = Array(repeating:"?",count:slice.count).joined(separator:",")
            try readRows("SELECT payload FROM request_events WHERE attempt IN (\(slots)) ORDER BY received,rowid",slice) {
                log.append(try decodeRecord($0,0))
            }
        }
        return InspectorServiceRun.group(request,peers:peers,events:log)
    }

    func journal(now: Int64) throws -> InspectorEventJournal {
        try expireJournal("requests",now:now)
        var requests: [InspectorHistoryRecord] = []
        try readRows("SELECT payload FROM requests",[]) { q in requests.append(try decodeRecord(q,0)) }
        return InspectorEventJournal(events:try events(attemptKey:nil,now:now),requests:requests,now:now,age:limits.ageMs)
    }

    func events(attemptKey: String?, now: Int64) throws -> [InspectorHistoryRecord] {
        try expireJournal("request_events", now: now)
        let query = try statement("SELECT payload FROM request_events" + (attemptKey == nil ? "" : " WHERE attempt=?") + " ORDER BY received DESC,id DESC LIMIT 2000")
        defer { sqlite3_finalize(query) }
        if let attemptKey { sqlite3_bind_text(query,1,attemptKey,-1,transient) }
        var rows = [InspectorHistoryRecord](), code = sqlite3_step(query)
        while code == SQLITE_ROW {
            rows.append(try JSONDecoder().decode(InspectorHistoryRecord.self,from: Data(String(cString: sqlite3_column_text(query,0)).utf8)))
            code = sqlite3_step(query)
        }
        guard code == SQLITE_DONE else { throw failure(code) }; return rows
    }
    func clear() throws {
        try transaction {
        try execute("DELETE FROM observations")
        try execute("DELETE FROM observation_requests")
        try execute("DELETE FROM requests")
        try execute("DELETE FROM request_events")
        }
        invalidateOverview()
        counts.removeAll(); retainedCount = 0; retainedBytes = 0; oldest = .max
        try execute("PRAGMA incremental_vacuum")
    }
}

extension InspectorHistoryDatabase {
    /// Read a single request or the exact requests captured on a receipt. Reverse links only need indexed fields.
    func evidence(_ record: InspectorHistoryRecord, link: InspectorHistoryLink, now: Int64) throws -> [InspectorRequestEvidence] {
        if needsPruning(now:now) { try transaction { try prune(now:now) } }
        try expireJournal("requests",now:now)
        let ceiling = try link.filter.ceiling ?? Int64(scalar("SELECT COALESCE(MAX(rowid),0) FROM observations"))
        var frozen = link.filter
        frozen.ceiling = ceiling
        let context = InspectorHistoryLink(frozen,open:link.open,anchor:link.anchor)
        var requests = [InspectorHistoryRecord]()
        if record.isRequest {
            requests.append(record)
        } else {
            try readRows("""
                SELECT id,payload FROM requests WHERE id IN
                (SELECT request FROM observation_requests WHERE observation=?)
                ORDER BY received DESC,id DESC
                """,[record.id]) { row in
                let key = String(cString:sqlite3_column_text(row,0))
                requests.append(try link.open[key] ?? decodeRecord(row,1))
            }
        }
        var (terms,args) = conditions(frozen,includeSelection:true)
        if let category = frozen.category { terms.append("category=?"); args.append(category) }
        let predicate = terms.isEmpty ? "1" : terms.joined(separator:" AND ")
        let fields = record.isRequest ? ",o.payload" : ""
        let anchor = record.isRequest ? link.anchor : record.id
        return try requests.map { request in
            var receipts = [InspectorRequestEvidence.Receipt]()
            var identities = [String]()
            var reader = try InspectorTrack.Reader(capacity:record.isRequest ? limits.count : 1)
            var path = [InspectorTrack.Vertex]()
            try readRows("""
                SELECT o.received,o.category,o.id,( \(predicate) ) \(fields)
                FROM observations o JOIN observation_requests r ON r.observation=o.id
                WHERE r.request=? AND o.rowid<=? ORDER BY o.rowid
                """,args+[request.id,String(ceiling)]) { row in
                let id = String(cString:sqlite3_column_text(row,2))
                receipts.append(.init(time:sqlite3_column_int64(row,0),kind:String(cString:sqlite3_column_text(row,1)),
                                      match:sqlite3_column_int(row,3) == 1,anchor:id == anchor))
                if record.isRequest {
                    identities.append(id)
                    _ = try reader.append(decodeRecord(row,4),to:&path)
                }
            }
            return InspectorRequestEvidence(request,context,receipts:receipts,
                card:record.isRequest ? .init(request,reader:reader,path:path) : nil, identities:identities,
                runs:record.isRequest ? try runs(request,open:context.open,now:now) : [])
        }
    }
}

extension InspectorHistoryDatabase {
    /// Validate every original identity again on the history worker. New arrivals beyond the
    /// displayed ceiling are unrelated; eviction within it must never truncate a saved request.
    func collect(_ draft: InspectorSavedHistory.Draft, now: Int64) throws -> InspectorSavedHistory.Batch {
        let row = draft.record
        if !row.isRequest {
            guard let retained = try observation(id:row.id,now:now), retained == row else { throw ReceiptsChanged() }
            return .init(draft:draft,reports:[],events:[],shared:[])
        }
        guard let source = draft.evidence, source.request == row, let ceiling = source.link.filter.ceiling,
              source.identities.count == draft.summary.count, try requestSummary(row.id,now:now) != nil
        else { throw ReceiptsChanged() }
        var reports = [Data]()
        try readRows("""
            SELECT o.id,o.payload FROM observations o JOIN observation_requests r ON r.observation=o.id
            WHERE r.request=? AND o.received>=? AND o.rowid<=? ORDER BY o.rowid
            """,[row.id,String(now-limits.ageMs),String(ceiling)]) { q in
            guard reports.count < source.identities.count,
                  source.identities[reports.count] == String(cString:sqlite3_column_text(q,0))
            else { throw ReceiptsChanged() }
            reports.append(Data(bytes:sqlite3_column_blob(q,1),count:Int(sqlite3_column_bytes(q,1))))
        }
        guard reports.count == source.identities.count else { throw ReceiptsChanged() }
        // A sheet may stay open across service changes. Only retain the events from the
        // displayed read, and fail if any of that evidence has since been evicted.
        let attempts = source.runs
        let live = try runs(row,open:source.link.open,now:now)
        let current = Dictionary(uniqueKeysWithValues:live.flatMap(\.events).map { ($0.id,$0) })
        guard attempts.allSatisfy({ $0.events.allSatisfy { current[$0.id] == $0 } })
        else { throw ReceiptsChanged() }
        let allowed = Set(["attemptKey","attempt","elapsedMs","failure","nativeCode","errorCode"])
        let events = attempts.flatMap(\.events).map { event in
            InspectorHistoryRecord(id:event.id,receivedAtMs:event.receivedAtMs,outcome:event.outcome,
                                   fields:event.fields.filter { allowed.contains($0.key) },arguments:[:],actual:[:])
        }
        return .init(draft:draft,reports:reports,events:events,
                     shared:attempts.filter { $0.requests.count > 1 }.map(\.id))
    }
}
