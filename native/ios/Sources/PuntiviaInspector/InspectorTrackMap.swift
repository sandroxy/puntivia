import UIKit
import BaiduMapAPI_Map
import PuntiviaLocation
import PuntiviaMap

/// Borrows the shared view and returns its camera and retained overlay objects on dismissal.
@MainActor final class InspectorTrackMap: UIView, BMKMapViewDelegate, @preconcurrency BMKMapGestureDelegate {
    private let runtime: PuntiviaLocation
    private let home: InspectorMapScreen
    private var savedCamera: BMKMapStatus?
    private var annotations = [BMKAnnotation]()
    private var overlays = [BMKOverlay]()
    private var framing: InspectorTrackFraming?
    private enum OverviewCheck { case verifyCamera, avoidFollow }
    private var overviewCheck: OverviewCheck?
    private var anchor = CGPoint.zero
    private var track: InspectorTrack?
    private var trace = Trace()
    private var summaryPoints: [GeoPoint]?
    private var summaryCamera: (center: GeoPoint, camera: BMKMapStatus)?
    private var map: PuntiviaMap?
    private var points: [GeoPoint] = []
    private var current: GeoPoint?
    private var fitted = false
    private var following = false
    private var manual = false
    private var reframing: (center: GeoPoint, camera: BMKMapStatus)?
    private var active = false
    private var projectionCheck: CADisplayLink?
    private var checksLeft = 0
    private var expectedCenter: GeoPoint?
    var gesture: (() -> Void)?
    var failure: ((Error) -> Void)?

