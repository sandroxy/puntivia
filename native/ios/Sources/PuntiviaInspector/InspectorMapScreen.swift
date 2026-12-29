import BaiduMapAPI_Map
import PuntiviaLocation
import PuntiviaMap
import UIKit
import SwiftUI
import class Combine.AnyCancellable
import protocol Combine.Publisher

// VoiceOver and UI automation read the current camera on demand, including mid-gesture.
@MainActor private final class InspectorMapViewport: UIView {
    var describeCamera: (() -> String?)?
    override var accessibilityValue: String? {
        get { describeCamera?() }
        set { super.accessibilityValue = newValue }
    }
}

@MainActor final class InspectorMapScreen: UIViewController {
    private unowned let owner: PuntiviaInspectorController
    private let slot = InspectorMapViewport(), toolbar = UIStackView(), sheet = InspectorMapSheet()
    private let notification = InspectorNotification()
    private var notificationHost: UIHostingController<InspectorNotificationView>?
    private let actions = InspectorMapActions()
    private lazy var recordingReturn = InspectorRecordingReturn(owner.recording,t,.map,background:owner.backgroundTask)
    private var backgroundUpdates: AnyCancellable?
    private var recordingUpdates: AnyCancellable?
    private let toolbarFade = CAGradientLayer()
    private var noticeAnchor: NSLayoutConstraint!
    private let blank = UIStackView(), blankTitle = UILabel(), blankNote = UILabel(), needle = UIImageView()
    private let readings = InspectorMapReadings()
    private var routeJourneyHost: InspectorRouteHostingController?, routeTimelineHost: InspectorRouteHostingController?
    private var displayedRoute: InspectorRoutePlan?
    private let deviceMarker = UIView(), selectedMarker = UIView()
    private let reticle = InspectorReticle()
    private var showsDevice = false
    private var dialNorth: Double?
    private var signalOnPlacement = false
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
    private weak var reviewMap: InspectorTrackMap?
    private var deferredMapReady = false
    private var timer: Timer?
    private let workspaces = NSHashTable<InspectorMapLab>.weakObjects()
    private weak var drawing: InspectorMapLab?
    private var drawingControls: UIHostingController<AnyView>?
    private let insertionGuide = CAShapeLayer()
    private let drawingCrosshair = UIImageView()
    private let drawingRename = InspectorActionButton(primary: false, compact: true, elevated: false, iconOnly: true)
    private let geometryActions = UIStackView()
    private let geometryTest = UIButton(type: .system)
    private let geometryEdit = InspectorActionButton(primary: false, compact: true, elevated: false, onFace: true)
    private let geometryRemove = InspectorActionButton(primary: false, compact: true, elevated: false, destructive: true)
    private var renderedSelection: GeoPoint?
    private var geometryAccent: UIColor?
    private lazy var starMap = InspectorStarMap(owner: owner, protectedIDs: { [weak self] in
        guard let self else { return [] }
        return Set([context.shape?.id, context.star.map { "star." + $0.id }, drawing?.objectID].compactMap { $0 })
    }, report: { [weak self] error in
        guard let self else { return }
        showNotification(t("star_map_failed") + " · " + error, kind: .error)
    })
    private let drawingPanel = UIStackView(), drawingTitle = UILabel(), drawingNote = UILabel()
    private let drawingSave = UIButton(type: .system), drawingCancel = UIButton(type: .system)
    private let drawingAdd = UIButton(type: .system), drawingUndo = UIButton(type: .system)
    private var recenterToSheet: NSLayoutConstraint!, recenterBesideSheet: NSLayoutConstraint!, recenterToDrawing: NSLayoutConstraint!
    private var workspaceFocus: ((PuntiviaMap) throws -> Void)?
    private var context = InspectorMapContext.device
    private var readingIdentity = ""
    private var savingStar = false
    private var observationKeys = Set<String>()
    var currentStarID: String? { context.star?.id }
    var selectedPlace: BasemapPlace? { context.place }
    var currentPlace: InspectorPlace? { fix.map { InspectorPlace($0.coordinate, name: t("use_current_position"), address: $0.details.address ?? deviceAddress.address ?? "") } }
    var resolvedSelectedPlace: InspectorPlace? {
        guard let point = context.original ?? context.point else { return nil }
        return InspectorPlace(point, name: context.name ?? "", address: context.address ?? pickedAddress.address ?? "", uid: context.identifier)
    }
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
    private var pendingFocus: (point: GeoPoint, zoom: Double?)?
    private var presentedOnMap = false, focusScheduled = false
    private var footerHeight: CGFloat = -1, footerBottom: CGFloat = -1
    private var temporaryDisplay = InspectorObjectDisplay()
    private var pointDisplay: InspectorObjectDisplay {
        if let shape = context.shape { return shape.display }
        if let star = context.star { return star.presentation }
        if case .point = context { return temporaryDisplay }
        return InspectorObjectDisplay()
    }
    private var referenceArea: Bool { pointDisplay.rangeEnabled }
    private var mapFailed = false
    func mapPreferencesDidChange() {
        if map == nil { mapFailed = false; mapError = nil }
    }
    private var t: InspectorText { owner.copy }

