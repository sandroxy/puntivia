import BaiduMapAPI_Map
import PuntiviaLocation
import PuntiviaMap
import UIKit

@MainActor final class InspectorMapScreen: UIViewController, UIGestureRecognizerDelegate {
    private unowned let owner: PuntiviaInspectorController
    private let slot = UIView(), toolbar = UIStackView(), sheet = InspectorMapSheet()
    private let toolbarFade = CAGradientLayer()
    private let blank = UIStackView(), blankTitle = UILabel(), blankNote = UILabel(), needle = UIImageView()
    private let readings = InspectorMapReadings()
    private let deviceMarker = UIView(), selectedMarker = UIView()
    private var headingWatch: Subscription?, bearing: Double?
    private let recenter = UIButton(type: .system), north = UIButton(type: .system)
    private var recenterPresentation: RecenterPresentation?
    private struct RecenterPresentation: Equatable {
        let title: String?
        let symbol: String
        let loading: Bool
    }
    private let deviceAddress = InspectorAddress(), pickedAddress = InspectorAddress()
    private(set) var map: PuntiviaMap?
    private var timer: Timer?
    private let workspaces = NSHashTable<InspectorMapLab>.weakObjects()
    private weak var drawing: InspectorMapLab?
    private let drawingCrosshair = UIImageView()
    private let drawingPanel = UIStackView(), drawingTitle = UILabel(), drawingNote = UILabel()
    private let drawingSave = UIButton(type: .system), drawingCancel = UIButton(type: .system)
    private let drawingAdd = UIButton(type: .system), drawingUndo = UIButton(type: .system)
    private var recenterToSheet: NSLayoutConstraint!, recenterBesideSheet: NSLayoutConstraint!, recenterToDrawing: NSLayoutConstraint!
    private var workspaceFocus: ((PuntiviaMap) throws -> Void)?
    private var context = InspectorMapContext.device
    var selectedPlace: BasemapPlace? { context.place }
    var inspectedAddress: PlaceAddress? { selected == nil ? deviceAddress.result : pickedAddress.result }
    private(set) var fix: LocationFix?
    var selectedCoordinate: GeoPoint? { owner.runtime.hasConsent ? selected : nil }
    private var selected: GeoPoint? { context.point }
    private var problem: LocationProblem?, mapError: LocationProblem?
    private var expanded: Bool { sheet.expanded }
    private var fresh = false, appeared = false, explicitWatch = false
    private lazy var requests = InspectorMapRequests(runtime: owner.runtime, policy: owner.requestPolicy) { [weak self] event in
        self?.receive(event)
    }
    private var live: Bool { requests.running }
    private var centerOnNextFix = true
    private var pendingFocus: (point: GeoPoint, zoom: Double?)?
    private var presentedOnMap = false, focusScheduled = false
    private var viewportRequest: (GeoPoint?, Double?)?
    private var footerHeight: CGFloat = -1, footerBottom: CGFloat = -1
    var viewportReadback: String {
        guard let map, map.isReady, let point = map.centerPoint, let zoom = map.zoomLevel else { return t("unknown") }
        return t.point(point) + String(format: " · %.1f", zoom)
    }
    func showViewport(_ target: GeoPoint?, zoom: Double?) throws {
        if let zoom, !zoom.isFinite || !(4...21).contains(zoom) {
            throw LocationProblem("invalidZoom", stage: "camera")
        }
        if target != nil || zoom != nil {
            viewportRequest = (target, zoom); centerOnNextFix = false; pendingFocus = nil
        }
        owner.projectMap(); try applyViewport()
    }
    private func applyViewport() throws {
        guard let (target, zoom) = viewportRequest, let map, map.isReady, let point = target ?? map.centerPoint else {
            return
        }
        try map.moveCamera(to: point, zoom: zoom); viewportRequest = nil
    }
    private var satellite = false, referenceArea = false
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
        slot.accessibilityIdentifier = "puntivia.surface"
        slot.accessibilityLabel = t("map")
        slot.isAccessibilityElement = true
        slot.accessibilityTraits = [.allowsDirectInteraction]
        slot.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(slot)
        blank.axis = .vertical; blank.alignment = .center; blank.spacing = 8
        let brand = UIImageView(image: InspectorStyle.art("brand")?.withRenderingMode(.alwaysTemplate))
        brand.contentMode = .scaleAspectFit
        brand.widthAnchor.constraint(equalToConstant: 52).isActive = true; brand.heightAnchor.constraint(equalToConstant: 52).isActive = true
        blankTitle.font = InspectorStyle.text(21, .semibold); blankTitle.textColor = .pvInk
        blankNote.font = InspectorStyle.text(13); blankNote.textColor = .pvMuted; blankNote.numberOfLines = 0; blankNote.textAlignment = .center
        [brand,blankTitle,blankNote].forEach(blank.addArrangedSubview)
        blank.translatesAutoresizingMaskIntoConstraints = false; blank.isUserInteractionEnabled = false; view.addSubview(blank)
        NSLayoutConstraint.activate([blank.centerXAnchor.constraint(equalTo: view.centerXAnchor), blank.centerYAnchor.constraint(equalTo: view.centerYAnchor, constant: -78), blank.widthAnchor.constraint(equalToConstant: 245)])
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
        toolbar.spacing = 8
        toolbar.alignment = .center
        toolbar.accessibilityIdentifier = "puntivia.toolbar"
        toolbar.addArrangedSubview(InspectorStyle.brand())
        toolbar.addArrangedSubview(UIView())
        for button in [drawingCancel, drawingSave, drawingAdd, drawingUndo] {
            button.heightAnchor.constraint(greaterThanOrEqualToConstant: 44).isActive = true
        }
        for button in [drawingCancel, drawingSave] { toolbar.addArrangedSubview(button) }
        drawingCancel.addAction(UIAction { [weak self] _ in self?.drawing?.cancelDrawing() }, for: .touchUpInside)
        drawingSave.addAction(UIAction { [weak self] _ in self?.drawing?.saveDrawing() }, for: .touchUpInside)
        drawingAdd.addAction(UIAction { [weak self] _ in
            guard let self, let native = self.map?.view as? BMKMapView, self.map?.isReady == true else { return }
            let coordinate = native.convert(self.drawingAnchor, toCoordinateFrom: self.slot)
            self.drawing?.perform {
                try self.drawing?.vertex(self.owner.runtime.mapPoint(latitude: coordinate.latitude, longitude: coordinate.longitude))
            }
        }, for: .touchUpInside)
        drawingUndo.addAction(UIAction { [weak self] _ in self?.drawing?.undoVertex() }, for: .touchUpInside)
        drawingSave.accessibilityIdentifier = "puntivia.mapSaveGeometry"
        drawingCancel.accessibilityIdentifier = "puntivia.mapCancelGeometry"
        drawingAdd.accessibilityIdentifier = "puntivia.addCenter"
        drawingUndo.accessibilityIdentifier = "puntivia.undoVertex"
        drawingTitle.font = InspectorStyle.text(18, .semibold); drawingTitle.textColor = .pvInk
        drawingTitle.numberOfLines = 2; drawingNote.numberOfLines = 2
        drawingNote.font = InspectorStyle.text(12); drawingNote.textColor = .pvSub
        drawingNote.accessibilityIdentifier = "puntivia.vertexCount"
        drawingPanel.axis = .vertical; drawingPanel.spacing = 8
        drawingPanel.isLayoutMarginsRelativeArrangement = true
        drawingPanel.layoutMargins = .init(top: 14, left: 14, bottom: 14, right: 14)
        drawingPanel.backgroundColor = .pvPane; drawingPanel.layer.cornerRadius = 23; drawingPanel.layer.borderWidth = 1
        drawingPanel.translatesAutoresizingMaskIntoConstraints = false
        let drawingActions = UIStackView(arrangedSubviews: [drawingAdd, drawingUndo]); drawingActions.spacing = 8
        drawingActions.distribution = .fillEqually
        [drawingTitle, drawingNote, drawingActions].forEach(drawingPanel.addArrangedSubview)
        drawingPanel.accessibilityIdentifier = "puntivia.drawingPanel"
        view.addSubview(drawingPanel)
        drawingCrosshair.image = InspectorStyle.icon("target", size: 28); drawingCrosshair.tintColor = nil
        drawingCrosshair.isUserInteractionEnabled = false; drawingCrosshair.accessibilityElementsHidden = true
        drawingCrosshair.bounds = CGRect(x: 0, y: 0, width: 28, height: 28); view.addSubview(drawingCrosshair)
        view.addSubview(sheet)
        sheet.accessibilityIdentifier = "puntivia.sheet"
        sheet.translatesAutoresizingMaskIntoConstraints = false
        sheet.onDetent = { [weak self] in self?.render() }
        sheet.details.addArrangedSubview(readings.content)
        readings.radius.addAction(UIAction { [weak self] _ in
            if let self { self.editRadius(from: self) {} }
        }, for: .touchUpInside)
        readings.nearby.addAction(
            UIAction { [weak self] _ in
                guard let self, let point = self.selected ?? self.fix?.coordinate else { return }
                self.owner.showNearby(
                    point, self.selected == nil ? self.deviceAddress.result : self.pickedAddress.result)
            }, for: .touchUpInside)
        readings.range.addAction(UIAction { [weak self] _ in guard let self else { return }
            self.toggleArea(from: self) { self.render() } }, for: .touchUpInside)
        readings.copy.addTarget(self, action: #selector(copyDisplayedPoint), for: .touchUpInside)
        readings.address.addTarget(self, action: #selector(retryAddress), for: .touchUpInside)
        configure(sheet.primary, id: "primary", selector: #selector(primary))
        configure(recenter, id: "recenter", selector: #selector(center))
        configure(north, id: "north", selector: #selector(resetNorth))
        InspectorStyle.action(north, radius: 24.5)
        north.accessibilityLabel = t("north_reset")
        let n = UILabel(); n.text = "N"; n.font = InspectorStyle.text(8, .semibold); n.textColor = owner.display.accent
        needle.image = UIImage(named: "pv_needle", in: .module, compatibleWith: traitCollection)
        needle.contentMode = .scaleAspectFit
        for child in [n, needle] { child.translatesAutoresizingMaskIntoConstraints = false; north.addSubview(child) }
        NSLayoutConstraint.activate([n.centerXAnchor.constraint(equalTo: north.centerXAnchor), n.topAnchor.constraint(equalTo: north.topAnchor, constant: 5), needle.centerXAnchor.constraint(equalTo: north.centerXAnchor), needle.centerYAnchor.constraint(equalTo: north.centerYAnchor, constant: 4), needle.widthAnchor.constraint(equalToConstant: 13), needle.heightAnchor.constraint(equalToConstant: 23)])
        for control in [north, recenter] {
            control.translatesAutoresizingMaskIntoConstraints = false
            view.addSubview(control)
        }
        let safe = view.safeAreaLayoutGuide
        let width = sheet.widthAnchor.constraint(equalTo: safe.widthAnchor, constant: -32)
        width.priority = UILayoutPriority(999)
        NSLayoutConstraint.activate([
            slot.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            slot.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            slot.topAnchor.constraint(equalTo: view.topAnchor),
            slot.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            gradient.leadingAnchor.constraint(equalTo: view.leadingAnchor),
            gradient.trailingAnchor.constraint(equalTo: view.trailingAnchor),
            gradient.topAnchor.constraint(equalTo: view.topAnchor),
            gradient.bottomAnchor.constraint(equalTo: view.bottomAnchor),
            toolbar.topAnchor.constraint(equalTo: safe.topAnchor, constant: 4), toolbar.heightAnchor.constraint(equalToConstant: 44),
            toolbar.leadingAnchor.constraint(equalTo: safe.leadingAnchor, constant: 19),
            toolbar.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -18),
            sheet.centerXAnchor.constraint(equalTo: safe.centerXAnchor),
            sheet.widthAnchor.constraint(lessThanOrEqualTo: safe.widthAnchor, constant: -32),
            sheet.widthAnchor.constraint(lessThanOrEqualToConstant: 490), width,
            sheet.bottomAnchor.constraint(equalTo: safe.bottomAnchor, constant: -112),
            recenter.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            recenter.heightAnchor.constraint(equalToConstant: 48),
            recenter.widthAnchor.constraint(greaterThanOrEqualToConstant: 48),
            north.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            north.centerYAnchor.constraint(equalTo: toolbar.centerYAnchor),
            north.widthAnchor.constraint(equalToConstant: 49), north.heightAnchor.constraint(equalToConstant: 49),
            drawingPanel.leadingAnchor.constraint(equalTo: sheet.leadingAnchor),
            drawingPanel.trailingAnchor.constraint(equalTo: sheet.trailingAnchor),
            drawingPanel.bottomAnchor.constraint(equalTo: sheet.bottomAnchor),
        ])
        recenterToSheet = recenter.bottomAnchor.constraint(equalTo: sheet.topAnchor, constant: -10)
        recenterBesideSheet = recenter.bottomAnchor.constraint(equalTo: sheet.bottomAnchor)
        recenterToDrawing = recenter.bottomAnchor.constraint(equalTo: drawingPanel.topAnchor, constant: -10)
        recenterToSheet.isActive = true
        render()
    }
    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        positionRecenter(editing: !drawingPanel.isHidden)
        sheet.resize(available: view.safeAreaLayoutGuide.layoutFrame.height)
        drawingCrosshair.center = slot.convert(drawingAnchor, to: view)
        let paper = UIColor.pvCanvas.resolvedColor(with: traitCollection)
        toolbarFade.frame = CGRect(x: 0, y: 0, width: view.bounds.width, height: toolbar.frame.maxY + 45)
        toolbarFade.colors = [paper.cgColor, paper.withAlphaComponent(0.70).cgColor, paper.withAlphaComponent(0).cgColor]
        toolbarFade.locations = [0,0.48,1]
        north.setNeedsUpdateConfiguration()
        positionMapControls()
        scheduleFocus()
    }
    private func positionRecenter(editing: Bool) {
        let landscape = view.bounds.width > view.bounds.height
        let constraints = [recenterToSheet!, recenterBesideSheet!, recenterToDrawing!]
        let selected = editing ? recenterToDrawing! : landscape ? recenterBesideSheet! : recenterToSheet!
        for constraint in constraints where constraint !== selected { constraint.isActive = false }
        selected.isActive = true
    }
    private func positionMapControls() {
        guard let map else { return }
        let bottom = view.safeAreaInsets.bottom + 4
        guard footerHeight != view.bounds.height || footerBottom != bottom else { return }
        footerHeight = view.bounds.height; footerBottom = bottom
        // The SDK applies its own safe-area offset to the logo; the scale uses an explicit position.
        map.positionControls(above: 4)
        try? map.setLogoPosition(BMKLogoPositionRightBottom)
        try? map.setScale(visible: true, position: CGPoint(x: 16, y: max(0, view.bounds.height - bottom - 18)))
    }
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        presentedOnMap = true
        scheduleFocus(); applyWorkspaceFocus()
    }
    override var canBecomeFirstResponder: Bool { drawing != nil || super.canBecomeFirstResponder }
    override var keyCommands: [UIKeyCommand]? {
        guard drawing != nil else { return super.keyCommands }
        return [UIKeyCommand.inputLeftArrow, UIKeyCommand.inputRightArrow, UIKeyCommand.inputUpArrow,
            UIKeyCommand.inputDownArrow, "\r", "\u{8}"].map { UIKeyCommand(input: $0, modifierFlags: [], action: #selector(editDrawingWithKey(_:))) }
    }
    @objc private func editDrawingWithKey(_ command: UIKeyCommand) {
        guard let drawing, let map, let point = map.centerPoint, let key = command.input else { return }
        if key == "\r" { drawingAdd.sendActions(for: .touchUpInside); return }
        if key == "\u{8}" { drawing.undoVertex(); return }
        var anchor = CGPoint(x: map.view.bounds.midX, y: map.view.bounds.midY)
        switch key {
        case UIKeyCommand.inputLeftArrow: anchor.x += 16
        case UIKeyCommand.inputRightArrow: anchor.x -= 16
        case UIKeyCommand.inputUpArrow: anchor.y += 16
        case UIKeyCommand.inputDownArrow: anchor.y -= 16
        default: return
        }
        drawing.perform { try map.moveCamera(to: point, anchor: anchor) }
    }
    private func configure(_ control: UIButton, id: String, selector: Selector) {
        control.accessibilityIdentifier = "puntivia." + id
        control.addTarget(self, action: selector, for: .touchUpInside)
        let touchHeight = control.heightAnchor.constraint(greaterThanOrEqualToConstant: 44)
        touchHeight.priority = UILayoutPriority(999)
        touchHeight.isActive = true
    }
    @objc private func copyDisplayedPoint() { if selected == nil { copyPoint() } else { copySelection() } }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        presentedOnMap = false
        hideSurface()
    }
    func resume() {
        loadViewIfNeeded()
        if owner.runtime.hasConsent {
            ensureMap()
            if owner.ready, owner.policy != nil || explicitWatch { requests.resume() }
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
        requests.stop()
        fresh = false
        pendingFocus = nil
        hideSurface()
    }
    func hideSurface() {
        timer?.invalidate()
        timer = nil
        if appeared {
            map?.disappear()
            appeared = false
        }
    }
    func loseAccess() {
        stopHeading()
        deviceAddress.clear()
        if let error = problem, ["permissionDenied", "servicesDisabled"].contains(error.code) { problem = nil }
        requests.stop()
        fresh = false
        map?.clearLocation()
    }
    func closeMap() {
        workspaces.allObjects.forEach { $0.surfaceClosed() }
        drawing = nil; workspaceFocus = nil
        if appeared { map?.disappear() }
        appeared = false
        map?.close()
        map = nil
        footerHeight = -1
        centerOnNextFix = true

        pendingFocus = nil
    }
    func clearPrivate() {
        viewportRequest = nil
        suspend()
        closeMap()
        fix = nil
        context = .device
        problem = nil
        mapError = nil
        mapFailed = false
        pendingReference = false
        if isViewLoaded { render() }
    }
    func toolSurface(for workspace: InspectorMapLab) throws -> PuntiviaMap {
        loadViewIfNeeded()
        guard owner.runtime.hasConsent else { throw LocationProblem("privacyRequired", stage: "map") }
        ensureMap(appear: owner.selectedIndex == 0)
        guard let map else { throw mapError ?? LocationProblem("mapUnavailable", stage: "map") }
        workspaces.add(workspace)
        return map
    }
    func releaseWorkspace(_ workspace: InspectorMapLab) {
        workspaces.remove(workspace)
        if drawing === workspace { drawing = nil; render() }
    }
    func beginDrawing(_ workspace: InspectorMapLab) {
        if drawing !== workspace { drawing?.hideDraft() }
        workspaceFocus = nil
        drawing = workspace; centerOnNextFix = false; pendingFocus = nil
        context = .device; map?.clearPoint()
        owner.projectMap(); refreshWorkspace(); becomeFirstResponder()
    }
    func endDrawing(_ workspace: InspectorMapLab) {
        guard drawing === workspace else { return }
        drawing = nil; render()
    }
    func refreshWorkspace() { if drawing != nil { render() } }
    private var drawingAnchor: CGPoint {
        slot.convert(CGPoint(x: view.bounds.midX, y: (toolbar.frame.maxY + drawingPanel.frame.minY) / 2), from: view)
    }
    func stageWorkspace(_ action: @escaping (PuntiviaMap) throws -> Void) {
        centerOnNextFix = false; pendingFocus = nil; workspaceFocus = action; applyWorkspaceFocus()
    }
    func showWorkspace(_ action: @escaping (PuntiviaMap) throws -> Void) {
        drawing?.hideDraft(); drawing = nil; render()
        centerOnNextFix = false; pendingFocus = nil; workspaceFocus = action
        owner.projectMap(); applyWorkspaceFocus()
    }
    func showWorkspacePoint(_ point: GeoPoint, name: String? = nil, identifier: String? = nil, address: String? = nil) {
        let selected = InspectorMapContext.point(point, name: name, identifier: identifier, address: address, place: nil)
        showWorkspace { [weak self] _ in self?.pick(point, context: selected) }
    }
    func showHistory(_ record: InspectorHistoryRecord) throws {
        let points = try record.mapCoordinate(in: owner.runtime)
        let history = InspectorMapContext.history(record, original: points.original, display: points.display)
        showWorkspace { [weak self] _ in self?.pick(points.display, context: history) }
    }
    func endRouteContext() {
        if context.routeSummary != nil { context = .device; workspaceFocus = nil; render() }
    }
    private func removeRoute() {
        for workspace in workspaces.allObjects { workspace.perform { try workspace.removeRoute() } }
    }
    func fitWorkspace(_ points: [GeoPoint], title: String, summary: String) {
        context = .route(title: title, summary: summary); pickedAddress.clear(); map?.clearPoint(); updateArea()
        showWorkspace { [weak self] map in
            guard let self else { return }
            self.view.layoutIfNeeded()
            try map.fit(points, padding: 24)
            guard let center = map.centerPoint, let zoom = map.zoomLevel else { return }
            let top = self.toolbar.frame.maxY + 16
            let bottom = (self.drawing == nil ? self.sheet.settledTop : self.drawingPanel.frame.minY) - 16
            let height = max(80, bottom - top)
            let adjustment = log2(max(1, map.view.bounds.height / height))
            let anchor = self.slot.convert(CGPoint(x: self.view.bounds.midX, y: (top + bottom) / 2), from: self.view)
            try map.moveCamera(to: center, zoom: max(4, zoom - adjustment), anchor: anchor)
        }
    }
    private func applyWorkspaceFocus() {
        guard let action = workspaceFocus, let map, map.isReady, owner.selectedIndex == 0, view.window != nil else { return }
        workspaceFocus = nil
        do { try action(map) } catch let error as LocationProblem { mapError = error; render() } catch {}
    }
    private func ensureMap(appear: Bool = true) {
        if map == nil && !mapFailed {
            do {
                let surface = try PuntiviaMap(
                    runtime: owner.runtime, onTap: { [weak self] in self?.pick($0) },
                    onError: { [weak self] in
                        self?.mapError = $0
                        self?.render()
                    })
                surface.onCameraChanged = { [weak self] in
                    self?.updateCompass(); self?.workspaces.allObjects.forEach { $0.cameraChanged() }
                }
                surface.onObject = { [weak self] id in self?.workspaces.allObjects.forEach { $0.objectSelected(id) } }
                surface.onCameraGesture = { [weak self] in
                    self?.centerOnNextFix = false
                    self?.pendingFocus = nil

                }
                surface.onPlace = { [weak self] place in self?.pick(place.coordinate, place: place) }
                surface.onLongPress = { [weak self] in self?.pick($0) }
                surface.onReady = { [weak self] in
                    try? self?.applyViewport(); self?.scheduleFocus()
                    self?.workspaces.allObjects.forEach { $0.mapReady() }; self?.refreshWorkspace(); self?.applyWorkspaceFocus()
                }
                try surface.setBasemap(satellite ? .satellite : .standard)
                surface.setLabelLanguage(t.usesChineseLabels ? .chinese : .english)
                surface.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
                map = surface
                surface.view.frame = slot.bounds
                surface.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
                slot.addSubview(surface.view)
                positionMapControls()
            } catch let error as LocationProblem {
                mapError = error
                mapFailed = true
            } catch { mapFailed = true }
        }
        if appear, let map, !appeared {
            appeared = true
            map.appear()
            scheduleFocus()
        }
        if pendingReference, map != nil {
            pendingReference = false
            if let point = try? GeoPoint(latitude: 35.68124, longitude: 139.76712, coordinateSystem: .wgs84) { pick(point) }
        }
    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) {
            map?.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
        }
    }

    private func pick(_ point: GeoPoint, place: BasemapPlace? = nil, context supplied: InspectorMapContext? = nil) {
        if let drawing { drawing.vertex(point); return }
        guard let map else { return }
        do {
            try map.setPoint(point, center: false)
            centerOnNextFix = false
            pickedAddress.clear()
            context = supplied ?? .point(point, name: place?.name, identifier: place?.id, address: nil, place: place)
            sheet.scroll.setContentOffset(.zero, animated: false)
            updateArea()
            render()
            pendingFocus = (point, nil)
            scheduleFocus()
        } catch let error as LocationProblem { mapError = error; render() } catch {}
    }
    var showsSatellite: Bool { satellite }
    private(set) var referenceRadiusMeters: Int?
    private weak var radiusAlert: UIAlertController?
    var radiusLabel: String { referenceRadiusMeters.map { "\($0) m" } ?? "—" }
    func editRadius(from presenter: UIViewController, changed: @escaping () -> Void) {
        let alert = UIAlertController(title: t("target_range"), message: t("radius_positive"), preferredStyle: .alert)
        radiusAlert = alert
        alert.addTextField { field in field.keyboardType = .numberPad; field.text = self.referenceRadiusMeters.map(String.init) }
        alert.addAction(UIAlertAction(title: t("cancel"), style: .cancel))
        let apply = UIAlertAction(title: t("apply"), style: .default) { [weak self, weak alert] _ in
            if let value = Int(alert?.textFields?.first?.text ?? "") { self?.setReferenceRadius(value); changed() }
        }
        apply.isEnabled = referenceRadiusMeters != nil
        alert.addAction(apply)
        alert.preferredAction = apply
        alert.view.tintColor = owner.display.accent
        alert.textFields?.first?.addAction(UIAction { [weak alert] _ in
            let value = Int(alert?.textFields?.first?.text ?? "") ?? 0
            apply.isEnabled = (1...Int(Int32.max)).contains(value)
        }, for: .editingChanged)
        presenter.present(alert, animated: true) { [weak self, weak alert] in
            guard let self, let alert else { return }
            let tap = UITapGestureRecognizer(target: self, action: #selector(self.dismissRadiusKeyboard(_:)))
            tap.cancelsTouchesInView = false
            tap.delegate = self
            (alert.presentationController?.containerView ?? alert.view).addGestureRecognizer(tap)
        }
    }
    @objc private func dismissRadiusKeyboard(_ gesture: UITapGestureRecognizer) {
        guard let alert = radiusAlert, let field = alert.textFields?.first,
            !field.bounds.contains(gesture.location(in: field)) else { return }
        field.resignFirstResponder()
    }
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        // Let controls finish their action before dismissal moves the alert away from the touch.
        var view = touch.view
        while let current = view {
            if current is UIControl || current.accessibilityTraits.contains(.button) { return false }
            view = current.superview
        }
        return true
    }
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer,
        shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool { true }
    func applyReferenceRing(_ meters: Int?) {
        referenceArea = meters != nil
        referenceRadiusMeters = meters
        updateArea()
        render()
    }
    func setReferenceRadius(_ meters: Int) {
        guard (1...Int(Int32.max)).contains(meters) else { return }
        referenceRadiusMeters = meters
        updateArea()
        render()
    }
    var showsReferenceArea: Bool { referenceArea }
    func toggleSatellite() {
        satellite.toggle()
        try? map?.setBasemap(satellite ? .satellite : .standard)
    }
    func toggleArea(from presenter: UIViewController, changed: @escaping () -> Void) {
        if referenceRadiusMeters == nil {
            editRadius(from: presenter) { [weak self] in
                self?.referenceArea = true
                self?.updateArea()
                changed()
            }
        } else {
            referenceArea.toggle()
            updateArea()
            changed()
        }
    }
    private func updateArea() {
        if referenceArea, context.record == nil, let selected, let referenceRadiusMeters {
            try? map?.setTargetArea(center: selected, radiusMeters: Double(referenceRadiusMeters))
        } else {
            map?.clearTargetArea()
        }
    }
    func recenterFromTools() { center() }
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
        guard let focus = pendingFocus, let map, map.isReady, appeared, presentedOnMap, owner.foreground,
            view.window != nil
        else { return }
        view.layoutIfNeeded()
        let safe = view.safeAreaLayoutGuide.layoutFrame
        guard slot.bounds.width > 0, sheet.frame.width > 0 else { return }
        let bottom = drawing == nil ? sheet.settledTop : drawingPanel.frame.minY
        let anchor = slot.convert(CGPoint(x: safe.midX, y: (toolbar.frame.maxY + bottom) / 2), from: view)
        pendingFocus = nil
        do { try map.moveCamera(to: focus.point, zoom: focus.zoom, anchor: anchor) } catch let
            error as LocationProblem
        { mapError = error } catch {}

        updateCompass()
    }
    private func stopHeading() {
        headingWatch?.close()
        headingWatch = nil
        bearing = nil
        try? map?.setDeviceHeading(nil)
    }
    private func receive(_ event: InspectorMapRequests.Event) {
        switch event {
        case .result(let result, _):
            switch result {
            case .success(let sample):
                fix = sample; fresh = true; problem = nil
                do { try displayFix(sample) } catch let error as LocationProblem { mapError = error } catch {}
            case .failure(let error): problem = error
            }
        case .stale:
            fresh = false
            try? map?.setDeviceHeading(nil)
        case .state:
            if !requests.running {
                stopHeading(); fresh = false
            } else if requests.phase == .watching, headingWatch == nil, owner.ready {
                headingWatch = try? owner.runtime.observeDeviceHeading { [weak self] degrees in
                    guard let self else { return }
                    self.bearing = degrees
                    try? self.map?.setDeviceHeading(self.fresh ? degrees : nil)
                }
            }
        }
        render()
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
        north.isHidden = map == nil || drawing != nil
        let degrees = map?.northAngle ?? 0
        needle.transform = CGAffineTransform(rotationAngle: degrees * .pi / 180)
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
    @objc private func retryAddress() {
        let state = selected == nil ? deviceAddress : pickedAddress
        if state.failed { state.clear(); render() }
    }
    @objc private func copyPoint() {
        if let fix {
            UIPasteboard.general.string = t.point(fix.coordinate)
            UIAccessibility.post(notification: .announcement, argument: t("copied"))
        }
    }
    @objc private func primary() {
        if context.routeSummary != nil { removeRoute(); return }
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
        try map.setDeviceHeading(owner.requestPolicy.acceptsAge(seconds: age(of: sample)) ? bearing : nil)
        if centerOnNextFix && owner.requestPolicy.acceptsAge(seconds: age(of: sample)) {
            centerOnNextFix = false
            pendingFocus = (sample.coordinate, 19)
            scheduleFocus()
        }
    }
    private var usableFix: Bool { owner.ready && fresh && fix.map { owner.requestPolicy.acceptsAge(seconds: age(of: $0)) } == true }
    @objc private func center() {
        if selected != nil || context.routeSummary != nil {
            map?.clearPoint()
            pickedAddress.clear()
            context = .device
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
        requests.refresh()
    }
    private func age(of sample: LocationFix) -> Int64 {
        max(0, (Int64(Date().timeIntervalSince1970 * 1000) - (sample.sampledAtMs ?? sample.receivedAtMs)) / 1000)
    }

    func updateDisplay() {
        guard isViewLoaded else { return }
        map?.setLabelLanguage(t.usesChineseLabels ? .chinese : .english)
        map?.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
        north.accessibilityLabel = t("north_reset")
        render()
    }
    private func render() {
        guard isViewLoaded else { return }
        let editing = drawing != nil && owner.runtime.hasConsent
        drawingCrosshair.isHidden = !editing
        (toolbar.arrangedSubviews.first as? UIStackView)?.arrangedSubviews.last?.isHidden = editing
        drawingPanel.isHidden = !editing; drawingSave.isHidden = !editing; drawingCancel.isHidden = !editing
        sheet.isHidden = editing; north.isHidden = editing
        positionRecenter(editing: editing)
        if let drawing, editing {
            drawingTitle.text = drawing.objectName.isEmpty ? t("new_object") : drawing.objectName
            drawingNote.text = t(drawing.kind.label) + " · " + t("choose_vertices") + " " + String(drawing.vertices.count)
                + "\n" + t("drawing_map_hint")
            InspectorStyle.capsule(drawingSave, title: t("save"), symbol: "check", primary: true)
            InspectorStyle.capsule(drawingCancel, title: t("cancel"), symbol: "close")
            InspectorStyle.capsule(drawingAdd, title: t("add_center"), symbol: "target")
            InspectorStyle.capsule(drawingUndo, title: t("undo_vertex"), symbol: "back")
            drawingSave.isEnabled = drawing.vertices.count >= drawing.kind.rawValue + 1
            drawingAdd.isEnabled = map?.isReady == true && map?.centerPoint != nil
            drawingAdd.alpha = drawingAdd.isEnabled ? 1 : 0.4
            drawingUndo.isEnabled = !drawing.vertices.isEmpty
            drawingSave.alpha = drawingSave.isEnabled ? 1 : 0.4; drawingUndo.alpha = drawingUndo.isEnabled ? 1 : 0.4
            drawingPanel.layer.borderColor = UIColor.pvLine.resolvedColor(with: traitCollection).cgColor
        }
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
            state = fresh && owner.requestPolicy.acceptsAge(seconds: age) ? "current" : "previous"
        } else {
            state = live ? "searching" : "idle"
        }
        let picked = allowed && selected != nil
        let history = allowed ? context.record : nil
        let route = allowed ? context.routeSummary : nil
        let shown = picked ? selected : route == nil ? fix?.coordinate : nil
        let address = picked ? pickedAddress : deviceAddress
        if let shown, history == nil, appeared, let map, allowed && (picked || owner.ready) {
            address.update(map: map, point: shown, device: !picked) { [weak self] in self?.render() }
        }
        blank.isHidden = map != nil
        blankTitle.text = t(allowed ? "map_error" : "map_blank"); blankNote.text = t(allowed ? "no_fix" : "map_notice")
        sheet.modeImage.image = InspectorStyle.icon(picked ? "pin" : route == nil ? "pulse" : "map", size: 14)
        sheet.dot.isHidden = picked || route != nil; sheet.dot.backgroundColor = usableFix ? .pvSuccess : .pvMuted
        sheet.mode.text = t(history != nil ? "history_position" : route != nil ? "route_preview" : picked ? "manual_selection" : allowed && owner.authorized && owner.services != false ? "live_location" : "permission_state")
        let addressTitle = address.result.flatMap { result -> String? in
            if let street = result.street { return street + (result.streetNumber ?? "") }
            return result.district ?? result.formatted
        }
        var title = t(fix != nil && allowed && (owner.services == false || !owner.authorized) ? "previous" : state)
        var subtitle = fix == nil ? t("no_fix") : t(state) + " · " + String(format: t(fix?.sampledAtMs == nil ? "received_ago" : "fresh_ago"), t.duration(Int(age)))
        if let history {
            title = t.historyOutcome(history.outcome); subtitle = t.historyTime(history.fields["sampledAtMs"].flatMap(Int64.init) ?? history.receivedAtMs)
        } else if let route {
            title = context.routeTitle ?? t("route_preview"); subtitle = route
        } else if picked {
            title = context.name ?? addressTitle ?? t("selection")
            subtitle = context.address ?? address.result?.description ?? t("manual_selection")
        } else if (!allowed || !owner.authorized) && !owner.providesAccessControls {
            subtitle = t("permission_hint")
        } else if !allowed { subtitle = t("map_notice")
        } else if mapError != nil || problem != nil { subtitle = t("map_update_failed")
        } else {
            if owner.ready { title = addressTitle ?? title }
            if owner.authorized && !owner.precise { subtitle += " · " + t("approx") }
        }
        sheet.title.text = title; sheet.subtitle.text = subtitle
        sheet.allowsDetails(allowed && (shown != nil || mapError != nil || problem != nil))
        sheet.hint.text = t(expanded ? "collapse_short" : "expand_short")
        sheet.disclosureImage.image = InspectorStyle.icon(expanded ? "down" : "up", size: 12)
        sheet.unit.text = t("accuracy")
        let accuracy = history?.fields["accuracyMeters"].flatMap(Double.init) ?? (picked || route != nil ? nil : fix?.horizontalAccuracyMeters)
        sheet.metric.isHidden = accuracy == nil || (!picked && (!owner.authorized || owner.services == false))
        if let accuracy {
            let value = NSMutableAttributedString(string: String(format: "%.0f", locale: t.locale, accuracy), attributes: [.font: InspectorStyle.serif(30)])
            value.append(NSAttributedString(string: " m", attributes: [.font: InspectorStyle.serif(15, italic: true)]))
            sheet.readout.attributedText = value
        }
        sheet.header.accessibilityLabel = t(expanded ? "collapse" : "expand")
        sheet.header.accessibilityValue = [title, subtitle, shown.map(t.point) ?? ""].joined(separator: ". ")
        var fields: [(String, String)] = [], technical: [(String, String)] = []
        if let history {
            fields = [("history_result", t.historyOutcome(history.outcome)),
                      ("history_sampled", history.fields["sampledAtMs"].flatMap(Int64.init).map(t.historyTime) ?? t("field_absent")),
                      ("history_received", t.historyTime(history.receivedAtMs)),
                      ("history_accuracy", history.fields["accuracyMeters"].map { $0 + " m" } ?? t("field_absent"))]
            if let original = context.original { technical.append(("history_original_coordinate", t.point(original))) }
            technical += [("history_native_outcome", history.outcome), ("history_record_id", history.id)]
        } else if picked, let selected {
            readings.radius.setTitle(t("target_range") + "  \(radiusLabel)", for: .normal)
            readings.range.setTitle(t(referenceArea ? "area_clear" : "area_action"), for: .normal)
            if referenceArea, let fix, let meters = try? selected.distance(to: fix.coordinate) {
                fields = [("target_distance", String(format: "%.0f m", meters)), ("device_fix", t(usableFix ? "current" : "previous")),
                          ("device_time", String(format: t(fix.sampledAtMs == nil ? "received_ago" : "fresh_ago"), t.duration(Int(age)))),
                          ("device_accuracy", t.accuracy(fix))]
                technical.append(("source", t(fix.details.source == .system ? "system_source" : "unknown")))
            } else if referenceArea { fields.append(("target_distance", t("reference_pending"))) }
            if let id = context.identifier { technical.append(("place_identifier", id)) }
        } else if let fix, route == nil {
            fields = t.observations(fix, heading: usableFix ? bearing : nil)
        }
        if let error = mapError ?? problem { technical.append(("map_native_error", t.problem(error))) }
        let spoken = picked ? ([shown.map(t.point) ?? ""] + fields.map(t.row)).joined(separator: "\n") : t.sample(fix)
        readings.radius.isHidden = !referenceArea
        readings.render(point: allowed ? shown : nil, picked: picked, label: spoken, fields: allowed ? fields : [], technical: technical, text: t)
        readings.showRange(picked && history == nil); readings.radius.isHidden = history != nil || !referenceArea
        readings.setAddress(history == nil && shown != nil ? context.address ?? address.address ?? t(address.failed ? "address_missing" : "address_loading") : nil, retry: address.failed, text: t)
        sheet.contentChanged()
        let refreshing = requests.phase == .refreshing
        let label = t(refreshing ? "refreshing_location" : usableFix ? "return_device" : "end_selection")
        let presentation = RecenterPresentation(title: picked ? t(usableFix ? "return_device" : "end_selection") : nil,
            symbol: picked && !usableFix ? "pin" : "target", loading: refreshing)
        if presentation != recenterPresentation {
            recenterPresentation = presentation
            InspectorStyle.capsule(recenter, title: presentation.title, symbol: presentation.symbol, loading: refreshing)
        }
        recenter.accessibilityLabel = refreshing || picked ? label : t("recenter")
        let cta: String? =
            route != nil ? "remove_route" : !allowed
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
        if let cta, sheet.primary.configuration?.title != t(cta) {
            var action = UIButton.Configuration.plain(); action.title = t(cta)
            action.titleTextAttributesTransformer = .init { a in var b = a; b.font = InspectorStyle.text(13, .semibold); return b }; sheet.primary.configuration = action
            InspectorStyle.action(sheet.primary, primary: true, fontSize: 13)
        }
        updateCompass()
    }
}
