import PuntiviaLocation
import PuntiviaMap
import SwiftUI

@MainActor enum InspectorRegionMeasure {
  private static var signature = ""
  private static var cached: Double?
  private static var lengthSignature = ""
  private static var cachedLength: Double = 0
  static func length(_ shape: InspectorDrawing.Shape) throws -> Double {
    let key = geometrySignature(shape)
    if key == lengthSignature { return cachedLength }
    let value = try zip(shape.points, shape.points.dropFirst()).reduce(0.0) { try $0 + $1.0.distance(to: $1.1) }
    lengthSignature = key; cachedLength = value
    return value
  }
  static func geometrySignature(_ shape: InspectorDrawing.Shape) -> String {
    return
      String(shape.kind.rawValue) + ":" + String(shape.radiusMeters ?? 0) + ":"
      + shape.points.map { "\($0.coordinateSystem.rawValue):\($0.longitude),\($0.latitude)" }
      .joined(separator: ";")
  }
  static func area(_ shape: InspectorDrawing.Shape, runtime: PuntiviaLocation) throws -> Double {
    let key = geometrySignature(shape)
    if key == signature, let cached { return cached }
    let result: Double = try {
      if shape.kind == .circle, let radius = shape.radiusMeters { return .pi * radius * radius }
      let tools = try MapUtilities(runtime: runtime)
      defer { tools.close() }
      return try tools.areaSquareMeters(shape.points)
    }()
    signature = key
    cached = result
    return result
  }
  static func text(_ shape: InspectorDrawing.Shape, runtime: PuntiviaLocation, t: InspectorText)
    -> String
  {
    do { return String(format: "%.1f m²", try area(shape, runtime: runtime)) } catch let error
      as LocationProblem
    { return t.problem(error) } catch { return error.localizedDescription }
  }
  static func contains(
    _ shape: InspectorDrawing.Shape, place: InspectorPlace, runtime: PuntiviaLocation
  ) throws -> Bool {
    guard let system = shape.points.first?.coordinateSystem else {
      throw LocationProblem("invalidGeometry", stage: "geometry")
    }
    let source = try place.point()
    let point = try CoordinateTransforms.convert(
      source, to: system,
      region: runtime.operations.covers(source) ? .domestic : .overseas)
    let tools = try MapUtilities(runtime: runtime)
    defer { tools.close() }
    if shape.kind == .circle, let radius = shape.radiusMeters {
      return try tools.circleContains(center: shape.points[0], radiusMeters: radius, point: point)
    }
    return try tools.contains(shape.points, point: point)
  }
}

@MainActor final class InspectorRegionQuery: ObservableObject {
  @Published var place: InspectorPlace?
  @Published var result: String?
  var signature = ""
}

@MainActor struct InspectorRegionGeometry: View {
  unowned let screen: InspectorToolsScreen
  let shape: InspectorDrawing.Shape
  @ObservedObject private var query: InspectorRegionQuery
  private var pickerID: String { "regionPoint." + shape.id }
  init(screen: InspectorToolsScreen, shape: InspectorDrawing.Shape) {
    self.screen = screen; self.shape = shape
    let query = screen.owner.regionQueries[shape.id] ?? InspectorRegionQuery()
    let signature = InspectorRegionMeasure.geometrySignature(shape)
    if signature != query.signature { query.result = nil; query.signature = signature }
    screen.owner.regionQueries[shape.id] = query
    self.query = query
  }
  private var t: InspectorText { screen.t }
  var body: some View {
    VStack(spacing: 0) {
      InspectorToolComponents.row(shape.name)
      InspectorToolComponents.rule
      InspectorToolComponents.row(
        t("region_area"),
        value: InspectorRegionMeasure.text(shape, runtime: screen.owner.runtime, t: t))
    }.toolPanel()
    Text(t("region_geometry_hint")).font(InspectorToolComponents.font(13)).foregroundColor(
      InspectorToolComponents.color(.pvSub)
    ).padding(.vertical, 12)
    InspectorPlaceRow(screen: screen, title: t("sample_point"), id: pickerID, place: query.place) {
      query.place = $0
      query.result = nil
    }.accessibilityIdentifier("puntivia.regionPoint")
    Button {
      do {
        guard let place = try screen.owner.resolvedPlace(pickerID, fallback: query.place) else { return }
        query.result = t(
          try InspectorRegionMeasure.contains(shape, place: place, runtime: screen.owner.runtime)
            ? "region_inside" : "region_outside")
      } catch let error as LocationProblem {
        query.result =
          error.code == "coordinateSystemUnavailable"
          ? t("coordinate_region_unavailable") : t.problem(error)
      } catch {
        query.result = error.localizedDescription
      }
    } label: {
      InspectorToolComponents.primary(t("region_test"))
    }
    .disabled(query.place == nil).padding(.top, 16).accessibilityIdentifier("puntivia.region.test")
    if let result = query.result {
      InspectorToolComponents.row(result).toolPanel().padding(.top, 12).accessibilityIdentifier(
        "puntivia.region.result")
    }
  }
}
