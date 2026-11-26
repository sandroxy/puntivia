import CoreLocation
import PuntiviaLocation
import UIKit

/// Supply this policy only for a standalone map host. The host owns consent and next-launch preferences.
@MainActor public struct InspectorMapHost {
    public let offerConsentOnLaunch: () -> Bool
    public let requestConsent: (UIViewController, @escaping (Bool) -> Void) -> Void
    public let changeConsent: (Bool) -> Void
    public let preferredSystem: () -> CoordinateSystem
    public let selectSystem: (CoordinateSystem) -> Void
    public let preferredOverseas: (() -> Bool)?
    public let selectOverseas: ((Bool) -> Void)?
    public let consumeColdLaunch: () -> Bool
    public let coldLaunchScheduled: () -> Bool
    public let scheduleColdLaunch: (Bool) -> Void

    public init(
        offerConsentOnLaunch: @escaping () -> Bool = { true },
        requestConsent: @escaping (UIViewController, @escaping (Bool) -> Void) -> Void,
        changeConsent: @escaping (Bool) -> Void, preferredSystem: @escaping () -> CoordinateSystem,
        selectSystem: @escaping (CoordinateSystem) -> Void, consumeColdLaunch: @escaping () -> Bool,
        coldLaunchScheduled: @escaping () -> Bool, scheduleColdLaunch: @escaping (Bool) -> Void,
        preferredOverseas: (() -> Bool)? = nil, selectOverseas: ((Bool) -> Void)? = nil
    ) {
        self.offerConsentOnLaunch = offerConsentOnLaunch
        self.requestConsent = requestConsent
        self.changeConsent = changeConsent
        self.preferredSystem = preferredSystem
        self.selectSystem = selectSystem
        self.preferredOverseas = preferredOverseas
        self.selectOverseas = selectOverseas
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
    let runtime: PuntiviaLocation
    let policy: InspectorMapHost?
    let copy: InspectorText
    private let requestAccess: (() -> Void)?
    private let permission = CLLocationManager()
    private(set) var services: Bool?
    private(set) var foreground = false
    private var checkingServices = 0
    private var askedConsent = false, presentingConsent = false, askedAuthorization = false
    private var diagnostics: Subscription?, consent: Subscription?
    private let dock = UIStackView()
    private(set) lazy var mapScreen = InspectorMapScreen(owner: self)
    private lazy var toolsScreen = InspectorToolsScreen(owner: self, page: .home)
    private lazy var navigation = UINavigationController(rootViewController: toolsScreen)

    public init(
        runtime: PuntiviaLocation, locale: Locale? = nil, mapHost: InspectorMapHost? = nil,
        requestAccess: (() -> Void)? = nil
    ) {
        self.runtime = runtime
        self.policy = mapHost
        self.requestAccess = requestAccess
        self.copy = InspectorText(locale: locale)
        super.init(nibName: nil, bundle: nil)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    public override func viewDidLoad() {
        super.viewDidLoad()
        view.tintColor = .pvAccent
        askedConsent = runtime.hasConsent || !(policy?.offerConsentOnLaunch() ?? false)
        delegate = self
        mapScreen.tabBarItem = UITabBarItem(
            title: copy("map"), image: UIImage(systemName: "map"), selectedImage: UIImage(systemName: "map.fill"))
        navigation.tabBarItem = UITabBarItem(
            title: copy("tools"), image: UIImage(systemName: "slider.horizontal.3"), tag: 1)
        navigation.navigationBar.prefersLargeTitles = true
        viewControllers = [mapScreen, navigation]
        selectedIndex = policy.map { $0.consumeColdLaunch() ? 1 : 0 } ?? 1
        if #available(iOS 18.0, *) { mode = .tabBar }
        if #available(iOS 26.0, *) { tabBarMinimizeBehavior = .never }
        if #available(iOS 18.0, *) { setTabBarHidden(true, animated: false) } else { tabBar.isHidden = true }
        dock.axis = .horizontal
        dock.distribution = .fillEqually
        dock.isLayoutMarginsRelativeArrangement = true
        dock.layoutMargins = .init(top: 5, left: 5, bottom: 5, right: 5)
        dock.backgroundColor = .pvDock
        dock.layer.cornerRadius = 27.5
        dock.translatesAutoresizingMaskIntoConstraints = false
        dock.accessibilityIdentifier = "puntivia.dock"
        for (index, id) in ["map", "tools"].enumerated() {
            let tab = UIButton(type: .system)
            tab.tag = index
            tab.accessibilityIdentifier = "puntivia." + id + "Tab"
            tab.addTarget(self, action: #selector(selectPanel(_:)), for: .touchUpInside)
            dock.addArrangedSubview(tab)
        }
        view.addSubview(dock)
        NSLayoutConstraint.activate([
            dock.widthAnchor.constraint(equalToConstant: 228), dock.heightAnchor.constraint(equalToConstant: 55),
            dock.centerXAnchor.constraint(equalTo: view.safeAreaLayoutGuide.centerXAnchor),
            dock.bottomAnchor.constraint(equalTo: view.safeAreaLayoutGuide.bottomAnchor, constant: -10),
        ])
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
        selectedIndex = sender.tag
        refresh()
    }
    private func updateDock() {
        for case let tab as UIButton in dock.arrangedSubviews {
            let active = selectedIndex == tab.tag
            var config = UIButton.Configuration.filled()
            config.cornerStyle = .capsule
            config.title = copy(tab.tag == 0 ? "map" : "tools")
            config.image = UIImage(systemName: tab.tag == 0 ? "map" : "slider.horizontal.3")
            config.preferredSymbolConfigurationForImage = .init(pointSize: 15)
            config.imagePadding = 5
            config.baseBackgroundColor = active ? .pvSelected : .pvDock
            config.baseForegroundColor = active ? UIColor(red: 0.14, green: 0.24, blue: 0.19, alpha: 1) : .pvDockText
            tab.configuration = config
            tab.accessibilityTraits = active ? [.button, .selected] : .button
        }
    }
    public override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        view.bringSubviewToFront(dock)
    }
    public override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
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
        Task { @MainActor in observations.forEach { $0?.close() } }
    }

    public func disconnect() {
        sleepUI()
        mapScreen.closeMap()
        diagnostics?.close()
        consent?.close()
        diagnostics = nil
        consent = nil
        NotificationCenter.default.removeObserver(self)
    }
    private var visibleTools: InspectorToolsScreen? {
        selectedIndex == 1 ? navigation.topViewController as? InspectorToolsScreen : nil
    }
    var providesAccessControls: Bool { policy != nil || requestAccess != nil }
    var authorized: Bool { [.authorizedAlways, .authorizedWhenInUse].contains(permission.authorizationStatus) }
    var precise: Bool { permission.accuracyAuthorization == .fullAccuracy }
    var ready: Bool { runtime.hasConsent && runtime.accessKey != nil && authorized && services == true }
    var authorizationText: String { copy(authorized ? (precise ? "precise" : "approx") : "denied") }

    @objc private func wake() {
        guard viewIfLoaded?.window != nil else { return }
        foreground = true
        queryServices()
        refresh()
    }
    @objc private func sleepUI() {
        foreground = false
        checkingServices += 1
        services = nil
        mapScreen.suspend()
        visibleTools?.stopSearch()
        visibleTools?.stopOwned()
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
    private func clearPrivate() {
        mapScreen.clearPrivate()
        navigation.viewControllers.compactMap { $0 as? InspectorToolsScreen }.forEach { $0.clearPrivate() }
    }

    func refresh() {
        guard isViewLoaded else { return }
        updateDock()
        if !runtime.hasConsent { clearPrivate() }
        guard foreground else { return }
        if !authorized || services == false {
            mapScreen.loseAccess()
            visibleTools?.stopOwned()
        }
        if selectedIndex == 0 {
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
                selectedIndex = 1
                navigation.setViewControllers(
                    [toolsScreen, InspectorToolsScreen(owner: self, page: .health)], animated: false)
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
    func settings() {
        if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) }
    }
    func showReference(overseas: Bool = false) {
        mapScreen.overseasReference = overseas
        mapScreen.pendingReference = true
        selectedIndex = 0
        refresh()
    }
}
