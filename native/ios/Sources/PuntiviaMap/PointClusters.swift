import Foundation
import PuntiviaLocation

public enum PointClusters {
    public struct Cluster {
        public let id: String
        public let members: [String]
        public let center: GeoPoint
    }
    /// A pan-stable Mercator grid with a host-selected cell size in logical pixels of a 256-unit world tile.
    public static func group(_ points: [String: GeoPoint], zoom: Double, cellSize: Double) throws -> [Cluster] {
        guard zoom.isFinite, (0...24).contains(zoom), cellSize.isFinite, cellSize >= 1 else {
            throw LocationProblem("invalidGrid", stage: "clustering")
        }
        let count = max(1, Int(ceil(256 * pow(2, floor(zoom)) / cellSize)))
        var buckets = [String: [String]]()
        for (id, p) in points.sorted(by: { $0.key < $1.key }) {
            guard !id.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { throw LocationProblem("invalidID", stage: "clustering") }
            let latitude = min(85.05112878, max(-85.05112878, p.latitude)) * .pi / 180
            let column = Int(floor((p.longitude + 180) / 360 * Double(count) + 0.5)) % count
            let y = (1 - log(tan(.pi / 4 + latitude / 2)) / .pi) / 2
            let row = max(0, min(count - 1, Int(floor(y * Double(count)))))
            let key = "\(p.coordinateSystem.rawValue)/\(count)/\(column)/\(row)"
            buckets[key, default: []].append(id)
        }
        return try buckets.keys.sorted().compactMap { key in
            guard let ids = buckets[key], let firstID = ids.first, let first = points[firstID] else { return nil }
            var latitude = 0.0, delta = 0.0
            for id in ids {
                guard let point = points[id] else { continue }
                latitude += point.latitude
                delta += (point.longitude - first.longitude + 540).truncatingRemainder(dividingBy: 360) - 180
            }
            let lon = (first.longitude + delta / Double(ids.count) + 540).truncatingRemainder(dividingBy: 360) - 180
            return try Cluster(id: key, members: ids, center: GeoPoint(latitude: latitude / Double(ids.count), longitude: lon, coordinateSystem: first.coordinateSystem))
        }
    }
}
