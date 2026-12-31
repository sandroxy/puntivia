import PuntiviaLocation
import PuntiviaMap
import SwiftUI
import UIKit

final class ToolUpdates: ObservableObject {}

@MainActor final class InspectorToolsScreen: UIViewController {
  enum Page: String {
    case home = "tools", history, application, access = "access_tab"
    case recordingLibrary = "recording_library"
    case historyEvents = "history_events"
    case historyDiagnostics = "history_diagnostics", historyRecord = "history_record"
    case backgroundDetail = "background_detail"
    case backgroundRecords = "background_records"
    case fenceArchive = "fence_archive", fenceRecord = "fence_record"
    case fenceDetail = "fence_detail", components = "runtime_components"
    case placePicker = "place_picker", stars, twoPointDistance = "two_point_distance"
    case geocoding, reverseGeocoding = "reverse_geocoding", coordinateConversion = "coordinate_conversion"
    case nearby = "map_address_details"
    case navConditions = "nav_conditions"
    case mapSettings = "map_settings"
    case preferences, samples = "capability_samples"
    case requests, health, settings, snapshot, callbacks
    case attached = "attached_result", fences = "fence_monitor", services = "provider_services"
    case sampleCluster = "sample_cluster", sampleHeat = "sample_heat", sampleTrace = "sample_trace"
    case sampleProjection = "sample_projection", sampleFavorites = "sample_favorites", sampleQuery = "sample_query"
    case sampleHotspot = "sample_hotspot"
    case sampleStartup = "sample_startup"
    case regionGeometry = "region_geometry"
    var isMapSample: Bool { [.sampleCluster, .sampleHeat, .sampleTrace].contains(self) }
    case mapLab = "map_lab", mapSearch = "map_search", routes = "route_preview", offline = "offline_maps"
  }
  unowned let owner: PuntiviaInspectorController
  let page: Page
  var queryPreset = ""
  var geometry: InspectorDrawing.Shape?
  var savedHistory: InspectorSavedHistory?
  var historyRecord: InspectorHistoryRecord?
  var historyLink = InspectorHistoryLink(InspectorHistoryFilter())
  var backgroundID: String?
  var taskHistory: InspectorHistoryQuery?
  let backToMap: Bool
  let updates = ToolUpdates()
  let notification = InspectorNotification()
  lazy var mapTools = owner.mapTools(for: page)
  lazy var placeSearch = InspectorPlaceSearch(owner: owner)
  let distancePair = InspectorPointPair()
  var selectionTitle: String?
  var placeSelection: ((InspectorPlace) -> Void)?
  var pickerDraft: InspectorPlaceDraft?
  private lazy var ownLocationTools = InspectorLocationServices(screen: self)
  var locationTools: InspectorLocationServices { ownLocationTools }
  lazy var hotspotSample = InspectorHotspotSample(screen: self)
  lazy var runtimeInfo = InspectorRuntimeInfo(owner: owner)
  var fenceID: String?
  var fenceRecord: InspectorFenceRun?
  func openFenceRecord(_ record: InspectorFenceRun) {
    owner.fences.journal.select(region: record.region, record: record.id)
    let next = InspectorToolsScreen(owner: owner, page: .fenceRecord); next.fenceRecord = record
    navigationController?.pushViewController(next, animated: true)
  }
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
  var showsToolNavigation: Bool {
    page != .home || owner.policy == nil || navigationController?.viewControllers.first !== self
  }
  var observed: [DiagnosticEvent] { owner.runtime.recentDiagnostics }

