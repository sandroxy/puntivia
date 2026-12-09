import Foundation
import PuntiviaLocation
import SwiftUI

/// A user-initiated SDK query. Its supporting watch is released on completion or departure.
@MainActor final class InspectorHotspotSample: ObservableObject {
  unowned let screen: InspectorToolsScreen
  @Published private(set) var busy = false
  @Published private(set) var status = "sample_not_run"
  @Published private(set) var value: Int?
  @Published private(set) var received: Date?
  @Published private(set) var error: String?
  private var watch: Subscription?
  private var readiness: Subscription?
  private var network: Subscription?
  private var timeout: Task<Void, Never>?
  private var generation = 0
  private var querying = false
  init(screen: InspectorToolsScreen) { self.screen = screen }

  func run() {
    guard !busy else { return }
    guard screen.owner.ready else { screen.owner.accessAction(); return }
    release()
    let current = generation
    value = nil; received = nil; error = nil
    status = "sample_service_preparing"; busy = true
    do {
      watch = try screen.owner.runtime.watch(firstFixTimeoutMs: screen.owner.requestPolicy.firstFixTimeoutMs) {
        [weak self] result in
        guard let self, self.busy, self.generation == current else { return }
        if case .failure(let problem) = result { self.fail(problem) }
        else { self.queryWhenReady(current) }
      }
      readiness = screen.owner.runtime.observeDiagnostics { [weak self] in self?.queryWhenReady(current) }
      queryWhenReady(current)
    } catch { fail(error) }
  }
  private func queryWhenReady(_ current: Int) {
    guard busy, generation == current, !querying, watch?.configuration != nil else { return }
    querying = true
    readiness?.close(); readiness = nil
    status = "sample_waiting_result"
    timeout = Task { [weak self] in
      do { try await Task.sleep(nanoseconds: 15_000_000_000) } catch { return }
      guard let self, self.busy, self.generation == current else { return }
      self.status = "sample_no_result"; self.release()
    }
    do {
      let handle = try screen.owner.runtime.operations.observeNetwork { [weak self] result in
        guard let self, self.busy, self.generation == current else { return }
        switch result {
        case .success(let observation):
          self.value = observation.providerState; self.received = observation.receivedAt
          self.status = Self.connection(observation.providerState)
          self.release()
        case .failure(let problem): self.fail(problem)
        }
      }
      if busy && generation == current { network = handle } else { handle.close() }
    } catch { fail(error) }
  }
  static func connection(_ value: Int) -> String {
    switch value {
    case 0: return "hotspot_unknown"
    case 1: return "hotspot_wifi"
    case 2: return "hotspot_mobile"
    case 3: return "hotspot_2g"
    case 4: return "hotspot_3g"
    case 5: return "hotspot_4g"
    default: return "hotspot_unrecognized"
    }
  }
  private func fail(_ problem: Error) {
    error = (problem as? LocationProblem).map(screen.t.problem) ?? problem.localizedDescription
    status = "sample_failed"; release()
  }
  private func release() {
    generation += 1; busy = false; querying = false
    timeout?.cancel(); timeout = nil
    readiness?.close(); readiness = nil
    network?.close(); network = nil
    watch?.close(); watch = nil
  }
  func stop() {
    if busy { status = "sample_cancelled" }
    release()
  }
  func clear() {
    stop(); value = nil; received = nil; error = nil; status = "sample_not_run"
  }
}

@MainActor struct InspectorHotspotSamplePage: View {
  unowned let screen: InspectorToolsScreen
  @ObservedObject var state: InspectorHotspotSample
  private var t: InspectorText { screen.t }
  private typealias UI = InspectorToolComponents
  var body: some View {
    Text(t("hotspot_hint")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
    Button { state.run() } label: {
      UI.primary(t("hotspot_identify"))
    }.disabled(state.busy).padding(.top, 16).accessibilityIdentifier("puntivia.hotspot.run")
    UI.section(t("sample_status"))
    VStack(spacing: 0) {
      UI.row(t("hotspot_result"), value: t(state.status))
        .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.hotspot.result")
      UI.rule
      UI.row(t("received"), value: state.received.map(t.clock) ?? t("field_absent"))
        .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.hotspot.received")
      UI.rule
      UI.row(t("sample_sdk_state"), value: state.value.map(String.init) ?? t("field_absent"))
        .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.hotspot.code")
    }.toolPanel()
    if state.busy { ProgressView().padding(.top, 12).frame(maxWidth: .infinity) }
    if let error = state.error { UI.receipt(error).padding(.top, 12) }
  }
}