    init(owner: PuntiviaInspectorController) {
        self.owner = owner
        super.init(nibName: nil, bundle: nil)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = .pvCanvas
        slot.describeCamera = { [weak self] in
            guard let self, let map = self.map, let center = map.centerPoint else { return nil }
            let zoom = map.zoomLevel.map { String(format: "%g", $0) } ?? self.t("unknown")
            return self.t.point(center) + " · " + self.t("camera_zoom") + " · " + zoom
        }
        slot.accessibilityIdentifier = "puntivia.surface"
        slot.accessibilityLabel = t("map")
        slot.isAccessibilityElement = true
        slot.accessibilityTraits = [.allowsDirectInteraction]
        slot.translatesAutoresizingMaskIntoConstraints = false
        view.addSubview(slot)
        insertionGuide.fillColor = nil
        insertionGuide.lineWidth = 2
        insertionGuide.lineDashPattern = [5, 4]
        insertionGuide.actions = ["path": NSNull()]
        view.layer.addSublayer(insertionGuide)
        blank.axis = .vertical; blank.alignment = .center; blank.spacing = 8
        let brand = UIImageView(image: InspectorStyle.art("brand")?.withRenderingMode(.alwaysTemplate))
        brand.contentMode = .scaleAspectFit
        brand.widthAnchor.constraint(equalToConstant: 52).isActive = true; brand.heightAnchor.constraint(equalToConstant: 52).isActive = true
        blankTitle.font = InspectorStyle.text(21, .semibold); blankTitle.textColor = .pvInk
        blankNote.font = InspectorStyle.text(13); blankNote.textColor = .pvMuted; blankNote.numberOfLines = 0; blankNote.textAlignment = .center
        [brand,blankTitle,blankNote].forEach(blank.addArrangedSubview)
        blank.translatesAutoresizingMaskIntoConstraints = false; blank.isUserInteractionEnabled = false; view.addSubview(blank)
        noticeAnchor = blank.centerYAnchor.constraint(equalTo: view.centerYAnchor)
        NSLayoutConstraint.activate([blank.centerXAnchor.constraint(equalTo: view.centerXAnchor),
                                     noticeAnchor, blank.widthAnchor.constraint(equalToConstant: 245)])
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
        actions.install(toolbar: toolbar, in: view,
            openSearch: { [weak self] in self?.owner.openPointSearch() },
            openSettings: { [weak self] in self?.owner.openMapPreferences() },
            adjustScale: { [weak self] in self?.zoom(by: $0) })
        actions.labels(t)
        for button in [drawingCancel, drawingSave, drawingAdd, drawingUndo] {
            button.heightAnchor.constraint(greaterThanOrEqualToConstant: 48).isActive = true
        }
        for button in [drawingCancel, drawingUndo, drawingSave] { toolbar.addArrangedSubview(button) }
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
        InspectorMapSheet.installSurface(on: drawingPanel)
        drawingPanel.translatesAutoresizingMaskIntoConstraints = false
        let drawingActions = UIStackView(arrangedSubviews: [drawingAdd]); drawingActions.spacing = 8
        drawingActions.distribution = .fillEqually
        drawingRename.setImage(InspectorStyle.icon("edit", size: 20), for: .normal)
        drawingRename.contentEdgeInsets = .zero
        drawingRename.accessibilityIdentifier = "puntivia.drawingRename"; drawingRename.accessibilityLabel = t("drawing_rename")
        drawingRename.widthAnchor.constraint(equalToConstant: 44).isActive = true
        drawingRename.heightAnchor.constraint(equalToConstant: 44).isActive = true
        drawingRename.addAction(UIAction { [weak self] _ in self?.drawing?.renameDrawing() }, for: .touchUpInside)
        let drawingHeading = UIStackView(arrangedSubviews: [drawingTitle, drawingRename]); drawingHeading.alignment = .center
        [drawingHeading, drawingNote, drawingActions].forEach(drawingPanel.addArrangedSubview)
        drawingPanel.accessibilityIdentifier = "puntivia.drawingPanel"
        view.addSubview(drawingPanel)
        drawingCrosshair.image = InspectorGeometryRenderer.crosshair(accent: owner.display.accent)
        drawingCrosshair.isUserInteractionEnabled = false; drawingCrosshair.accessibilityElementsHidden = true
        drawingCrosshair.bounds = CGRect(x: 0, y: 0, width: 28, height: 28); view.addSubview(drawingCrosshair)
        view.addSubview(sheet)
        sheet.accessibilityIdentifier = "puntivia.sheet"
        sheet.translatesAutoresizingMaskIntoConstraints = false
        sheet.onDetent = { [weak self] in self?.render() }
        sheet.details.addArrangedSubview(readings.content)
        geometryActions.spacing = 8; geometryActions.distribution = .fillEqually
        geometryEdit.setTitle(t("drawing_edit"), for: .normal); geometryEdit.accessibilityIdentifier = "puntivia.editSelectedObject"
        geometryRemove.setTitle(t("remove_object"), for: .normal); geometryRemove.accessibilityIdentifier = "puntivia.removeSelectedObject"
        for button in [geometryEdit, geometryRemove] {
            button.titleLabel?.font = InspectorStyle.text(13, .semibold)
            button.contentEdgeInsets = .init(top: 10, left: 8, bottom: 10, right: 8)
            geometryActions.addArrangedSubview(button)
        }
        geometryEdit.addAction(UIAction { [weak self] _ in
            guard let self, let shape = self.context.shape else { return }
            self.owner.mapTools(for: .mapLab).editDrawing(shape)
        }, for: .touchUpInside)
        geometryRemove.addAction(UIAction { [weak self] _ in
            guard let self, let shape = self.context.shape else { return }
            self.owner.mapTools(for: .mapLab).deleteDrawing(shape)
        }, for: .touchUpInside)
        geometryTest.setTitle(t("region_test"), for: .normal)
        geometryTest.titleLabel?.font = InspectorStyle.text(14, .medium)
        geometryTest.titleLabel?.numberOfLines = 0
        geometryTest.contentHorizontalAlignment = .left
        geometryTest.contentEdgeInsets = .init(top: 12, left: 0, bottom: 12, right: 24)
        geometryTest.tintColor = .pvInk
        let regionChevron = UIImageView(image: InspectorStyle.icon("chevron", size: 12))
        regionChevron.tintColor = .pvSub; regionChevron.translatesAutoresizingMaskIntoConstraints = false
        geometryTest.addSubview(regionChevron)
        NSLayoutConstraint.activate([regionChevron.trailingAnchor.constraint(equalTo: geometryTest.trailingAnchor), regionChevron.centerYAnchor.constraint(equalTo: geometryTest.centerYAnchor)])
        geometryTest.accessibilityIdentifier = "puntivia.region.geometry"
        let regionTouchHeight = geometryTest.heightAnchor.constraint(greaterThanOrEqualToConstant: 44)
        regionTouchHeight.priority = .init(999); regionTouchHeight.isActive = true
        geometryTest.addAction(UIAction { [weak self] _ in
            guard let self, let shape = self.context.shape else { return }
            self.owner.openRegionGeometry(shape)
        }, for: .touchUpInside)
        sheet.details.addArrangedSubview(geometryTest)
        sheet.details.addArrangedSubview(geometryActions)
        readings.radius.addAction(UIAction { [weak self] _ in
            if let self { self.editRadius(from: self) {} }
        }, for: .touchUpInside)
        readings.nearby.addAction(
            UIAction { [weak self] _ in
                guard let self, let place = self.resolvedSelectedPlace ?? self.currentPlace else { return }
                self.owner.openPointSearch(place)
            }, for: .touchUpInside)
        readings.route.addAction(UIAction { [weak self] _ in
            guard let self, let place = self.resolvedSelectedPlace else { return }
            self.owner.openPointRoute(place)
        }, for: .touchUpInside)
        readings.range.addAction(UIAction { [weak self] _ in guard let self else { return }
            guard self.readings.range.isOn != self.referenceArea else { return }
            if self.referenceRadiusMeters == nil {
                self.editRadius(from: self, enabling: true) {}
            } else {
                if let meters = self.referenceRadiusMeters { self.changeRange(meters, enabled: self.readings.range.isOn) }
            }
        }, for: .valueChanged)
        readings.star.addAction(UIAction { [weak self] _ in
            guard let self else { return }
            if let shape = self.context.shape {
                let state = self.owner.mapTools(for: .mapLab)
                if let star = shape.saved { state.unstarDrawing(star) } else { state.starDrawing(shape) }
                return
            }
            guard !self.savingStar, var place = self.resolvedSelectedPlace ?? self.currentPlace else { return }
            if self.resolvedSelectedPlace == nil { place.name = "" }
            let identity = self.context.readingIdentity
            guard let displayPoint = self.selected ?? self.fix?.coordinate else { return }
            self.savingStar = true; self.render()
            let item = InspectorStar(id: "point:" + place.id, name: "", kind: 0, points: [place], display: self.pointDisplay)
            self.owner.stars.add(item) { [weak self] result in
                guard let self else { return }; self.savingStar = false
                switch result {
                case .success(let item):
                    if self.context.readingIdentity == identity {
                        self.context = .point(displayPoint, name: place.name, identifier: place.uid, address: place.address.isEmpty ? nil : place.address, place: nil, star: item)
                        self.render()
                    }
                    self.showNotification(self.t("starred_notice"), kind: .success)
                    self.owner.showStar(item, focus: false)
                case .failure(let error): self.showNotification(error.localizedDescription, kind: .error)
                }
                self.render()
            }
        }, for: .touchUpInside)
        readings.copy.addTarget(self, action: #selector(copyDisplayedPoint), for: .touchUpInside)
        let openAddress = UIAction { [weak self] _ in
            guard let self, let point = self.selected ?? self.fix?.coordinate else { return }
            let address = self.selected == nil ? self.deviceAddress : self.pickedAddress
            if address.failed { self.retryAddress() }
            else { self.owner.showNearby(point, address.result) }
        }
        readings.address.addAction(openAddress, for: .touchUpInside)
        readings.addressLink.addAction(openAddress, for: .touchUpInside)
        configure(sheet.primary, id: "primary", selector: #selector(primary))
        sheet.retry.addTarget(self, action: #selector(primary), for: .touchUpInside)
        configure(recenter, id: "recenter", selector: #selector(center))
        configure(north, id: "north", selector: #selector(resetNorth))
        InspectorStyle.action(north, radius: 24.5, glass: true)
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
        recordingReturn.isHidden = true
        recordingReturn.openTask = { [weak self] in
            guard let self, self.drawing == nil else { return }
            InspectorTaskChooser.open(from:self, owner:self.owner, record:{ [weak self] in self?.returnToRecording() },
                                      services:{ [weak self] in
                guard let self, self.owner.mapIsVisible else { return }
                self.navigationController?.pushViewController(InspectorToolsScreen(owner:self.owner, page:.services), animated:true)
            })
        }
        view.addSubview(recordingReturn)
        actions.installBackings(north:north,recenter:recenter,recording:recordingReturn)
        backgroundUpdates = owner.backgroundTask.$runs.map { $0.first?.state }.removeDuplicates().sink { [weak self] _ in
            DispatchQueue.main.async { self?.positionRecording() }
        }
        recordingUpdates = owner.recording.objectWillChange.sink { [weak self] in
            // Published state will change after this callback.
            DispatchQueue.main.async { self?.positionRecording() }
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
            toolbar.topAnchor.constraint(equalTo: safe.topAnchor, constant: 4), toolbar.heightAnchor.constraint(equalToConstant: 48),
            toolbar.leadingAnchor.constraint(equalTo: safe.leadingAnchor, constant: 16),
            toolbar.trailingAnchor.constraint(equalTo: safe.trailingAnchor, constant: -16),
            sheet.centerXAnchor.constraint(equalTo: safe.centerXAnchor),
            sheet.widthAnchor.constraint(lessThanOrEqualTo: safe.widthAnchor, constant: -32),
            sheet.widthAnchor.constraint(lessThanOrEqualToConstant: 490), width,
            sheet.bottomAnchor.constraint(equalTo: safe.bottomAnchor, constant: -116),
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
        sheet.resize(available: view.safeAreaLayoutGuide.layoutFrame.height, readings: readings)
        positionMapNotice()
        drawingCrosshair.center = slot.convert(drawingAnchor, to: view)
        updateInsertionGuide()
        let paper = UIColor.pvCanvas.resolvedColor(with: traitCollection)
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        toolbarFade.frame = CGRect(x: 0, y: 0, width: view.bounds.width, height: toolbar.frame.maxY + 45)
        toolbarFade.colors = [paper.cgColor, paper.withAlphaComponent(0.70).cgColor, paper.withAlphaComponent(0).cgColor]
        toolbarFade.locations = [0,0.48,1]
        CATransaction.commit()
        positionScaleControls()
        positionRecording()
        positionMapControls()
        updateDeviceOverlay()
        scheduleFocus()
    }
    private func positionRecording() {
        let safe = view.safeAreaLayoutGuide.layoutFrame
        let x = safe.minX + 16
        var end = recenter.frame.minX - 8
        var top = sheet.frame.minY - 58
        if view.bounds.width > view.bounds.height, sheet.frame.minX-x >= 122 {
            top = recenter.frame.minY
            end = min(end,sheet.frame.minX-10)
        }
        let visible = (owner.recording.hasTask || owner.backgroundTask.active) && owner.runtime.hasConsent && drawing == nil &&
            end-x >= 112 && top >= toolbar.frame.maxY+6
        recordingReturn.isHidden = !visible
        if visible {
            recordingReturn.t = t
            recordingReturn.frame = CGRect(x:x,y:top,width:min(166,end-x),height:48)
        }
        recordingReturn.refresh()
        actions.syncBackings()
    }

    private func positionMapNotice() {
        // The sheet keeps its status and recovery action even when the central notice cannot fit.
        let top = toolbar.frame.maxY + 12, bottom = sheet.frame.minY - 12
        blank.isHidden = map != nil || bottom - top < blank.bounds.height
        guard !blank.isHidden else { return }
        let offset = (top + bottom) / 2 - view.bounds.midY
        if noticeAnchor.constant != offset { noticeAnchor.constant = offset }
    }
    private func positionRecenter(editing: Bool) {
        let landscape = view.bounds.width > view.bounds.height
        let constraints = [recenterToSheet!, recenterBesideSheet!, recenterToDrawing!]
        let selected = editing ? recenterToDrawing! : landscape ? recenterBesideSheet! : recenterToSheet!
        guard !selected.isActive else { return }
        for constraint in constraints where constraint !== selected && constraint.isActive { constraint.isActive = false }
        selected.isActive = true
    }
    private func positionMapControls() {
        guard reviewMap == nil, let map else { return }
        // Reserve one line of native attribution between the card and the stationary dock.
        let dockTop = max(23, view.safeAreaInsets.bottom + 8) + InspectorDock.barHeight
        let bottom = dockTop + 11
        guard footerHeight != view.bounds.height || footerBottom != bottom else { return }
        footerHeight = view.bounds.height; footerBottom = bottom
        // The SDK applies its own safe-area offset to the logo; the scale uses an explicit position.
        map.positionControls(above: bottom + 8 - view.safeAreaInsets.bottom)
        try? map.setLogoPosition(BMKLogoPositionRightBottom)
        try? map.setScale(visible: true, position: CGPoint(x: 16, y: max(0, view.bounds.height - bottom - 18)))
    }
    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        presentedOnMap = true
        owner.refresh()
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
        notification.clear()
        super.viewWillDisappear(animated)
        presentedOnMap = false
        hideSurface()
    }
    func resume() {
        guard reviewMap == nil, !lendingFromMap else { return }
        loadViewIfNeeded()
        if owner.runtime.hasConsent {
            ensureMap()
            if owner.ready, owner.policy != nil || explicitWatch { requests.resume() }
        }
        if timer == nil {
            timer = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
                MainActor.assumeIsolated { self?.updateClock() }
            }
        }
        render()
    }
    func suspend() {
        stopHeading()
        deviceAddress.pause()
        pickedAddress.pause()
        requests.stop()
        pendingFocus = nil
        hideSurface()
    }
    func hideSurface() {
        showsDevice = false
        deviceMarker.isHidden = true
        reticle.hide()
        signalOnPlacement = false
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
        pendingFocus = nil
        requests.stop()
        map?.clearLocation()
    }
    func closeMap() {
        reviewMap = nil
        deferredMapReady = false
        starMap.close()
        workspaces.allObjects.forEach { $0.surfaceClosed() }
        drawing = nil; workspaceFocus = nil
        if appeared { map?.disappear() }
        appeared = false
        map?.close()
        map = nil; renderedSelection = nil; geometryAccent = nil
        footerHeight = -1
        requests.resetCamera()
        pendingFocus = nil
    }
    func clearPrivate() {
        temporaryDisplay = InspectorObjectDisplay()
        suspend()
        closeMap()
        fix = nil
        requests.clearSamples()
        context = .device
        problem = nil
        mapError = nil
        mapFailed = false
        if isViewLoaded { render() }
    }
    // A full-screen recording borrows the renderer without changing the selected tab.
    // Keep the main map's observer and its pending camera actions out of the loan.
    private var lendingFromMap = false
    private func returnToRecording() {
        guard !lendingFromMap, presentedOnMap, owner.mapIsVisible, drawing == nil,
              presentedViewController == nil, owner.runtime.hasConsent, owner.recording.hasTask else { return }
        lendingFromMap = true
        requests.cancelFocus()
        suspend()
        InspectorRecordingScreen.open(from: self, owner: owner, source: recordingReturn)
    }

    func restoreAfterRecording() {
        guard lendingFromMap else { return }
        lendingFromMap = false
        if owner.mapIsVisible, owner.foreground, viewIfLoaded?.window != nil {
            owner.refresh()
            applyWorkspaceFocus()
        }
    }

    func beginTrackReview(_ review: InspectorTrackMap) throws -> PuntiviaMap {
        guard reviewMap == nil, !appeared, (!owner.mapIsVisible || lendingFromMap), owner.runtime.hasConsent else {
            throw LocationProblem("mapUnavailable",stage: "map")
        }
        loadViewIfNeeded()
        ensureMap(appear: false)
        guard let map else { throw mapError ?? LocationProblem("mapUnavailable",stage: "map") }
        for workspace in workspaces.allObjects { try workspace.examples?.reviewing(true) }
        reviewMap = review
        starMap.close()
        return map
    }
    func endTrackReview(_ review: InspectorTrackMap, on borrowed: PuntiviaMap) {
        guard reviewMap === review else { return }
        reviewMap = nil
        guard let map, map === borrowed, owner.runtime.hasConsent else { return }
        map.view.frame = slot.bounds
        slot.addSubview(map.view)
        map.setDarkAppearance(darkMap)
        footerHeight = -1
        positionMapControls()
        do {
            if owner.ready, let fix { try map.setLocationFix(fix,center: false) }
            for workspace in workspaces.allObjects { try workspace.examples?.reviewing(false) }
        } catch { restoreError(error) }
        if deferredMapReady { mainMapReady() }
        else if map.isReady { starMap.connect(map) }
    }
    func restoreError(_ error: Error) {
        if let problem = error as? LocationProblem { mapError = problem }
        showNotification((error as? LocationProblem).map(t.problem) ?? error.localizedDescription,kind: .error)
    }
    private func mainMapReady() {
        deferredMapReady = false
        scheduleFocus()
        workspaces.allObjects.forEach { $0.mapReady() }
        refreshWorkspace()
        applyWorkspaceFocus()
        guard let map else { return }
        do {
            _ = try owner.mapTools(for: .mapLab).drawingSurface()
            starMap.connect(map)
            updateArea()
        } catch { showNotification(t("star_map_failed") + " · " + error.localizedDescription, kind: .error) }
    }
    func toolSurface(for workspace: InspectorMapLab) throws -> PuntiviaMap {
        loadViewIfNeeded()
        guard owner.runtime.hasConsent else { throw LocationProblem("privacyRequired", stage: "map") }
        ensureMap(appear: owner.mapIsVisible)
        guard let map else { throw mapError ?? LocationProblem("mapUnavailable", stage: "map") }
        map.view.tintColor = owner.display.accent
        owner.drawings.accent = owner.display.accent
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
        if drawing !== workspace || drawingControls == nil {
            drawingControls?.willMove(toParent: nil); drawingControls?.view.removeFromSuperview(); drawingControls?.removeFromParent()
            let content = InspectorDrawingControls(owner: owner, state: workspace)
                .modifier(InspectorTheme(palette: owner.display.palette))
            let host = UIHostingController(rootView: AnyView(content)); host.view.backgroundColor = .clear
            addChild(host)
            drawingPanel.addArrangedSubview(host.view)
            let height = host.view.heightAnchor.constraint(equalToConstant: InspectorDrawingControls.rowHeight)
            // A hidden arranged view must still be able to collapse to zero.
            height.priority = UILayoutPriority(999)
            height.isActive = true
            host.didMove(toParent: self)
            drawingControls = host
        }
        drawing = workspace; requests.cancelFocus(); pendingFocus = nil
        context = .device; map?.clearPoint(); updateArea()
        owner.projectMap(); refreshWorkspace(); becomeFirstResponder()
    }
    func endDrawing(_ workspace: InspectorMapLab) {
        guard drawing === workspace else { return }
        drawing = nil; render(); starMap.update()
    }
    func refreshWorkspace() { if drawing != nil { render() } }
    private func updateInsertionGuide() {
        guard let map, map.isReady, let drawing, drawing.insertion != nil else {
            if insertionGuide.path != nil { insertionGuide.path = nil }
            return
        }
        let path = UIBezierPath()
        for vertex in drawing.insertionNeighbors {
            guard let end = try? map.screenPosition(of: vertex) else { continue }
            path.move(to: drawingAnchor)
            path.addLine(to: end)
        }
        insertionGuide.strokeColor = owner.display.accent.resolvedColor(with: traitCollection).cgColor
        insertionGuide.path = path.cgPath
    }
    func drawingCoordinate() -> GeoPoint? {
        guard let native = map?.view as? BMKMapView, map?.isReady == true else { return nil }
        view.layoutIfNeeded()
        let value = native.convert(drawingAnchor, toCoordinateFrom: slot)
        return try? owner.runtime.mapPoint(latitude: value.latitude, longitude: value.longitude)
    }
    func focusWorkspace(_ point: GeoPoint, zoom: Double? = nil) {
        stageWorkspace { [weak self] map in
            guard let self else { return }
            self.view.layoutIfNeeded()
            try map.moveCamera(to: point, zoom: zoom, anchor: self.visibleMapAnchor)
        }
    }
    private var visibleMapAnchor: CGPoint {
        let bottom = drawing == nil ? sheet.settledTop : drawingPanel.frame.minY
        return slot.convert(CGPoint(x: view.safeAreaLayoutGuide.layoutFrame.midX, y: (toolbar.frame.maxY + bottom) / 2), from: view)
    }
    private var drawingAnchor: CGPoint {
        visibleMapAnchor
    }
    func stageWorkspace(_ action: @escaping (PuntiviaMap) throws -> Void) {
        requests.cancelFocus(); pendingFocus = nil; workspaceFocus = action; applyWorkspaceFocus()
    }
    func showWorkspace(_ action: @escaping (PuntiviaMap) throws -> Void) {
        drawing?.hideDraft(); drawing = nil; render()
        requests.cancelFocus(); pendingFocus = nil
        owner.projectMap(); workspaceFocus = action
        DispatchQueue.main.async { [weak self] in
            self?.view.layoutIfNeeded(); self?.applyWorkspaceFocus()
        }
    }
    func showWorkspacePoint(_ point: GeoPoint, name: String? = nil, identifier: String? = nil, address: String? = nil, star: InspectorStar? = nil) {
        let selected = InspectorMapContext.point(point, name: name, identifier: identifier, address: address?.isEmpty == true ? nil : address, place: nil, star: star)
        showWorkspace { [weak self] _ in self?.pick(point, context: selected) }
    }
    func showHistory(_ record: InspectorHistoryRecord) throws {
        let points = try record.mapCoordinate(in: owner.runtime)
        let history = InspectorMapContext.history(record, original: points.original, display: points.display)
        showWorkspace { [weak self] _ in self?.pick(points.display, context: history) }
    }
    func setLayer(_ layer: InspectorDrawing.Layer, visible: Bool) {
        if visible { owner.drawings.hiddenLayers.remove(layer) } else { owner.drawings.hiddenLayers.insert(layer) }
        if let shape = context.shape, !owner.drawings.visible(shape.layer) { context = .device }
        refreshObjects()
    }
    func displayChanged(id: String?) {
        if let id, context.shape?.id == id { context = .device }
        refreshObjects()
    }
    func refreshObjects() {
        if let previous = context.shape {
            context = owner.drawings.objects.first(where: { $0.id == previous.id }).map(InspectorMapContext.drawing) ?? .device
        } else if let star = context.star, let shape = owner.drawings.objects.first(where: { $0.starID == star.id }) {
            context = .drawing(shape)
        }
        updateArea()
        if let map { owner.mapTools(for: .mapLab).perform { try self.owner.drawings.render(on: map, excluding: self.drawing?.objectID) } }
        render()
        starMap.update()
    }
    func showDrawing(_ shape: InspectorDrawing.Shape, focus: Bool = true) {
        context = .drawing(shape); pickedAddress.clear(); map?.clearPoint(); updateArea()
        showWorkspace { [weak self] map in
            guard let self else { return }
            try self.owner.drawings.select(shape.id, on: map)
            try self.owner.drawings.draw(shape, on: map)
            self.render()
            if focus {
                if shape.kind == .point, let point = shape.points.first {
                    self.pendingFocus = (point, nil); self.scheduleFocus()
                } else { try self.fitGeometry(shape.bounds, on: map) }
            }
        }
    }
    func replaceDrawingSelection(_ shape: InspectorDrawing.Shape) throws {
        context = .drawing(shape)
        if let map { try owner.drawings.select(shape.id, on: map) }
        refreshObjects()
    }
    private func fitGeometry(_ points: [GeoPoint], on map: PuntiviaMap) throws {
        view.layoutIfNeeded()
        let top = slot.convert(CGPoint(x: 0, y: toolbar.frame.maxY + 32), from: view).y
        let bottom = slot.convert(CGPoint(x: 0, y: (drawing == nil ? sheet.settledTop : drawingPanel.frame.minY) - 24), from: view).y
        try map.fit(points, edgePadding: UIEdgeInsets(top: max(0, top), left: 32, bottom: max(0, map.view.bounds.height - bottom), right: 32))
    }
    func focusGeometry(_ points: [GeoPoint]) {
        guard let first = points.first else { return }
        if points.count == 1 { focusWorkspace(first); return }
        stageWorkspace { [weak self] map in try self?.fitGeometry(points, on: map) }
    }
    func endRouteContext() {
        if context.routeSummary != nil { context = .device; workspaceFocus = nil; render() }
    }
    private func removeRoute() {
        for workspace in workspaces.allObjects { workspace.perform { try workspace.removeRoute() } }
    }
    func fitWorkspace(_ points: [GeoPoint], route: InspectorRoutePlan) {
        sheet.collapse()
        context = .route(title: route.title, summary: route.summary(t), plan: route); pickedAddress.clear(); map?.clearPoint(); updateArea()
        showWorkspace { [weak self] map in
            guard let self else { return }
            self.view.layoutIfNeeded()
            let top = self.slot.convert(CGPoint(x: 0, y: self.toolbar.frame.maxY + 32), from: self.view).y
            let bottom = self.slot.convert(CGPoint(x: 0, y: self.sheet.frame.minY - 24), from: self.view).y
            try map.fit(points, edgePadding: UIEdgeInsets(top: max(0, top), left: 32,
                bottom: max(0, map.view.bounds.height - bottom), right: 32))
        }
    }
    private func applyWorkspaceFocus() {
        guard !lendingFromMap, reviewMap == nil, let action = workspaceFocus, let map, map.isReady, owner.mapIsVisible, view.window != nil else { return }
        workspaceFocus = nil
        do { try action(map) } catch let error as LocationProblem { mapError = error; render() } catch {}
    }
    private var darkMap: Bool {
        let appearance = owner.display.appearance
        return (appearance == .unspecified ? owner.traitCollection.userInterfaceStyle : appearance) == .dark
    }
    private func ensureMap(appear: Bool = true) {
        if map == nil && !mapFailed {
            do {
                let surface = try PuntiviaMap(
                    runtime: owner.runtime, initialCenter: try owner.mapPreferences.startupCenter(in: owner.runtime),
                    initialZoom: owner.mapPreferences.zoom, onTap: { [weak self] in self?.pick($0) },
                    onError: { [weak self] in
                        if let review = self?.reviewMap { review.failure?($0); return }
                        self?.mapError = $0
                        self?.render()
                    })
                surface.onDeviceViewPositioned = { [weak self, weak surface] marker in
                    guard let self, let surface, self.map === surface else { return }
                    let newAnchor = marker.window != nil && self.reticle.superview !== marker
                    if marker.window != nil {
                        self.reticle.attach(to: marker)
                    } else if self.reticle.superview === marker {
                        self.reticle.removeFromSuperview()
                    }
                    self.updateDeviceOverlay(newAnchor: newAnchor)
                }
                surface.onCameraChanged = { [weak self] in
                    if let review = self?.reviewMap { review.cameraChanged(); return }
                    if self?.drawing?.insertion != nil { self?.updateInsertionGuide() }
                    self?.updateCompass(); self?.workspaces.allObjects.forEach { $0.cameraChanged() }
                    self?.starMap.update()
                }
                surface.onObject = { [weak self] id in
                    guard let self, self.reviewMap == nil else { return }
                    if let drawing = self.drawing { drawing.objectSelected(id) }
                    else if let object = self.owner.drawings.objects.first(where: { $0.id == id }) { self.showDrawing(object, focus: false) }
                }
                surface.onCameraGesture = { [weak self] in
                    if let review = self?.reviewMap { review.cameraGesture(); return }
                    self?.cancelCameraFocus()
                    self?.drawing?.cursorMoved()
                }
                surface.onPlace = { [weak self] place in self?.pick(place.coordinate, place: place) }
                surface.onLongPress = { [weak self] in self?.pick($0) }
                surface.onReady = { [weak self] in
                    guard let self else { return }
                    if let reviewMap { deferredMapReady = true; reviewMap.ready() }
                    else { mainMapReady() }
                }
                try owner.mapPreferences.apply(to: surface)
                surface.setLabelLanguage(t.usesChineseLabels ? .chinese : .english)
                surface.setDarkAppearance(darkMap)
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
        if appear, reviewMap == nil, let map, !appeared {
            appeared = true
            map.appear()
            scheduleFocus()
        }

    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) {
            drawingPanel.layer.borderColor = UIColor.pvLine.resolvedColor(with: traitCollection).cgColor
            if reviewMap == nil { map?.setDarkAppearance(darkMap) }
            if reviewMap == nil, let map, map.isReady {
                updateArea()
                owner.mapTools(for: .mapLab).perform {
                    try owner.drawings.render(on: map, excluding: drawing?.objectID)
                }
            }
        }
    }

    private func pick(_ point: GeoPoint, place: BasemapPlace? = nil, context supplied: InspectorMapContext? = nil) {
        guard reviewMap == nil else { return }
        if let drawing { drawing.cursorMoved(); focusWorkspace(point); return }
        guard let map else { return }
        do {
            map.clearPoint()
            requests.cancelFocus()
            pickedAddress.clear()
            temporaryDisplay = InspectorObjectDisplay()
            context = supplied ?? .point(point, name: place?.name, identifier: place?.id, address: nil, place: place)
            sheet.scroll.setContentOffset(.zero, animated: false)
            updateArea()
            render()
            pendingFocus = (point, nil)
            scheduleFocus()
        } catch let error as LocationProblem { mapError = error; render() } catch {}
    }
    var referenceRadiusMeters: Int? { pointDisplay.rangeMeters }
    var radiusLabel: String { referenceRadiusMeters.map { "\($0) m" } ?? "—" }
    // Keep the user's switch gesture visible behind the editor. The map and
    // the radius readout change only when the first valid radius is confirmed.
    private weak var pendingAreaEditor: UIAlertController?
    func editRadius(from presenter: UIViewController, enabling: Bool = false, changed: @escaping () -> Void) {
        let alert = InspectorReferenceRadius.editor(referenceRadiusMeters, text: t, cancel: { [weak self] in
            guard enabling else { return }
            self?.pendingAreaEditor = nil
            self?.render()
        }) { [weak self] value in
            guard let self else { return }
            if enabling { self.pendingAreaEditor = nil }
            self.changeRange(value, enabled: enabling || self.referenceArea)
            changed()
        }
        if enabling { pendingAreaEditor = alert }
        alert.view.tintColor = owner.display.accent
        alert.view.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
        presenter.present(alert, animated: true) { [weak alert] in
            guard let alert else { return }
            (alert.presentationController?.containerView ?? alert.view).addGestureRecognizer(InspectorKeyboardDismissGesture())
        }
    }
    private func changeRange(_ meters: Int, enabled: Bool) {
        guard (1...Int(Int32.max)).contains(meters) else { return }
        if enabled && !owner.drawings.visible(.ranges) { showNotification(t("layer_range_off"), kind: .info) }
        var value = pointDisplay
        value.rangeMeters = meters
        value.rangeEnabled = enabled
        if let shape = context.shape, shape.kind == .point {
            guard meters == shape.display.rangeMeters || !owner.fences.protects(shape.regionID) else {
                showNotification(t("fence_locked"), kind: .error); render(); return
            }
            owner.mapTools(for: .mapLab).updateDisplay(id: shape.id, star: shape.saved, value: value)
        } else if case .point = context, context.star == nil {
            temporaryDisplay = value
            updateArea()
            render()
        }
    }
    var showsReferenceArea: Bool { referenceArea }
    private func updateArea() {
        guard let map else { return }
        do {
            if case .point = context, context.star == nil, referenceArea, owner.drawings.visible(.ranges), let selected {
                try InspectorGeometryRenderer.range(InspectorGeometryRenderer.selectionID, point: selected,
                    meters: referenceRadiusMeters, selected: true, on: map)
            } else {
                try map.removeObject(InspectorGeometryRenderer.selectionID + ".range")
            }
        } catch { showNotification(error.localizedDescription, kind: .error) }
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
        markPositionPrevious()
    }
    // Keep the last dot and north reference, without suggesting a live reading.
    private func markPositionPrevious() {
        fresh = false
        signalOnPlacement = false
        reticle.clearReading()
        setMapHeading(nil)
    }
    private func receive(_ event: InspectorMapRequests.Event) {
        switch event {
        case .result(let result):
            switch result {
            case .success(let sample):
                expireCenter()
                signalOnPlacement = !usableFix || requests.waitingForCenter
                fix = sample; fresh = true; problem = nil
                do { try displayFix(sample) } catch let error as LocationProblem { mapError = error } catch {}
            case .failure(let error): problem = error; return
            }
        case .stale:
            markPositionPrevious()
        case .state:
            if !requests.running {
                stopHeading()
            } else if headingWatch == nil, owner.ready {
                headingWatch = try? owner.runtime.observeDeviceHeading { [weak self] degrees in
                    guard let self else { return }
                    self.bearing = degrees
                    self.showHeading(self.currentSample ? degrees : nil)
                }
            }
        }
        render()
    }
    private func notifyCopied() { showNotification(t("copied"), kind: .success) }
    func showNotification(_ message: String, kind: InspectorNotification.Kind) {
        if notificationHost == nil {
            let host = UIHostingController(rootView: InspectorNotificationView(notification: notification))
            addChild(host); host.view.backgroundColor = .clear; host.view.isUserInteractionEnabled = false
            host.view.translatesAutoresizingMaskIntoConstraints = false; view.addSubview(host.view)
            NSLayoutConstraint.activate([host.view.topAnchor.constraint(equalTo: toolbar.bottomAnchor),
                host.view.leadingAnchor.constraint(equalTo: view.leadingAnchor), host.view.trailingAnchor.constraint(equalTo: view.trailingAnchor), host.view.heightAnchor.constraint(equalToConstant: 120)])
            host.didMove(toParent: self); notificationHost = host
        }
        notification.show(message, kind: kind)
    }
    @objc private func copySelection() {
        guard let selected else { return }
        UIPasteboard.general.string = InspectorCoordinateText.format(selected)
        notifyCopied()
    }
    private func positionScaleControls() {
        let available = min(sheet.frame.minY, recenter.frame.minY) - toolbar.frame.maxY
        actions.updateScale(map?.isReady == true && drawing == nil ? map?.zoomLevel : nil,
            availableHeight: available, portrait: view.bounds.height > view.bounds.width)
    }

    private func zoom(by step: Double) {
        guard let map, map.isReady, drawing == nil, let level = map.zoomLevel else { return }
        do {
            let anchor = visibleMapAnchor
            guard let point = try map.coordinate(at: anchor) else {
                showNotification(t("map_anchor_unavailable"), kind: .error)
                return
            }
            try map.moveCamera(to: point, zoom: min(22, max(4, level + step)), anchor: anchor)
            cancelCameraFocus()
        } catch let error as LocationProblem {
            showNotification(t.problem(error), kind: .error)
        } catch { showNotification(error.localizedDescription, kind: .error) }
    }

    @objc private func resetNorth() { map?.resetNorth(); updateCompass() }
    // Exactly one pointer owns the bearing. Fall back to the map tip when
    // the screen-space scale would conflict with perspective or an overlay.
    private func showHeading(_ degrees: Double?) {
        if reticle.isHidden { setMapHeading(degrees) }
        else { reticle.setHeading(degrees) }
    }

    private func setMapHeading(_ degrees: Double?) {
        do { try map?.setDeviceHeading(degrees) }
        catch let error as LocationProblem { mapError = error }
        catch {
            let cause = error as NSError
            mapError = LocationProblem("providerFailed", stage: "map", nativeCode: cause.code, nativeDomain: cause.domain)
        }
    }

    private func updateCompass() {
        if let map, let selected, let at = try? map.screenPosition(of: selected) {
            placeMarker(selectedMarker, at: slot.convert(at, to: view), pin: true)
        } else {
            selectedMarker.isHidden = true
        }
        let degrees = map?.northAngle ?? 0
        showsDevice = owner.ready && fix != nil && appeared
        if showsDevice, case .device = context, drawing == nil,
           let map, let status = try? map.cameraStatus(), status.fOverlooking == 0 {
            dialNorth = degrees
        } else {
            dialNorth = nil
        }
        updateDeviceOverlay()
        north.isHidden = map == nil || drawing != nil || !degrees.isFinite
        positionScaleControls()
        guard degrees.isFinite else { return }
        needle.transform = CGAffineTransform(rotationAngle: degrees * .pi / 180)
        north.accessibilityValue = "\(Int(degrees.rounded()))°"
    }

    /// This can run during annotation layout, before a camera callback has the final projection.
    private func updateDeviceOverlay(newAnchor: Bool = false) {
        guard showsDevice, appeared, let marker = reticle.superview, marker.window != nil,
              marker.isDescendant(of: slot) else {
            deviceMarker.isHidden = true
            reticle.hide()
            return
        }
        let center = marker.convert(reticle.center, to: view)
        placeMarker(deviceMarker, at: center, pin: false)
        let wasHidden = reticle.isHidden
        reticle.update(northAngle: dialNorth)
        if newAnchor || wasHidden != reticle.isHidden {
            if !reticle.isHidden { setMapHeading(nil) }
            showHeading(currentSample ? bearing : nil)
        }
        if signalOnPlacement, pendingFocus == nil, map?.isReady == true {
            signalOnPlacement = false
            if currentSample { reticle.signalFix() }
        }
    }
    private func placeMarker(_ marker: UIView, at center: CGPoint, pin: Bool) {
        guard view.bounds.contains(center) else {
            marker.isHidden = true
            return
        }
        let frame = CGRect(x: center.x - 12, y: center.y - (pin ? 32 : 16), width: 24, height: 32)
        if marker.frame != frame { marker.frame = frame }
        if marker.isHidden { marker.isHidden = false }
    }
    @objc private func retryAddress() {
        let state = selected == nil ? deviceAddress : pickedAddress
        if state.failed { state.clear(); render() }
    }
    @objc private func copyPoint() {
        if let fix {
            UIPasteboard.general.string = InspectorCoordinateText.format(fix.coordinate)
            notifyCopied()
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
        let current = owner.requestPolicy.acceptsAge(seconds: age(of: sample))
        showHeading(current ? bearing : nil)
        if requests.takeFocus(fresh: current) { focusDevice(sample) }
    }
    private func focusDevice(_ sample: LocationFix) {
        pendingFocus = (sample.coordinate, owner.mapPreferences.zoom)
        scheduleFocus()
    }
    private var uptimeMs: Int { Int(ProcessInfo.processInfo.systemUptime * 1000) }
    private func expireCenter() {
        if requests.expireCenter(nowMs: uptimeMs) { showNotification(t("recenter_timeout"), kind: .info) }
    }
    private func cancelCameraFocus() {
        let waiting = requests.waitingForCenter
        requests.cancelFocus()
        pendingFocus = nil
        signalOnPlacement = false
        if waiting { render() }
    }
    private var currentSample: Bool {
        fresh && fix.map { owner.requestPolicy.acceptsAge(seconds: age(of: $0)) } == true
    }
    private var usableFix: Bool { owner.ready && currentSample }
    @objc private func center() {
        if selected != nil || context.shape != nil || context.routeSummary != nil {
            map?.clearPoint()
            pickedAddress.clear()
            context = .device
            updateArea()
            requests.cancelFocus()
            pendingFocus = nil
            if !usableFix { render(); return }
        }
        explicitWatch = true
        problem = nil
        guard owner.ready else {
            owner.accessAction()
            return
        }
        if map == nil { ensureMap() }
        guard map != nil else { render(); return }
        if requests.recenter(current: currentSample, nowMs: uptimeMs, timeoutMs: owner.requestPolicy.firstFixTimeoutMs),
           let fix {
            signalOnPlacement = true
            focusDevice(fix)
        }
        render()
    }
    private func updateClock() {
        expireCenter()
        if case .device = context, !expanded, drawing == nil, problem == nil, mapError == nil,
           map != nil, !requests.waitingForCenter, deviceAddress.state != .waiting, usableFix, let fix {
            sheet.subtitle.text = ageText(fix, seconds: age(of: fix))
        } else {
            render()
        }
    }

    private func ageText(_ sample: LocationFix, seconds: Int64) -> String {
        String(format: t(sample.sampledAtMs == nil ? "received_ago" : "fresh_ago"), t.duration(Int(seconds)))
    }

    private func age(of sample: LocationFix) -> Int64 {
        max(0, (Int64(Date().timeIntervalSince1970 * 1000) - (sample.sampledAtMs ?? sample.receivedAtMs)) / 1000)
    }

    func updateDisplay() {
        guard isViewLoaded else { return }
        map?.setLabelLanguage(t.usesChineseLabels ? .chinese : .english)
        if reviewMap == nil { map?.setDarkAppearance(darkMap) }
        north.accessibilityLabel = t("north_reset")
        actions.labels(t)
        north.setNeedsUpdateConfiguration()
        render()
    }
    private func renderRoute(_ route: InspectorRoutePlan?) {
        readings.content.isHidden = route != nil
        guard displayedRoute?.line !== route?.line else { return }
        displayedRoute = route
        for host in [routeJourneyHost, routeTimelineHost].compactMap({ $0 }) {
            host.willMove(toParent: nil); host.view.removeFromSuperview(); host.removeFromParent()
        }
        routeJourneyHost = nil; routeTimelineHost = nil; sheet.routeJourney.isHidden = route == nil || route?.publicTransport == false
        guard let route else { return }
        let journey = InspectorRouteHostingController(rootView: AnyView(InspectorRouteJourney(route: route, t: t).padding(.vertical, 10)))
        let timeline = InspectorRouteHostingController(rootView: AnyView(InspectorRouteTimeline(route: route, t: t)))
        for (host, stack) in [(journey, sheet.routeJourney), (timeline, sheet.details)] {
            addChild(host); stack.addArrangedSubview(host.view); host.didMove(toParent: self)
        }
        routeJourneyHost = journey; routeTimelineHost = timeline
        sheet.scroll.setContentOffset(.zero, animated: false)
    }

    private func render() {
        guard reviewMap == nil, isViewLoaded else { return }
        if readingIdentity != context.readingIdentity {
            readingIdentity = context.readingIdentity
            sheet.scroll.setContentOffset(.zero, animated: false)
        }
        let editing = drawing != nil && owner.runtime.hasConsent
        drawingCrosshair.isHidden = !editing
        updateInsertionGuide()
        if let map {
            map.view.tintColor = owner.display.accent
            owner.drawings.accent = owner.display.accent
            do {
                try owner.drawings.select(editing ? nil : context.shape?.id, on: map, excluding: drawing?.objectID)
                if geometryAccent != owner.display.accent {
                    geometryAccent = owner.display.accent
                    try owner.drawings.render(on: map, excluding: drawing?.objectID)
                    drawingCrosshair.image = InspectorGeometryRenderer.crosshair(accent: owner.display.accent)
                    if let drawing { try InspectorGeometryRenderer.draft(drawing.vertices, kind: drawing.kind, active: drawing.editingVertex, radius: drawing.circleRadius, on: map, accent: owner.display.accent) }
                }
                let point = editing || context.shape != nil ? nil : selected
                if point?.latitude != renderedSelection?.latitude || point?.longitude != renderedSelection?.longitude || point?.coordinateSystem != renderedSelection?.coordinateSystem {
                    if let point { try InspectorGeometryRenderer.marker(InspectorGeometryRenderer.selectionID, point: point, on: map, accent: owner.display.accent, selected: true) }
                    else { try map.removeObject(InspectorGeometryRenderer.selectionID) }
                    renderedSelection = point
                }
            } catch let error as LocationProblem { mapError = error } catch { mapError = LocationProblem("drawingFailed", stage: "drawing") }
        }
        actions.editing(editing)
        drawingPanel.isHidden = !editing; drawingSave.isHidden = !editing; drawingCancel.isHidden = !editing; drawingUndo.isHidden = !editing
        sheet.isHidden = editing; north.isHidden = editing || map == nil
        positionRecenter(editing: editing)
        positionRecording()
        if let drawing, editing {
            drawingTitle.text = drawing.displayName
            if let slot = drawing.insertion {
                drawingNote.text = drawing.slotTitle(slot) + "\n" + t("vertex_position")
            } else {
                drawingNote.text = drawing.kind == .circle ? t("drawing_circle_hint") : drawing.kind == .point ? t("drawing_point_hint") : drawing.editingVertex.map { String(format: t("drawing_editing_vertex"), $0 + 1) + "\n" + t("drawing_point_hint") } ?? String(format: t("geometry_point_count"), drawing.vertices.count)
            }
            drawingControls?.view.isHidden = drawing.kind == .point || (drawing.kind != .circle && drawing.vertices.isEmpty)
            drawingAdd.isHidden = drawing.kind == .point; drawingUndo.isHidden = drawing.kind == .point
            drawingRename.isEnabled = !drawing.savingDrawing
            InspectorStyle.capsule(drawingSave, title: t(drawing.starID == nil ? "drawing_done" : "save"), symbol: "check", primary: true)
            InspectorStyle.capsule(drawingCancel, title: t("cancel"), symbol: "close")
            InspectorStyle.capsule(drawingAdd, title: t(drawing.insertion != nil ? "vertex_insert" : drawing.kind == .circle ? (drawing.vertices.isEmpty ? "circle_set_center" : "circle_move_center") : drawing.editingVertex == nil ? "add_center" : "drawing_replace_vertex"), symbol: "target")
            InspectorStyle.action(drawingAdd, radius: 10, fontSize: 13, elevated: false, onFace: true)
            InspectorStyle.capsule(drawingUndo, title: t("undo_vertex"), symbol: "undo")
            drawingSave.isEnabled = drawing.insertion == nil && !drawing.savingDrawing && (drawing.kind == .point ? map?.isReady == true : drawing.vertices.count >= drawing.kind.minimumPoints && (drawing.kind != .circle || drawing.circleRadius != nil))
            drawingCancel.isEnabled = !drawing.savingDrawing
            drawingAdd.isEnabled = !drawing.savingDrawing && map?.isReady == true && map?.centerPoint != nil
            drawingUndo.isEnabled = drawing.insertion == nil && !drawing.savingDrawing && drawing.canUndoDrawing
        }
        let allowed = owner.runtime.hasConsent
        let age = fix.map { self.age(of: $0) } ?? 0
        if fresh, !owner.requestPolicy.acceptsAge(seconds: age) { markPositionPrevious() }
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
            state = fresh ? "current" : "previous"
        } else {
            state = live ? "searching" : "idle"
        }
        let object = allowed ? context.shape : nil
        let picked = allowed && (selected != nil || object != nil)
        let history = allowed ? context.record : nil
        let route = allowed ? context.routeSummary : nil
        let shown = picked ? selected : route == nil ? fix?.coordinate : nil
        let address = picked ? pickedAddress : deviceAddress
        if let shown, history == nil, appeared, let map, allowed && (picked || owner.ready) {
            address.update(map: map, point: shown, device: !picked, knownAddress: picked ? context.address : fix?.details.address) { [weak self] in self?.render() }
        }
        positionMapNotice()
        blankTitle.text = t(allowed ? "map_error" : "map_blank"); blankNote.text = t(allowed ? "no_fix" : "map_notice")
        sheet.modeImage.image = InspectorStyle.icon(picked ? "pin" : route == nil ? "pulse" : "map", size: 14)
        sheet.dot.isHidden = picked || route != nil; sheet.dot.backgroundColor = usableFix ? .pvSuccess : .pvMuted
        sheet.mode.text = object.map { t($0.starID == nil ? "drawn_object" : "star_saved") } ?? t(history != nil ? "history_position" : route != nil ? "route_preview" : picked ? "map_selected_place" : allowed && owner.authorized && owner.services != false ? "live_location" : "permission_state")
        let addressTitle = address.result.flatMap { result -> String? in
            if let street = result.street { return street + (result.streetNumber ?? "") }
            return result.district ?? result.formatted
        } ?? address.address
        var title = t(fix != nil && allowed && (owner.services == false || !owner.authorized) ? "previous" : state)
        var subtitle = fix.map { (state == "current" ? "" : t(state) + " · ") + ageText($0, seconds: age) } ?? t("no_fix")
        if let history {
            title = t.historyOutcome(history.outcome); subtitle = t.historyTime(history.fields["sampledAtMs"].flatMap(Int64.init) ?? history.receivedAtMs)
        } else if let route {
            title = context.routePlan?.duration.map(t.duration) ?? t("route_duration_unknown"); subtitle = route
        } else if let object {
            title = object.name
            if object.kind == .point, let star = object.saved, star.name.isEmpty,
               star.points.first?.name.isEmpty == true, star.detail.isEmpty, let resolved = address.address { title = resolved }
            subtitle = object.kind == .point ? context.address ?? addressTitle ?? t("point_shape") : t(object.kind.label) + " · " + (object.kind == .circle ? String(format: "%g m", object.radiusMeters!) : String(format: t("geometry_point_count"), object.points.count))
        } else if picked {
            title = context.name ?? addressTitle ?? t("selection")
            subtitle = context.address ?? address.result?.description ?? t("map_selected_place")
        } else if (!allowed || !owner.authorized) && !owner.providesAccessControls {
            subtitle = t("permission_hint")
        } else if !allowed { subtitle = t("map_notice")
        } else if mapError == nil, state == "failure", let fix {
            subtitle = t("previous") + " · " + ageText(fix, seconds: age)
        } else if mapError != nil || problem != nil { subtitle = t("map_update_failed")
        } else {
            if owner.ready { title = addressTitle ?? title }
        }
        if picked && history == nil && shown != nil {
            subtitle = t("map_reference_unavailable")
            if let point = shown, let fix, let distance = try? point.distance(to: fix.coordinate) {
                subtitle = t(usableFix ? "map_current_distance" : "map_previous_distance") + " · " + t.distance(distance)
            }
        }
        sheet.title.text = title; sheet.subtitle.text = subtitle
        sheet.title.font = InspectorStyle.text(route == nil ? 20 : 25, .semibold)
        renderRoute(allowed ? context.routePlan : nil)
        sheet.allowsDetails(allowed && (route != nil || object != nil || shown != nil || mapError != nil || problem != nil))
        sheet.hint.text = t(expanded ? "collapse_short" : "expand_short")
        sheet.disclosureImage.image = InspectorStyle.icon(expanded ? "down" : "up", size: 12)
        sheet.unit.text = t("accuracy")
        let accuracy = history?.fields["accuracyMeters"].flatMap(Double.init) ?? (picked || route != nil ? nil : fix?.horizontalAccuracyMeters)
        sheet.metric.isHidden = accuracy == nil || (!picked && (!owner.authorized || owner.services == false))
        if let accuracy {
            let value = NSMutableAttributedString(string: String(format: "%.0f", locale: t.locale, accuracy), attributes: [.font: InspectorStyle.numericSerif(30)])
            value.append(NSAttributedString(string: " m", attributes: [.font: InspectorStyle.serif(15, italic: true)]))
            sheet.readout.attributedText = value
        }
        sheet.header.accessibilityLabel = t(expanded ? "collapse" : "expand")
        sheet.header.accessibilityValue = [title, subtitle, shown.map(t.point) ?? ""].joined(separator: ". ")
        var fields: [(String, String)] = [], technical: [(String, String)] = []
        var sample: InspectorText.MapSample?
        if let object, [.polygon, .circle].contains(object.kind) {
            do { fields.append(("region_area", String(format: "%.1f m²", try InspectorRegionMeasure.area(object, runtime: owner.runtime)))) }
            catch let error as LocationProblem { technical.append(("region_area", t.problem(error))) }
            catch { technical.append(("region_area", error.localizedDescription)) }
        }
        if let object, object.kind == .line {
            do { fields.append(("geometry_length", t.distance(try InspectorRegionMeasure.length(object)))) }
            catch let error as LocationProblem { technical.append(("geometry_length", t.problem(error))) }
            catch { technical.append(("geometry_length", error.localizedDescription)) }
        }
        if let history {
            fields = [("history_sampled", history.fields["sampledAtMs"].flatMap(Int64.init).map(t.historyTime) ?? t("field_absent")),
                      ("history_received", t.historyTime(history.receivedAtMs))]
            if let original = context.original, original.coordinateSystem != shown?.coordinateSystem { technical.append(("history_original_coordinate", t.point(original))) }
            technical += [("history_native_outcome", history.outcome), ("history_record_id", history.id)]
        } else if picked, let selected {
            readings.radius.setTitle(radiusLabel, for: .normal)
            readings.radius.accessibilityLabel = t("target_range") + " " + radiusLabel
            let savingDisplay = object.map { owner.drawings.changing.contains($0.id) } ?? false
            readings.range.isEnabled = !savingDisplay
            readings.radius.isEnabled = !savingDisplay
            if !savingDisplay && pendingAreaEditor == nil && readings.range.isOn != referenceArea {
                readings.range.setOn(referenceArea, animated: readings.range.window != nil && !UIAccessibility.isReduceMotionEnabled)
            }
            if let fix, (try? selected.distance(to: fix.coordinate)) != nil {
                fields = [("map_reference_time", String(format: t(fix.sampledAtMs == nil ? "received_ago" : "fresh_ago"), t.duration(Int(age)))),
                          ("map_reference_accuracy", t.accuracy(fix))]
            }
            if let id = context.identifier { technical.append(("place_identifier", id)) }
        } else if let fix, allowed, !picked, route == nil {
            sample = t.mapSample(fix, heading: usableFix ? bearing : nil, retained: &observationKeys)
        }
        if !picked && route == nil, let error = mapError ?? problem { technical.append(("map_native_error", t.problem(error))) }
        else if let error = mapError, error.stage == "drawing" { technical.append(("map_native_error", t.problem(error))) }
        let spoken = picked ? ([shown.map(t.point) ?? ""] + fields.map(t.row)).joined(separator: "\n") : t.sample(fix)
        readings.radius.isHidden = !referenceArea
        readings.render(point: allowed ? shown : nil, picked: picked, label: spoken, fields: allowed ? fields : [],
                        technical: technical, sample: sample, text: t)
        geometryActions.isHidden = object == nil
        geometryTest.isHidden = object == nil || ![.polygon, .circle].contains(object!.kind)
        readings.showGeometry(object != nil && object?.kind != .point)
        readings.placeStar(in: object == nil ? nil : geometryActions)
        readings.star.isEnabled = !savingStar && (object.map { !owner.drawings.changing.contains($0.id) } ?? true)
        geometryEdit.setTitle(t("map_edit_object"), for: .normal)
        geometryEdit.accessibilityLabel = t(object?.kind == .point ? "star_edit_point" : "drawing_edit")
        geometryRemove.setTitle(t("map_delete_object"), for: .normal)
        geometryRemove.accessibilityLabel = t("remove_object")
        if context.star != nil { readings.star.setTitle(t("unstar"), for: .normal) }
        else if object != nil && object?.kind != .point { readings.star.setTitle(t("star"), for: .normal) }
        readings.showRange(picked && selected != nil && history == nil, layerVisible: owner.drawings.visible(.ranges))
        readings.radius.isHidden = history != nil || !referenceArea
        let showsAddress = history == nil && shown != nil
        let line = showsAddress ? context.address ?? address.address : nil
        readings.setAddress(line,
                            status: showsAddress ? t(address.statusKey) : nil,
                            region: line == address.result?.formatted ? address.region : nil,
                            retry: address.failed, summary: title, text: t)
        readings.arrange(picked: picked, recorded: history != nil, geometry: object != nil)
        sheet.contentChanged()
        let refreshing = requests.waitingForCenter
        let label = t(refreshing ? "refreshing_location" : usableFix ? "return_device" : "end_selection")
        let presentation = RecenterPresentation(title: picked ? t(usableFix ? "return_device" : "end_selection") : nil,
            symbol: picked && !usableFix ? "pin" : "target", loading: refreshing)
        if presentation != recenterPresentation {
            recenterPresentation = presentation
            InspectorStyle.capsule(recenter, title: presentation.title, symbol: presentation.symbol, loading: refreshing, glass: true)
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
            picked || cta == nil || cta == "retry"
            || (!missingKey && (!allowed || !owner.authorized || owner.services == false)
                && !owner.providesAccessControls)
        sheet.setDetailSpacing(route: route != nil)
        sheet.retry.isHidden = picked || cta != "retry"
        sheet.retry.accessibilityLabel = t("retry")
        sheet.header.isAccessibilityElement = sheet.retry.isHidden
        if let cta, sheet.primary.configuration?.title != t(cta) {
            var action = UIButton.Configuration.plain(); action.title = t(cta)
            action.titleTextAttributesTransformer = .init { a in var b = a; b.font = InspectorStyle.text(13, .semibold); return b }; sheet.primary.configuration = action
            InspectorStyle.action(sheet.primary, primary: route == nil, fontSize: 13, elevated: false, onFace: true)
        }
        updateCompass()
    }
}