    init(home: InspectorMapScreen, runtime: PuntiviaLocation, track: InspectorTrack?) {
        self.home = home
        self.runtime = runtime
        self.track = track
        super.init(frame: .zero)
        clipsToBounds = true
        accessibilityIdentifier = "puntivia.trackMap"
        trace.host = self
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func open() {
        do {
            for (index,stop) in (track?.stops ?? []).enumerated() {
                if let group = track?.repeated(at: index,between: false), index > group.lowerBound {
                    points.append(points[group.lowerBound])
                } else { points.append(try InspectorHistoryRecord.mapCoordinate(stop.coordinate,in: runtime)) }
            }
            current = points.first
            let map = try home.beginTrackReview(self)
            self.map = map
            if map.isReady { savedCamera = try map.cameraStatus() }
            guard let native = map.view as? BMKMapView else { throw LocationProblem("mapUnavailable",stage: "track") }
            map.clearLocation()
            annotations = native.annotations ?? []
            overlays = native.overlays ?? []
            if !annotations.isEmpty { native.removeAnnotations(annotations) }
            if !overlays.isEmpty { native.removeOverlays(overlays) }
            native.frame = bounds
            trace.frame = bounds
            trace.isHidden = true
            addSubview(native)
            addSubview(trace)
            try map.setEventDelegate(self)
            if native.gestureDelegate == nil { native.gestureDelegate = self }
            appear()
            setNeedsLayout()
        } catch { failure?(error) }
    }

    // The SDK can report the new camera while still projecting through the previous frame.
    // Check one anchor before caching the entire path. No polling runs during ordinary playback.
    nonisolated func mapView(_ mapView: BMKMapView, regionDidChangeAnimated animated: Bool) {
        DispatchQueue.main.async { [weak self] in self?.refreshProjection() }
    }
    nonisolated func mapViewDidFinishRendering(_ mapView: BMKMapView) {
        DispatchQueue.main.async { [weak self] in self?.refreshProjection() }
    }
    private func refreshProjection() {
        guard active, fitted, map != nil, projectionCheck == nil else { return }
        let check = CADisplayLink(target: self,selector: #selector(checkProjection))
        projectionCheck = check
        checksLeft = 8
        check.add(to: .main,forMode: .common)
    }
    @objc private func checkProjection() {
        guard active, let map, map.isReady, let native = map.view as? BMKMapView else {
            stopChecking()
            return
        }
        // A camera target may be outside the location provider's service area.
        // Compare the SDK's own coordinate and screen anchor without requesting a fix.
        let camera = native.getMapStatus()
        let p = native.convert(camera.targetGeoPt,toPointTo: native)
        checksLeft -= 1
        // A constrained viewport may not honor the requested anchor. Yield to the
        // native projection in that case, then listen for the next render completion.
        var aligned = abs(p.x - camera.targetScreenPt.x) <= 1 && abs(p.y - camera.targetScreenPt.y) <= 1
        if let target = expectedCenter {
            // Before the projection switches, the old target can also look aligned.
            let actual = native.convert(.init(latitude: target.latitude, longitude: target.longitude),toPointTo: native)
            aligned = abs(actual.x-anchor.x) <= 1 && abs(actual.y-anchor.y) <= 1
        }
        if !aligned && checksLeft > 0 {
            // A just-borrowed map can still be finishing its previous appearance.
            // Spread the remaining checks across that transition only for a stale projection.
            if checksLeft == 5, overviewCheck == .verifyCamera, !bounds.contains(p) {
                projectionCheck?.preferredFramesPerSecond = 10
            }
            return
        }
        stopChecking()
        if let check = overviewCheck, let framing {
            trace.reproject()
            do {
                // A fast handoff can leave the renderer on the live map's projection.
                // Resubmit the SDK's own camera once if its target still projects offscreen.
                if check == .verifyCamera && !aligned && !bounds.contains(p) {
                    overviewCheck = .avoidFollow
                    try map.setCameraStatus(camera)
                    refreshProjection()
                    return
                }
                let adjustment: CGRect?
                if let track {
                    guard try trace.project(self, on: map) else { return }
                    adjustment = track.singlePlace ? nil : framing.adjustment(trace.projected, stops: track.stops)
                } else {
                    guard let capture, try trace.projectRecording(self,on:map,data:capture) else { return }
                    // The previous follow projection can be self-consistent while the SDK
                    // is still applying the change of screen anchor. Verify the path itself.
                    if check == .verifyCamera, moving,
                       trace.projected.contains(where: { !framing.available.insetBy(dx:-4,dy:-4).contains($0) }) {
                        overviewCheck = .avoidFollow
                        try fit(framing.available, on: map)
                        refreshProjection()
                        return
                    }
                    adjustment = framing.adjustment(trace.projected) { capture.path[$0].link == .continuous }
                }
                overviewCheck = nil
                if let frame = adjustment {
                    try fit(frame, on: map)
                    refreshProjection()
                    return
                }
            } catch { overviewCheck = nil; failure?(error); return }
        } else {
            // Tile and compass refreshes need not rebuild a stationary recording.
            if track == nil, !trace.isHidden, trace.recordingAligned(points, on: native) { return }
            trace.reproject()
        }
        trace.isHidden = false
        trace.setNeedsDisplay()
    }
    private func stopChecking() {
        expectedCenter = nil
        projectionCheck?.invalidate()
        projectionCheck = nil
    }

    func ready() { fitIfNeeded() }
    func cameraChanged() { trace.reproject() }
    // A follow update may already be changing the region when the finger moves.
    // Observe the SDK's own pan before the next fix, and leave the map in charge of it.
    func handlePanGesture(_ gesture: UIPanGestureRecognizer!) -> Bool {
        if active, gesture?.state == .began, let native = map?.view as? BMKMapView,
           native.isScrollEnabled { cameraGesture() }
        return false
    }

    func cameraGesture() {
        expectedCenter = nil
        manual = true
        reframing = nil
        overviewCheck = nil
        if following { following = false; gesture?() }
    }

    func appear() {
        guard let map, !active else { return }
        active = true
        map.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
        map.appear()
        if fitted { refreshProjection() }
    }
    func disappear() {
        guard active else { return }
        active = false
        stopChecking()
        map?.disappear()
    }
    func close() {
        guard let map else { return }
        if runtime.hasConsent, let native = map.view as? BMKMapView {
            map.clearLocation()
            do { try map.setDeviceHeading(nil) } catch { home.restoreError(error) }
            if native.gestureDelegate === self { native.gestureDelegate = nil }
            do { try map.setEventDelegate(nil) } catch { home.restoreError(error) }
            if !overlays.isEmpty { native.addOverlays(overlays) }
            if !annotations.isEmpty { native.addAnnotations(annotations) }
            if let savedCamera {
                do { try map.setCameraStatus(savedCamera) } catch { home.restoreError(error) }
            }
        }
        annotations.removeAll()
        overlays.removeAll()
        disappear()
        map.view.removeFromSuperview()
        self.map = nil
        home.endTrackReview(self,on: map)
    }

    // Read the old projection before the SDK surface changes size. A manual view and
    // a follow view move to the new visible center without resetting the user's zoom.
    private func rememberCamera() {
        guard fitted, manual || following, let map, map.isReady else { return }
        do {
            let center = following ? current : try map.coordinate(at: anchor)
            if let center { reframing = (center, try map.cameraStatus()) }
        } catch { failure?(error) }
    }

    // Keep the SDK map attached. A stop references a fix, not a report or a screen pixel.
    func beginPlayback(_ data: InspectorTrack) throws {
        let original = summaryPoints ?? points
        guard map != nil, data.stops.allSatisfy({ original.indices.contains($0.vertex) }) else {
            throw LocationProblem("mapUnavailable",stage:"recording")
        }
        // Replacing one review scope with another must not replace the recording's vertices or camera.
        if summaryPoints == nil {
            rememberCamera()
            summaryCamera = reframing
            summaryPoints = points
        }
        points = data.stops.map { original[$0.vertex] }
        switchTrace(data)
        reframing = nil
    }

    func endPlayback() {
        guard let saved = summaryPoints else { return }
        points = saved
        summaryPoints = nil
        switchTrace(nil)
        reframing = summaryCamera
        manual = reframing != nil
        summaryCamera = nil
    }

    private func switchTrace(_ data: InspectorTrack?) {
        stopChecking()
        overviewCheck = nil
        trace.removeFromSuperview()
        track = data
        current = data == nil ? points.last : points.first
        manual = false
        following = false
        fitted = false
        framing = nil
        trace = Trace()
        trace.host = self
        trace.frame = bounds
        addSubview(trace)
        setNeedsLayout()
    }

    func viewableArea(_ layout: InspectorTrackFraming) {
        guard layout != framing else { return }
        rememberCamera()
        framing = layout
        overviewCheck = nil
        fitted = false
        setNeedsLayout()
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        guard let map, !bounds.isEmpty else { return }
        if trace.frame != bounds {
            rememberCamera()
            map.view.frame = bounds
            trace.frame = bounds
            fitted = false
        }
        if !fitted { map.view.layoutIfNeeded() }
        fitIfNeeded()
    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) {
            map?.setDarkAppearance(traitCollection.userInterfaceStyle == .dark)
            trace.setNeedsDisplay()
        }
    }
    func overview() {
        manual = false
        reframing = nil
        following = false
        fitted = false
        fitIfNeeded()
    }
    private func fit(_ frame: CGRect, on map: PuntiviaMap) throws {
        try map.fit(points, edgePadding: .init(top: frame.minY, left: frame.minX,
            bottom: max(0, bounds.maxY - frame.maxY), right: max(0, bounds.maxX - frame.maxX)))
    }
    private func fitIfNeeded() {
        guard !fitted, let map, map.isReady, let framing, !framing.available.isEmpty, !map.view.bounds.isEmpty else { return }
        fitted = true
        do {
            if savedCamera == nil { savedCamera = try map.cameraStatus() }
            let viewport = framing.area
            let wide = bounds.maxX-viewport.maxX > 120
            map.positionControls(above: max(0,bounds.maxY-viewport.maxY+8))
            try map.setLogoPosition(wide ? BMKLogoPositionLeftBottom : BMKLogoPositionRightBottom)
            try map.setScale(visible: true,position: CGPoint(x: viewport.minX+16,y: max(0,viewport.maxY-(wide ? 53 : 28))))
            anchor = CGPoint(x: framing.available.midX, y: framing.available.midY)
            if let (center, status) = reframing {
                reframing = nil
                status.targetScreenPt = anchor
                status.targetGeoPt = .init(latitude: center.latitude, longitude: center.longitude)
                try map.setCameraStatus(status)
                refreshProjection()
                return
            }
            let status = try map.cameraStatus()
            // The live camera or follow mode may have an off-center target. Fit from the full surface.
            let center = CGPoint(x: bounds.midX,y: bounds.midY)
            if status.fRotation != 0 || status.fOverlooking != 0 || status.targetScreenPt != center {
                status.targetScreenPt = center
                status.fRotation = 0
                status.fOverlooking = 0
                try map.setCameraStatus(status)
            }
            guard let first = points.first else { fitted = false; return }
            if (track?.singlePlace ?? !moving) || following {
                try map.moveCamera(to: following ? current ?? first : first, zoom: 19,anchor: anchor)
            } else {
                try fit(framing.available, on: map)
            }
            overviewCheck = following ? nil : .verifyCamera
            if track == nil && following { expectedCenter = current }
            refreshProjection()
        } catch { failure?(error) }
    }
    func follow(_ value: Bool) {
        overviewCheck = nil
        following = value
        if value { manual = false }
        guard value, let map, map.isReady, let current else { return }
        do {
            try map.moveCamera(to: current,anchor: anchor)
            if track == nil { awaitFollowProjection(current) }
        } catch { failure?(error) }
    }

    private func awaitFollowProjection(_ point: GeoPoint) {
        expectedCenter = point
        trace.isHidden = true
        refreshProjection()
    }

    private var capture: InspectorRecording.Capture?
    private var moving = false, deviceShown = false, completed = false

    func heading(_ degrees: Double?) {
        guard deviceShown, runtime.hasConsent else { return }
        do { try map?.setDeviceHeading(degrees) } catch { failure?(error) }
    }

    // A new observation extends the projection cache. Neither the clock nor the compass refits the camera.
    func record(_ data: InspectorRecording.Capture?, fresh: Bool, ended: Bool) {
        guard track == nil, let map, runtime.hasConsent else { return }
        do {
            if data?.id != capture?.id {
                capture = data
                points.removeAll()
                moving = false
                fitted = false
                deviceShown = false
                current = nil
                map.clearLocation()
                trace.reproject()
            }
            guard let data else { return }
            let appended = points.count < data.path.count
            while points.count < data.path.count {
                let point = try InspectorHistoryRecord.mapCoordinate(data.path[points.count].point, in: runtime)
                if let current, point.latitude != current.latitude || point.longitude != current.longitude { moving = true }
                points.append(point)
                current = point
            }
            guard let current, appended || deviceShown != fresh || completed != ended else { return }
            completed = ended
            if fresh { try map.setDevicePoint(current, accuracyMeters: data.latest?.accuracy) }
            else if deviceShown { try map.setDeviceHeading(nil); map.clearLocation() }
            deviceShown = fresh
            if !fitted { fitIfNeeded() }
            else if appended, following, map.isReady, let frame = framing?.area, let p = try map.screenPosition(of: current),
                    abs(p.x-anchor.x) > frame.width/5 || abs(p.y-anchor.y) > frame.height/5 {
                try map.moveCamera(to: current, anchor: anchor)
                awaitFollowProjection(current)
            }
            trace.setNeedsDisplay()
        } catch { failure?(error) }
    }

    func simplify(_ line: InspectorTrackLine,layer: InspectorTrackProcessing.Layer,point: Int) {
        trace.processing = nil
        if trace.vertices == nil { trace.vertices = InspectorLineMap() }
        trace.vertices?.display(line,layer:layer,point:point)
        trace.setNeedsDisplay()
    }

    func processing(_ data: InspectorTrackProcessing, layer: InspectorTrackProcessing.Layer, point: Int) {
        trace.vertices = nil
        if trace.processing?.data !== data { trace.processing = InspectorTrackComparisonMap(data) }
        trace.processing?.layer = layer
        trace.processing?.point = point
        trace.setNeedsDisplay()
    }

    func compare(_ focus: InspectorTrackProfile.Focus?) {
        trace.processing = nil
        trace.vertices = nil
        let single = focus?.singlePoint == true
        trace.showSources = focus?.metric == .sources
        trace.isolated = focus?.isolated == true
        trace.showAccuracy = focus?.metric == .accuracy
        trace.filter = focus.map { $0.metric == .spacing ? $0.filter : .all }
        trace.pair = single ? nil : focus?.displayedPair
        trace.observation = single ? focus?.point : nil
        trace.setNeedsDisplay()
    }

    var playbackRate = 0 {
        didSet {
            if playbackRate == 0 && trace.visibility != 1 {
                trace.visibility = 1
                trace.setNeedsDisplay()
            }
        }
    }

    func display(_ point: GeoPoint, index: Int, interpolated: Bool, progressMs: Int64) {
        guard let track else { return }
        guard let map else { return }
        do {
            let group = track.repeated(at: index,between: interpolated)
            let i = group?.lowerBound ?? index
            let visibility = InspectorTrackCursor.visibility(track, index: index, progress: progressMs,
                                                             rate: UIAccessibility.isReduceMotionEnabled ? 0 : playbackRate)
            if group != nil, trace.index == i, !trace.estimated {
                if trace.visibility != visibility {
                    trace.visibility = visibility
                    trace.setNeedsDisplay()
                }
                return
            }
            trace.visibility = visibility
            let estimate = interpolated && group == nil
            let target = estimate ? try InspectorHistoryRecord.mapCoordinate(point, in: runtime) : points[i]
            current = target
            trace.progress = progressMs
            trace.index = i
            trace.estimated = estimate
            trace.setNeedsDisplay()
            if following, let viewport = framing?.area, map.isReady, let p = try map.screenPosition(of: target),
               abs(p.x-anchor.x) > viewport.width/5 || abs(p.y-anchor.y) > viewport.height/5 {
                try map.moveCamera(to: target,anchor: anchor)
            }
        } catch { failure?(error) }
    }

    // Limit work to the projection of the viewport on the connector, even when an
    // endpoint is far beyond the screen. Keep the pattern anchored to the points.
    static func appendGap(_ path: UIBezierPath, from a: CGPoint, to b: CGPoint, size: CGSize) {
        let length = hypot(b.x-a.x,b.y-a.y), step: CGFloat = 14, half: CGFloat = 2.7
        guard length >= 2*step, length.isFinite else { return }
        let dx = (b.x-a.x)/length, dy = (b.y-a.y)/length
        let count = floor(length/step)
        let first = (length - (count-1)*step)*0.5
        let center = (0.5*size.width-a.x)*dx + (0.5*size.height-a.y)*dy
        let radius = (abs(dx)*size.width + abs(dy)*size.height)*0.5 + step
        let start = max(0,floor((center-radius-first)/step))
        let end = min(count,ceil((center+radius-first)/step))
        guard end > start else { return }
        for i in 0..<Int(end-start) {
            let t = first + (start+CGFloat(i))*step
            path.move(to: CGPoint(x: a.x+(t-half)*dx,y: a.y+(t-half)*dy))
            path.addLine(to: CGPoint(x: a.x+(t+half)*dx,y: a.y+(t+half)*dy))
        }
    }

    /// Reproject on camera changes, extending only the played prefix while the camera rests.
    private final class Trace: UIView {
        weak var host: InspectorTrackMap?
        private let edge = UIColor.themed(0xf9fff9,0x102632)
        private let line = UIColor.themed(0x628197,0x698d9f)
        private let ink = UIColor.themed(0x00606e,0xa2edf0)
        private(set) var projected = [CGPoint]()
        var vertices: InspectorLineMap?
        var processing: InspectorTrackComparisonMap?
        private let whole = UIBezierPath(), past = UIBezierPath(), gaps = UIBezierPath()
        private var through = -1, dirty = true
        private var recordingAnchor = 0
        private let pointer = InspectorTrackCursor()
        private let endInk = UIColor.themed(0x3d607a,0xaccce1)
        private let span = UIBezierPath()
        var visibility: CGFloat = 1
        var progress: Int64 = 0
        var index = 0, estimated = false

        init() {
            super.init(frame: .zero)
            isOpaque = false
            backgroundColor = .clear
            isUserInteractionEnabled = false
            for path in [whole,past,span,gaps] { path.lineJoinStyle = .round; path.lineCapStyle = .round }
        }
        @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

        func reproject() { dirty = true; setNeedsDisplay() }
        private func append(_ path: UIBezierPath, _ i: Int, _ stops: [InspectorTrack.Stop]) {
            if i == 0 || stops[i].section != stops[i-1].section { path.move(to: projected[i]) }
            else if projected[i] != projected[i-1] { path.addLine(to: projected[i]) }
        }
        var filter: InspectorTrackProfile.Filter? {
            didSet { if oldValue != filter { refreshMatches = true } }
        }
        var pair: InspectorTrackProfile.Pair?
        private var refreshMatches = true
        private let matches = UIBezierPath()

        var showAccuracy = false
        var observation: Int?
        var showSources = false, isolated = false
        private var sourceDots = [UIBezierPath]()

        // Reuse the map projection. Overlapping fixes in a row share a single fill.
        private func drawSources(_ index: Int, _ data: InspectorTrackSources) -> UIColor {
            if sourceDots.isEmpty {
                sourceDots = data.groups.map { group in
                    let path = UIBezierPath()
                    var seen = Set<NSValue>()
                    for k in group.points {
                        let p = projected[k]
                        guard seen.insert(NSValue(cgPoint:CGPoint(x:p.x.rounded(),y:p.y.rounded()))).inserted else { continue }
                        path.move(to:CGPoint(x:p.x+2.65,y:p.y))
                        path.addArc(withCenter:p,radius:2.65,startAngle:0,endAngle:2 * .pi,clockwise:true)
                        path.close()
                    }
                    return path
                }
            }
            let row = data.row(at:index)
            for offset in 1...sourceDots.count {
                let r = (row+offset)%sourceDots.count
                let dots = sourceDots[r], label = data.groups[r].label
                let tone = InspectorTrackSourcePlot.ink(label)
                let muted = isolated && r != row
                if !muted {
                    edge.setStroke()
                    dots.lineWidth = 2
                    dots.stroke()
                }
                let color = muted ? UIColor.pvSub.withAlphaComponent(0.28) : tone
                if label == .unknown {
                    color.setStroke()
                    dots.lineWidth = 1.2
                    dots.stroke()
                } else { color.setFill(); dots.fill() }
            }
            return InspectorTrackSourcePlot.ink(data.groups[row].label)
        }

        private var projectedRadius: Int?
        private let radius = UIBezierPath()

        // Build only the selected circle on the same projection as the fix. The SDK map
        // stays free of extra annotations and hit targets, even when the camera tilts.
        private func drawRadius(_ index: Int, host: InspectorTrackMap, map: PuntiviaMap) throws {
            if projectedRadius != index {
                radius.removeAllPoints()
                if let meters = host.track?.stops[index].accuracy, meters > 0 {
                    let point = host.points[index]
                    if try map.cameraStatus().fOverlooking == 0 {
                        // Measure a north-south diameter on this projection. The probe
                        // length affects only measurement precision, never the displayed metres.
                        let probe = max(100,meters)
                        let bounds = InspectorGeometryValidation.circleBounds(point,radius:probe)
                        if let north = try map.screenPosition(of:bounds[0]),
                           let south = try map.screenPosition(of:bounds[2]) {
                            let r = hypot(north.x-south.x,north.y-south.y) * 0.5 * CGFloat(meters/probe)
                            let center = projected[index]
                            radius.append(UIBezierPath(ovalIn:CGRect(x:center.x-r,y:center.y-r,width:2*r,height:2*r)))
                        }
                    } else {
                        let vertices = InspectorGeometryValidation.circlePoints(point,radius:meters,count:32)
                        let rim = try vertices.compactMap { try map.screenPosition(of:$0) }
                        if rim.count == vertices.count, let last = rim.last {
                            func middle(_ a: CGPoint,_ b: CGPoint) -> CGPoint {
                                CGPoint(x:(a.x+b.x)/2,y:(a.y+b.y)/2)
                            }
                            radius.move(to:middle(last,rim[0]))
                            for (i,p) in rim.enumerated() {
                                radius.addQuadCurve(to:middle(p,rim[(i+1)%rim.count]),controlPoint:p)
                            }
                            radius.close()
                        }
                    }
                }
                projectedRadius = index
            }
            guard !radius.isEmpty else { return }
            UIColor.themed(0x6699bd,0xa1d5f2).withAlphaComponent(0.055).setFill()
            radius.fill()
            InspectorTrackPlot.radiusInk.withAlphaComponent(0.68).setStroke()
            radius.lineWidth = 1
            radius.lineJoinStyle = .round
            radius.stroke()
        }

        // Paths are projected once per camera/filter change. Moving the needle only paints one edge.
        private func comparison(_ context: CGContext, profile: InspectorTrackProfile,
                                filter: InspectorTrackProfile.Filter, host: InspectorTrackMap, map: PuntiviaMap) throws {
            func stroke(_ path: UIBezierPath, _ color: UIColor, _ width: CGFloat) {
                color.setStroke()
                path.lineWidth = width
                path.stroke()
            }
            func dot(_ p: CGPoint, _ radius: CGFloat, _ color: UIColor) {
                context.setFillColor(color.cgColor)
                context.fillEllipse(in: CGRect(x: p.x-radius,y: p.y-radius,width: 2*radius,height: 2*radius))
            }
            let background = line.withAlphaComponent(showSources ? 0.32 : 0.6)
            stroke(whole,showSources ? edge.withAlphaComponent(0.6) : edge,showSources ? 3 : 4)
            stroke(whole,background,showSources ? 1.5 : 2)
            if !gaps.isEmpty { stroke(gaps,background,1.5) }
            if filter != .all {
                if refreshMatches {
                    matches.removeAllPoints()
                    matches.lineCapStyle = .round
                    for p in profile.series(filter).pairs {
                        let a = projected[p.end-1], b = projected[p.end]
                        if a == b { continue }
                        matches.move(to: a)
                        matches.addLine(to: b)
                    }
                    refreshMatches = false
                }
                stroke(matches,InspectorTrackPlot.tint(for:filter).withAlphaComponent(0.6),2.6)
            }
            if let observation {
                if showAccuracy { try drawRadius(observation,host:host,map:map) }
                let center = projected[observation]
                let ink = showSources ? drawSources(observation,profile.sources) : showAccuracy ? InspectorTrackPlot.radiusInk : InspectorTrackSpeedPlot.ink(.reported)
                // A fixed halo could be mistaken for a second radius at street scale.
                dot(center,8,edge)
                dot(center,6,ink)
                dot(center,2.5,edge)
                return
            }
            guard let pair else { return }
            let a = projected[pair.end-1], b = projected[pair.end]
            let color = InspectorTrackPlot.tint(for:pair.comparison)
            span.removeAllPoints()
            span.move(to: a)
            span.addLine(to: b)
            stroke(span,edge,7)
            stroke(span,color,4)
            if hypot(a.x-b.x,a.y-b.y) > 19 {
                dot(a,8,edge); dot(a,6.5,color); dot(a,4,edge)
            }
            dot(b,18,color.withAlphaComponent(0.2))
            dot(b,10,edge); dot(b,7,color); dot(b,3,edge)
        }

        func project(_ host: InspectorTrackMap, on map: PuntiviaMap) throws -> Bool {
            guard let track = host.track else { return false }
            sourceDots.removeAll(keepingCapacity:true)
            processing?.invalidate()
            vertices?.invalidate()
            projectedRadius = nil
            refreshMatches = true
            dirty = true
            projected.removeAll(keepingCapacity: true)
            whole.removeAllPoints()
            gaps.removeAllPoints()
            for (i, point) in host.points.enumerated() {
                if let range = track.repeated(at: i, between: false), range.lowerBound < i {
                    projected.append(projected[range.lowerBound])
                } else {
                    guard let p = try map.screenPosition(of: point) else { return false }
                    projected.append(p)
                }
                append(whole, i, track.stops)
                if track.stops[i].gapBefore {
                    InspectorTrackMap.appendGap(gaps, from: projected[i-1], to: projected[i], size: bounds.size)
                }
            }
            dirty = false
            through = -1
            return true
        }
        // Endpoints are passive. When their footprints overlap, one rounded
        // frame encloses the start ring. Only the cursor reports a precise position.
        private func endpoints(_ context: CGContext, first: CGPoint, last: CGPoint, cursor: CGPoint?, includeEnd: Bool = true) {
            func marker(at point: CGPoint, start: Bool, end: Bool) {
                let distance = cursor.map { hypot(point.x - $0.x, point.y - $0.y) } ?? CGFloat.infinity
                guard distance > 12 else { return }
                context.saveGState()
                context.translateBy(x: point.x, y: point.y)
                if distance < 26 {
                    context.setAlpha((distance - 12) / 14)
                    context.beginTransparencyLayer(in: CGRect(x: -10, y: -10, width: 20, height: 20), auxiliaryInfo: nil)
                }
                func fill(_ r: CGFloat, _ color: UIColor, radius: CGFloat = 0) {
                    let box = CGRect(x: -r, y: -r, width: 2 * r, height: 2 * r)
                    context.setFillColor(color.cgColor)
                    if radius > 0 {
                        context.addPath(CGPath(roundedRect: box, cornerWidth: radius, cornerHeight: radius, transform: nil))
                        context.fillPath()
                    } else { context.fillEllipse(in: box) }
                }
                if end {
                    let size: CGFloat = start ? 9 : 8
                    fill(size, edge, radius: 4.5)
                    fill(size - 1.6, endInk, radius: 3)
                    fill(start ? 5.2 : 2.1, edge)
                } else {
                    fill(8, edge)
                    fill(6.4, ink)
                    fill(4.3, edge)
                }
                if start { fill(end ? 2.7 : 1.9, ink) }
                if distance < 26 { context.endTransparencyLayer() }
                context.restoreGState()
            }
            if !includeEnd {
                marker(at: first, start: true, end: false)
            } else if hypot(first.x - last.x, first.y - last.y) < 20 {
                marker(at: CGPoint(x: (first.x + last.x) / 2, y: (first.y + last.y) / 2), start: true, end: true)
            } else {
                marker(at: first, start: true, end: false)
                marker(at: last, start: false, end: true)
            }
        }

        func recordingAligned(_ points: [GeoPoint], on map: BMKMapView) -> Bool {
            guard !dirty, !points.isEmpty, projected.count == points.count else { return false }
            // On a loop the two ends can share a stable screen point during a zoom.
            for i in [0, recordingAnchor, points.count - 1] {
                let point = points[i]
                let p = map.convert(.init(latitude: point.latitude, longitude: point.longitude),toPointTo: map)
                if abs(projected[i].x - p.x) > 0.5 || abs(projected[i].y - p.y) > 0.5 { return false }
            }
            return true
        }

        func projectRecording(_ host: InspectorTrackMap, on map: PuntiviaMap, data: InspectorRecording.Capture) throws -> Bool {
            if dirty { projected.removeAll(keepingCapacity: true) }
            if dirty || projected.count != host.points.count {
                whole.removeAllPoints()
                gaps.removeAllPoints()
                recordingAnchor = 0
                var farthest: CGFloat = 0
                for (i, point) in host.points.enumerated() {
                    if i == projected.count {
                        if i > 0, point.latitude == host.points[i-1].latitude, point.longitude == host.points[i-1].longitude {
                            projected.append(projected[i-1])
                        } else {
                            guard let p = try map.screenPosition(of: point) else { return false }
                            projected.append(p)
                        }
                    }
                    let p = projected[i], link = data.path[i].link
                    let extent = max(abs(p.x - projected[0].x), abs(p.y - projected[0].y))
                    if extent > farthest { farthest = extent; recordingAnchor = i }
                    if i > 0, link == .continuous {
                        if p != projected[i-1] { whole.addLine(to: p) }
                    } else {
                        whole.move(to: p)
                        if i > 0, link == .gap {
                            InspectorTrackMap.appendGap(gaps, from: projected[i-1], to: p, size: bounds.size)
                        }
                    }
                }
                dirty = false
            }
            return true
        }

        private func recording(_ host: InspectorTrackMap, _ map: PuntiviaMap) throws {
            guard let data = host.capture, let context = UIGraphicsGetCurrentContext(),
                  try projectRecording(host,on:map,data:data),
                  let first = projected.first, let end = projected.last else { return }
            context.saveGState()
            if host.deviceShown {
                context.addRect(bounds)
                context.addEllipse(in: CGRect(x: end.x-10, y: end.y-10, width: 20, height: 20))
                context.clip(using: .evenOdd)
            }
            edge.setStroke(); gaps.lineWidth = 3.4; gaps.stroke()
            line.setStroke(); gaps.lineWidth = 1.8; gaps.stroke()
            edge.setStroke(); whole.lineWidth = 5.5; whole.stroke()
            ink.setStroke(); whole.lineWidth = 3.3; whole.stroke()
            func dot(_ p: CGPoint, _ radius: CGFloat, _ color: UIColor) {
                context.setFillColor(color.cgColor)
                context.fillEllipse(in: CGRect(x: p.x-radius,y: p.y-radius,width: radius*2,height: radius*2))
            }
            context.restoreGState()
            if host.completed && host.moving {
                endpoints(context, first:first, last:end, cursor:nil)
            } else {
                endpoints(context, first:first, last:end, cursor:end, includeEnd:false)
                if !host.deviceShown { dot(end,7,edge); dot(end,5,ink); dot(end,2,edge) }
            }
        }

        override func draw(_ rect: CGRect) {
            guard let host, let map = host.map, map.isReady, let current = host.current else { return }
            guard let track = host.track else {
                do { try recording(host, map) }
                catch { DispatchQueue.main.async { [weak host] in host?.failure?(error) } }
                return
            }
            let cursor: CGPoint
            do {
                if dirty, try !project(host, on: map) { return }
                if let vertices {
                    vertices.draw(self,points:projected,gaps:gaps,edge:edge)
                    return
                }
                if let processing {
                    processing.draw(projected,original:whole,gaps:gaps,edge:edge)
                    return
                }
                if let filter, let context = UIGraphicsGetCurrentContext() {
                    try comparison(context,profile:track.profile,filter:filter,host:host,map:map)
                    return
                }
                if estimated {
                    guard let p = try map.screenPosition(of: current) else { return }
                    cursor = p
                } else { cursor = projected[index] }
            } catch {
                DispatchQueue.main.async { [weak host] in host?.failure?(error) }
                return
            }
            guard let context = UIGraphicsGetCurrentContext() else { return }
            if track.singlePlace {
                func mark(_ p: CGPoint, _ r: CGFloat, _ color: UIColor) {
                    context.setFillColor(color.cgColor)
                    context.fillEllipse(in: CGRect(x: p.x-r, y: p.y-r, width: 2*r, height: 2*r))
                }
                mark(cursor,20,ink.withAlphaComponent(0.2))
                mark(cursor,12,ink); mark(cursor,10,edge); mark(cursor,6,ink)
                return
            }
            if through < 0 || index < through { past.removeAllPoints(); through = -1 }
            while through < index { through += 1; append(past, through, track.stops) }
            if !gaps.isEmpty {
                edge.setStroke(); gaps.lineWidth = 3.4; gaps.stroke()
                line.setStroke(); gaps.lineWidth = 1.8; gaps.stroke()
            }
            edge.setStroke(); whole.lineWidth = 6; whole.stroke()
            line.setStroke(); whole.lineWidth = 3.1; whole.stroke()
            if estimated {
                span.removeAllPoints()
                span.move(to: projected[index])
                span.addLine(to: cursor)
            }
            // A thin casing separates crossings. Stroke both pieces before filling
            // either so there is no light seam at the last measured point.
            func played(_ color: UIColor, width: CGFloat) {
                color.setStroke()
                past.lineWidth = width
                past.stroke()
                if estimated { span.lineWidth = width; span.stroke() }
            }
            played(edge, width: 6)
            played(ink, width: 4)
            guard let first = projected.first, let end = projected.last else { return }
            endpoints(context, first: first, last: end, cursor: cursor)
            let pose = InspectorTrackCursor.Pose.resolve(track, projected: projected,
                                                         index: index, progressMs: progress)
            pointer.draw(context, at: cursor, pose: pose, ink: ink, edge: edge,
                         dark: traitCollection.userInterfaceStyle == .dark, visibility: visibility)
        }
    }
}
