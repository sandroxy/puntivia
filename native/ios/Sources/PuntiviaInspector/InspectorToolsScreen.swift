import PuntiviaLocation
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
    private var sample: LocationFix?, problem: LocationProblem?
    private var status = "idle", timeout = 90000
    private var t: InspectorText { owner.copy }

    init(owner: PuntiviaInspectorController, page: Page) {
        self.owner = owner
        self.page = page
        super.init(style: .insetGrouped)
        title = owner.copy(page.rawValue)
        navigationItem.largeTitleDisplayMode = page == .home ? .always : .never
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
    override func viewDidLoad() {
        super.viewDidLoad()
        tableView.backgroundColor = .pvCanvas
        tableView.rowHeight = UITableView.automaticDimension
        tableView.estimatedRowHeight = 58
        tableView.register(UITableViewCell.self, forCellReuseIdentifier: "row")
    }
    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)
        refreshValues()
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        stopOwned()
    }
    func stopOwned() {
        if single != nil || continuous != nil { status = "cancelled" }
        single?.close()
        continuous?.close()
        single = nil
        continuous = nil
    }
    func clearPrivate() {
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
                        id: destination.rawValue, title: t(destination.rawValue), detail: t(hint), symbol: symbol,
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
            groups = [states, [control("reference", "reference", "mappin.and.ellipse") { $0.owner.showReference() }]]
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
        var config = cell.defaultContentConfiguration()
        config.text = row.title
        config.secondaryText = row.detail
        config.textProperties.numberOfLines = 0
        config.secondaryTextProperties.numberOfLines = 0
        config.textProperties.color = row.action != nil && !row.navigation ? .pvAccent : .label
        config.image = row.symbol.flatMap { UIImage(systemName: $0) }
        config.imageProperties.tintColor = .pvAccent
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
        let cell = tableView.dequeueReusableCell(withIdentifier: "row", for: path)
        configure(cell, sections[path.section][path.row])
        return cell
    }
    override func tableView(_ tableView: UITableView, didSelectRowAt path: IndexPath) {
        tableView.deselectRow(at: path, animated: true)
        sections[path.section][path.row].action?()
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