  init(owner: PuntiviaInspectorController, page: Page, backToMap: Bool = false) {
    self.backToMap = backToMap
    self.owner = owner
    self.page = page
    super.init(nibName: nil, bundle: nil)
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  private weak var pageHost: UIHostingController<InspectorToolsPage?>?
  override func viewDidLoad() {
    super.viewDidLoad()
    view.backgroundColor = .pvCanvas
    let content = UIHostingController<InspectorToolsPage?>(rootView: InspectorToolsPage(screen: self))
    pageHost = content
    content.view.backgroundColor = .pvCanvas
    addChild(content)
    content.view.frame = view.bounds
    content.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    view.addSubview(content.view)
    content.didMove(toParent: self)
    content.view.addGestureRecognizer(InspectorKeyboardDismissGesture())
  }
  // SwiftUI can still reconcile a published change after UIKit removes this controller.
  // Drop the view graph while the unowned inspector and its services are still alive.
  func detachContent() {
    guard let pageHost, pageHost.rootView != nil else { return }
    pageHost.rootView = nil
    pageHost.view.setNeedsLayout()
    pageHost.view.layoutIfNeeded()
  }
  override func didMove(toParent parent: UIViewController?) {
    super.didMove(toParent: parent)
    if parent == nil { detachContent() }
  }
  override func viewWillAppear(_ animated: Bool) {
    super.viewWillAppear(animated)
    if let pageHost, pageHost.rootView == nil {
      pageHost.rootView = InspectorToolsPage(screen: self)
    }
    if page == .history { owner.history.all.poll() }
    if page == .historyDiagnostics { owner.history.requests.poll() }
    if page == .backgroundRecords { taskHistory?.poll() }
    if [.mapLab, .routes].contains(page) || page.isMapSample { mapTools.open(on: self) }
    refreshValues()
  }
  override func viewWillDisappear(_ animated: Bool) {
    super.viewWillDisappear(animated)
    view.endEditing(true)
    if page == .sampleHotspot { hotspotSample.stop() }
    if isMovingFromParent || isBeingDismissed || (page == .requests && owner.policy != nil) { stopOwned() }
    if isMovingFromParent || isBeingDismissed {
      mapTools.leave(page); stopSearch(); locationTools.leave()
    }
  }
  func pickPlace(id: String, title: String, place: InspectorPlace?, choose: @escaping (InspectorPlace) -> Void) {
    let next = InspectorToolsScreen(owner: owner, page: .placePicker)
    next.pickerDraft = owner.placeDraft(id, place: place)
    next.placeSearch = next.pickerDraft!.search
    next.selectionTitle = title; next.placeSelection = choose
    navigationController?.pushViewController(next, animated: true)
  }
  func historyParent(_ id: String) -> InspectorToolsScreen? {
    navigationController?.viewControllers.compactMap { $0 as? InspectorToolsScreen }
        .first { $0.historyRecord?.id == id }
  }
  func openHistory(_ record: InspectorHistoryRecord, link: InspectorHistoryLink) {
    guard owner.runtime.hasConsent else { return }
    if record.isRequest, let parent = historyParent(record.id) {
      navigationController?.popToViewController(parent, animated:true)
      return
    }
    let next = InspectorToolsScreen(owner: owner, page: .historyRecord)
    next.historyRecord = record
    next.historyLink = link
    next.selectionTitle = t(record.isRequest ? "request_detail" : "receipt_detail")
    navigationController?.pushViewController(next, animated: true)
  }
  func openRequestHistory(_ evidence: InspectorRequestEvidence, matching: Bool) {
    guard owner.runtime.hasConsent else { return }
    let next = InspectorToolsScreen(owner: owner, page: .backgroundRecords)
    let filter = evidence.link.reports(for:evidence.id,matching:matching)
    let text = InspectorHistoryText(t:t)
    next.selectionTitle = t("history_request_samples")
    let title = text.summary(evidence.request) + " · " + text.date(evidence.request.receivedAtMs,precise:true)
    next.taskHistory = owner.history.query(task:filter.task,title:title,request:evidence.id,initial:filter)
    next.taskHistory?.openRequests = evidence.link.open
    navigationController?.pushViewController(next, animated: true)
  }
  func openBackgroundDetail(_ run: InspectorBackgroundTask.Run) {
    let next = InspectorToolsScreen(owner: owner, page: .backgroundDetail)
    next.backgroundID = run.id
    navigationController?.pushViewController(next, animated: true)
  }
  func openBackgroundHistory(_ run: InspectorBackgroundTask.Run) {
    let next = InspectorToolsScreen(owner: owner, page: .backgroundRecords)
    next.taskHistory = owner.history.query(task: run.id,
      title: t("background_started") + " · " + t.clock(Date(timeIntervalSince1970: run.started / 1000)))
    navigationController?.pushViewController(next, animated: true)
  }
  func open(_ page: Page) {
    if [.mapLab, .mapSearch, .routes].contains(page) { owner.openMapTool(page); return }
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
  func openWorkspace(_ page: Page) {
    let next = InspectorToolsScreen(owner: owner, page: page)
    next.mapTools.routePath = mapTools.routePath
    next.mapTools.routeSummary = mapTools.routeSummary
    navigationController?.pushViewController(next, animated: true)
  }
  func openFence(_ page: Page, id: String? = nil) {
    let next = InspectorToolsScreen(owner: owner, page: page)
    next.fenceID = id
    navigationController?.pushViewController(next, animated: true)
  }
  func openQuery(_ preset: String, title: String) {
    let next = InspectorToolsScreen(owner: owner, page: .sampleQuery)
    next.queryPreset = preset; next.selectionTitle = title
    navigationController?.pushViewController(next, animated: true)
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
  func refreshValues() {
    if isViewLoaded {
      updates.objectWillChange.send()
    }
  }
  func editRadius() { owner.mapScreen.editRadius(from: self) { [weak self] in self?.refreshValues() } }
  func setDeadline(_ ms: Int) {
    owner.requestPolicy.firstFixTimeoutMs = ms
    refreshValues()
  }
  func privacy() {
    if owner.runtime.hasConsent {
      let alert = UIAlertController(title: t("withdraw"), message: t("privacy_withdraw_confirm"), preferredStyle: .alert)
      alert.addAction(UIAlertAction(title: t("cancel"), style: .cancel))
      alert.addAction(UIAlertAction(title: t("withdraw"), style: .destructive) { [weak self] _ in
        guard let self else { return }
        self.owner.policy?.changeConsent(false)
        self.owner.refresh()
      })
      alert.view.tintColor = owner.display.accent
      alert.view.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
      present(alert, animated: true)
    } else {
      owner.askConsent()
    }
  }
  func stopOwned() {
    if page == .sampleHotspot { hotspotSample.stop() }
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
    if page == .sampleHotspot { hotspotSample.clear() }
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
