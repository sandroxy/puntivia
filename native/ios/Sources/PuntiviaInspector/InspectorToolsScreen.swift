import PuntiviaLocation
import PuntiviaMap
import SwiftUI
import UIKit

final class ToolUpdates: ObservableObject {}

@MainActor final class InspectorToolsScreen: UIViewController {
  enum Page: String {
    case home = "tools"
    case requests, systems, health, settings, catalog, snapshot, callbacks
    case attached = "attached_result", queries = "position_query", fences = "fence_monitor", services = "provider_services"
    case mapLab = "map_lab", mapSearch = "map_search", routes = "route_preview", offline = "offline_maps"
    case field = "edit_setting"
  }
  unowned let owner: PuntiviaInspectorController
  let page: Page
  let backToMap: Bool
  let updates = ToolUpdates()
  lazy var mapTools = InspectorMapLab(screen: self)
  lazy var locationTools = InspectorLocationServices(screen: self)
  private(set) var single: Subscription?, continuous: Subscription?
  private var geocoder: PuntiviaGeocoder?, addressRequest: Subscription?
  private(set) var referenceAddress: String?
  private(set) var sample: LocationFix?, problem: LocationProblem?
  private(set) var status = "idle", timeout = 90000
  private(set) var firstFixSeconds: Double?
  private var started = ProcessInfo.processInfo.systemUptime
  var lookupText: String? { addressRequest == nil ? referenceAddress : t("address_loading") }
  var t: InspectorText { owner.copy }
  var observed: [DiagnosticEvent] { owner.runtime.recentDiagnostics }

  init(owner: PuntiviaInspectorController, page: Page, backToMap: Bool = false) {
    self.backToMap = backToMap
    self.owner = owner
    self.page = page
    super.init(nibName: nil, bundle: nil)
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = .pvCanvas
    let content = UIHostingController(rootView: InspectorToolsPage(screen: self))
    content.view.backgroundColor = .pvCanvas
    addChild(content)
    content.view.frame = view.bounds
    content.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(content.view)
    content.didMove(toParent: self)
  }
  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    if [.mapLab, .mapSearch, .routes, .offline].contains(page) { mapTools.open() }
    refreshValues()
  }
  override func viewWillDisappear(_ animated: Bool) {
    super.viewWillDisappear(animated)
    mapTools.close()
    stopSearch()
    if isMovingFromParent || isBeingDismissed || owner.selectedIndex != 1 { locationTools.leave(); stopOwned() }
  }
  func open(_ page: Page) {
    if page == .settings {
      let editor = owner.configurationEditor
      editor.select(editor.single, runtime: owner.runtime)
    }
    if page == .snapshot { owner.configurationEditor.selected = owner.runtime.lastConfiguration }
    navigationController?.pushViewController(InspectorToolsScreen(owner: owner, page: page), animated: true)
  }
  func applyProfile() {
    guard owner.allowsConfigurationTests else { return }
    guard owner.ready else { owner.accessAction(); return }
    let editor = owner.configurationEditor
    owner.stopToolRequests()
    if owner.runtime.hasActiveRequests { editor.sharing = true; return }
    if editor.single { owner.runtime.singleSettings = editor.draft } else { owner.runtime.watchSettings = editor.draft }
    let test = InspectorToolsScreen(owner: owner, page: .requests)
    navigationController?.pushViewController(test, animated: true)
    test.run(once: editor.single)
  }
  func back() {
    navigationController?.popViewController(animated: !backToMap)
    if backToMap { showMap() }
  }
  func showMap() {
    owner.selectedIndex = 0
    owner.refresh()
  }
  func refreshValues() { if isViewLoaded { updates.objectWillChange.send() } }
  func editRadius() { owner.mapScreen.editRadius(from: self) { [weak self] in self?.refreshValues() } }
  func setDeadline(_ ms: Int) {
    timeout = ms
    refreshValues()
  }
  func privacy() {
    if owner.runtime.hasConsent {
      owner.policy?.changeConsent(false)
      owner.refresh()
    } else {
      owner.askConsent()
    }
  }
  func stopOwned() {
    locationTools.releaseForeground()
    if single != nil || continuous != nil { status = "cancelled" }
    single?.close()
    continuous?.close()
    single = nil
    continuous = nil
  }
  func stopSearch() {
    addressRequest?.close()
    addressRequest = nil
    geocoder?.close()
    geocoder = nil
  }
  func clearPrivate() {
    mapTools.close()
    locationTools.clear()
    stopSearch()
    referenceAddress = nil
    stopOwned()
    sample = nil
    problem = nil
    status = "idle"
    firstFixSeconds = nil
  }

  func lookupReference() {
    guard owner.runtime.hasConsent else {
      owner.askConsent()
      return
    }
    stopSearch()
    do {
      let bd = owner.runtime.coordinateSystem == .bd09ll
      let point = try GeoPoint(
        latitude: bd ? 39.91510 : 39.90882, longitude: bd ? 116.40390 : 116.39747,
        coordinateSystem: owner.runtime.coordinateSystem)
      let client = try PuntiviaGeocoder(runtime: owner.runtime)
      geocoder = client
      addressRequest = try client.lookup(point) { [weak self] result in
        guard let self else { return }
        switch result {
        case .success(let value): self.referenceAddress = value.formatted
        case .failure(let error): self.referenceAddress = self.t.problem(error)
        }
        self.stopSearch()
        self.refreshValues()
      }
    } catch let error as LocationProblem {
      referenceAddress = t.problem(error)
      stopSearch()
    } catch { stopSearch() }
    refreshValues()
  }
  func run(once: Bool) {
    if let request = once ? single : continuous {
      request.close()
      if once { single = nil } else { continuous = nil }
      status = "cancelled"
      refreshValues()
      return
    }
    guard owner.ready else {
      let code =
        !owner.runtime.hasConsent
        ? "consentRequired"
        : owner.runtime.accessKey == nil
          ? "missingKey"
          : !owner.authorized
            ? "permissionDenied"
            : owner.services == false ? "servicesDisabled" : "checkingPermission"
      problem = LocationProblem(code, stage: "preflight")
      refreshValues()
      owner.accessAction()
      return
    }
    problem = nil
    let began = ProcessInfo.processInfo.systemUptime
    started = began
    firstFixSeconds = nil
    sample = nil
    status = "waiting"
    let handler: PuntiviaLocation.Listener = { [weak self] result in
      guard let self else { return }
      switch result {
      case .success(let fix):
        if self.started == began && self.firstFixSeconds == nil {
          self.firstFixSeconds = ProcessInfo.processInfo.systemUptime - began
        }
        self.sample = fix
        self.problem = nil
        self.status = "current"
        if once { self.single = nil }
      case .failure(let error):
        self.problem = error
        if once { self.single = nil } else { self.continuous = nil }
      }
      self.refreshValues()
    }
    do {
      if once {
        single = try owner.runtime.locate(timeoutMs: timeout, listener: handler)
      } else {
        continuous = try owner.runtime.watch(firstFixTimeoutMs: timeout, listener: handler)
      }
    } catch let error as LocationProblem { problem = error } catch {}
    refreshValues()
  }
}
