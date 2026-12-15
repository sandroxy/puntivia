import BaiduMapAPI_Base
import BaiduMapAPI_Search
import PuntiviaLocation
import SwiftUI

/// Keeps provider legs intact; unrelated legs are never joined into invented geometry.
struct InspectorRoutePlan: Identifiable {
    struct Leg: Identifiable {
        let id: Int
        let step: BMKRouteStep
        let mode, title, detail: String
        let alternatives: [String]
        let departure, arrival, direction, instruction: String
        let stops: Int?
        let officialColor: UIColor?
        var walking: Bool { mode == "plan_walk" }
        var color: UIColor {
            if let officialColor { return officialColor }
            switch mode {
            case "plan_walk": return UIColor(red: 0.30, green: 0.43, blue: 0.59, alpha: 1)
            case "plan_cycle": return UIColor(red: 0.18, green: 0.55, blue: 0.40, alpha: 1)
            case "route_rail": return UIColor(red: 0.48, green: 0.36, blue: 0.72, alpha: 1)
            case "route_plane": return UIColor(red: 0.24, green: 0.53, blue: 0.69, alpha: 1)
            default: return UIColor(red: 0.20, green: 0.46, blue: 0.77, alpha: 1)
            }
        }
        var symbol: String {
            switch mode {
            case "plan_walk": return "figure.walk"
            case "plan_cycle": return "bicycle"
            case "plan_drive": return "car.fill"
            case "route_rail": return "tram.fill"
            case "route_plane": return "airplane"
            default: return "bus.fill"
            }
        }
    }
    var measuredGeometry: String?
    let id: Int
    let line: BMKRouteLine
    let mode: String
    let legs: [Leg]
    let title: String
    let duration: Int?
    var publicTransport: Bool { mode == "plan_transit" }
    var walkingDistance: Int { legs.filter(\.walking).reduce(0) { $0 + Int($1.step.distance) } }
    var transfers: Int { max(0, legs.filter { !$0.walking }.count - 1) }
    var badges: [Leg] { publicTransport ? legs : [] }
    init(id: Int, line: BMKRouteLine, mode: String, t: InspectorText) {
        self.id = id; self.line = line; self.mode = mode
        if let value = line.duration as BMKTime? { duration = ((Int(value.dates) * 24 + Int(value.hours)) * 60 + Int(value.minutes)) * 60 + Int(value.seconds) }
        else { duration = nil }
        var values: [(BMKRouteStep, [String])] = []
        if let groups = line.steps as? [BMKMassTransitStep] {
            for group in groups {
                if group.isSubStep { values += group.steps.map { ($0, []) } }
                else if let first = group.steps.first {
                    values.append((first, group.steps.dropFirst().map { ($0.vehicleInfo as BMKBaseVehicleInfo?)?.name ?? Self.clean($0.instructions) }.filter { !$0.isEmpty }))
                }
            }
        } else { values = (line.steps as? [BMKRouteStep] ?? []).map { ($0, []) } }
        legs = values.enumerated().map { index, item in
            let step = item.0
            var kind = mode, name = "", detail = "", color: UIColor?
            var departure = "", arrival = "", direction = "", instruction = "", stops: Int?
            if let leg = step as? BMKMassTransitSubStep {
                switch Int(leg.stepType.rawValue) {
                case 0, 1: kind = "route_rail"
                case 2: kind = "route_plane"
                case 4, 8: kind = "plan_drive"
                case 5: kind = "plan_walk"
                case 7: kind = "plan_cycle"
                default: kind = "plan_transit"
                }
                instruction = Self.clean(leg.instructions)
                name = (leg.vehicleInfo as BMKBaseVehicleInfo?)?.name ?? ""
                if let vehicle = leg.vehicleInfo as BMKBaseVehicleInfo? {
                    departure = Self.clean(vehicle.departureStation); arrival = Self.clean(vehicle.arriveStation)
                    detail = [vehicle.departureStation, vehicle.arriveStation].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " → ")
                    if let bus = vehicle as? BMKBusVehicleInfo {
                        direction = Self.clean(bus.directText); stops = bus.passStationNum > 0 ? Int(bus.passStationNum) : nil
                        if bus.passStationNum > 0 { detail += " · " + String(format: t("route_stops"), bus.passStationNum) }
                        for station in bus.passStationList ?? [] {
                            if let match = (station.subways as [BMKBusSubways]?)?.first(where: { $0.name == vehicle.name }), let raw = match.backgroundColor as String? {
                                color = Self.color(raw); break
                            }
                        }
                    }
                }
                if detail.isEmpty { detail = Self.clean(leg.instructions) }
            } else if let leg = step as? BMKDrivingStep {
                name = leg.roadName ?? ""; detail = Self.clean(leg.instruction)
            } else if let leg = step as? BMKWalkingStep { detail = Self.clean(leg.instruction) }
            else if let leg = step as? BMKRidingStep { name = leg.name ?? ""; detail = Self.clean(leg.instruction) }
            return Leg(id: index, step: step, mode: kind, title: name.isEmpty ? t(kind) : name, detail: detail, alternatives: item.1,
                departure: departure, arrival: arrival, direction: direction, instruction: instruction.isEmpty ? detail : instruction, stops: stops, officialColor: color)
        }
        if mode == "plan_transit" {
            title = legs.filter { !$0.walking }.map(\.title).joined(separator: " → ")
        } else {
            var roads: [String] = []
            for item in values {
                let name = (item.0 as? BMKDrivingStep)?.roadName ?? (item.0 as? BMKRidingStep)?.name ?? ""
                if !name.isEmpty && !roads.contains(name) { roads.append(name) }
            }
            title = roads.isEmpty ? t(mode) : t("route_via") + " " + roads.prefix(3).joined(separator: " · ")
        }
    }
    func summary(_ t: InspectorText) -> String {
        var parts = [t.distance(Double(line.distance))]
        if publicTransport, !legs.isEmpty {
            parts.append(String(format: t("route_transfers"), transfers))
            if walkingDistance > 0 { parts.append(t("plan_walk") + " " + t.distance(Double(walkingDistance))) }
        }
        return parts.joined(separator: " · ")
    }
    static func clean(_ value: String?) -> String {
        (value ?? "").replacingOccurrences(of: "<[^>]+>", with: "", options: .regularExpression)
            .replacingOccurrences(of: "&nbsp;", with: " ").replacingOccurrences(of: "&amp;", with: "&")
    }
    private static let actionDistance = try! NSRegularExpression(
        pattern: #"(?:步行|骑行|骑车|驾车|行驶|walk(?:ing)?|cycl(?:e|ing)|rid(?:e|ing)|driv(?:e|ing))\s*(?:约|大约|about\s+|approximately\s+)?[0-9]+(?:\.[0-9]+)?\s*(?:公里|千米|米|kilometers?|kilometres?|meters?|metres?|km|m)"#,
        options: .caseInsensitive)
    private static let distanceQuantity = try! NSRegularExpression(
        pattern: #"[0-9]+(?:\.[0-9]+)?\s*(?:公里|千米|米|kilometers?|kilometres?|meters?|metres?|km|m)"#, options: .caseInsensitive)
    /// Structured leg distance owns the headline. Preserve the original instruction in route source details.
    /// Multiple distance clauses cannot safely be reduced to a single action.
    static func instructionDetail(_ instruction: String) -> String? {
        let text = clean(instruction).trimmingCharacters(in: .whitespacesAndNewlines)
        let range = NSRange(text.startIndex..., in: text)
        let quantities = distanceQuantity.matches(in: text, range: range)
        guard quantities.count <= 1 else { return nil }
        guard let match = actionDistance.firstMatch(in: text, range: range), let span = Range(match.range, in: text) else {
            if quantities.count == 1 { return nil }
            return text
        }
        return text.replacingCharacters(in: span, with: "").trimmingCharacters(in: CharacterSet(charactersIn: " ，,。.;；:：\n\t"))
    }
    private static func color(_ value: String) -> UIColor? {
        let hex = value.hasPrefix("#") ? String(value.dropFirst()) : value
        guard hex.count == 6, let n = UInt32(hex, radix: 16) else { return nil }
        return UIColor(red: CGFloat((n >> 16) & 255) / 255, green: CGFloat((n >> 8) & 255) / 255, blue: CGFloat(n & 255) / 255, alpha: 1)
    }
}
