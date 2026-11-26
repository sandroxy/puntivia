import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorToolsScreen: UITableViewController {
    enum Page: String {
        case home = "tools"
        case requests, systems, health
    }
    private struct Row {
        let id: String, title: String
        var detail: String? = nil, symbol: String? = nil
        var action: (() -> Void)? = nil
        var navigation = false
    }
    private unowned let owner: PuntiviaInspectorController
    private let page: Page
    private var sections = [[Row]]()
    private var single: Subscription?, continuous: Subscription?
    private var geocoder: PuntiviaGeocoder?, addressRequest: Subscription?
    private var referenceAddress: String?
    private var sample: LocationFix?, problem: LocationProblem?
    private var status = "idle", timeout = 90000
    private var t: InspectorText { owner.copy }

    init(owner: PuntiviaInspectorController, page: Page) {
        self.owner = owner
        self.page = page
        super.init(style: .insetGrouped)
        title = owner.copy(page == .home ? "tools_title" : page.rawValue)
        navigationItem.largeTitleDisplayMode = page == .home ? .always : .never
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
    override func viewDidLoad() {
        super.viewDidLoad()
        tableView.backgroundColor = .pvCanvas
        tableView.contentInset.bottom = 80
        tableView.verticalScrollIndicatorInsets.bottom = 80
        if page == .home { navigationItem.titleView = InspectorStyle.brand() }
        tableView.rowHeight = UITableView.automaticDimension
        tableView.estimatedRowHeight = 58
        tableView.register(UITableViewCell.self, forCellReuseIdentifier: "row")
        tableView.register(InspectorRequestCell.self, forCellReuseIdentifier: "requests")
    }
    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        refreshValues()
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        stopSearch()
        stopOwned()
    }
    func stopOwned() {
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
        stopSearch()
        referenceAddress = nil
        stopOwned()
        sample = nil
        problem = nil
        status = "idle"
    }

    func refreshValues() {
        guard isViewLoaded else { return }
        var groups = [[Row]]()
        switch page {
        case .home:
            let links: [(Page, String, String)] = [
                (.requests, "requests_sub", "waveform.path.ecg"), (.systems, "systems_sub", "mappin.and.ellipse"),
                (.health, "health_sub", "clock.arrow.circlepath"),
            ]
            for (destination, hint, symbol) in links {
                groups.append([
                    Row(
                        id: destination.rawValue, title: t(destination.rawValue),
                        detail: destination == .requests
                            ? t("latest_first") + " · " + t.firstFixTime(owner.runtime.recentDiagnostics) : t(hint),
                        symbol: symbol,
                        action: { [weak self] in
                            guard let self else { return }
                            self.navigationController?.pushViewController(
                                InspectorToolsScreen(owner: self.owner, page: destination), animated: true)
                        }, navigation: true)
                ])
            }
            if owner.policy == nil { groups.append([Row(id: "passive", title: t("about"))]) }
        case .requests:
            groups = [
                [Row(id: "information", title: problem.map(t.problem) ?? t(status), detail: t.sample(sample))],
                [
                    control("locate", single == nil ? "once" : "cancel_once", "location") { $0.run(once: true) },
                    control("watch", continuous == nil ? "watch" : "stop", "waveform") { $0.run(once: false) },
                    Row(
                        id: "deadline", title: t("deadline"), detail: "\(timeout/1000) " + t("seconds"),
                        action: { [weak self] in
                            guard let self else { return }
                            self.timeout = self.timeout == 90000 ? 15000 : 90000
                            self.refreshValues()
                        }),
                ],
            ]
        case .systems:
            var states = [Row(id: "session", title: t("session"), detail: owner.runtime.coordinateSystem.rawValue)]
            if let policy = owner.policy {
                states.append(
                    Row(
                        id: "system", title: t("next"), detail: policy.preferredSystem().rawValue,
                        action: { [weak self] in self?.chooseSystem() }))
            }
            states.append(
                Row(id: "overseas", title: t("overseas"), detail: t(owner.runtime.allowsOverseas ? "on" : "off")))
            if let preference = owner.policy?.preferredOverseas, let select = owner.policy?.selectOverseas {
                states.append(
                    Row(
                        id: "nextOverseas", title: t("next_overseas"), detail: t(preference() ? "on" : "off"),
                        action: { [weak self] in
                            select(!preference()); self?.refreshValues()
                        }))
            }
            groups = [
                states,
                [
                    control("reference", "reference", "mappin.and.ellipse") { $0.owner.showReference() },
                    control("basemap", owner.mapScreen.showsSatellite ? "base_standard" : "base_satellite", "map") {
                        $0.owner.mapScreen.toggleSatellite(); $0.refreshValues()
                    },
                    control("area", owner.mapScreen.showsReferenceArea ? "area_clear" : "area_action", "circle.dashed")
                    {
                        $0.owner.mapScreen.toggleArea(); $0.refreshValues()
                    },
                ],
            ]
            groups.append([Row(id: "lookup", title: t("reference_address"),
                               detail: addressRequest == nil ? referenceAddress : t("address_loading"),
                               action: { [weak self] in self?.lookupReference() })])
            if owner.runtime.allowsOverseas {
                groups[1].append(control("tokyo", "tokyo", "mappin") { $0.owner.showReference(overseas: true) })
            }
        case .health:
            groups = [
                [
                    Row(
                        id: "consent", title: t("consent"),
                        detail: t(owner.runtime.hasConsent ? "granted" : "pending")),
                    Row(id: "access", title: t("access"), detail: owner.authorizationText),
                    Row(
                        id: "service", title: t("service"),
                        detail: t(owner.services.map { $0 ? "on" : "off" } ?? "unknown")),
                    Row(
                        id: "key", title: t("ak"),
                        detail: t(owner.runtime.accessKey == nil ? "missing" : "configured")),
                ]
            ]
            var actions = [control("settings", "settings", "gearshape") { $0.owner.settings() }]
            if let policy = owner.policy {
                actions.insert(
                    control("grant", owner.runtime.hasConsent ? "withdraw" : "grant", "hand.raised") {
                        if $0.owner.runtime.hasConsent {
                            policy.changeConsent(false)
                            $0.owner.refresh()
                        } else {
                            $0.owner.askConsent()
                        }
                    }, at: 0)
            }
            groups.append(actions)
            if let policy = owner.policy {
                groups.append([
                    Row(
                        id: "cold", title: t(policy.coldLaunchScheduled() ? "cold_on" : "cold"),
                        detail: t("cold_hint"),
                        action: { [weak self] in
                            policy.scheduleColdLaunch(!policy.coldLaunchScheduled())
                            self?.refreshValues()
                        })
                ])
            }
            groups.append([
                Row(id: "diagnostics", title: t("history"), detail: t.timeline(owner.runtime.recentDiagnostics))
            ])
        }
        // Keep focus and scroll position when the runtime emits unrelated events.
        let old = sections
        sections = groups
        if old.map(\.count) != groups.map(\.count) {
            tableView.reloadData()
            return
        }
        for (section, rows) in groups.enumerated() {
            for (index, row) in rows.enumerated()
            where row.title != old[section][index].title || row.detail != old[section][index].detail {
                let path = IndexPath(row: index, section: section)
                if let cell = tableView.cellForRow(at: path) { configure(cell, row) }
            }
        }
        tableView.performBatchUpdates(nil)
    }
    private func control(
        _ id: String, _ key: String, _ symbol: String, _ action: @escaping (InspectorToolsScreen) -> Void
    ) -> Row {
        Row(id: id, title: t(key), symbol: symbol, action: { [weak self] in if let self { action(self) } })
    }
    private func configure(_ cell: UITableViewCell, _ row: Row) {
        if let hero = cell as? InspectorRequestCell {
            hero.update(
                title: row.title, caption: t("latest_first"), time: t.firstFixTime(owner.runtime.recentDiagnostics))
            return
        }
        var config = cell.defaultContentConfiguration()
        config.text = row.title
        config.secondaryText = row.detail
        config.textProperties.numberOfLines = 0
        config.secondaryTextProperties.numberOfLines = 0
        config.textProperties.color = row.action != nil && !row.navigation ? .pvAccent : .label
        config.textProperties.color = .pvInk
        config.secondaryTextProperties.color = .pvMuted
        config.image = row.symbol.flatMap { UIImage(systemName: $0) }
        config.imageProperties.tintColor = .pvAccent
        if page == .home {
            let art = row.id == "systems" ? "systems" : row.id == "health" ? "diagnostic" : "chart"
            config.image = InspectorStyle.art(art)
            config.imageProperties.maximumSize = CGSize(width: 65, height: 60)
            config.directionalLayoutMargins = .init(top: 17, leading: 14, bottom: 17, trailing: 14)
        }
        cell.backgroundColor = .pvSurface
        cell.contentConfiguration = config
        cell.accessoryType = row.navigation ? .disclosureIndicator : .none
        cell.accessibilityIdentifier = "puntivia." + row.id
        cell.isAccessibilityElement = true
        cell.accessibilityLabel = row.title
        cell.accessibilityValue = row.detail
        cell.accessibilityTraits = row.action == nil ? .staticText : .button
        cell.selectionStyle = row.action == nil ? .none : .default
    }
    override func numberOfSections(in tableView: UITableView) -> Int { sections.count }
    override func tableView(_ tableView: UITableView, numberOfRowsInSection section: Int) -> Int {
        sections[section].count
    }
    override func tableView(_ tableView: UITableView, cellForRowAt path: IndexPath) -> UITableViewCell {
        let row = sections[path.section][path.row]
        let reuse = page == .home && row.id == "requests" ? "requests" : "row"
        let cell = tableView.dequeueReusableCell(withIdentifier: reuse, for: path)
        configure(cell, row)
        return cell
    }
    override func tableView(_ tableView: UITableView, didSelectRowAt path: IndexPath) {
        tableView.deselectRow(at: path, animated: true)
        sections[path.section][path.row].action?()
    }
    private func lookupReference() {
        guard owner.runtime.hasConsent else { owner.askConsent(); return }
        stopSearch()
        do {
            let bd = owner.runtime.coordinateSystem == .bd09ll
            let point = try GeoPoint(latitude: bd ? 39.91510 : 39.90882, longitude: bd ? 116.40390 : 116.39747,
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
        } catch let error as LocationProblem { referenceAddress = t.problem(error); stopSearch() } catch { stopSearch() }
        refreshValues()
    }
    private func chooseSystem() {
        guard let policy = owner.policy else { return }
        let sheet = UIAlertController(title: t("selected_system"), message: nil, preferredStyle: .alert)
        for system in [CoordinateSystem.gcj02, .bd09ll] {
            sheet.addAction(
                UIAlertAction(title: system.rawValue, style: .default) { [weak self] _ in
                    policy.selectSystem(system)
                    self?.refreshValues()
                })
        }
        sheet.addAction(UIAlertAction(title: t("later"), style: .cancel))
        present(sheet, animated: true)
    }
    private func run(once: Bool) {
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
                        ? "permissionDenied" : owner.services == false ? "servicesDisabled" : "checkingPermission"
            problem = LocationProblem(code, stage: "preflight")
            refreshValues()
            owner.accessAction()
            return
        }
        problem = nil
        status = "waiting"
        let handler: PuntiviaLocation.Listener = { [weak self] result in
            guard let self else { return }
            switch result {
            case .success(let fix):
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
