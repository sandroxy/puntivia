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
    let id: Int
    let line: BMKRouteLine
    let mode: String
    let legs: [Leg]
    let title: String
    let duration: Int?
    var publicTransport: Bool { mode == "plan_transit" }
    var walkingDistance: Int { legs.filter(\.walking).reduce(0) { $0 + Int($1.step.distance) } }
    var transfers: Int { max(0, legs.filter { !$0.walking }.count - 1) }
    var badges: [Leg] { publicTransport ? legs.filter { !$0.walking } : Array(legs.prefix(1)) }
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
            if let leg = step as? BMKMassTransitSubStep {
                switch Int(leg.stepType.rawValue) {
                case 0, 1: kind = "route_rail"
                case 2: kind = "route_plane"
                case 4, 8: kind = "plan_drive"
                case 5: kind = "plan_walk"
                case 7: kind = "plan_cycle"
                default: kind = "plan_transit"
                }
                name = (leg.vehicleInfo as BMKBaseVehicleInfo?)?.name ?? ""
                if let vehicle = leg.vehicleInfo as BMKBaseVehicleInfo? {
                    detail = [vehicle.departureStation, vehicle.arriveStation].compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " → ")
                    if let bus = vehicle as? BMKBusVehicleInfo {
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
            return Leg(id: index, step: step, mode: kind, title: name.isEmpty ? t(kind) : name, detail: detail, alternatives: item.1, officialColor: color)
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
    /// Collapse only a whole distance instruction that agrees with the SDK distance.
    /// Directions, entrances, station names and visibly different distances stay visible.
    private static let distanceInstruction = try! NSRegularExpression(
        pattern: #"^(?:步行|骑行|骑车|驾车|行驶|walk(?:ing)?|cycl(?:e|ing)|rid(?:e|ing)|driv(?:e|ing))?\s*([0-9]+(?:\.[0-9]+)?)\s*(公里|千米|米|km|m|kilometers?|kilometres?|meters?|metres?)[。.]?$"#,
        options: .caseInsensitive)
    static func isDistanceOnly(_ instruction: String, metres: Int, format: (Double) -> String) -> Bool {
        let text = instruction.trimmingCharacters(in: .whitespacesAndNewlines) as NSString
        guard let match = distanceInstruction.firstMatch(in: text as String, range: NSRange(location: 0, length: text.length)),
              let value = Double(text.substring(with: match.range(at: 1))) else { return false }
        let unit = text.substring(with: match.range(at: 2)).lowercased()
        let factor = unit == "公里" || unit == "千米" || unit.hasPrefix("k") ? 1000.0 : 1.0
        return format(value * factor) == format(Double(metres))
    }
    private static func color(_ value: String) -> UIColor? {
        let hex = value.hasPrefix("#") ? String(value.dropFirst()) : value
        guard hex.count == 6, let n = UInt32(hex, radix: 16) else { return nil }
        return UIColor(red: CGFloat((n >> 16) & 255) / 255, green: CGFloat((n >> 8) & 255) / 255, blue: CGFloat(n & 255) / 255, alpha: 1)
    }
}

@MainActor struct InspectorRouteCards: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    @State private var details: InspectorRoutePlan?
    var body: some View {
        VStack(spacing: 12) {
            ForEach(state.routePlans) { route in
                VStack(alignment: .leading, spacing: 12) {
                    Button { state.previewRoute(route) } label: {
                        VStack(alignment: .leading, spacing: 9) {
                            HStack(alignment: .firstTextBaseline) {
                                Text(route.duration.map(screen.t.duration) ?? screen.t("route_duration_unknown"))
                                    .font(UI.font(25, .semibold)).monospacedDigit().foregroundColor(UI.color(.pvInk))
                                Spacer()
                                Text(state.chosenRoute == route.id && state.routeVisible ? screen.t("selected_route") : screen.t("show_on_map"))
                                    .font(UI.font(12, .semibold)).foregroundColor(Color(uiColor: screen.owner.display.accent))
                            }
                            Text(screen.t(route.mode) + " · " + route.summary(screen.t)).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).monospacedDigit()
                            if !route.title.isEmpty { Text(route.title).font(UI.font(15, .semibold)).foregroundColor(UI.color(.pvInk)).fixedSize(horizontal: false, vertical: true) }
                            if route.publicTransport {
                                LazyVGrid(columns: [GridItem(.adaptive(minimum: 115), alignment: .leading)], alignment: .leading, spacing: 6) {
                                    ForEach(route.badges) { leg in
                                        Label(leg.title, systemImage: leg.symbol).font(UI.font(12, .semibold))
                                            .foregroundColor(Color(uiColor: leg.color)).padding(.horizontal, 8).padding(.vertical, 5)
                                            .background(Color(uiColor: leg.color).opacity(0.12)).clipShape(RoundedRectangle(cornerRadius: 6))
                                    }
                                }
                            }
                        }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.route\(route.id)")
                    UI.separator(inset: 0)
                    Button { details = route } label: { UI.command(screen.t("route_details"), icon: "down") }
                        .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.routeDetails\(route.id)")
                }.padding(16).toolPanel()
            }
        }.sheet(item: $details) { route in
            InspectorSheet(t: screen.t, title: screen.t("route_details"), close: { details = nil }) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(route.title).font(UI.font(17, .semibold))
                    Text(screen.t(route.mode) + " · " + route.summary(screen.t)).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                }.frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 12)
                ForEach(route.legs) { leg in
                    let compactDistance = ["plan_walk", "plan_cycle", "plan_drive"].contains(leg.mode) && leg.title == screen.t(leg.mode)
                    let distance = screen.t.distance(Double(leg.step.distance))
                    let redundantDetail = compactDistance && (leg.detail == leg.title || InspectorRoutePlan.isDistanceOnly(leg.detail, metres: Int(leg.step.distance), format: screen.t.distance))
                    HStack(alignment: .top, spacing: 12) {
                        Image(systemName: leg.symbol).foregroundColor(Color(uiColor: leg.color)).frame(width: 24)
                        VStack(alignment: .leading, spacing: 6) {
                            Text(compactDistance ? leg.title + " " + distance : leg.title).font(UI.font(15, .semibold)).monospacedDigit()
                            if !leg.detail.isEmpty && !redundantDetail { Text(leg.detail).font(UI.font(13)).foregroundColor(UI.color(.pvSub)) }
                            if !compactDistance { Text(distance).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).monospacedDigit() }
                            if !leg.alternatives.isEmpty {
                                Text(screen.t("route_segment_alternatives") + " " + leg.alternatives.joined(separator: " / ")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                            }
                        }.frame(maxWidth: .infinity, alignment: .leading)
                    }.padding(.vertical, 12).accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.routeLeg\(leg.id)")
                    UI.separator(inset: 0)
                }
            }
        }
    }
}
