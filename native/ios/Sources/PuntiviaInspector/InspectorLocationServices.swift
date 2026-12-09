import CoreLocation
import PuntiviaLocation
import SwiftUI

@MainActor final class InspectorLocationServices: ObservableObject {
  unowned let screen: InspectorToolsScreen
  private var runtime: PuntiviaLocation { screen.owner.runtime }
  var t: InspectorText { screen.t }
  @Published var precisionError: String?
  @Published var precisionBusy = false
  private var revision = 0
  init(screen: InspectorToolsScreen) { self.screen = screen }

  var fix: LocationFix? { runtime.hasConsent ? screen.owner.mapScreen.fix : nil }
  func precision() {
    guard let key = screen.owner.policy?.temporaryPrecisionPurposeKey else {
      precisionError = t("precision_host_unavailable")
      return
    }
    guard !precisionBusy else { return }
    precisionBusy = true; precisionError = nil
    let generation = revision
    Task { @MainActor [weak self] in
      guard let self else { return }
      defer { if self.revision == generation { self.precisionBusy = false; self.screen.owner.refresh() } }
      do {
        let status = try await self.runtime.operations.requestTemporaryPrecision(purposeKey: key)
        if self.revision == generation {
          self.screen.notification.show(self.t(status == .fullAccuracy ? "precision_now_full" : "precision_still_reduced"), kind: .info)
        }
      } catch let error as LocationProblem {
        if self.revision == generation { self.precisionError = self.t.problem(error) }
      } catch { if self.revision == generation { self.precisionError = error.localizedDescription } }
    }
  }
  func leave() {
    revision += 1
    precisionBusy = false
    precisionError = nil
  }
  func clear() {
    leave()
  }
}
