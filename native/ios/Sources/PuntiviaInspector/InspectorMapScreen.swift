import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorMapScreen: UIViewController {
    private unowned let owner: PuntiviaInspectorController
    private let slot = UIView(), card = UIScrollView(), stack = UIStackView()
    private let disclosure = UIButton(type: .system), detail = UILabel(), selection = UILabel()
    private let copyButton = UIButton(type: .system), action = UIButton(type: .system),
        recenter = UIButton(type: .system)
    private var map: PuntiviaMap?, subscription: Subscription?, timer: Timer?
    private var fix: LocationFix?, selected: GeoPoint?, problem: LocationProblem?, mapError: LocationProblem?
    private var expanded = false, live = false, fresh = false, appeared = false, explicitWatch = false
    private var centerOnNextFix = true
    private var mapFailed = false
    var pendingReference = false
    private var t: InspectorText { owner.copy }

    init(owner: PuntiviaInspectorController) {
        self.owner = owner
        super.init(nibName: nil, bundle: nil)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .pvCanvas
        slot.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(slot)
        card.translatesAutoresizingMaskIntoConstraints = false
        card.backgroundColor = .secondarySystemGroupedBackground
        card.layer.cornerRadius = 20
        card.layer.cornerCurve = .continuous
        card.layer.borderWidth = 1 / traitCollection.displayScale
        card.layer.borderColor = UIColor.separator.resolvedColor(with: traitCollection).cgColor
        card.contentInsetAdjustmentBehavior = .never
        card.showsVerticalScrollIndicator = true
        view.addSubview(card)
        stack.axis = .vertical
        stack.spacing = 5
        stack.translatesAutoresizingMaskIntoConstraints = false
        card.addSubview(stack)
        configure(disclosure, id: "details", selector: #selector(toggle))
        disclosure.contentHorizontalAlignment = .fill
        disclosure.titleLabel?.numberOfLines = 0
        stack.addArrangedSubview(disclosure)
        for (label, id) in [(detail, "sample"), (selection, "selection")] {
            label.font = .preferredFont(forTextStyle: .subheadline)
            label.adjustsFontForContentSizeCategory = true
            label.numberOfLines = 0
            label.textColor = .label
            label.accessibilityIdentifier = "puntivia." + id
            stack.addArrangedSubview(label)
        }
        configure(copyButton, id: "copy", selector: #selector(copyPoint))
        copyButton.configuration = button(t("copy"), "doc.on.doc")
        stack.addArrangedSubview(copyButton)
        configure(action, id: "primary", selector: #selector(primary))
        stack.addArrangedSubview(action)
        configure(recenter, id: "recenter", selector: #selector(center))
        if #available(iOS 26.0, *) { recenter.configuration = .glass() } else { recenter.configuration = .filled() }
        recenter.configuration?.image = UIImage(systemName: "location.fill")
        recenter.configuration?.baseForegroundColor = .pvAccent
        recenter.configuration?.baseBackgroundColor = .secondarySystemGroupedBackground
        recenter.configuration?.cornerStyle = .capsule
        recenter.accessibilityLabel = t("recenter")
        recenter.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(recenter)
        let safe = view.safeAreaLayoutGuide
        let preferredWidth = card.widthAnchor.constraint(equalTo: safe.widthAnchor, constant: -28)
        preferredWidth.priority = .defaultHigh
        let preferredHeight = card.heightAnchor.constraint(equalTo: stack.heightAnchor, constant: 18)
        preferredHeight.priority = .defaultHigh
        NSLayoutConstraint.activate([
            slot.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            slot.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            slot.topAnchor.constraint(equalTo: view.topAnchor),
            slot.bottomAnchor.constraint(equalTo: safe.bottomAnchor),
            card.topAnchor.constraint(equalTo: safe.topAnchor, constant: 8),
            card.centerXAnchor.constraint(equalTo: safe.centerXAnchor),
            card.widthAnchor.constraint(lessThanOrEqualToConstant: 450),
            card.widthAnchor.constraint(lessThanOrEqualTo: safe.widthAnchor, constant: -28), preferredWidth,
            card.heightAnchor.constraint(lessThanOrEqualTo: safe.heightAnchor, multiplier: 0.55), preferredHeight,
            stack.topAnchor.constraint(equalTo: card.contentLayoutGuide.topAnchor, constant: 9),
            stack.bottomAnchor.constraint(equalTo: card.contentLayoutGuide.bottomAnchor, constant: -9),
            stack.leadingAnchor.constraint(equalTo: card.contentLayoutGuide.leadingAnchor, constant: 15),
            stack.trailingAnchor.constraint(equalTo: card.contentLayoutGuide.trailingAnchor, constant: -15),
            stack.widthAnchor.constraint(equalTo: card.frameLayoutGuide.widthAnchor, constant: -30),
            recenter.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            recenter.bottomAnchor.constraint(equalTo: safe.bottomAnchor, constant: -34),
            recenter.widthAnchor.constraint(equalToConstant: 48),
            recenter.heightAnchor.constraint(equalToConstant: 48),
        ])
        render()
    }
    private func configure(_ control: UIButton, id: String, selector: Selector) {
        control.accessibilityIdentifier = "puntivia." + id
        control.addTarget(self, action: selector, for: .touchUpInside)
        control.heightAnchor.constraint(greaterThanOrEqualToConstant: 44).isActive = true
    }
    private func button(_ title: String, _ symbol: String) -> UIButton.Configuration {
        var config = UIButton.Configuration.tinted()
        config.title = title
        config.image = UIImage(systemName: symbol)
        config.imagePadding = 7
        config.cornerStyle = .medium
        config.baseForegroundColor = .pvAccent
        return config
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        suspend()
    }
    func resume() {
        loadViewIfNeeded()
        if owner.runtime.hasConsent {
            ensureMap()
            if owner.ready, owner.policy != nil || explicitWatch, !live, problem == nil { start() }
        }
        if timer == nil {
            timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated { self?.render() }
            }
        }
        render()
    }
    func suspend() {
        subscription?.close()
        subscription = nil
        live = false
        fresh = false
        timer?.invalidate()
        timer = nil
        if appeared {
            map?.disappear()
            appeared = false
        }
    }
    func loseAccess() {
        if let error = problem, ["permissionDenied", "servicesDisabled"].contains(error.code) { problem = nil }
        subscription?.close()
        subscription = nil
        live = false
        fresh = false
        map?.clearLocation()
    }
    func closeMap() {
        if appeared { map?.disappear() }
        appeared = false
        map?.close()
        map = nil
        centerOnNextFix = true
    }
    func clearPrivate() {
        suspend()
        closeMap()
        fix = nil
        selected = nil
        problem = nil
        mapError = nil
        mapFailed = false
        pendingReference = false
        if isViewLoaded { render() }
    }
    private func ensureMap() {
        if map == nil && !mapFailed {
            do {
                let surface = try PuntiviaMap(
                    runtime: owner.runtime, onTap: { [weak self] in self?.pick($0, center: false) },
                    onError: { [weak self] in
                        self?.mapError = $0
                        self?.render()
                    })
                surface.onCameraGesture = { [weak self] in self?.centerOnNextFix = false }
                surface.setLabelLanguage(t.usesChineseLabels ? .chinese : .english)
                surface.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
                map = surface
                surface.view.frame = slot.bounds
                surface.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
                slot.addSubview(surface.view)
            } catch let error as LocationProblem {
                mapError = error
                mapFailed = true
            } catch { mapFailed = true }
        }
        if let map, !appeared {
            map.appear()
            appeared = true
        }
        if pendingReference, map != nil {
            pendingReference = false
            let system = owner.runtime.coordinateSystem
            let bd = system == .bd09ll
            if let point = try? GeoPoint(
                latitude: bd ? 39.91510 : 39.90882, longitude: bd ? 116.40390 : 116.39747, coordinateSystem: system)
            {
                pick(point, center: true)
            }
        }
    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) {
            map?.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
            card.layer.borderColor = UIColor.separator.resolvedColor(with: traitCollection).cgColor
        }
    }

    private func pick(_ p: GeoPoint, center: Bool) {
        centerOnNextFix = false
        expanded = true
        do {
            try map?.setPoint(p, center: center)
            selected = p
        } catch let e as LocationProblem { mapError = e } catch {}
        render()
    }
    private func start() {
        live = true
        do {
            subscription = try owner.runtime.watch(firstFixTimeoutMs: 90000) { [weak self] result in
                guard let self, self.live else { return }
                switch result {
                case .success(let sample):
                    self.fix = sample
                    self.fresh = true
                    self.problem = nil
                    do {
                        try self.displayFix(sample)
                    } catch let e as LocationProblem { self.mapError = e } catch {}
                case .failure(let error):
                    self.problem = error
                    self.live = false
                    self.fresh = false
                }
                self.render()
            }
        } catch let error as LocationProblem {
            problem = error
            live = false
        } catch { live = false }
    }
    @objc private func toggle() {
        expanded.toggle()
        render()
    }
    @objc private func copyPoint() {
        if let fix {
            UIPasteboard.general.string = t.point(fix.coordinate)
            UIAccessibility.post(notification: .announcement, argument: t("copied"))
        }
    }
    @objc private func primary() {
        if owner.runtime.hasConsent, owner.runtime.accessKey == nil {
            owner.accessAction()
            return
        }
        guard owner.runtime.hasConsent, owner.authorized, owner.services != false else {
            owner.accessAction()
            return
        }
        if mapError != nil {
            closeMap()
            mapError = nil
            mapFailed = false
        }
        center()
    }
    private func displayFix(_ sample: LocationFix) throws {
        guard let map else { return }
        let center = centerOnNextFix && age(of: sample) < 30
        try map.setLocationFix(sample, center: center)
        if center { centerOnNextFix = false }
    }

    @objc private func center() {
        centerOnNextFix = true
        explicitWatch = true
        problem = nil
        guard owner.ready else {
            owner.accessAction()
            return
        }
        if fresh, let fix, age(of: fix) < 30 {
            do { try displayFix(fix) } catch let error as LocationProblem { mapError = error } catch {}
        }
        owner.refresh()
    }
    private func age(of sample: LocationFix) -> Int64 {
        max(0, (Int64(Date().timeIntervalSince1970 * 1000) - (sample.sampledAtMs ?? sample.receivedAtMs)) / 1000)
    }

    private func render() {
        guard isViewLoaded else { return }
        let allowed = owner.runtime.hasConsent
        let age = fix.map { self.age(of: $0) } ?? 0
        let missingKey = allowed && mapError?.code == "missingKey"
        let state: String
        if !allowed {
            state = "pending"
        } else if missingKey {
            state = "map_error"
        } else if owner.services == false {
            state = "off"
        } else if !owner.authorized {
            state = "denied"
        } else if problem != nil {
            state = "failure"
        } else if fix != nil {
            state = fresh && age < 30 ? "current" : "previous"
        } else {
            state = live ? "searching" : "idle"
        }
        let system = owner.runtime.coordinateSystem.rawValue
        var subtitle = system
        if let fix {
            subtitle = [t.accuracy(fix), age < 2 ? t("fresh") : "\(age) " + t("seconds"), system].joined(
                separator: "  ·  ")
        }
        if (!allowed || !owner.authorized) && !owner.providesAccessControls {
            subtitle = t("permission_hint")
        } else if !allowed {
            subtitle = t("map_notice")
        } else if let mapError {
            subtitle = t("map_error") + " · " + t.problem(mapError)
        } else if let problem {
            subtitle = t.problem(problem)
        } else if owner.authorized && !owner.precise {
            subtitle += " · " + t("approx")
        }
        if missingKey, let mapError { subtitle = t.problem(mapError) }
        var config = UIButton.Configuration.plain()
        config.title = t(state)
        config.subtitle = subtitle
        config.titleAlignment = .leading
        config.image = UIImage(systemName: expanded ? "chevron.up.circle" : "chevron.down.circle")
        config.imagePlacement = .trailing
        config.imagePadding = 12
        config.titlePadding = 3
        config.baseForegroundColor = .label
        config.contentInsets = .init(top: 2, leading: 0, bottom: 2, trailing: 0)
        config.titleTextAttributesTransformer = UIConfigurationTextAttributesTransformer { input in
            var output = input
            output.font = .preferredFont(forTextStyle: .headline)
            return output
        }
        disclosure.configuration = config
        disclosure.accessibilityLabel = t(expanded ? "collapse" : "expand")
        disclosure.accessibilityValue = t(state) + ". " + subtitle
        detail.text = t.sample(fix)
        detail.isHidden = !expanded || !allowed
        selection.text = selected.map { t.row("selection", t.point($0)) }
        selection.isHidden = !expanded || selected == nil
        copyButton.isHidden = !expanded || fix == nil
        let cta =
            !allowed
            ? "grant"
            : missingKey
                ? "health"
                : owner.services == false
                    ? "system_settings"
                    : !owner.authorized ? "enable" : mapError != nil || problem != nil ? "retry" : nil
        action.isHidden =
            cta == nil
            || (!missingKey && (!allowed || !owner.authorized || owner.services == false)
                && !owner.providesAccessControls)
        if let cta { action.configuration = button(t(cta), "arrow.right") }
    }
}
