import BaiduMapAPI_Map
import CoreLocation
import PuntiviaLocation
import UIKit

extension PuntiviaMap {
    /// Retain the delegate in the host. It receives original SDK events alongside Puntivia's listeners.
    public func setEventDelegate(_ delegate: BMKMapViewDelegate?) throws {
        try requireOpen()
        driver.eventDelegate = delegate
    }

    /// Replaces only the supplied IDs. The factory can supply drop or frame animations and custom callouts.
    public func putProviderAnnotations(_ values: [String: BMKAnnotation],
                                       renderer: @escaping (String, BMKAnnotation) -> BMKAnnotationView?) throws {
        try requireOpen()
        guard driver.putAnnotations(values, renderer: renderer) else { throw LocationProblem("invalidBatch", stage: "annotations") }
    }

    /// Batch insertion uses native overlay order. Use putProviderOverlay for an explicit order value.
    public func putProviderOverlays(_ values: [String: BMKOverlay],
                                    renderer: @escaping (String, BMKOverlay) -> BMKOverlayView?) throws {
        try requireOpen()
        guard driver.putOverlays(values, renderer: renderer) else { throw LocationProblem("invalidBatch", stage: "overlays") }
    }

    public func removeObjects(_ identifiers: [String]) throws {
        try requireOpen()
        driver.removeObjects(identifiers)
    }
    func nativeSurface() throws -> BMKMapView {
        try requireOpen()
        guard let surface = view as? BMKMapView else { throw LocationProblem("mapClosed", stage: "renderer") }
        return surface
    }
    /// Registers a documented native overlay and renderer under this view's object identifier.
    public func putProviderOverlay(_ id: String, overlay: BMKOverlay, order: Int = 0,
                                   renderer: @escaping (BMKOverlay) -> BMKOverlayView?) throws {
        try requireOpen()
        guard !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
              driver.putProviderOverlay(id, overlay: overlay, order: order, renderer: renderer)
        else { throw LocationProblem("invalidOverlay", stage: "renderer") }
    }
    public var zoomLevel: Double? { closed ? nil : (view as? BMKMapView).map { Double($0.zoomLevel) } }
    public func setHeatmap(_ heatmap: BMKHeatMap?) throws {
        let surface = try nativeSurface()
        if let heatmap { surface.add(heatmap) } else { surface.removeHeatMap() }
    }
    public func animateHeatmap(_ play: Bool) throws {
        let surface = try nativeSurface()
        if play { surface.startHeatMapFrameAnimation() } else { surface.stopHeatMapFrameAnimation() }
    }
    public func heatmapFrame(_ index: Int) throws {
        guard index >= 0 else { throw LocationProblem("invalidFrame", stage: "heatmap") }
        try nativeSurface().setHeatMapFrameAnimationIndex(index)
    }
    public func setHexagonHeatmap(_ heatmap: BMKHexagonHeatMap?) throws {
        let surface = try nativeSurface()
        if let heatmap { surface.add(heatmap); surface.showHexagonHeatMap = true }
        else { surface.removeHexagonHeatMap() }
    }
    public func particle(_ effect: BMKMapParticleEffect, enabled: Bool) throws -> Bool {
        let surface = try nativeSurface()
        if enabled { return surface.show(effect) }
        surface.close(effect)
        return true
    }
    public func customParticle(_ effect: BMKMapParticleEffect, options: BMKParticleEffectOption) throws -> Bool {
        try nativeSurface().customParticleEffect(effect, option: options)
    }
    public enum StyleEvent {
        case preloaded(path: String?)
        case loaded(path: String)
        case failed(error: NSError, fallbackPath: String?)
    }
    /// The SDK applies its online/cache/local fallback policy. It does not expose download cancellation.
    /// Events are delivered on the main actor while this map remains open.
    public func cloudStyle(_ options: BMKCustomMapStyleOption, onEvent: @escaping (StyleEvent) -> Void) throws -> Bool {
        let surface = try nativeSurface()
        let receive: (StyleEvent) -> Void = { [weak self] event in
            DispatchQueue.main.async {
                guard let self, !self.closed else { return }
                onEvent(event)
            }
        }
        return surface.setCustomMapStyleWith(options, preLoad: { receive(.preloaded(path: $0)) },
                                                    success: { receive(.loaded(path: $0)) },
                                                    failure: { receive(.failed(error: $0 as NSError, fallbackPath: $1)) })
    }
    @discardableResult public func localStyle(file: URL, enabled: Bool) throws -> Bool {
        let surface = try nativeSurface()
        guard file.isFileURL, FileManager.default.isReadableFile(atPath: file.path) else { throw LocationProblem("missingResource", stage: "mapStyle") }
        guard surface.setCustomMapStylePath(file.path) else { return false }
        return surface.setCustomMapStyleEnable(enabled)
    }
    public func enableCustomStyle(_ enabled: Bool) throws -> Bool { try nativeSurface().setCustomMapStyleEnable(enabled) }
    /// Invoked on the map SDK's drawing thread.
    public func setDrawFrame(_ callback: ((BMKMapView, BMKMapStatus) -> Void)?) throws {
        try requireOpen()
        driver.drawFrame = callback
    }
}
