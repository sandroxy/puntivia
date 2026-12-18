import Foundation
import PuntiviaLocation
import PuntiviaMap

/// Human-readable identity travels with the original tagged coordinate; display conversion never rewrites it.
struct InspectorPlace: Codable, Identifiable, Equatable, Sendable {
  let latitude: Double
  let longitude: Double
  let system: String
  var name: String
  var address: String
  var uid: String?
  init(_ point: GeoPoint, name: String = "", address: String = "", uid: String? = nil) {
    latitude = point.latitude
    longitude = point.longitude
    system = point.coordinateSystem.rawValue
    self.name = name
    self.address = address
    self.uid = uid
  }
  var id: String { uid.flatMap { $0.isEmpty ? nil : $0 } ?? "\(system):\(longitude):\(latitude)" }
  var title: String {
    !name.isEmpty ? name : !address.isEmpty ? address : "\(longitude),\(latitude)"
  }
  var detail: String { !name.isEmpty && address != name ? address : "" }
  func point() throws -> GeoPoint {
    guard let crs = CoordinateSystem(rawValue: system) else {
      throw LocationProblem("coordinateSystemUnavailable", stage: "savedPlace")
    }
    return try GeoPoint(latitude: latitude, longitude: longitude, coordinateSystem: crs)
  }
  @MainActor func mapPoint(_ runtime: PuntiviaLocation) throws -> GeoPoint {
    try mapConversion(runtime).convert()
  }
  struct MapConversion: Sendable {
    let source: GeoPoint
    let target: CoordinateSystem
    let region: CoordinateTransforms.Region
    func convert() throws -> GeoPoint { try CoordinateTransforms.convert(source, to: target, region: region) }
  }
  /// Coverage stays on the runtime's actor; local mathematics can run on a worker.
  @MainActor func mapConversion(_ runtime: PuntiviaLocation) throws -> MapConversion {
    let source = try point()
    let covered = try runtime.operations.covers(source)
    return MapConversion(source: source, target: covered ? runtime.coordinateSystem : .wgs84,
                         region: covered ? .domestic : .overseas)
  }
}

/// Geometry stays a point even when its reference circle is visible.
struct InspectorObjectDisplay: Codable, Equatable, Sendable {
  var hidden = false
  var rangeMeters: Int?
  var rangeEnabled = false
}

struct InspectorStar: Codable, Identifiable, Equatable, Sendable {
  let id: String
  var name: String
  var kind: Int
  var points: [InspectorPlace]
  var radiusMeters: Double? = nil
  var regionID: String? = nil
  var display: InspectorObjectDisplay? = nil
  var presentation: InspectorObjectDisplay { display ?? InspectorObjectDisplay() }
  var title: String { name.isEmpty ? points.first?.title ?? "" : name }
  var detail: String { points.first?.address ?? "" }
  var listTitle: String {
    guard kind == 0, name.isEmpty, let point = points.first, point.name.isEmpty, point.address.isEmpty else { return title }
    return axes(point)
  }
  private func axes(_ point: InspectorPlace) -> String {
    String(format: "%.8f°%@\n%.8f°%@", locale: Locale(identifier: "en_US_POSIX"),
           abs(point.longitude), point.longitude < 0 ? "W" : "E",
           abs(point.latitude), point.latitude < 0 ? "S" : "N")
  }
  var listDetail: String {
    guard let point = points.first else { return "" }
    if !point.address.isEmpty { return point.address == title ? "" : point.address }
    if !point.name.isEmpty { return point.name == title ? "" : point.name }
    let system = InspectorCoordinateText.systemName(point.system)
    return name.isEmpty ? system : axes(point) + "\n" + system
  }
}
