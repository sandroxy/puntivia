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

struct InspectorStar: Codable, Identifiable, Equatable, Sendable {
  let id: String
  var name: String
  var kind: Int
  var points: [InspectorPlace]
  var radiusMeters: Double? = nil
  var regionID: String? = nil
  var title: String { name.isEmpty ? points.first?.title ?? "" : name }
  var detail: String { points.first?.address ?? "" }
  var listDetail: String {
    guard let point = points.first else { return "" }
    if !point.address.isEmpty { return point.address == title ? "" : point.address }
    if !point.name.isEmpty { return point.name == title ? "" : point.name }
    if name.isEmpty { return (try? point.point().coordinateSystem.displayName) ?? point.system }
    return (try? point.point()).map { InspectorCoordinateText.format($0) + " · " + $0.coordinateSystem.displayName } ?? ""
  }
}
