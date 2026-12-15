import SwiftUI

/// The same journey and leg hierarchy are used in result cards, detail sheets and the map card.
@MainActor struct InspectorRouteBadge: View {
    let leg: InspectorRoutePlan.Leg
    let t: InspectorText
    var body: some View {
        let filled = leg.mode == "route_rail"
        let color = Color(uiColor: leg.color)
        HStack(spacing: 5) {
            Image(systemName: leg.symbol).accessibilityHidden(true)
            Text(leg.walking ? (leg.step.duration > 0 ? t.duration(Int(leg.step.duration)) : t.distance(Double(leg.step.distance))) : leg.title)
                .lineLimit(1).truncationMode(.tail).monospacedDigit()
        }.font(InspectorToolComponents.font(12, .semibold))
            .foregroundColor(filled ? Color(uiColor: leg.color.pvForeground) : color)
            .padding(.horizontal, 8).padding(.vertical, 6)
            .background(filled ? color : color.opacity(leg.walking ? 0.08 : 0.06), in: RoundedRectangle(cornerRadius: 6))
            .overlay(RoundedRectangle(cornerRadius: 6).strokeBorder(color.opacity(leg.walking || filled ? 0 : 0.55), lineWidth: 1))
            .accessibilityLabel(leg.walking ? t("plan_walk") + " " + t.distance(Double(leg.step.distance)) : leg.title)
    }
}

@MainActor struct InspectorRouteJourney: View {
    let route: InspectorRoutePlan
    let t: InspectorText
    var body: some View {
        if route.publicTransport {
            if #available(iOS 16.0, *) {
                InspectorRouteFlow { badges }
            } else {
                ScrollView(.horizontal, showsIndicators: false) { HStack(spacing: 6) { badges } }
            }
        }
    }
    private var badges: some View {
        ForEach(Array(route.badges.enumerated()), id: \.element.id) { index, leg in
            HStack(spacing: 6) {
                if index > 0 { Image(systemName: "chevron.right").font(.system(size: 9, weight: .medium)).foregroundColor(Color(uiColor: .pvMuted)).accessibilityHidden(true) }
                InspectorRouteBadge(leg: leg, t: t)
            }.accessibilityIdentifier("puntivia.routeBadge\(leg.id)")
        }
    }
}

@available(iOS 16.0, *)
private struct InspectorRouteFlow: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        arrange(width: proposal.width ?? 320, subviews: subviews).size
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let layout = arrange(width: bounds.width, subviews: subviews)
        for (index, item) in layout.items.enumerated() {
            subviews[index].place(at: CGPoint(x: bounds.minX + item.minX, y: bounds.minY + item.minY), proposal: ProposedViewSize(item.size))
        }
    }
    private func arrange(width: CGFloat, subviews: Subviews) -> (size: CGSize, items: [CGRect]) {
        var x: CGFloat = 0, y: CGFloat = 0, line: CGFloat = 0, items: [CGRect] = []
        for view in subviews {
            let size = view.sizeThatFits(ProposedViewSize(width: min(190, width), height: nil))
            if x > 0 && x + size.width > width { x = 0; y += line + 6; line = 0 }
            items.append(CGRect(x: x, y: y, width: size.width, height: size.height))
            x += size.width + 6; line = max(line, size.height)
        }
        return (CGSize(width: width, height: y + line), items)
    }
}

