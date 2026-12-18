import Foundation
import SQLite3
import SwiftUI

/// User-authored data lives separately from expiring diagnostic history. One worker owns all disk access.
@MainActor final class InspectorStars: ObservableObject {
  @Published private(set) var entries = [InspectorStar]()
  @Published private(set) var catalog: [InspectorStar]?
  @Published private(set) var more = false
  @Published private(set) var busy = false
  @Published var error: String?
  private let queue = DispatchQueue(label: "puntivia.stars", qos: .userInitiated)
  private let database = StarDatabase()
  private var revision = 0
  private var filter = ""
  private var pointsOnly = false
  var mapChanged: (() -> Void)?
  /// Map restoration has its own snapshot, independent of list searches and pagination.
  func snapshot(_ completion: @escaping (Result<[InspectorStar], Error>) -> Void) {
    queue.async { [database] in
      let result = Result { try database.snapshot() }
      DispatchQueue.main.async {
        if case .success(let items) = result { self.catalog = items }
        completion(result)
      }
    }
  }
  func load(_ query: String = "", append: Bool = false, pointsOnly: Bool = false) {
    if append && busy { return }
    revision += 1
    let token = revision
    filter = query
    self.pointsOnly = pointsOnly
    let offset = append ? entries.count : 0
    busy = true
    error = nil
    queue.async { [database, weak self] in
      let result = Result { try database.page(query, offset: offset, pointsOnly: pointsOnly) }
      DispatchQueue.main.async {
        guard let self, self.revision == token else { return }
        self.busy = false
        switch result {
        case .success(let rows):
          self.more = rows.count > 50
          self.entries = (append ? self.entries : []) + rows.prefix(50)
        case .failure(let e): self.error = e.localizedDescription
        }
      }
    }
  }
  func save(_ value: InspectorStar, completion: @escaping (Bool) -> Void) {
    write({ try $0.save(value) }, updateCatalog: { items in
      items.removeAll { $0.id == value.id }; items.append(value)
    }, completion: completion)
  }
  /// Keep the original ordering and read the current payload on the serial database queue.
  func updateDisplay(_ id: String, _ display: InspectorObjectDisplay, completion: @escaping (Result<InspectorStar, Error>) -> Void) {
    queue.async { [database] in
      let result = Result { try database.updateDisplay(id, display) }
      DispatchQueue.main.async {
        if case .success(let saved) = result {
          if let index = self.catalog?.firstIndex(where: { $0.id == id }) { self.catalog?[index] = saved }
          if let index = self.entries.firstIndex(where: { $0.id == id }) { self.entries[index] = saved }
        }
        completion(result)
        if case .success = result { self.mapChanged?() }
      }
    }
  }
  /// Adding the same point again selects its saved identity without overwriting its user-authored name.
  func add(_ value: InspectorStar, completion: @escaping (Result<InspectorStar, Error>) -> Void) {
    queue.async { [database] in
      let result = Result { try database.add(value) }
      DispatchQueue.main.async {
        if case .success(let saved) = result {
          if var items = self.catalog { items.removeAll { $0.id == saved.id }; items.append(saved); self.catalog = items }
          self.load(self.filter, pointsOnly: self.pointsOnly)
        }
        completion(result)
        if case .success = result { self.mapChanged?() }
      }
    }
  }
  func remove(_ value: InspectorStar, completion: @escaping (Bool) -> Void) {
    write({ try $0.remove(value.id) }, updateCatalog: { $0.removeAll { $0.id == value.id } }, completion: completion)
  }
  private func write(
    _ action: @escaping (StarDatabase) throws -> Void, updateCatalog: @escaping (inout [InspectorStar]) -> Void, completion: @escaping (Bool) -> Void
  ) {
    queue.async { [database, weak self] in
      let result = Result { try action(database) }
      DispatchQueue.main.async {
        guard let self else { return }
        switch result {
        case .success:
          if var items = self.catalog { updateCatalog(&items); self.catalog = items }
          self.load(self.filter, pointsOnly: self.pointsOnly)
          completion(true)
          self.mapChanged?()
        case .failure(let e):
          self.error = e.localizedDescription
          completion(false)
        }
      }
    }
  }
}

