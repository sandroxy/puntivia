import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorMapScreen: UIViewController {
    private unowned let owner: PuntiviaInspectorController
    private let slot = UIView(), toolbar = UIStackView(), chip = UILabel(), sheet = InspectorMapSheet()
    private let toolbarFade = CAGradientLayer()
    private let deviceMarker = UIView(), selectedMarker = UIView()
    private var headingWatch: Subscription?, bearing: Double?
    private let detail = UILabel(), selection = UILabel()
    private let copyButton = UIButton(type: .system), copyPick = UIButton(type: .system)
    private let recenter = UIButton(type: .system), north = UIButton(type: .system)
    private let deviceAddressLine = UIButton(type: .system), pickedAddressLine = UIButton(type: .system)
    private let deviceAddress = InspectorAddress(), pickedAddress = InspectorAddress()
    private var map: PuntiviaMap?, subscription: Subscription?, timer: Timer?
    private var fix: LocationFix?, selected: GeoPoint?, problem: LocationProblem?, mapError: LocationProblem?
    private var expanded: Bool { sheet.expanded }
    private var live = false, fresh = false, appeared = false, explicitWatch = false
    private var centerOnNextFix = true, initialZoom = true
    private var pendingFocus: GeoPoint?
    private var presentedOnMap = false, focusScheduled = false
    private var satellite = false, referenceArea = false
    private var mapFailed = false
    var pendingReference = false, overseasReference = false
    private var t: InspectorText { owner.copy }

    init(owner: PuntiviaInspectorController) {
        self.owner = owner
        super.init(nibName: nil, bundle: nil)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .pvCanvas
        slot.accessibilityIdentifier = "puntivia.surface"
        slot.accessibilityLabel = t("map")
        slot.isAccessibilityElement = true
        slot.accessibilityTraits = [.allowsDirectInteraction]
        slot.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(slot)
        for (marker, id, label) in [
            (deviceMarker, "deviceMarker", "device_point"), (selectedMarker, "selectedMarker", "selection"),
        ] {
            marker.accessibilityIdentifier = "puntivia." + id
            marker.accessibilityLabel = t(label)
            marker.accessibilityTraits = .image
            marker.isAccessibilityElement = true
            marker.isUserInteractionEnabled = false
            marker.isHidden = true
            view.addSubview(marker)
        }
        let gradient = UIView()
        gradient.isUserInteractionEnabled = false
        gradient.accessibilityElementsHidden = true
        gradient.translatesAutoresizingMaskIntoConstraints = false
        gradient.layer.addSublayer(toolbarFade)
        view.addSubview(gradient)
        view.addSubview(toolbar)
        toolbar.translatesAutoresizingMaskIntoConstraints = false
        toolbar.axis = .horizontal
        toolbar.alignment = .center
        toolbar.accessibilityIdentifier = "puntivia.toolbar"
        toolbar.addArrangedSubview(InspectorStyle.brand())
        toolbar.addArrangedSubview(UIView())
        chip.font = .preferredFont(forTextStyle: .caption1)
        chip.textColor = .pvInk
        chip.textAlignment = .center
        chip.backgroundColor = .pvSurface
        chip.layer.cornerRadius = 18
        chip.clipsToBounds = true
        chip.accessibilityIdentifier = "puntivia.crs"
        toolbar.addArrangedSubview(chip)
        view.addSubview(sheet)
        sheet.accessibilityIdentifier = "puntivia.sheet"
        sheet.translatesAutoresizingMaskIntoConstraints = false
        sheet.onDetent = { [weak self] in self?.render() }
        for (label, id) in [(detail, "sample"), (selection, "selection")] {
            label.font = UIFontMetrics(forTextStyle: .subheadline).scaledFont(
                for: .monospacedSystemFont(ofSize: 14, weight: .regular))
            label.adjustsFontForContentSizeCategory = true
            label.numberOfLines = 0
            label.textColor = .pvInk
            label.accessibilityIdentifier = "puntivia." + id
            sheet.details.addArrangedSubview(label)
        }
        for (line, id) in [(deviceAddressLine, "deviceAddress"), (pickedAddressLine, "pickedAddress")] {
            line.accessibilityIdentifier = "puntivia." + id
            line.contentHorizontalAlignment = .leading
            line.titleLabel?.font = .preferredFont(forTextStyle: .subheadline)
            line.titleLabel?.numberOfLines = 0
            line.addTarget(self, action: #selector(retryAddress(_:)), for: .touchUpInside)
            sheet.details.addArrangedSubview(line)
        }
        configure(copyPick, id: "copyPick", selector: #selector(copySelection))
        copyPick.configuration = button(t("copy_pick"), "doc.on.doc")
        configure(copyButton, id: "copy", selector: #selector(copyPoint))
        copyButton.configuration = button(t("copy"), "doc.on.doc")
        [copyPick, copyButton].forEach(sheet.details.addArrangedSubview)
        configure(sheet.primary, id: "primary", selector: #selector(primary))
        configure(recenter, id: "recenter", selector: #selector(center))
        configure(north, id: "north", selector: #selector(resetNorth))
        InspectorStyle.capsule(north, title: t("north_symbol"), symbol: "location.north.fill")
        north.configuration?.imagePlacement = .bottom
        north.configuration?.imagePadding = 1
        north.configuration?.preferredSymbolConfigurationForImage = .init(pointSize: 14)
        north.configuration?.contentInsets = .zero
        north.accessibilityLabel = t("north_reset")
        for control in [north, recenter] {
            control.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(control)
        }
        let safe = view.safeAreaLayoutGuide
        let width = sheet.widthAnchor.constraint(equalTo: safe.widthAnchor, constant: -32)
        width.priority = .defaultHigh
        NSLayoutConstraint.activate([
            slot.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            slot.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            slot.topAnchor.constraint(equalTo: view.topAnchor),
            slot.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            gradient.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            gradient.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            gradient.topAnchor.constraint(equalTo: view.topAnchor),
            gradient.bottomAnchor.constraint(equalTo: toolbar.bottomAnchor),
            toolbar.topAnchor.constraint(equalTo: safe.topAnchor), toolbar.heightAnchor.constraint(equalToConstant: 55),
            toolbar.leadingAnchor.constraint(equalTo: safe.leadingAnchor, constant: 16),
            toolbar.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            chip.widthAnchor.constraint(equalToConstant: 88), chip.heightAnchor.constraint(equalToConstant: 38),
            sheet.centerXAnchor.constraint(equalTo: safe.centerXAnchor),
            sheet.widthAnchor.constraint(lessThanOrEqualTo: safe.widthAnchor, constant: -32),
            sheet.widthAnchor.constraint(lessThanOrEqualToConstant: 490), width,
            sheet.bottomAnchor.constraint(equalTo: safe.bottomAnchor, constant: -76),
            recenter.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            recenter.bottomAnchor.constraint(equalTo: sheet.topAnchor, constant: -8),
            recenter.heightAnchor.constraint(equalToConstant: 48),
            recenter.widthAnchor.constraint(greaterThanOrEqualToConstant: 48),
            north.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            north.topAnchor.constraint(equalTo: toolbar.bottomAnchor, constant: 7),
            north.widthAnchor.constraint(equalToConstant: 49), north.heightAnchor.constraint(equalToConstant: 49),
        ])
        render()
    }
    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        sheet.resize(available: view.safeAreaLayoutGuide.layoutFrame.height)
        toolbarFade.frame = CGRect(origin: .zero, size: CGSize(width: view.bounds.width, height: toolbar.frame.maxY))
        let paper = UIColor.pvCanvas.resolvedColor(with: traitCollection)
        toolbarFade.colors = [paper.withAlphaComponent(0.93).cgColor, paper.withAlphaComponent(0.0).cgColor]
        scheduleFocus()
    }
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        presentedOnMap = true
        scheduleFocus()
    }
    private func configure(_ control: UIButton, id: String, selector: Selector) {
        control.accessibilityIdentifier = "puntivia." + id
        control.addTarget(self, action: selector, for: .touchUpInside)
        let touchHeight = control.heightAnchor.constraint(greaterThanOrEqualToConstant: 44)
        touchHeight.priority = UILayoutPriority(999)
        touchHeight.isActive = true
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
        presentedOnMap = false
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
        stopHeading()
        deviceAddress.clear()
        pickedAddress.clear()
        subscription?.close()
        subscription = nil
        live = false
        fresh = false
        timer?.invalidate()
        timer = nil
        pendingFocus = nil
        if appeared {
            map?.disappear()
            appeared = false
        }
    }
    func loseAccess() {
        stopHeading()
        deviceAddress.clear()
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
        initialZoom = true
        pendingFocus = nil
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
                    runtime: owner.runtime, onTap: { [weak self] in self?.pick($0) },
                    onError: { [weak self] in
                        self?.mapError = $0
                        self?.render()
                    })
                surface.onCameraChanged = { [weak self] in self?.updateCompass() }
                surface.onCameraGesture = { [weak self] in
                    self?.centerOnNextFix = false
                    self?.pendingFocus = nil
                    self?.initialZoom = false
                }
                surface.onLongPress = { [weak self] in self?.pick($0) }
                surface.onReady = { [weak self] in self?.scheduleFocus() }
                try surface.setBasemap(satellite ? .satellite : .standard)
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
            scheduleFocus()
        }
        if pendingReference, map != nil {
            pendingReference = false
            let system = owner.runtime.coordinateSystem
            let bd = system == .bd09ll
            if let point = try? GeoPoint(
                latitude: overseasReference ? 35.68124 : bd ? 39.91510 : 39.90882,
                longitude: overseasReference ? 139.76712 : bd ? 116.40390 : 116.39747,
                coordinateSystem: overseasReference ? .wgs84 : system)
            {
                pick(point)
            }
        }
    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) {
            map?.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
        }
    }

    private func pick(_ point: GeoPoint) {
        guard let map else { return }
        do {
            try map.setPoint(point, center: false)
            centerOnNextFix = false
            pickedAddress.clear()
            selected = point
            sheet.scroll.setContentOffset(.zero, animated: false)
            updateArea()
            render()
            pendingFocus = point
            scheduleFocus()
        } catch let error as LocationProblem { mapError = error; render() } catch {}
    }
    var showsSatellite: Bool { satellite }
    var showsReferenceArea: Bool { referenceArea }
    func toggleSatellite() {
        satellite.toggle()
        try? map?.setBasemap(satellite ? .satellite : .standard)
    }
    func toggleArea() {
        referenceArea.toggle()
        updateArea()
    }
    private func updateArea() {
        if referenceArea, let selected {
            try? map?.setTargetArea(center: selected, radiusMeters: 500)
        } else {
            map?.clearTargetArea()
        }
    }
    private func scheduleFocus() {
        guard pendingFocus != nil, presentedOnMap, !focusScheduled else { return }
        focusScheduled = true
        DispatchQueue.main.async { [weak self] in
            guard let self else { return }
            self.applyFocus()
            self.focusScheduled = false
        }
    }
    private func applyFocus() {
        guard let point = pendingFocus, let map, map.isReady, appeared, presentedOnMap, owner.foreground,
            view.window != nil
        else { return }
        view.layoutIfNeeded()
        let safe = view.safeAreaLayoutGuide.layoutFrame
        guard slot.bounds.width > 0, sheet.frame.width > 0 else { return }
        let anchor = slot.convert(CGPoint(x: safe.midX, y: (toolbar.frame.maxY + sheet.settledTop) / 2), from: view)
        pendingFocus = nil
        do { try map.moveCamera(to: point, zoom: initialZoom && selected == nil ? 16 : nil, anchor: anchor) } catch let
            error as LocationProblem
        { mapError = error } catch {}
        initialZoom = false
        updateCompass()
    }
    private func stopHeading() {
        headingWatch?.close()
        headingWatch = nil
        bearing = nil
        try? map?.setDeviceHeading(nil)
    }
    private func start() {
        live = true
        do {
            subscription = try owner.runtime.watch(
                firstFixTimeoutMs: 90000, staleAfterMs: 30000,
                freshness: { [weak self] health in
                    if health == .stale { self?.fresh = false; try? self?.map?.setDeviceHeading(nil); self?.render() }
                }
            ) { [weak self] result in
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
                    self.stopHeading()
                    self.problem = error
                    self.live = false
                    self.fresh = false
                }
                self.render()
            }
            if live {
                headingWatch = try owner.runtime.observeDeviceHeading { [weak self] degrees in
                    guard let self else { return }
                    self.bearing = degrees
                    try? self.map?.setDeviceHeading(self.fresh ? degrees : nil)
                }
            }
        } catch let error as LocationProblem {
            problem = error
            live = false
        } catch { live = false }
    }
    @objc private func copySelection() {
        guard let selected else { return }
        UIPasteboard.general.string = t.point(selected)
        UIAccessibility.post(notification: .announcement, argument: t("copied"))
    }
    @objc private func resetNorth() { map?.resetNorth(); updateCompass() }
    private func updateCompass() {
        slot.accessibilityValue = map?.centerPoint.map(t.point)
        placeMarker(selectedMarker, point: selected, pin: true)
        placeMarker(deviceMarker, point: owner.ready ? fix?.coordinate : nil, pin: false)
        north.isHidden = map == nil
        let degrees = map?.northAngle ?? 0
        north.imageView?.transform = CGAffineTransform(rotationAngle: degrees * .pi / 180)
        north.accessibilityValue = "\(Int(degrees.rounded()))°"
    }
    private func placeMarker(_ marker: UIView, point: GeoPoint?, pin: Bool) {
        guard let point, let map, let at = try? map.screenPosition(of: point), slot.bounds.contains(at) else {
            marker.isHidden = true
            return
        }
        let center = slot.convert(at, to: view)
        marker.frame = CGRect(x: center.x - 12, y: center.y - (pin ? 32 : 16), width: 24, height: 32)
        marker.isHidden = false
    }
    @objc private func retryAddress(_ sender: UIButton) {
        let state = sender === deviceAddressLine ? deviceAddress : pickedAddress
        if state.failed { state.clear(); render() }
    }
    private func showAddress(_ line: UIButton, _ state: InspectorAddress, point: GeoPoint?, device: Bool) {
        guard let point, expanded, appeared, let map, owner.runtime.hasConsent else { line.isHidden = true; return }
        state.update(map: map, point: point, device: device) { [weak self] in self?.render() }
        line.isHidden = false
        line.setTitle(t.row("address", state.address ?? t(state.failed ? "address_missing" : "address_loading")), for: .normal)
        line.isUserInteractionEnabled = state.failed
        line.accessibilityTraits = state.failed ? .button : .staticText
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
        try map.setLocationFix(sample, center: false)
        try map.setDeviceHeading(age(of: sample) < 30 ? bearing : nil)
        if centerOnNextFix && age(of: sample) < 30 {
            centerOnNextFix = false
            pendingFocus = sample.coordinate
            scheduleFocus()
        }
    }
    private var usableFix: Bool { owner.ready && fresh && fix.map { age(of: $0) < 30 } == true }
    @objc private func center() {
        if selected != nil {
            map?.clearPoint()
            pickedAddress.clear()
            selected = nil
            updateArea()
            centerOnNextFix = false
            pendingFocus = nil
            render()
            if !usableFix { return }
        }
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
        let picked = allowed && selected != nil
        let shown = picked ? selected : fix?.coordinate
        let system = shown?.coordinateSystem ?? owner.runtime.coordinateSystem
        chip.text = system == .gcj02 ? "GCJ-02" : system == .bd09ll ? "BD-09LL" : "WGS-84"
        sheet.mode.text = t(picked ? "manual_selection" : "live_location")
        sheet.title.text = t(picked ? "selection" : state)
        var subtitle = fix == nil ? t("no_fix") : age < 2 ? t("fresh") : "\(age) " + t("seconds")
        if picked, let selected {
            if appeared, let map {
                pickedAddress.update(map: map, point: selected, device: false) { [weak self] in self?.render() }
            }
            subtitle = pickedAddress.address ?? t.point(selected)
        } else if (!allowed || !owner.authorized) && !owner.providesAccessControls {
            subtitle = t("permission_hint")
        } else if !allowed {
            subtitle = t("map_notice")
        } else if let error = mapError ?? problem {
            subtitle = t.problem(error)
        } else if owner.authorized && !owner.precise {
            subtitle += " · " + t("approx")
        }
        sheet.subtitle.text = subtitle
        sheet.hint.text = t(expanded ? "collapse_short" : "expand_short") + (expanded ? "  ⌃" : "  ⌄")
        sheet.unit.text = t("accuracy")
        sheet.metric.isHidden =
            picked || !owner.authorized || owner.services == false || fix?.horizontalAccuracyMeters == nil
        if let accuracy = fix?.horizontalAccuracyMeters {
            sheet.readout.text = String(format: "%.0f m", locale: t.locale, accuracy)
        }
        sheet.header.accessibilityLabel = t(expanded ? "collapse" : "expand")
        sheet.header.accessibilityValue = [sheet.title.text ?? "", subtitle].joined(separator: ". ")
        var lines = t.sample(fix).components(separatedBy: "\n")
        if let bearing, usableFix {
            lines.insert(t.row("device_heading", String(format: "%.0f°", locale: t.locale, bearing)), at: 1)
        }
        detail.text = lines.joined(separator: "\n")
        detail.isHidden = picked || !allowed
        selection.text = picked ? selected.map(t.point) : nil
        if picked, let selected, referenceArea {
            var rows = [t.point(selected), t.row("target_range", "500 m")]
            if let fix, owner.ready, let meters = try? selected.distance(to: fix.coordinate) {
                rows.append(t.row("target_distance", String(format: "%.0f m", locale: t.locale, meters)))
            }
            selection.text = rows.joined(separator: "\n")
        }
        selection.isHidden = !picked
        showAddress(pickedAddressLine, pickedAddress, point: picked ? selected : nil, device: false)
        showAddress(
            deviceAddressLine, deviceAddress, point: !picked && owner.ready ? fix?.coordinate : nil, device: true)
        copyPick.isHidden = !picked
        copyButton.isHidden = picked || fix == nil || !allowed
        let label = t(usableFix ? "return_device" : "end_selection")
        InspectorStyle.capsule(recenter, title: picked ? label : nil, symbol: "scope")
        recenter.accessibilityLabel = picked ? label : t("recenter")
        let cta: String? =
            !allowed
            ? "grant"
            : missingKey
                ? "health"
                : owner.services == false
                    ? "system_settings"
                    : !owner.authorized ? "enable" : mapError != nil || problem != nil ? "retry" : nil
        sheet.primary.isHidden =
            picked || cta == nil
            || (!missingKey && (!allowed || !owner.authorized || owner.services == false)
                && !owner.providesAccessControls)
        if let cta { sheet.primary.configuration = button(t(cta), "arrow.right") }
        updateCompass()
    }
}
