import Foundation

/// Optional fields returned alongside the location. Place identities belong to the location provider.
public struct LocationSupplement {
    public let locationID: String?
    /// Native SDK values retain their original types. Absence is distinct from an empty dictionary.
    public let nativeExtras: [AnyHashable: Any]?
    public struct Place {
        public let id, name, tags, address: String?
        public let reliability: Double?
    }
    public let address: [String: String]
    public let places: [Place]
    public let region: [String: String]
    public let providerFields: [String: String]
    public let extras: [String: String]

    init(_ fields: [String: Any] = [:]) {
        locationID = fields["locationID"] as? String
        nativeExtras = fields["nativeExtras"] as? [AnyHashable: Any]
        address = fields["addressParts"] as? [String: String] ?? [:]
        places = (fields["attachedPlaces"] as? [[String: Any]] ?? []).map {
            Place(id: $0["id"] as? String, name: $0["name"] as? String, tags: $0["tags"] as? String,
                  address: $0["address"] as? String, reliability: $0["reliability"] as? Double)
        }
        region = fields["regionFields"] as? [String: String] ?? [:]
        providerFields = fields["providerFields"] as? [String: String] ?? [:]
        extras = fields["providerExtras"] as? [String: String] ?? [:]
    }
}