private final class StarDatabase {
  private var db: OpaquePointer?
  private let transient = unsafeBitCast(-1, to: sqlite3_destructor_type.self)
  deinit { sqlite3_close(db) }
  private func open() throws {
    if db != nil { return }
    let folder = try FileManager.default.url(
      for: .applicationSupportDirectory, in: .userDomainMask, appropriateFor: nil, create: true
    )
    .appendingPathComponent("PuntiviaStars", isDirectory: true)
    try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
    guard sqlite3_open(folder.appendingPathComponent("stars.sqlite").path, &db) == SQLITE_OK else {
      let error = failure()
      sqlite3_close(db)
      db = nil
      throw error
    }
    sqlite3_busy_timeout(db, 3000)
    guard
      sqlite3_exec(
        db,
        "CREATE TABLE IF NOT EXISTS stars(id TEXT PRIMARY KEY, name TEXT NOT NULL, address TEXT NOT NULL, kind INTEGER NOT NULL, updated REAL NOT NULL, payload BLOB NOT NULL); CREATE INDEX IF NOT EXISTS stars_order ON stars(updated DESC,id)",
        nil, nil, nil) == SQLITE_OK
    else {
      let error = failure()
      sqlite3_close(db)
      db = nil
      throw error
    }
  }
  private func failure() -> NSError {
    NSError(
      domain: "PuntiviaStars", code: Int(sqlite3_errcode(db)),
      userInfo: [
        NSLocalizedDescriptionKey: db.map { String(cString: sqlite3_errmsg($0)) }
          ?? "Unable to open stars"
      ])
  }
  private func statement(_ sql: String) throws -> OpaquePointer {
    try open()
    var q: OpaquePointer?
    guard sqlite3_prepare_v2(db, sql, -1, &q, nil) == SQLITE_OK, let q else { throw failure() }
    return q
  }
  func page(_ query: String, offset: Int, pointsOnly: Bool) throws -> [InspectorStar] {
    let q = try statement(
      "SELECT payload FROM stars WHERE (instr(lower(name),lower(?))>0 OR instr(lower(address),lower(?))>0) \(pointsOnly ? "AND kind=0" : "") ORDER BY updated DESC,id LIMIT 51 OFFSET ?"
    )
    defer { sqlite3_finalize(q) }
    sqlite3_bind_text(q, 1, query, -1, transient)
    sqlite3_bind_text(q, 2, query, -1, transient)
    sqlite3_bind_int64(q, 3, Int64(offset))
    var rows = [InspectorStar]()
    var code = sqlite3_step(q)
    while code == SQLITE_ROW {
      let data = Data(bytes: sqlite3_column_blob(q, 0), count: Int(sqlite3_column_bytes(q, 0)))
      rows.append(try JSONDecoder().decode(InspectorStar.self, from: data))
      code = sqlite3_step(q)
    }
    guard code == SQLITE_DONE else { throw failure() }
    return rows
  }
  func snapshot() throws -> [InspectorStar] {
    let q = try statement("SELECT payload FROM stars ORDER BY id")
    defer { sqlite3_finalize(q) }
    var rows = [InspectorStar]()
    var code = sqlite3_step(q)
    while code == SQLITE_ROW {
      let data = Data(bytes: sqlite3_column_blob(q, 0), count: Int(sqlite3_column_bytes(q, 0)))
      rows.append(try JSONDecoder().decode(InspectorStar.self, from: data))
      code = sqlite3_step(q)
    }
    guard code == SQLITE_DONE else { throw failure() }
    return rows
  }
  func add(_ value: InspectorStar) throws -> InspectorStar {
    let q = try statement("SELECT payload FROM stars WHERE id=?")
    defer { sqlite3_finalize(q) }
    sqlite3_bind_text(q, 1, value.id, -1, transient)
    let code = sqlite3_step(q)
    if code == SQLITE_ROW {
      let data = Data(bytes: sqlite3_column_blob(q, 0), count: Int(sqlite3_column_bytes(q, 0)))
      return try JSONDecoder().decode(InspectorStar.self, from: data)
    }
    guard code == SQLITE_DONE else { throw failure() }
    try save(value); return value
  }
  func updateDisplay(_ id: String, _ display: InspectorObjectDisplay) throws -> InspectorStar {
    var saved: InspectorStar
    do {
      let read = try statement("SELECT payload FROM stars WHERE id=?")
      defer { sqlite3_finalize(read) }
      sqlite3_bind_text(read, 1, id, -1, transient)
      let status = sqlite3_step(read)
      if status == SQLITE_DONE { throw CocoaError(.fileNoSuchFile) }
      guard status == SQLITE_ROW else { throw failure() }
      let data = Data(bytes: sqlite3_column_blob(read, 0), count: Int(sqlite3_column_bytes(read, 0)))
      saved = try JSONDecoder().decode(InspectorStar.self, from: data)
    }
    saved.display = display
    let q = try statement("UPDATE stars SET payload=? WHERE id=?")
    defer { sqlite3_finalize(q) }
    let data = try JSONEncoder().encode(saved)
    _ = data.withUnsafeBytes { sqlite3_bind_blob(q, 1, $0.baseAddress, Int32(data.count), transient) }
    sqlite3_bind_text(q, 2, id, -1, transient)
    guard sqlite3_step(q) == SQLITE_DONE, sqlite3_changes(db) == 1 else { throw failure() }
    return saved
  }
  func save(_ value: InspectorStar) throws {
    let q = try statement(
      "INSERT OR REPLACE INTO stars(id,name,address,updated,payload,kind) VALUES(?,?,?,?,?,?)")
    defer { sqlite3_finalize(q) }
    sqlite3_bind_text(q, 1, value.id, -1, transient)
    sqlite3_bind_text(q, 2, value.title, -1, transient)
    sqlite3_bind_text(q, 3, value.detail, -1, transient)
    sqlite3_bind_double(q, 4, Date().timeIntervalSince1970)
    sqlite3_bind_int(q, 6, Int32(value.kind))
    let data = try JSONEncoder().encode(value)
    _ = data.withUnsafeBytes {
      sqlite3_bind_blob(q, 5, $0.baseAddress, Int32(data.count), transient)
    }
    guard sqlite3_step(q) == SQLITE_DONE else { throw failure() }
  }
  func remove(_ id: String) throws {
    let q = try statement("DELETE FROM stars WHERE id=?")
    defer { sqlite3_finalize(q) }
    sqlite3_bind_text(q, 1, id, -1, transient)
    guard sqlite3_step(q) == SQLITE_DONE else { throw failure() }
  }
}