@MainActor struct InspectorRouteTimeline: View {
    typealias UI = InspectorToolComponents
    let route: InspectorRoutePlan
    let t: InspectorText
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            ForEach(route.legs) { leg in
                HStack(alignment: .top, spacing: 12) {
                    VStack(spacing: 0) {
                        Image(systemName: leg.symbol).font(.system(size: 17, weight: .medium))
                            .foregroundColor(Color(uiColor: leg.color)).frame(width: 28, height: 28)
                        GeometryReader { geometry in
                            Path { path in path.move(to: CGPoint(x: 14, y: 0)); path.addLine(to: CGPoint(x: 14, y: geometry.size.height)) }
                                .stroke(Color(uiColor: leg.color).opacity(leg.walking ? 0.35 : 0.85), style: StrokeStyle(lineWidth: leg.walking ? 2 : 4, lineCap: .round, dash: leg.walking ? [2, 6] : []))
                        }
                    }.frame(width: 28)
                    legContent(leg).frame(maxWidth: .infinity, alignment: .leading).padding(.top, 3).padding(.bottom, 24)
                }.fixedSize(horizontal: false, vertical: true).accessibilityElement(children: .combine)
                    .accessibilityIdentifier("puntivia.routeLeg\(leg.id)")
            }
            if !route.legs.isEmpty {
                HStack(spacing: 12) {
                    Circle().strokeBorder(UI.color(.pvBad), lineWidth: 3).frame(width: 12, height: 12).frame(width: 28)
                    Text(t("route_end")).font(UI.font(15, .semibold))
                }.padding(.bottom, 12)
            }
            if let geometry = route.measuredGeometry {
                Text(geometry).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                    .accessibilityIdentifier("puntivia.routeMeasuredGeometry").padding(.bottom, 8)
            }
            DisclosureGroup(t("route_source_details")) {
                VStack(alignment: .leading, spacing: 12) {
                    ForEach(route.legs) { leg in
                        VStack(alignment: .leading, spacing: 4) {
                            Text("\(leg.id + 1). " + leg.title + " · " + t.distance(Double(leg.step.distance))).font(UI.font(12, .medium))
                            if !leg.instruction.isEmpty { Text(leg.instruction).font(UI.font(12)).textSelection(.enabled) }
                        }.frame(maxWidth: .infinity, alignment: .leading)
                    }
                }.padding(.top, 8)
            }.font(UI.font(12)).foregroundColor(UI.color(.pvSub)).accessibilityIdentifier("puntivia.routeSourceDetails")
        }.foregroundColor(UI.color(.pvInk))
    }
    @ViewBuilder private func legContent(_ leg: InspectorRoutePlan.Leg) -> some View {
        let ride = !leg.departure.isEmpty || !leg.arrival.isEmpty
        let cleaned = InspectorRoutePlan.instructionDetail(leg.detail)
        let generic = ["plan_walk", "plan_cycle", "plan_drive"].contains(leg.mode) && leg.title == t(leg.mode)
        let distance = t.distance(Double(leg.step.distance))
        VStack(alignment: .leading, spacing: 7) {
            if ride {
                if !leg.departure.isEmpty { Text(leg.departure).font(UI.font(16, .semibold)) }
                HStack(alignment: .center, spacing: 8) {
                    InspectorRouteBadge(leg: leg, t: t)
                    if !leg.direction.isEmpty { Text(leg.direction).font(UI.font(12)).foregroundColor(UI.color(.pvSub)) }
                }
                Text(([leg.stops.map { String(format: t("route_stops"), $0) }, leg.step.duration > 0 ? t.duration(Int(leg.step.duration)) : nil, distance].compactMap { $0 }).joined(separator: " · "))
                    .font(UI.font(13)).foregroundColor(UI.color(.pvSub)).monospacedDigit()
                if !leg.arrival.isEmpty { Text(leg.arrival).font(UI.font(16, .semibold)).padding(.top, 10) }
            } else {
                Text(generic && cleaned != nil ? leg.title + " " + distance : leg.title).font(UI.font(15, .semibold)).monospacedDigit()
                let detail = cleaned ?? leg.detail
                if !detail.isEmpty && detail != leg.title { Text(detail).font(UI.font(13)).foregroundColor(UI.color(.pvSub)) }
                let metrics = [!generic && cleaned != nil ? distance : nil, leg.step.duration > 0 ? t.duration(Int(leg.step.duration)) : nil].compactMap { $0 }
                if !metrics.isEmpty { Text(metrics.joined(separator: " · ")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).monospacedDigit() }
            }
            if !leg.alternatives.isEmpty {
                Text(t("route_segment_alternatives") + " " + leg.alternatives.joined(separator: " / ")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
            }
        }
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
                VStack(alignment: .leading, spacing: 0) {
                    Button { state.previewRoute(route) } label: {
                        VStack(alignment: .leading, spacing: 10) {
                            HStack(alignment: .firstTextBaseline) {
                                Text(route.duration.map(screen.t.duration) ?? screen.t("route_duration_unknown")).font(UI.font(25, .semibold)).monospacedDigit().foregroundColor(UI.color(.pvInk))
                                Spacer(minLength: 8)
                                Text(state.chosenRoute == route.id && state.routeVisible ? screen.t("selected_route") : screen.t("show_on_map"))
                                    .font(UI.font(12, .semibold)).foregroundColor(.accentColor)
                            }
                            if route.publicTransport { InspectorRouteJourney(route: route, t: screen.t) }
                            else { Text(route.title).font(UI.font(15, .semibold)).foregroundColor(UI.color(.pvInk)) }
                            Text(route.summary(screen.t)).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).monospacedDigit()
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(16).contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.route\(route.id)")
                    UI.rule
                    Button { details = route } label: {
                        HStack {
                            Text(screen.t("route_details")).font(UI.font(13, .medium))
                            Spacer()
                            UI.icon("down", 12)
                        }.foregroundColor(.accentColor).padding(.horizontal, 16).frame(minHeight: 48).contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.routeDetails\(route.id)")
                }.background {
                    if state.chosenRoute == route.id && state.routeVisible {
                        InspectorMaterial(kind: .face, radius: 18)
                    } else {
                        VStack(spacing: 0) { Spacer(); UI.rule }
                    }
                }
            }
        }.sheet(item: $details) { route in
            InspectorSheet(t: screen.t, title: screen.t("route_details"), close: { details = nil }) {
                VStack(alignment: .leading, spacing: 12) {
                    Text(route.duration.map(screen.t.duration) ?? screen.t("route_duration_unknown")).font(UI.font(25, .semibold)).monospacedDigit()
                    InspectorRouteJourney(route: route, t: screen.t)
                    Text(route.summary(screen.t)).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 8)
                    InspectorRouteTimeline(route: route, t: screen.t)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }
}
