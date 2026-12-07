import Foundation
import BaiduMapAPI_Map
import UIKit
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
    var basemap: PuntiviaMap.Basemap {
        if let saved = values["basemap"] as? String {
            switch saved { case "standard": return .standard; case "satellite": return .satellite; case "blank": return .blank
            default: preconditionFailure("Invalid persisted basemap: \(saved)") }
        }
        // Preserve the previous two-choice storage until the next confirmed edit.
        return values["satellite"] as? Bool == true ? .satellite : .standard
    }
    enum Detail: String, CaseIterable {
        case tapZoom, holdZoom, urbanHeat
        var preferred: Bool { self == .tapZoom }
        @MainActor func apply(to map: PuntiviaMap, enabled: Bool) throws {
            switch self {
            case .tapZoom: try map.setGesture(.tapZoom, enabled: enabled)
            case .holdZoom: try map.setGesture(.doubleTapHoldPan, enabled: enabled)
            case .urbanHeat: try map.setUrbanHeatmap(enabled)
            }
        }
    }
    func enabled(_ detail: Detail) -> Bool { values[detail.rawValue] as? Bool ?? detail.preferred }
    func setDetail(_ detail: Detail, enabled: Bool, map: PuntiviaMap?) throws {
        if let map { try detail.apply(to: map, enabled: enabled) }
        values[detail.rawValue] = enabled; save()
    }
    static let trafficColors = ["#50D27D", "#FFD046", "#E72110", "#B4170A"]
    var customTraffic: Bool { values["customTraffic"] as? Bool ?? false }
    var trafficColors: [String] { values["trafficColors"] as? [String] ?? Self.trafficColors }
    static func color(_ text: String) -> UIColor? {
        guard text.range(of: "^#[0-9a-fA-F]{6}$", options: .regularExpression) != nil,
              let value = UInt32(text.dropFirst(), radix: 16) else { return nil }
        return UIColor(red: CGFloat((value >> 16) & 255) / 255, green: CGFloat((value >> 8) & 255) / 255,
                       blue: CGFloat(value & 255) / 255, alpha: 1)
    }
    private func applyTraffic(to map: PuntiviaMap, enabled: Bool, colors: [String]) throws {
        if enabled {
            let converted = colors.compactMap(Self.color)
            guard converted.count == 4 else { throw LocationProblem("invalidTrafficColor", stage: "map") }
            guard try map.setTrafficColors(smooth: converted[0], slow: converted[1], congestion: converted[2], severeCongestion: converted[3])
            else { throw LocationProblem("trafficColorsRejected", stage: "map") }
        }
        try map.enableCustomTrafficColors(enabled)
    }
    func setTraffic(enabled: Bool, colors: [String], map: PuntiviaMap?) throws {
        guard colors.count == 4, !enabled || colors.allSatisfy({ Self.color($0) != nil }) else { throw LocationProblem("invalidTrafficColor", stage: "map") }
        if let map { try applyTraffic(to: map, enabled: enabled, colors: colors) }
        values["customTraffic"] = enabled
        if enabled { values["trafficColors"] = colors.map { $0.uppercased() } }
        save()
    }
    static let poiTypes: [BMKPoiTagType] = [kBMKPoiTagTypeAll, kBMKPoiTagTypeEpidemic, kBMKPoiTagTypeTravel, kBMKPoiTagTypeShop]
    var poiCategories: [Bool] { values["poiCategories"] as? [Bool] ?? [true, true, true, true] }
    private func applyPoi(to map: PuntiviaMap, categories: [Bool]) throws {
        try map.setPoiCategory(Self.poiTypes[0], enabled: categories[0])
        if categories[0] { for index in 1..<Self.poiTypes.count { try map.setPoiCategory(Self.poiTypes[index], enabled: categories[index]) } }
    }
    func setPoi(_ categories: [Bool], map: PuntiviaMap?) throws {
        guard categories.count == Self.poiTypes.count else { throw LocationProblem("invalidPoiCategory", stage: "map") }
        if let map { try applyPoi(to: map, categories: categories) }
        values["poiCategories"] = categories; save()
    }
    var hasCenter: Bool { values["center"] != nil }
    var matchesPreferred: Bool {
        zoom == 19 && basemap == .standard && !hasCenter && !customTraffic && trafficColors == Self.trafficColors
            && poiCategories.allSatisfy { $0 } && Detail.allCases.allSatisfy { enabled($0) == $0.preferred }
            && PuntiviaMap.Layer.allCases.allSatisfy { enabled($0) == Self.preferred($0) }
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
        guard value.isFinite, (4...22).contains(value) else { throw LocationProblem("invalidZoom", stage: "camera") }
        values["zoom"] = value; save()
    }
    func setCenter(_ point: GeoPoint?) {
        values["center"] = point.map { ["latitude": $0.latitude, "longitude": $0.longitude, "system": $0.coordinateSystem.rawValue] }
        save()
    }
    func setBasemap(_ value: PuntiviaMap.Basemap, map: PuntiviaMap?) throws {
        try map?.setBasemap(value)
        values["basemap"] = value == .blank ? "blank" : value == .satellite ? "satellite" : "standard"
        values["satellite"] = nil; save()
    }
    func setLayer(_ layer: PuntiviaMap.Layer, enabled: Bool, map: PuntiviaMap?) throws {
        try map?.setLayer(layer, enabled: enabled)
        values[layer.rawValue] = enabled; save()
    }
    func apply(to map: PuntiviaMap) throws {
        try map.setBasemap(basemap)
        for layer in PuntiviaMap.Layer.allCases { try map.setLayer(layer, enabled: enabled(layer)) }
        for detail in Detail.allCases { try detail.apply(to: map, enabled: enabled(detail)) }
        try applyTraffic(to: map, enabled: customTraffic, colors: trafficColors); try applyPoi(to: map, categories: poiCategories)
    }
    func restore(map: PuntiviaMap?) throws {
        if let map {
            try map.setBasemap(.standard)
            for layer in PuntiviaMap.Layer.allCases { try map.setLayer(layer, enabled: Self.preferred(layer)) }
            for detail in Detail.allCases { try detail.apply(to: map, enabled: detail.preferred) }
            try applyTraffic(to: map, enabled: false, colors: Self.trafficColors); try applyPoi(to: map, categories: [true, true, true, true])
        }
        values = [:]; save()
    }
    func clear() { values = [:]; store?.removeObject(forKey: Self.key) }
    private func save() { store?.set(values, forKey: Self.key) }
}
