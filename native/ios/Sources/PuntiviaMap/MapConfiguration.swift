import BaiduMapAPI_Map
import CoreLocation
import PuntiviaLocation
import UIKit

extension PuntiviaMap {
    public enum Gesture {
        case all, pinchZoom, tapZoom, scroll, overlook, rotate, forceTouch
        case doubleTapHoldPan, zoomAnimation, touchCenter, doubleTapCenter, newDoubleTap

        @MainActor fileprivate var property: ReferenceWritableKeyPath<BMKMapView, Bool> {
            switch self {
            case .all: return \.gesturesEnabled
            case .pinchZoom: return \.isZoomEnabled
            case .tapZoom: return \.isZoomEnabledWithTap
            case .scroll: return \.isScrollEnabled
            case .overlook: return \.isOverlookEnabled
            case .rotate: return \.isRotateEnabled
            case .forceTouch: return \.forceTouchEnabled
            case .doubleTapHoldPan: return \.doubleTapHoldPanEnabled
            case .zoomAnimation: return \.gestureZoomAnimationEnabled
            case .touchCenter: return \.isChangeWithTouchPointCenterEnabled
            case .doubleTapCenter: return \.isChangeCenterWithDoubleTouchPointEnabled
            case .newDoubleTap: return \.useNewDoubleTouch
            }
        }
    }

    public func setGesture(_ gesture: Gesture, enabled: Bool) throws {
        try nativeSurface()[keyPath: gesture.property] = enabled
    }
    public func isGestureEnabled(_ gesture: Gesture) throws -> Bool {
        try nativeSurface()[keyPath: gesture.property]
    }

    /// Retain the delegate in the host. The SDK owns gesture callback timing.
    public func setGestureDelegate(_ delegate: BMKMapGestureDelegate?) throws {
        try nativeSurface().gestureDelegate = delegate
    }

    /// Positions and insets use UIKit points in the map view, not physical screen pixels.
    public func setCompass(position: CGPoint, image: UIImage? = nil) throws {
        guard position.x.isFinite, position.y.isFinite else { throw LocationProblem("invalidPosition", stage: "controls") }
        let surface = try nativeSurface()
        surface.compassPosition = position
        if let image { surface.setCompassImage(image) }
    }
    public func setLogoPosition(_ position: BMKLogoPosition) throws { try nativeSurface().logoPosition = position }
    public func setScale(visible: Bool, position: CGPoint? = nil, color: UIColor? = nil,
                         textColor: UIColor? = nil, units: BMKMapUnitType? = nil) throws {
        if let position, !position.x.isFinite || !position.y.isFinite { throw LocationProblem("invalidPosition", stage: "controls") }
        let surface = try nativeSurface()
        surface.showMapScaleBar = visible
        if let position { surface.mapScaleBarPosition = position }
        if let color { surface.mapScaleBarColor = color }
        if let textColor { surface.mapScaleBarTextColor = textColor }
        if let units { surface.mapUnitType = units }
    }
    public func setBackground(color: UIColor? = nil, loadingImage: UIImage? = nil) throws {
        let surface = try nativeSurface()
        if let color { surface.backgroundColor = color }
        if let loadingImage { surface.backgroundImage = loadingImage }
    }
    public func setUrbanHeatmap(_ enabled: Bool) throws { try nativeSurface().isBaiduHeatMapEnabled = enabled }
    public func supportsUrbanHeatmap() throws -> Bool { try nativeSurface().isSurpportBaiduHeatMap() }
    public func setTrafficColors(smooth: UIColor, slow: UIColor, congestion: UIColor,
                                 severeCongestion: UIColor) throws -> Bool {
        try nativeSurface().setCustomTrafficColorForSmooth(smooth, slow: slow, congestion: congestion,
                                                          severeCongestion: severeCongestion)
    }
    public func enableCustomTrafficColors(_ enabled: Bool) throws { try nativeSurface().isCustomTrafficColorEnabled = enabled }
    public func setPoiCategory(_ category: BMKPoiTagType, enabled: Bool) throws {
        try nativeSurface().setPoiTagEnable(enabled, poiTagType: category)
    }
    public func isPoiCategoryEnabled(_ category: BMKPoiTagType) throws -> Bool { try nativeSurface().getPoiTagEnable(category) }

