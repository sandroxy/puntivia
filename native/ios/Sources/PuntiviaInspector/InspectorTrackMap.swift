import UIKit
import BaiduMapAPI_Map
import PuntiviaLocation
import PuntiviaMap

/// Borrows the shared view and returns its camera and retained overlay objects on dismissal.
@MainActor final class InspectorTrackMap: UIView, BMKMapViewDelegate {
    private let runtime: PuntiviaLocation
    private let home: InspectorMapScreen
    private var savedCamera: BMKMapStatus?
    private var annotations = [BMKAnnotation]()
    private var overlays = [BMKOverlay]()
    private var viewport = CGRect.zero
    private var anchor = CGPoint.zero
    private let track: InspectorTrack
    private let trace = Trace()
    private var map: PuntiviaMap?
    private var points: [GeoPoint] = []
    private var current: GeoPoint?
    private var fitted = false
    private var following = false
    private var active = false
    private var projectionCheck: CADisplayLink?
    private var checksLeft = 0
    var gesture: (() -> Void)?
    var failure: ((Error) -> Void)?

    init(home: InspectorMapScreen, runtime: PuntiviaLocation, track: InspectorTrack) {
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
            for (index,stop) in track.stops.enumerated() {
                if let group = track.repeated(at: index,between: false), index > group.lowerBound {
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
        if checksLeft > 0, abs(p.x-camera.targetScreenPt.x) > 1 || abs(p.y-camera.targetScreenPt.y) > 1 { return }
        stopChecking()
        trace.isHidden = false
        trace.reproject()
    }
    private func stopChecking() {
        projectionCheck?.invalidate()
        projectionCheck = nil
    }

    func ready() { fitIfNeeded() }
    func cameraChanged() { trace.reproject() }
    func cameraGesture() {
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

    func viewableArea(_ area: CGRect) {
        guard area != viewport else { return }
        viewport = area
        fitted = false
        setNeedsLayout()
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        guard let map, !bounds.isEmpty else { return }
        if trace.frame != bounds {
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
        following = false
        fitted = false
        fitIfNeeded()
    }
    private func fitIfNeeded() {
        guard !fitted, let map, map.isReady, !viewport.isEmpty, !map.view.bounds.isEmpty,
              let first = points.first else { return }
        fitted = true
        do {
            if savedCamera == nil { savedCamera = try map.cameraStatus() }
            let side = min(32,viewport.width/6), top = min(84,viewport.height/3)
            let bottom = min(56,viewport.height/4)
            let wide = bounds.maxX-viewport.maxX > 120
            map.positionControls(above: max(0,bounds.maxY-viewport.maxY+8))
            try map.setLogoPosition(wide ? BMKLogoPositionLeftBottom : BMKLogoPositionRightBottom)
            try map.setScale(visible: true,position: CGPoint(x: viewport.minX+16,y: max(0,viewport.maxY-(wide ? 53 : 28))))
            anchor = CGPoint(x: viewport.midX,y: viewport.midY+(top-bottom)/2)
            let status = try map.cameraStatus()
            // The live camera or follow mode may have an off-center target. Fit from the full surface.
            let center = CGPoint(x: bounds.midX,y: bounds.midY)
            if status.fRotation != 0 || status.fOverlooking != 0 || status.targetScreenPt != center {
                status.targetScreenPt = center
                status.fRotation = 0
                status.fOverlooking = 0
                try map.setCameraStatus(status)
            }
            if track.singlePlace || following {
                try map.moveCamera(to: following ? current ?? first : first, zoom: 19,anchor: anchor)
            } else {
                try map.fit(points,edgePadding: .init(top: viewport.minY+top,left: viewport.minX+side,
                    bottom: max(0,bounds.maxY-viewport.maxY)+bottom,right: max(0,bounds.maxX-viewport.maxX)+side))
            }
            refreshProjection()
        } catch { failure?(error) }
    }
    func follow(_ value: Bool) {
        following = value
        guard value, let map, map.isReady, let current else { return }
        do { try map.moveCamera(to: current,anchor: anchor) } catch { failure?(error) }
    }

    func display(_ point: GeoPoint, index: Int, interpolated: Bool, progressMs: Int64) {
        guard let map else { return }
        do {
            let group = track.repeated(at: index,between: interpolated)
            let i = group?.lowerBound ?? index
            if group != nil, trace.index == i, !trace.estimated { return }
            let estimate = interpolated && group == nil
            let target = estimate ? try InspectorHistoryRecord.mapCoordinate(point, in: runtime) : points[i]
            current = target
            trace.progress = progressMs
            trace.index = i
            trace.estimated = estimate
            trace.setNeedsDisplay()
            if following, map.isReady, let p = try map.screenPosition(of: target),
               abs(p.x-anchor.x) > viewport.width/5 || abs(p.y-anchor.y) > viewport.height/5 {
                try map.moveCamera(to: target,anchor: anchor)
            }
        } catch { failure?(error) }
    }

    /// Reproject on camera changes, extending only the played prefix while the camera rests.
    private final class Trace: UIView {
        weak var host: InspectorTrackMap?
        private let edge = UIColor.themed(0xf9fff9,0x102632)
        private let line = UIColor.themed(0x628197,0x698d9f)
        private let ink = UIColor.themed(0x00606e,0xa2edf0)
        private var projected = [CGPoint]()
        private let whole = UIBezierPath(), past = UIBezierPath()
        private var through = -1, dirty = true
        private let pointer = InspectorTrackCursor()
        var progress: Int64 = 0
        var index = 0, estimated = false

        init() {
            super.init(frame: .zero)
            isOpaque = false
            backgroundColor = .clear
            isUserInteractionEnabled = false
            for path in [whole,past] { path.lineJoinStyle = .round; path.lineCapStyle = .round }
        }
        @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

        func reproject() { dirty = true; setNeedsDisplay() }
        override func draw(_ rect: CGRect) {
            guard let host, let map = host.map, map.isReady, let current = host.current else { return }
            let stops = host.track.stops
            func append(_ path: UIBezierPath, _ i: Int) {
                if i == 0 || stops[i].section != stops[i-1].section { path.move(to: projected[i]) }
                else if projected[i] != projected[i-1] { path.addLine(to: projected[i]) }
            }
            let cursor: CGPoint
            do {
                if dirty {
                    projected.removeAll(keepingCapacity: true)
                    whole.removeAllPoints()
                    for (i,point) in host.points.enumerated() {
                        if let range = host.track.repeated(at: i,between: false), range.lowerBound < i {
                            projected.append(projected[range.lowerBound])
                        } else {
                            guard let p = try map.screenPosition(of: point) else { return }
                            projected.append(p)
                        }
                        append(whole,i)
                    }
                    dirty = false
                    through = -1
                }
                if estimated {
                    guard let p = try map.screenPosition(of: current) else { return }
                    cursor = p
                } else { cursor = projected[index] }
            } catch {
                DispatchQueue.main.async { [weak host] in host?.failure?(error) }
                return
            }
            func mark(_ p: CGPoint, _ r: CGFloat, _ color: UIColor, square: Bool = false) {
                color.setFill()
                let box = CGRect(x: p.x-r,y: p.y-r,width: r*2,height: r*2)
                let shape = square ? UIBezierPath(roundedRect: box,cornerRadius: 1.5) : UIBezierPath(ovalIn: box)
                shape.fill()
            }
            if host.track.singlePlace {
                mark(cursor,20,ink.withAlphaComponent(0.2))
                mark(cursor,12,ink); mark(cursor,10,edge); mark(cursor,6,ink)
                return
            }
            if through < 0 || index < through { past.removeAllPoints(); through = -1 }
            while through < index { through += 1; append(past,through) }
            edge.setStroke(); whole.lineWidth = 6; whole.stroke()
            line.setStroke(); whole.lineWidth = 3.1; whole.stroke()
            ink.setStroke(); past.lineWidth = 4; past.stroke()
            if estimated {
                let span = UIBezierPath()
                span.move(to: projected[index]); span.addLine(to: cursor)
                span.lineWidth = 4; span.lineCapStyle = .round; span.stroke()
            }
            guard let first = projected.first, let end = projected.last else { return }
            mark(first,6,edge); mark(first,4,ink)
            mark(end,6,edge,square: true); mark(end,4,line,square: true)
            if let context = UIGraphicsGetCurrentContext() {
                let pose = InspectorTrackCursor.Pose.resolve(host.track, projected: projected,
                                                             index: index, progressMs: progress)
                pointer.draw(context, at: cursor, pose: pose, ink: ink, edge: edge,
                             dark: traitCollection.userInterfaceStyle == .dark)
            }
        }
    }
}
