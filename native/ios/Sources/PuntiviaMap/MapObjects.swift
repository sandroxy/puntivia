import BaiduMapDriver
import CoreLocation
import PuntiviaLocation
import UIKit

public struct BasemapPlace {
    public let coordinate: GeoPoint
    public let name, id: String?
    /// Nonzero native BMKTrafficUGCType from this tap. Unknown future types retain their raw value.
    public let trafficEventCode: Int?
}

public enum MapDrawing {
    case marker(GeoPoint, title: String?)
    case line([GeoPoint], color: UIColor, width: CGFloat)
    case polygon([GeoPoint], fill: UIColor, stroke: UIColor, width: CGFloat)
    case circle(GeoPoint, radiusMeters: Double, fill: UIColor, stroke: UIColor, width: CGFloat)
    case arc(GeoPoint, GeoPoint, GeoPoint, color: UIColor, width: CGFloat)
    case text(GeoPoint, String, color: UIColor, size: CGFloat)
}

extension PuntiviaMap {
    public enum Layer: String, CaseIterable { case scroll, zoom, rotate, tilt, scale, buildings, traffic, trafficEvents, places, indoor }
    public struct IndoorFloor {
        public let buildingID, displayedFloor: String?
        public let availableFloors: [String]
    }
    public func setLayer(_ layer: Layer, enabled: Bool) throws {
        try requireOpen()
        driver.setLayer(layer.rawValue, value: enabled)
    }
    public func layerEnabled(_ layer: Layer) throws -> Bool {
        try requireOpen()
        return driver.layer(layer.rawValue)
    }
    public func indoorFloor() throws -> IndoorFloor? {
        try requireOpen()
        guard let info = driver.indoorFloor() else { return nil }
        return IndoorFloor(buildingID: info["buildingID"] as? String, displayedFloor: info["floor"] as? String,
                           availableFloors: info["floors"] as? [String] ?? [])
    }
    /// Returns the supplier's floor-switch result for the requested map building.
    public func switchFloor(buildingID: String, floor: String) throws -> Int {
        try requireOpen()
        return driver.switchBuilding(buildingID, floor: floor)
    }
    /// Fits coordinates after the map view has been laid out. Insets use UIKit points.
    public func fit(_ points: [GeoPoint], padding: CGFloat) throws {
        try fit(points, edgePadding: UIEdgeInsets(top: padding, left: padding, bottom: padding, right: padding))
    }
    /// Fits directly inside an unobscured viewport. Insets are UIKit points; the operation does not change persistent padding.
    public func fit(_ points: [GeoPoint], edgePadding: UIEdgeInsets) throws {
        try requireOpen()
        guard !points.isEmpty, [edgePadding.top, edgePadding.left, edgePadding.bottom, edgePadding.right].allSatisfy({ $0.isFinite && $0 >= 0 }) else {
            throw LocationProblem("invalidBounds", stage: "map")
        }
        let coordinates = try points.map { point -> CLLocationCoordinate2D in
            try runtime.requireSupportedPoint(point)
            return CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        }
        guard driver.fit(coordinates, count: UInt(coordinates.count), padding: edgePadding) else { throw LocationProblem("invalidViewport", stage: "map") }
    }
    public var objectIdentifiers: [String] { closed ? [] : driver.objectIdentifiers() }
    public func putObject(_ id: String, _ drawing: MapDrawing, order: Int = 0) throws {
        try requireOpen()
        guard !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw LocationProblem("invalidID", stage: "mapObject") }
        var text: String?, width: CGFloat = 1, radius = 0.0
        var fill = UIColor.clear, stroke = UIColor.clear
        let points: [GeoPoint], kind: String
        switch drawing {
        case let .marker(p, title): points = [p]; kind = "marker"; text = title
        case let .line(path, color, w):
            guard path.count >= 2 else { throw LocationProblem("invalidGeometry", stage: "mapObject") }
            points = path; kind = "line"; stroke = color; width = w
        case let .polygon(path, f, edge, w):
            guard path.count >= 3 else { throw LocationProblem("invalidGeometry", stage: "mapObject") }
            points = path; kind = "polygon"; fill = f; stroke = edge; width = w
        case let .circle(p, r, f, edge, w):
            guard r > 0 && r.isFinite else { throw LocationProblem("invalidRadius", stage: "mapObject") }
            points = [p]; kind = "circle"; radius = r; fill = f; stroke = edge; width = w
        case let .arc(a, b, c, color, w): points = [a,b,c]; kind = "arc"; width = w; stroke = color
        case let .text(p, label, color, size):
            guard !label.isEmpty else { throw LocationProblem("invalidText", stage: "mapObject") }
            points = [p]; kind = "text"; text = label; stroke = color; width = size
        }
        guard width > 0, width.isFinite else { throw LocationProblem("invalidWidth", stage: "mapObject") }
        let coords = try points.map { point -> CLLocationCoordinate2D in
            try runtime.requireSupportedPoint(point)
            return CLLocationCoordinate2D(latitude: point.latitude, longitude: point.longitude)
        }
        guard driver.putObject(id, kind: kind, coordinates: coords, count: UInt(coords.count), text: text,
                               fill: fill, stroke: stroke, width: width, radius: radius, order: order)
        else { throw LocationProblem("providerFailed", stage: "mapObject") }
    }
    @discardableResult public func removeObject(_ id: String) throws -> Bool {
        try requireOpen()
        return driver.removeObject(id)
    }
    public func clearObjects() throws { try requireOpen(); driver.clearObjects() }
}
