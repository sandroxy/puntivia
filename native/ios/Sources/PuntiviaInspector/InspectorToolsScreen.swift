import PuntiviaLocation
import PuntiviaMap
import SwiftUI
import UIKit

final class ToolUpdates: ObservableObject {}

@MainActor final class InspectorToolsScreen: UIViewController {
  enum Page: String {
    case home = "tools", history, application, access = "access_tab"
    case historyDiagnostics = "history_diagnostics", historyRecord = "history_record"
    case fenceCreate = "fence_create", fenceDetail = "fence_detail", indoor = "indoor_service", weak =
      "offline_location", components = "runtime_components"
    case placePicker = "place_picker", stars, starDetail = "star_details", twoPointDistance = "two_point_distance"
    case geocoding, reverseGeocoding = "reverse_geocoding", coordinateConversion = "coordinate_conversion"
    case nearby = "nearby_places"
    case draw = "edit_geometry", navConditions = "nav_conditions"
    case mapSettings = "map_settings"
    case guide = "map_feature", preferences, locationLab = "workbench_location", mapDirectory = "workbench_map"
    case requests, health, settings, snapshot, callbacks
    case attached = "attached_result", queries = "position_query", fences = "fence_monitor", services = "provider_services"
    case mapExamples = "map_examples"
    case mapLab = "map_lab", mapSearch = "map_search", routes = "route_preview", offline = "offline_maps"
  }
  unowned let owner: PuntiviaInspectorController
  let page: Page
  var guide: InspectorMapGuide?
  var historyRecord: InspectorHistoryRecord?
  let backToMap: Bool
  let updates = ToolUpdates()
  let notification = InspectorNotification()
  lazy var mapTools = owner.mapTools(for: page)
  lazy var placeSearch = InspectorPlaceSearch(owner: owner)
  let distancePair = InspectorPointPair()
  var selectionTitle: String?
  var placeSelection: ((InspectorPlace) -> Void)?
  var star: InspectorStar?
  private lazy var ownLocationTools = InspectorLocationServices(screen: self)
  var sharedLocationTools: InspectorLocationServices?
  var locationTools: InspectorLocationServices { sharedLocationTools ?? ownLocationTools }
  var fenceID: String?
  private(set) var single: Subscription?, continuous: Subscription?
  private var geocoder: PuntiviaGeocoder?, addressRequest: Subscription?
  var lookupPoint: GeoPoint?, lookupResult: PlaceAddress?, lookupError: String?
  private(set) var sample: LocationFix?, problem: LocationProblem?
  private(set) var status = "idle"
  var timeout: Int { owner.requestPolicy.firstFixTimeoutMs }
  var selectedRequestID: Int?
  private(set) var lastTestID: Int?
  var staleAfterMs: Int? {
    get { owner.requestPolicy.staleAfterMs }
    set { owner.requestPolicy.staleAfterMs = newValue }
  }
  private(set) var firstFixSeconds: Double?
  private var started = ProcessInfo.processInfo.systemUptime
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
    content.view.addGestureRecognizer(InspectorKeyboardDismissGesture())
  }
  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    if page == .history { owner.history.reload() }
    if [.mapLab, .mapExamples, .routes, .offline, .draw].contains(page) { mapTools.open(on: self) }
    refreshValues()
  }
  override func viewWillDisappear(_ animated: Bool) {
    super.viewWillDisappear(animated)
    view.endEditing(true)
    if isMovingFromParent || isBeingDismissed {
      stopOwned()
      mapTools.leave(page); stopSearch(); if sharedLocationTools == nil { locationTools.leave() }
    }
  }
  override var canBecomeFirstResponder: Bool { page == .draw || super.canBecomeFirstResponder }
  override var keyCommands: [UIKeyCommand]? {
    guard page == .draw else { return super.keyCommands }
    return [
      UIKeyCommand.inputLeftArrow, UIKeyCommand.inputRightArrow, UIKeyCommand.inputUpArrow,
      UIKeyCommand.inputDownArrow, "\r", "\u{8}",
    ].map {
      UIKeyCommand(input: $0, modifierFlags: [], action: #selector(editMapWithKey(_:)))
    }
  }
  @objc private func editMapWithKey(_ command: UIKeyCommand) {
    guard page == .draw, let map = mapTools.map, let point = map.centerPoint, let key = command.input else { return }
    var anchor = CGPoint(x: map.view.bounds.midX, y: map.view.bounds.midY)
    switch key {
    case "\r": mapTools.vertex(point); return
    case "\u{8}": mapTools.undoVertex(); return
    case UIKeyCommand.inputLeftArrow: anchor.x += 16
    case UIKeyCommand.inputRightArrow: anchor.x -= 16
    case UIKeyCommand.inputUpArrow: anchor.y += 16
    case UIKeyCommand.inputDownArrow: anchor.y -= 16
    default: return
    }
    mapTools.perform { try map.moveCamera(to: point, anchor: anchor) }
  }
  func pickPlace(title: String, choose: @escaping (InspectorPlace) -> Void) {
    let next = InspectorToolsScreen(owner: owner, page: .placePicker)
    next.selectionTitle = title; next.placeSelection = choose
    navigationController?.pushViewController(next, animated: true)
  }
  func openStar(_ item: InspectorStar) {
    let next = InspectorToolsScreen(owner: owner, page: .starDetail); next.star = item
    navigationController?.pushViewController(next, animated: true)
  }
  func openHistory(_ record: InspectorHistoryRecord) {
    let next = InspectorToolsScreen(owner: owner, page: .historyRecord)
    next.historyRecord = record
    navigationController?.pushViewController(next, animated: true)
  }
  func open(_ page: Page) {
    if [.mapLab, .mapExamples, .mapSearch, .routes, .offline].contains(page) { owner.openMapTool(page); return }
    if page == .settings {
      let editor = owner.configurationEditor
      editor.load(owner.runtime)
      editor.loadTiming(owner.requestPolicy)
      editor.loadLaunch(owner.policy)
    }
    let target = page == .requests ? owner.requestScreen : InspectorToolsScreen(owner: owner, page: page)
    if page == .snapshot || page == .callbacks {
      let carried =
        self.page == .requests
        ? lastTestID : (self.page == .callbacks || self.page == .snapshot ? selectedRequestID : nil)
      target.selectedRequestID = carried ?? owner.runtime.requestHistory.first?.id
      if self.page == .callbacks || self.page == .snapshot,
        let prior = navigationController?.viewControllers.dropLast().last as? InspectorToolsScreen,
        prior.page == page, prior.selectedRequestID == target.selectedRequestID
      {
        navigationController?.popToViewController(prior, animated: true)
        return
      }
    }
    if navigationController?.viewControllers.contains(target) == true {
      navigationController?.popToViewController(target, animated: true)
    } else {
      navigationController?.pushViewController(target, animated: true)
    }
  }
  func openWorkspace(_ page: Page, shape: InspectorDrawing.Shape? = nil) {
    let next = InspectorToolsScreen(owner: owner, page: page)
    if page == .draw, shape == nil {
      next.mapTools.savedStar = nil; next.mapTools.starID = nil; next.mapTools.objectID = nil; next.mapTools.objectName = ""; next.mapTools.kind = .point; next.mapTools.vertices = []
    }
    if let shape {
      next.mapTools.savedStar = shape.saved
      next.mapTools.starID = shape.starID
      next.mapTools.objectID = shape.id
      next.mapTools.objectName = shape.name
      next.mapTools.kind = shape.kind
      next.mapTools.vertices = shape.points
    }
    next.mapTools.routePath = mapTools.routePath
    next.mapTools.routeSummary = mapTools.routeSummary
    navigationController?.pushViewController(next, animated: true)
  }
  func openFence(_ page: Page, id: String? = nil, replacingForm: Bool = false) {
    guard let nav = navigationController else { return }
    let next = InspectorToolsScreen(owner: owner, page: page)
    next.sharedLocationTools = locationTools; next.fenceID = id
    if replacingForm && nav.topViewController === self {
      nav.setViewControllers(Array(nav.viewControllers.dropLast()) + [next], animated: true)
    } else {
      nav.pushViewController(next, animated: true)
    }
  }
  func openGuide(_ item: InspectorMapGuide) {
    let detail = InspectorToolsScreen(owner: owner, page: .guide)
    detail.guide = item
    navigationController?.pushViewController(detail, animated: true)
  }
  func applyProfile() {
    guard owner.allowsConfigurationTests else { return }
    let editor = owner.configurationEditor
    guard editor.invalid.isEmpty && editor.timingValid else { editor.error = t("draft_invalid"); return }
    editor.sharing = false
    let changesRuntime = !editor.changedOptions(from: editor.applied).isEmpty
      || InspectorConfigurationEditor.millis(editor.deadline) != owner.requestPolicy.firstFixTimeoutMs
      || (editor.checksStale ? InspectorConfigurationEditor.millis(editor.stale) : nil) != owner.requestPolicy.staleAfterMs
    do {
      if changesRuntime {
        owner.stopToolRequests(); owner.mapScreen.suspend()
        if owner.runtime.hasActiveRequests { editor.sharing = true; return }
        try InspectorConfigurationEditor.apply(editor.draft, to: owner.runtime)
        editor.applyTiming(owner.requestPolicy); editor.applied = editor.draft
      }
      editor.applyLaunch(owner.policy); editor.error = nil
    } catch { editor.error = error.localizedDescription }
    refreshValues()
  }
  func back() {
    view.endEditing(true)
    navigationController?.popViewController(animated: !backToMap)
    if backToMap { showMap() }
  }
  func showMap() { owner.selectTab(0) }
  func pauseForTab() {
    view.endEditing(true)
    stopSearch()
    stopOwned()
  }
  func refreshValues() { if isViewLoaded { updates.objectWillChange.send() } }
  func editRadius() { owner.mapScreen.editRadius(from: self) { [weak self] in self?.refreshValues() } }
  func setDeadline(_ ms: Int) {
    owner.requestPolicy.firstFixTimeoutMs = ms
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
    placeSearch.close()
    addressRequest?.close()
    addressRequest = nil
    geocoder?.close()
    geocoder = nil
  }
  func clearPrivate() {
    locationTools.clear()
    stopSearch()
    lookupPoint = nil; lookupResult = nil; lookupError = nil
    stopOwned()
    sample = nil
    lastTestID = nil
    selectedRequestID = nil
    problem = nil
    status = "idle"
    firstFixSeconds = nil
  }

  func lookupNearby() {
    guard owner.runtime.hasConsent, let point = lookupPoint else { return }
    stopSearch(); lookupError = nil
    do {
      let client = try PuntiviaGeocoder(runtime: owner.runtime); geocoder = client
      addressRequest = try client.lookup(point) { [weak self] result in
        guard let self else { return }
        switch result {
        case .success(let value): self.lookupResult = value
        case .failure(let error): self.lookupError = self.t.problem(error)
        }
        self.stopSearch(); self.refreshValues()
      }
    } catch let e as LocationProblem { lookupError = t.problem(e); stopSearch() } catch { stopSearch() }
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
        if let staleAfterMs {
          continuous = try owner.runtime.watch(
            firstFixTimeoutMs: timeout, staleAfterMs: staleAfterMs,
            freshness: { [weak self] state in
              self?.status = state == .stale ? "stale_interval" : "current"; self?.refreshValues()
            }, listener: handler)
        } else {
          continuous = try owner.runtime.watch(firstFixTimeoutMs: timeout, listener: handler)
        }
      }
      lastTestID = (once ? single : continuous)?.requestID
    } catch let error as LocationProblem { problem = error } catch {}
    refreshValues()
  }
}
