import CoreLocation
import PuntiviaLocation
import PuntiviaMap
import UIKit

/// Supply this policy only for a standalone map host. The host owns consent and next-launch preferences.
@MainActor public struct InspectorMapHost {
    public let offerConsentOnLaunch: () -> Bool
    public let requestConsent: (UIViewController, @escaping (Bool) -> Void) -> Void
    public let changeConsent: (Bool) -> Void
    public let preferredSystem: () -> CoordinateSystem
    public let selectSystem: (CoordinateSystem) -> Void
    public let temporaryPrecisionPurposeKey: String?
    public let requestIndoorAuthorization: (() -> Void)?
    public let preferredOverseas: (() -> Bool)?
    public let selectOverseas: ((Bool) -> Void)?
    /// Host-owned restore targets. Nil leaves the corresponding launch preference unchanged.
    public let preferredSystemBaseline: CoordinateSystem?
    public let preferredOverseasBaseline: Bool?
    public let consumeColdLaunch: () -> Bool
    public let coldLaunchScheduled: () -> Bool
    public let scheduleColdLaunch: (Bool) -> Void

    public init(
        offerConsentOnLaunch: @escaping () -> Bool = { true },
        requestConsent: @escaping (UIViewController, @escaping (Bool) -> Void) -> Void,
        changeConsent: @escaping (Bool) -> Void, preferredSystem: @escaping () -> CoordinateSystem,
        selectSystem: @escaping (CoordinateSystem) -> Void, consumeColdLaunch: @escaping () -> Bool,
        coldLaunchScheduled: @escaping () -> Bool, scheduleColdLaunch: @escaping (Bool) -> Void,
        preferredOverseas: (() -> Bool)? = nil, selectOverseas: ((Bool) -> Void)? = nil,
        requestIndoorAuthorization: (() -> Void)? = nil, temporaryPrecisionPurposeKey: String? = nil,
        preferredSystemBaseline: CoordinateSystem? = nil, preferredOverseasBaseline: Bool? = nil
    ) {
        self.temporaryPrecisionPurposeKey = temporaryPrecisionPurposeKey
        self.offerConsentOnLaunch = offerConsentOnLaunch
        self.requestConsent = requestConsent
        self.changeConsent = changeConsent
        self.preferredSystem = preferredSystem
        self.selectSystem = selectSystem
        self.requestIndoorAuthorization = requestIndoorAuthorization
        self.preferredOverseas = preferredOverseas
        self.selectOverseas = selectOverseas
        self.preferredSystemBaseline = preferredSystemBaseline
        self.preferredOverseasBaseline = preferredOverseasBaseline
        self.consumeColdLaunch = consumeColdLaunch
        self.coldLaunchScheduled = coldLaunchScheduled
        self.scheduleColdLaunch = scheduleColdLaunch
    }
}

