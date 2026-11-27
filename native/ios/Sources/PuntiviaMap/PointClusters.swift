import Foundation
import PuntiviaLocation

public enum PointClusters {
    public struct Cluster: Sendable {
        public let id: String
        public let members: [String]
        public let center: GeoPoint
    }
    private struct Cell: Hashable {
        let system: CoordinateSystem
        let column, row: Int
    }
    private struct Projected: Sendable {
        let id: String
        let point: GeoPoint
        let x, y: Double
    }
    private struct Bucket {
        let anchor: GeoPoint
        var ids = [String]()
        var latitude = 0.0, longitudeOffset = 0.0
        mutating func add(_ item: Projected) {
            ids.append(item.id)
            latitude += item.point.latitude
            longitudeOffset += (item.point.longitude - anchor.longitude + 540).truncatingRemainder(dividingBy: 360) - 180
        }
    }
    /// Build once off the UI thread. A Sendable index shares its immutable projection across zoom queries.
    public struct Index: Sendable {
        private let items: [Projected]
        public init(_ points: [String: GeoPoint]) throws {
            items = try points.map { id, p in
                guard !id.isEmpty, id.contains(where: { !$0.isWhitespace }) else { throw LocationProblem("invalidID", stage: "clustering") }
                let latitude = min(85.05112878, max(-85.05112878, p.latitude)) * .pi / 180
                return Projected(id: id, point: p, x: (p.longitude + 180) / 360,
                                 y: (1 - log(tan(.pi / 4 + latitude / 2)) / .pi) / 2)
            }.sorted { $0.id < $1.id }
        }
        /// The host selects a cell size in logical pixels of a 256-unit world tile.
        public func group(zoom: Double, cellSize: Double) throws -> [Cluster] {
            guard zoom.isFinite, (0...24).contains(zoom), cellSize.isFinite, cellSize >= 1 else {
                throw LocationProblem("invalidGrid", stage: "clustering")
            }
            let count = max(1, Int(ceil(256 * pow(2, floor(zoom)) / cellSize)))
            var buckets = [Cell: Bucket]()
            for item in items {
                let column = Int(floor(item.x * Double(count) + 0.5)) % count
                let row = max(0, min(count - 1, Int(floor(item.y * Double(count)))))
                let cell = Cell(system: item.point.coordinateSystem, column: column, row: row)
                buckets[cell, default: Bucket(anchor: item.point)].add(item)
            }
            return try buckets.map { key, bucket in
                let size = Double(bucket.ids.count)
                let lon = (bucket.anchor.longitude + bucket.longitudeOffset / size + 540).truncatingRemainder(dividingBy: 360) - 180
                let center = try GeoPoint(latitude: bucket.latitude / size, longitude: lon, coordinateSystem: key.system)
                return Cluster(id: "\(key.system.rawValue)/\(count)/\(key.column)/\(key.row)", members: bucket.ids, center: center)
            }.sorted { $0.id < $1.id }
        }
    }
    public static func group(_ points: [String: GeoPoint], zoom: Double, cellSize: Double) throws -> [Cluster] {
        try Index(points).group(zoom: zoom, cellSize: cellSize)
    }
}
