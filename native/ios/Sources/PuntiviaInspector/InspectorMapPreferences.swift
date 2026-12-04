import Foundation
import PuntiviaLocation
import PuntiviaMap

/// Standalone map preferences persist; an embedded inspector keeps its own in-memory choices.
@MainActor final class InspectorMapPreferences: ObservableObject {
    static let key = "puntivia.inspector.map"
    private let store: UserDefaults?
    @Published private var values: [String: Any]

    init(persistent: Bool, defaults: UserDefaults = .standard) {
        store = persistent ? defaults : nil
        values = persistent ? defaults.dictionary(forKey: Self.key) ?? [:] : [:]
    }
    var zoom: Double { values["zoom"] as? Double ?? 19 }
    var satellite: Bool { values["satellite"] as? Bool ?? false }
    var hasCenter: Bool { values["center"] != nil }
    var matchesPreferred: Bool {
        zoom == 19 && !satellite && !hasCenter && PuntiviaMap.Layer.allCases.allSatisfy { enabled($0) == Self.preferred($0) }
    }
    func center() throws -> GeoPoint? {
        guard let saved = values["center"] else { return nil }
        guard let entry = saved as? [String: Any], let latitude = entry["latitude"] as? Double,
              let longitude = entry["longitude"] as? Double, let system = entry["system"] as? String,
              let coordinate = CoordinateSystem(rawValue: system) else {
            throw LocationProblem("invalidCoordinate", stage: "initialCamera")
        }
        return try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: coordinate)
    }
    func startupCenter(in runtime: PuntiviaLocation) throws -> GeoPoint? {
        guard var point = try center() else { return nil }
        let expected = try runtime.mapPoint(latitude: point.latitude, longitude: point.longitude).coordinateSystem
        if point.coordinateSystem != expected {
            let converter = try MapUtilities(runtime: runtime)
            defer { converter.close() }
            point = try converter.convert(point, to: expected)
        }
        try runtime.requireSupportedPoint(point)
        return point
    }
    static func preferred(_ layer: PuntiviaMap.Layer) -> Bool {
        ![.traffic, .trafficEvents, .indoor].contains(layer)
    }
    func enabled(_ layer: PuntiviaMap.Layer) -> Bool {
        values[layer.rawValue] as? Bool ?? Self.preferred(layer)
    }
    func setZoom(_ value: Double) throws {
        guard value.isFinite, (4...21).contains(value) else { throw LocationProblem("invalidZoom", stage: "camera") }
        values["zoom"] = value; save()
    }
    func setCenter(_ point: GeoPoint?) {
        values["center"] = point.map { ["latitude": $0.latitude, "longitude": $0.longitude, "system": $0.coordinateSystem.rawValue] }
        save()
    }
    func setSatellite(_ value: Bool, map: PuntiviaMap?) throws {
        try map?.setBasemap(value ? .satellite : .standard)
        values["satellite"] = value; save()
    }
    func setLayer(_ layer: PuntiviaMap.Layer, enabled: Bool, map: PuntiviaMap?) throws {
        try map?.setLayer(layer, enabled: enabled)
        values[layer.rawValue] = enabled; save()
    }
    func apply(to map: PuntiviaMap) throws {
        try map.setBasemap(satellite ? .satellite : .standard)
        for layer in PuntiviaMap.Layer.allCases { try map.setLayer(layer, enabled: enabled(layer)) }
    }
    func restore(map: PuntiviaMap?) throws {
        if let map {
            try map.setBasemap(.standard)
            for layer in PuntiviaMap.Layer.allCases { try map.setLayer(layer, enabled: Self.preferred(layer)) }
        }
        values = [:]; save()
    }
    func clear() { values = [:]; store?.removeObject(forKey: Self.key) }
    private func save() { store?.set(values, forKey: Self.key) }
}
