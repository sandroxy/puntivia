import CoreLocation
import PuntiviaLocation
import SwiftUI

@MainActor final class InspectorLocationServices: ObservableObject {
  unowned let screen: InspectorToolsScreen
  private var runtime: PuntiviaLocation { screen.owner.runtime }
  var t: InspectorText { screen.t }
  @Published var events = [String]()
  @Published private(set) var sample: LocationFix?
  @Published var diagnosticError: String?
  @Published var networkValue: String?
  @Published var networkAt: Date?
  @Published var version: String?
  @Published var watch: Subscription?
  private var readiness: Subscription?
  private var pendingOperation: (() throws -> Void)?
  private var network: Subscription?
  private var revision = 0
  init(screen: InspectorToolsScreen) { self.screen = screen }

  var fix: LocationFix? {
    runtime.hasConsent
      ? [sample, screen.owner.mapScreen.fix].compactMap { $0 }.max {
        $0.receivedAtMs < $1.receivedAtMs
      } : nil
  }
  func perform(_ action: () throws -> Void) {
    guard runtime.hasConsent else {
      screen.owner.accessAction()
      return
    }
    do { try action() } catch let problem as LocationProblem { record(t.problem(problem)) } catch {
      record(error.localizedDescription)
    }
  }
  func record(_ value: String, at date: Date = Date()) {
    events.insert(t.clock(date) + "   " + value, at: 0)
    if events.count > 12 { events.removeLast() }
  }
  @discardableResult private func ensureWatch() throws -> Bool {
    if watch != nil { return true }
    guard screen.owner.ready else {
      screen.owner.accessAction()
      return false
    }
    revision += 1
    let generation = revision
    watch = try runtime.watch(firstFixTimeoutMs: screen.owner.requestPolicy.firstFixTimeoutMs) {
      [weak self] result in
      guard let self, self.revision == generation else { return }
      switch result {
      case .success(let value):
        self.sample = value
        self.diagnosticError = nil
      case .failure(let error):
        self.stopServices()
        self.diagnosticError = self.t.problem(error)
      }
    }
    return watch != nil
  }
  // Creating a subscription precedes the asynchronous permission/authentication and manager setup.
  // Use the captured configuration as readiness evidence; cancellation invalidates the pending operation.
  private func withActiveWatch(_ operation: @escaping () throws -> Void) throws {
    guard try ensureWatch() else { return }
    if runtime.lastConfiguration != nil {
      try operation()
      return
    }
    readiness?.close()
    pendingOperation = operation
    let generation = revision
    readiness = runtime.observeDiagnostics { [weak self] in self?.runPending(generation: generation)
    }
    record(t("preparing_service"))
    runPending(generation: generation)
  }
  private func runPending(generation: Int) {
    guard generation == revision, watch != nil, runtime.lastConfiguration != nil,
      let operation = pendingOperation
    else { return }
    pendingOperation = nil
    readiness?.close()
    readiness = nil
    do { try operation() } catch let error as LocationProblem {
      stopServices()
      diagnosticError = t.problem(error)
    } catch {
      stopServices()
      diagnosticError = error.localizedDescription
    }
  }
  func startDiagnostics(retry: Bool = false) {
    guard watch == nil, retry || diagnosticError == nil else { return }
    guard screen.owner.ready else { return }
    diagnosticError = nil
    do {
      try withActiveWatch { [weak self] in
        guard let self else { return }
        self.network?.close()
        self.networkValue = nil
        self.networkAt = nil
        self.network = try self.runtime.operations.observeNetwork { [weak self] result in
          guard let self else { return }
          switch result {
          case .success(let value):
            self.networkValue = String(value.providerState)
            self.networkAt = value.receivedAt
          case .failure(let problem): self.diagnosticError = self.t.problem(problem)
          }
        }
      }
    } catch let error as LocationProblem { diagnosticError = t.problem(error) } catch {
      diagnosticError = error.localizedDescription
    }
  }
  func readVersion() {
    do { version = try runtime.operations.sdkVersion() } catch let error as LocationProblem {
      diagnosticError = t.problem(error)
    } catch { diagnosticError = error.localizedDescription }
  }
  func precision() {
    guard let key = screen.owner.policy?.temporaryPrecisionPurposeKey else {
      record(t("services_unavailable"))
      return
    }
    let generation = revision
    Task { @MainActor [weak self] in
      guard let self else { return }
      do {
        let status = try await self.runtime.operations.requestTemporaryPrecision(purposeKey: key)
        if self.revision == generation {
          self.record(self.t(status == .fullAccuracy ? "precise" : "approx"))
        }
      } catch let error as LocationProblem {
        if self.revision == generation { self.record(self.t.problem(error)) }
      } catch { if self.revision == generation { self.record(error.localizedDescription) } }
    }
  }
  private func stopServices() {
    revision += 1
    pendingOperation = nil
    readiness?.close()
    readiness = nil
    network?.close()
    network = nil
    watch?.close()
    watch = nil
  }
  func releaseForeground() { stopServices() }
  func leave() {
    stopServices()
    events.removeAll()
  }
  func clear() {
    leave()
    sample = nil
    diagnosticError = nil
  }
}
