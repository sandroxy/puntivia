import Foundation

struct InspectorFenceRegion: Codable, Identifiable {
    let id: String
    var name: String
    let kind: Int
    let points: [InspectorPlace]
    let radiusMeters: Double?
    let source: String
}