    public func coordinate(at position: CGPoint) throws -> GeoPoint? {
        let surface = try nativeSurface()
        guard position.x.isFinite, position.y.isFinite else { throw LocationProblem("invalidPosition", stage: "projection") }
        guard isReady else { return nil }
        let result = surface.convert(position, toCoordinateFrom: surface)
        return try runtime.mapPoint(latitude: result.latitude, longitude: result.longitude)
    }
    public func cameraStatus() throws -> BMKMapStatus { try nativeSurface().getMapStatus() }
    /// The target is in the runtime coordinate system. Duration is milliseconds, as in the SDK.
    public func setCameraStatus(_ status: BMKMapStatus, durationMilliseconds: Int32 = 0) throws {
        guard durationMilliseconds >= 0, (4...21).contains(status.fLevel),
              status.fRotation.isFinite, (-79...0).contains(status.fOverlooking),
              status.targetScreenPt.x.isFinite, status.targetScreenPt.y.isFinite else {
            throw LocationProblem("invalidCamera", stage: "camera")
        }
        _ = try runtime.mapPoint(latitude: status.targetGeoPt.latitude, longitude: status.targetGeoPt.longitude)
        try nativeSurface().setMapStatus(status, withAnimation: durationMilliseconds > 0, withAnimationTime: durationMilliseconds)
    }
    public func setViewportPadding(_ padding: UIEdgeInsets, updateCameraAnchor: Bool) throws {
        guard [padding.top, padding.left, padding.bottom, padding.right].allSatisfy({ $0.isFinite && $0 >= 0 }) else {
            throw LocationProblem("invalidPadding", stage: "camera")
        }
        let surface = try nativeSurface()
        surface.updateTargetScreenPtWhenMapPaddingChanged = updateCameraAnchor
        surface.mapPadding = padding
    }
    public func setCameraBounds(_ region: BMKCoordinateRegion) throws {
        _ = try runtime.mapPoint(latitude: region.center.latitude, longitude: region.center.longitude)
        guard region.span.latitudeDelta.isFinite, region.span.longitudeDelta.isFinite,
              region.span.latitudeDelta >= 0, region.span.longitudeDelta >= 0 else {
            throw LocationProblem("invalidBounds", stage: "camera")
        }
        try nativeSurface().limitMapRegion = region
    }
    public func setZoomRange(minimum: Float, maximum: Float) throws {
        guard (4...21).contains(minimum), (minimum...21).contains(maximum) else { throw LocationProblem("invalidZoom", stage: "camera") }
        let surface = try nativeSurface()
        // Widen first so changing disjoint ranges cannot be clamped by the previous opposite limit.
        if maximum > surface.maxZoomLevel { surface.maxZoomLevel = maximum }
        surface.minZoomLevel = minimum
        surface.maxZoomLevel = maximum
    }

    /// This is the provider's location layer. Data must follow the runtime's coordinate system.
    /// The existing device-point layer remains independently owned by setDevicePoint/clearLocation.
    public func setProviderLocation(visible: Bool, data: BMKUserLocation? = nil,
                                    mode: BMKUserTrackingMode? = nil, style: BMKLocationViewDisplayParam? = nil) throws {
        let surface = try nativeSurface()
        if let data, let location = data.location {
            _ = try runtime.mapPoint(latitude: location.coordinate.latitude, longitude: location.coordinate.longitude)
        }
        if let mode { surface.userTrackingMode = mode }
        if let style { surface.updateLocationView(with: style) }
        surface.showsUserLocation = visible
        if let data { surface.updateLocationData(data) }
    }
    public func isProviderLocationVisible() throws -> Bool { try nativeSurface().isUserLocationVisible }
}
