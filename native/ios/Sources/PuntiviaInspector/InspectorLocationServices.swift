import CoreLocation
import PuntiviaLocation
import SwiftUI

@MainActor final class InspectorLocationServices: ObservableObject {
  unowned let screen: InspectorToolsScreen
  private var runtime: PuntiviaLocation { screen.owner.runtime }
  var t: InspectorText { screen.t }
  @Published var events = [String]()
  @Published var componentError: String?
  @Published var version: String?
  private var revision = 0
  init(screen: InspectorToolsScreen) { self.screen = screen }

  var fix: LocationFix? { runtime.hasConsent ? screen.owner.mapScreen.fix : nil }
  func record(_ value: String, at date: Date = Date()) {
    events.insert(t.clock(date) + "   " + value, at: 0)
    if events.count > 12 { events.removeLast() }
  }
  func readVersion() {
    do { version = try runtime.operations.sdkVersion() } catch let error as LocationProblem {
      componentError = t.problem(error)
    } catch { componentError = error.localizedDescription }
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
  func leave() {
    revision += 1
    events.removeAll()
  }
  func clear() {
    leave()
    componentError = nil
  }
}