/// Present from any host. Without a map-host policy the first screen passively observes the supplied runtime.
@MainActor
public final class PuntiviaInspectorController: UITabBarController, UITabBarControllerDelegate,
    CLLocationManagerDelegate
{
    public override var supportedInterfaceOrientations: UIInterfaceOrientationMask { .allButUpsideDown }
    let configurationEditor = InspectorConfigurationEditor()
    let mapPreferences: InspectorMapPreferences
    let requestPolicy = InspectorRequestPolicy()
    let drawings = InspectorDrawing()
    lazy var fences = InspectorGeofences(owner: self)
    let stars = InspectorStars()
    var placeDrafts = [String: InspectorPlaceDraft]()
    var regionQueries = [String: InspectorRegionQuery]()
    private var mapWorkspaces = [String: InspectorMapLab]()
    let runtime: PuntiviaLocation
    let policy: InspectorMapHost?
    let display: InspectorDisplay
    lazy var offlineMaps = InspectorOfflineMaps(owner: self)
    lazy var backgroundTask = InspectorBackgroundTask(owner: self)
    let history: InspectorHistory
    private(set) var copy: InspectorText
    private let requestAccess: (() -> Void)?
    private let permission = CLLocationManager()
    private(set) var services: Bool?
    private(set) var foreground = false
    private var checkingServices = 0
    private var askedConsent = false, presentingConsent = false, askedAuthorization = false
    private var diagnostics: Subscription?, consent: Subscription?
    private let dock = InspectorDock()
    private let dockMaterial = UIVisualEffectView()
    private lazy var dockClearance = dock.bottomAnchor.constraint(lessThanOrEqualTo: view.safeAreaLayoutGuide.bottomAnchor)
    private let readingEdge = UIView()
    private let readingFade = CAGradientLayer()
    private var lastPanel: Int?
    private(set) var coldTools = false
    private(set) lazy var mapScreen = InspectorMapScreen(owner: self)
    private lazy var mapNavigation = UINavigationController(rootViewController: mapScreen)
    var mapIsVisible: Bool { selectedIndex == 0 && mapNavigation.topViewController === mapScreen }
    lazy var requestScreen = InspectorToolsScreen(owner: self, page: .requests)
    private lazy var toolsScreen = InspectorToolsScreen(owner: self, page: .home)
    private lazy var navigation = UINavigationController(rootViewController: toolsScreen)
    private lazy var historyNavigation = UINavigationController(rootViewController: InspectorToolsScreen(owner: self, page: .history))
    private lazy var settingsNavigation = UINavigationController(rootViewController: InspectorToolsScreen(owner: self, page: .application))
    private let tabNames = ["map", "tools", "history", "application"]
    private let tabIcons = ["map", "tools", "history", "settings"]
    private var toolScreens: [InspectorToolsScreen] {
        [mapNavigation, navigation, historyNavigation, settingsNavigation].flatMap { $0.viewControllers.compactMap { $0 as? InspectorToolsScreen } }
    }

    let allowsConfigurationTests: Bool

    public init(
        runtime: PuntiviaLocation, locale: Locale? = nil, mapHost: InspectorMapHost? = nil,
        allowsConfigurationTests: Bool = false, displayEnvironment: InspectorDisplayEnvironment? = nil,
        requestAccess: (() -> Void)? = nil
    ) {
        self.runtime = runtime
        self.policy = mapHost
        self.allowsConfigurationTests = mapHost != nil || allowsConfigurationTests
        self.requestAccess = requestAccess
        let environment = displayEnvironment ?? InspectorDisplayEnvironment(language: { locale })
        display = InspectorDisplay(embedded: mapHost == nil || displayEnvironment != nil, source: environment)
        history = InspectorHistory(runtime: runtime, persistent: mapHost != nil && displayEnvironment == nil)
        mapPreferences = InspectorMapPreferences(persistent: mapHost != nil && displayEnvironment == nil)
        self.copy = InspectorText(locale: display.locale)
        super.init(nibName: nil, bundle: nil)
        history.taskForObservation = { [weak self] sample, configuration in self?.backgroundTask.observe(sample, configuration: configuration) }
        if mapHost != nil {
            do { try InspectorConfigurationEditor.apply(InspectorConfigurationEditor.current(runtime), to: runtime) }
            catch { configurationEditor.error = error.localizedDescription }
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    public override func viewDidLoad() {
        super.viewDidLoad()
        overrideUserInterfaceStyle = display.appearance
        view.tintColor = display.accent
        askedConsent = runtime.hasConsent || !(policy?.offerConsentOnLaunch() ?? false)
        delegate = self
        mapScreen.tabBarItem = UITabBarItem(
            title: copy("map"), image: UIImage(systemName: "map"), selectedImage: UIImage(systemName: "map.fill"))
        navigation.tabBarItem = UITabBarItem(
            title: copy("tools"), image: UIImage(systemName: "slider.horizontal.3"), tag: 1)
        historyNavigation.tabBarItem = UITabBarItem(title: copy("history"), image: UIImage(systemName: "clock"), tag: 2)
        settingsNavigation.tabBarItem = UITabBarItem(title: copy("application"), image: UIImage(systemName: "gearshape"), tag: 3)
        [mapNavigation, navigation, historyNavigation, settingsNavigation].forEach { $0.setNavigationBarHidden(true, animated: false) }
        viewControllers = [mapNavigation, navigation, historyNavigation, settingsNavigation]
        coldTools = policy?.consumeColdLaunch() ?? false
        selectedIndex = policy == nil || coldTools ? 1 : 0
        if #available(iOS 18.0, *) { mode = .tabBar }
        if #available(iOS 26.0, *) { tabBarMinimizeBehavior = .never }
        if #available(iOS 18.0, *) { setTabBarHidden(true, animated: false) } else { tabBar.isHidden = true }
        dock.axis = .horizontal
        dock.distribution = .fillEqually
        dock.isLayoutMarginsRelativeArrangement = true
        dock.layoutMargins = .init(top: 4, left: 4, bottom: 4, right: 4)
        dock.backgroundColor = display.palette.dock
        dock.layer.cornerRadius = 32
        dockMaterial.isUserInteractionEnabled = false
        dockMaterial.layer.cornerRadius = 32
        dockMaterial.clipsToBounds = true
        dockMaterial.translatesAutoresizingMaskIntoConstraints = false
        dock.layer.shadowColor = UIColor.black.cgColor
        dock.layer.shadowRadius = 6
        dock.layer.shadowOffset = CGSize(width: 0, height: 2)
        dock.translatesAutoresizingMaskIntoConstraints = false
        dock.accessibilityIdentifier = "puntivia.dock"
        for (index, id) in tabNames.enumerated() {
            let tab = UIButton(type: .system)
            tab.tag = index
            tab.accessibilityIdentifier = "puntivia." + id + "Tab"
            tab.addTarget(self, action: #selector(selectPanel(_:)), for: .touchUpInside)
            dock.addArrangedSubview(tab)
        }
        dock.insertSubview(dockMaterial, at: 0)
        dock.installLens(above: dockMaterial)
        dock.commit = { [weak self] index in self?.selectTab(index) }
        NotificationCenter.default.addObserver(self, selector: #selector(updateDockMaterial),
            name: UIAccessibility.reduceTransparencyStatusDidChangeNotification, object: nil)
        updateDockMaterial()
        readingFade.name = "puntivia.readingFade"
        readingEdge.layer.addSublayer(readingFade)
        view.addSubview(readingEdge)
        view.addSubview(dock)
        NSLayoutConstraint.activate([
            dock.widthAnchor.constraint(lessThanOrEqualTo: view.safeAreaLayoutGuide.widthAnchor, constant: -32),
            dock.heightAnchor.constraint(equalToConstant: 64),
            dock.centerXAnchor.constraint(equalTo: view.safeAreaLayoutGuide.centerXAnchor),
            dockMaterial.topAnchor.constraint(equalTo: dock.topAnchor),
            dockMaterial.bottomAnchor.constraint(equalTo: dock.bottomAnchor),
            dockMaterial.leadingAnchor.constraint(equalTo: dock.leadingAnchor),
            dockMaterial.trailingAnchor.constraint(equalTo: dock.trailingAnchor),
            dockClearance,
            dock.bottomAnchor.constraint(lessThanOrEqualTo: view.bottomAnchor, constant: -23),
        ])
        let preferredWidth = dock.widthAnchor.constraint(equalToConstant: 360)
        preferredWidth.priority = .defaultHigh; preferredWidth.isActive = true
        let bottomPreference = dock.bottomAnchor.constraint(equalTo: view.bottomAnchor, constant: -23)
        bottomPreference.priority = .defaultHigh; bottomPreference.isActive = true
        updateDock()
        permission.delegate = self
        diagnostics = runtime.observeDiagnostics { [weak self] in self?.visibleTools?.refreshValues() }
        consent = runtime.observeConsent { [weak self] granted in
            guard let self else { return }
            if !granted {
                self.askedConsent = true
                self.clearPrivate()
            }
            self.refresh()
        }
        NotificationCenter.default.addObserver(
            self, selector: #selector(wake), name: UIApplication.didBecomeActiveNotification, object: nil)
        NotificationCenter.default.addObserver(
            self, selector: #selector(sleepUI), name: UIApplication.willResignActiveNotification, object: nil)
    }
    @objc private func selectPanel(_ sender: UIButton) {
        selectTab(sender.tag)
    }
    func selectTab(_ index: Int) {
        if index == 0 { mapNavigation.popToRootViewController(animated: false) }
        guard index != selectedIndex else { return }
        view.endEditing(true)
        (selectedViewController as? UINavigationController)?.viewControllers
            .compactMap { $0 as? InspectorToolsScreen }.forEach { $0.pauseForTab() }
        selectedIndex = index
        refresh()
    }
    @objc private func updateDockMaterial() {
        let solid = UIAccessibility.isReduceTransparencyEnabled
        dock.backgroundColor = solid ? display.palette.dock : .clear
        InspectorGlass.apply(to: dockMaterial, solidColor: display.palette.dock)
        dock.updateLens(display.palette)
    }
    private func updateDock() {
        guard lastPanel != selectedIndex else { return }
        let animate = lastPanel != nil && dock.window != nil && !UIAccessibility.isReduceMotionEnabled
        lastPanel = selectedIndex
        updateDockMaterial()
        updateReadingFade()
        positionSelection(animated: animate)
        for case let tab as UIButton in dock.arrangedSubviews {
            let active = selectedIndex == tab.tag
            let ink = (active ? display.palette.selectedInk : display.palette.dockText).resolvedColor(with: traitCollection)
            var config = UIButton.Configuration.plain()
            config.cornerStyle = .capsule
            config.title = copy(tabNames[tab.tag])
            config.image = InspectorStyle.icon(tabIcons[tab.tag], size: 18)
            config.titleTextAttributesTransformer = .init { attributes in
                var value = attributes
                value.font = InspectorStyle.text(12, .semibold)
                value.foregroundColor = ink
                return value
            }
            config.titleLineBreakMode = .byClipping
            config.contentInsets = .init(top: 4, leading: 3, bottom: 4, trailing: 3)
            config.preferredSymbolConfigurationForImage = .init(pointSize: 15)
            config.imagePlacement = .top
            config.imagePadding = 3
            config.baseForegroundColor = ink
            config.imageColorTransformer = .init { _ in ink }
            tab.tintAdjustmentMode = .normal
            tab.configuration = config
            tab.titleLabel?.numberOfLines = 1
            tab.titleLabel?.adjustsFontSizeToFitWidth = true
            tab.titleLabel?.minimumScaleFactor = 0.75
            tab.accessibilityTraits = active ? [.button, .selected] : .button
        }
    }
    var inheritedStyle: UIUserInterfaceStyle {
        let supplied = display.source.appearance()
        return supplied == .unspecified ? view.window?.traitCollection.userInterfaceStyle ?? .light : supplied
    }
    func applyDisplay() {
        copy = InspectorText(locale: display.locale)
        overrideUserInterfaceStyle = display.appearance
        view.tintColor = display.accent
        lastPanel = nil
        updateDock()
        mapScreen.updateDisplay()
        toolScreens.forEach { $0.refreshValues() }
    }
    private func positionSelection(animated: Bool) {
        dock.position(at: selectedIndex, animated: animated)
    }
    func bottomCover(at viewportBottom: CGFloat) -> CGFloat {
        guard let window = view.window else { return max(23, view.safeAreaInsets.bottom + 8) + 64 }
        guard !dock.isHidden else { return view.safeAreaInsets.bottom }
        // GeometryReader can run while the tab controller still has the map's larger clearance.
        let top = view.convert(CGPoint(x: 0, y: view.bounds.maxY - max(23, view.safeAreaInsets.bottom + 8) - 64), to: window).y
        return max(0, viewportBottom - top)
    }
    // Only reading surfaces fade out. Never cover attribution or the SDK scale on the map.
    private func updateReadingFade() {
        guard dock.superview === view else { return }
        let clearance: CGFloat = mapIsVisible ? -36 : -8
        if dockClearance.constant != clearance { dockClearance.constant = clearance }
        let base = UIColor.pvEnvironmentBottom.resolvedColor(with: traitCollection)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        readingEdge.isHidden = mapIsVisible || dock.isHidden
        // Keep the moving page visible through the entire lens. Only soften the
        // home-indicator area, without allowing taps to leak into obscured rows.
        readingFade.colors = [base.withAlphaComponent(0).cgColor, base.withAlphaComponent(0.58).cgColor]
        let height = max(0, view.bounds.maxY - dock.frame.midY)
        readingEdge.frame = CGRect(x: 0, y: dock.frame.midY, width: view.bounds.width, height: height)
        let edgeHeight = min(height, max(16, view.safeAreaInsets.bottom))
        readingFade.frame = CGRect(x: 0, y: height - edgeHeight, width: readingEdge.bounds.width, height: edgeHeight)
        if view.subviews.dropLast().last !== readingEdge {
            view.insertSubview(readingEdge, belowSubview: dock)
        }
        CATransaction.commit()
    }
    public override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        dock.layer.shadowOpacity = UIAccessibility.isReduceTransparencyEnabled ? 0 : 0.08
        dock.layer.shadowPath = UIBezierPath(roundedRect: dock.bounds, cornerRadius: 32).cgPath
        dock.layoutIfNeeded()
        positionSelection(animated: false)
        view.bringSubviewToFront(dock)
        updateReadingFade()
    }
    public override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        applyDisplay()
        if UIApplication.shared.applicationState == .active { wake() }
    }
    public override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if isBeingDismissed || isMovingFromParent || navigationController?.isBeingDismissed == true {
            disconnect()
        } else {
            sleepUI()
        }
    }

    deinit {
        let observations = [diagnostics, consent]
        let history = history
        Task { @MainActor in observations.forEach { $0?.close() }; history.close() }
    }

    public func disconnect() {
        toolScreens.forEach { $0.detachContent() }
        sleepUI()
        fences.stop(reason: "hostClosed")
        backgroundTask.stop(reason: "background_host_ended")
        offlineMaps.close()
        closeMapWorkspaces()
        history.close()
        toolScreens.forEach { $0.locationTools.leave() }
        mapScreen.closeMap()
        diagnostics?.close()
        consent?.close()
        diagnostics = nil
        consent = nil
        NotificationCenter.default.removeObserver(self)
    }
    private var visibleTools: InspectorToolsScreen? {
        (selectedViewController as? UINavigationController)?.topViewController as? InspectorToolsScreen
    }
    var providesAccessControls: Bool { policy != nil || requestAccess != nil }
    var authorized: Bool { [.authorizedAlways, .authorizedWhenInUse].contains(permission.authorizationStatus) }
    var authorization: CLAuthorizationStatus { permission.authorizationStatus }
    var precise: Bool { permission.accuracyAuthorization == .fullAccuracy }
    var ready: Bool { runtime.hasConsent && runtime.accessKey != nil && authorized && services == true }
    var hasTemporaryPrecisionPurpose: Bool {
        guard let key = policy?.temporaryPrecisionPurposeKey,
              let descriptions = Bundle.main.object(forInfoDictionaryKey: "NSLocationTemporaryUsageDescriptionDictionary") as? [String: String] else { return false }
        return !(descriptions[key]?.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ?? true)
    }

    @objc private func wake() {
        guard viewIfLoaded?.window != nil else { return }
        foreground = true
        queryServices()
        refresh()
    }
    @objc private func sleepUI() {
        backgroundTask.save(force: true)
        foreground = false
        checkingServices += 1
        services = nil
        mapScreen.suspend()
        visibleTools?.stopSearch()
        stopToolRequests()
    }
    private func queryServices() {
        guard foreground else { return }
        checkingServices += 1
        let generation = checkingServices
        DispatchQueue.global(qos: .userInitiated).async {
            let enabled = CLLocationManager.locationServicesEnabled()
            DispatchQueue.main.async { [weak self] in
                guard let self, self.foreground, self.checkingServices == generation else { return }
                self.services = enabled
                self.refresh()
            }
        }
    }
    nonisolated public func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        Task { @MainActor [weak self] in
            self?.queryServices()
            self?.refresh()
        }
    }
    public func tabBarController(_ tabBarController: UITabBarController, didSelect viewController: UIViewController) {
        refresh()
    }
    func stopToolRequests() {
        requestScreen.stopOwned()
        toolScreens.filter { $0 !== requestScreen }.forEach {
            $0.stopOwned()
        }
    }
    private func clearPrivate() {
        backgroundTask.stop(reason: "background_access_ended")
        offlineMaps.close()
        fences.stop(reason: "consentWithdrawn"); closeMapWorkspaces(); drawings.clear()
        mapPreferences.clear()
        configurationEditor.reset()
        requestScreen.clearPrivate()
        mapScreen.clearPrivate()
        toolScreens.forEach { $0.clearPrivate() }
    }

    func refresh() {
        guard isViewLoaded else { return }
        updateDock()
        guard foreground else { return }
        if !authorized || services == false {
            backgroundTask.stop(reason: "background_access_ended")
            mapScreen.loseAccess()
            toolScreens.forEach { $0.locationTools.clear() }
            stopToolRequests()
        }
        if mapIsVisible {
            if !runtime.hasConsent, policy != nil, !askedConsent {
                askedConsent = true
                askConsent()
            } else if runtime.hasConsent, runtime.accessKey != nil, policy != nil,
                permission.authorizationStatus == .notDetermined,
                !askedAuthorization
            {
                askedAuthorization = true
                permission.requestWhenInUseAuthorization()
            }
            mapScreen.resume()
        } else {
            mapScreen.suspend()
            visibleTools?.refreshValues()
        }
    }
    func askConsent() {
        guard let policy else {
            requestAccess?()
            return
        }
        guard !presentingConsent else { return }
        askedConsent = true
        presentingConsent = true
        policy.requestConsent(self) { [weak self] value in
            guard let self else { return }
            self.presentingConsent = false
            policy.changeConsent(value)
            self.refresh()
        }
    }
    func accessAction() {
        if runtime.hasConsent, runtime.accessKey == nil {
            if selectedIndex == 0 {
                selectedIndex = 3
                if let root = settingsNavigation.viewControllers.first {
                    settingsNavigation.setViewControllers([root, InspectorToolsScreen(owner: self, page: .components)], animated: false)
                }
                refresh()
            }
            return
        }
        guard runtime.hasConsent else {
            askConsent()
            return
        }
        if policy == nil {
            requestAccess?()
            return
        }
        if permission.authorizationStatus == .notDetermined {
            permission.requestWhenInUseAuthorization()
        } else if !authorized || services == false {
            settings()
        }
    }
    func leaveInspector() {
        if let navigationController, navigationController.topViewController === self {
            navigationController.popViewController(animated: true)
        } else { dismiss(animated: true) }
    }
    func showNearby(_ point: GeoPoint, _ result: PlaceAddress?) {
        let detail = InspectorToolsScreen(owner: self, page: .nearby)
        detail.lookupPoint = point; detail.lookupResult = result
        mapNavigation.pushViewController(detail, animated: true); refresh()
        if result == nil { detail.lookupNearby() }
    }
    private var mapPointSearch: InspectorPlaceSearch?
    func openMapPreferences() {
        mapNavigation.pushViewController(InspectorToolsScreen(owner: self, page: .mapSettings), animated: true)
        refresh()
    }
    func openPointSearch(_ place: InspectorPlace? = nil) {
        let detail = InspectorToolsScreen(owner: self, page: .mapSearch)
        if let search = mapPointSearch { detail.placeSearch = search }
        else { mapPointSearch = detail.placeSearch; detail.placeSearch.centerDraftID = "mapSearchCenter" }
        if let place, detail.placeSearch.center?.id != place.id {
            detail.placeSearch.edited(); detail.placeSearch.center = place
            placeDrafts["mapSearchCenter"] = InspectorPlaceDraft(owner: self, place: place)
        }
        if place != nil { detail.placeSearch.scope = 0 }
        mapNavigation.pushViewController(detail, animated: true)
        refresh()
    }
    func openPointRoute(_ place: InspectorPlace) {
        let detail = InspectorToolsScreen(owner: self, page: .routes)
        let state = detail.mapTools
        do {
            try state.setEndpoint(start: false, place: place)
            placeDrafts["routeDestination"] = InspectorPlaceDraft(owner: self, place: place)
            if let current = mapScreen.currentPlace {
                try state.setEndpoint(start: true, place: current)
                placeDrafts["routeOrigin"] = InspectorPlaceDraft(owner: self, place: current)
                placeDrafts["routeOrigin"]?.usesCurrentLocation = true
            } else { state.clearOrigin(); placeDrafts.removeValue(forKey: "routeOrigin") }
            mapNavigation.pushViewController(detail, animated: true)
            refresh()
        } catch let error as LocationProblem { mapScreen.showNotification(copy.problem(error), kind: .error) }
        catch { mapScreen.showNotification(error.localizedDescription, kind: .error) }
    }
    func mapTools(for page: InspectorToolsScreen.Page) -> InspectorMapLab {
        let family = [.routes, .navConditions].contains(page) ? "routes"
            : page == .mapSearch ? "places"
            : page.isMapSample ? "examples" : "objects"
        if let workspace = mapWorkspaces[family] { return workspace }
        let workspace = InspectorMapLab(owner: self); mapWorkspaces[family] = workspace; return workspace
    }
    private func closeMapWorkspaces() { mapWorkspaces.values.forEach { $0.close() } }
    func openRegionGeometry(_ shape: InspectorDrawing.Shape) {
        let next = InspectorToolsScreen(owner: self, page: .regionGeometry)
        next.geometry = shape
        mapNavigation.pushViewController(next, animated: true)
        refresh()
    }
    func openMapTool(_ page: InspectorToolsScreen.Page) {
        if let existing = navigation.viewControllers.compactMap({ $0 as? InspectorToolsScreen }).first(where: { $0.page == page }) {
            navigation.popToViewController(existing, animated: selectedIndex == 1)
        } else { navigation.pushViewController(InspectorToolsScreen(owner: self, page: page), animated: selectedIndex == 1) }
        selectTab(1)
    }
    func projectMap() {
        selectTab(0)
    }
    func settings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }

}
