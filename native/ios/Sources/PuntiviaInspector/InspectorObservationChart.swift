import SwiftUI
import UIKit

enum ObservationPanel { case overview, time, relations }
struct ObservationChartLayout {
    let sourceCenters: [CGFloat], resultCenters: [CGFloat], extent: CGFloat
    let total: Int
    func weight(_ count: Int) -> CGFloat { 110 * CGFloat(count) / CGFloat(max(1, total)) }
    init(_ data: ObservationDistribution) {
        total = data.total
        func size(_ n: Int) -> CGFloat { max(50, 110 * CGFloat(n) / CGFloat(max(1, data.total)) + 10) }
        let sizes = data.origins.map { size((data.flows[$0] ?? []).reduce(0, +)) }
        let height = max(294, sizes.reduce(0, +) + 88)
        extent = height
        func centers(_ items: [CGFloat]) -> [CGFloat] {
            var offset: CGFloat = 54
            let extra = (height - 88 - items.reduce(0, +)) / CGFloat(max(1, items.count))
            return items.map { item in
                defer { offset += item + extra }
                return offset + (item + extra) * 0.5
            }
        }
        sourceCenters = centers(sizes)
        resultCenters = centers(data.counts.map(size))
    }
}
func observationCountLabel(_ n: Int) -> String {
    let s = String(n)
    return n < 1000 ? s : String(s.dropLast(3)) + "," + s.suffix(3)
}
@MainActor struct InspectorObservationChart: View {
    @ObservedObject var history: InspectorHistoryQuery
    let data: ObservationDistribution
    let copy: InspectorText
    private var chinese: Bool { copy.usesChineseLabels }
    @Binding var requested: ObservationPanel
    @Environment(\.accessibilityReduceMotion) private var reduced
    var index: Int { ObservationDistribution.kinds.firstIndex(of: history.category ?? "") ?? -1 }
    // Give priority to exclusions when there is no explicit category. A failed fix has no source breakdown.
    var breakdown: Int {
        if index == 2 { return -1 }
        return index == 0 || (index < 0 && data.reasons.isEmpty) ? 0 : 1
    }
    private var panel: ObservationPanel {
        requested == .relations && !data.hasFlow ? .overview : requested
    }
    private var parts: [String: Int] { breakdown == 0 ? data.sources : data.reasons }
    var keys: [String] {
        if breakdown < 0 || breakdown == 0 && parts.count < 2 && index < 0 { return [] }
        return Array(parts.sorted { $0.value != $1.value ? $0.value > $1.value : $0.key < $1.key }.map(\.key))
    }
    func reason(_ key: String) -> String { copy.observationCaption(key) }

    private func focus(_ category: String?, _ reason: String?, _ selection: ObservationFocus?) {
        history.focus(category, reason: reason, selection: selection)
    }
    func control(_ id: String, _ title: String, _ frame: CGRect, _ perform: @escaping () -> Void) -> some View {
        Button(action: perform) {
            RoundedRectangle(cornerRadius: 12).fill(.clear).frame(width: frame.width, height: frame.height)
                .contentShape(Rectangle())
        }.buttonStyle(ObserverTouch()).accessibilityIdentifier("puntivia.overview." + id).accessibilityLabel(title)
            .position(x: frame.midX, y: frame.midY)
    }

    @ViewBuilder private func actions(_ w: CGFloat, _ layout: ObservationChartLayout, _ bottom: CGFloat) -> some View {
        if panel == .overview {
            if data.hasFlow {
                let span: CGFloat = chinese ? 136 : min(164, w * 0.49 + 8)
                control("relations", copy("overview_flows"), CGRect(x: w - span - 8, y: 4, width: span, height: 46)) {
                    requested = .relations
                }
            }
            control("time", copy("overview_receipt"), CGRect(x: 8, y: 216, width: w - 16, height: 74)) {
                requested = .time
            }
        } else {
            control("overview", copy("overview_home"), CGRect(x: w - 106, y: 4, width: 98, height: 46)) {
                guard !history.loading else { return }
                if data.focus != nil { focus(history.category, history.scope.outcome, nil) }
                requested = .overview
            }
        }
        ForEach(0..<3, id: \.self) { i in
            let kind = ObservationDistribution.kinds[i]
            let amount = data.detail[i]
            control(kind, copy.reportCategory(i) + " " + observationCountLabel(amount), categoryRect(i, w, layout)) {
                focus(index == i ? nil : kind, nil, data.focus)
            }.disabled(amount == 0 && index != i).accessibilityAddTraits(index == i ? .isSelected : [])
        }
        if panel == .relations {
            ForEach(data.origins.indices, id: \.self) { i in
                let key = data.origins[i]
                let line = data.flows[key] ?? [0, 0, 0]
                let amount = index < 0 ? line.reduce(0, +) : line[index]
                control(
                    "source." + key, reason(key) + " " + observationCountLabel(amount),
                    CGRect(x: 3, y: layout.sourceCenters[i] - 25, width: w * 0.3, height: 50)
                ) {
                    focus(history.category, nil, data.origin == i ? nil : .source(key))
                }.disabled(amount == 0 && data.origin != i).accessibilityAddTraits(data.origin == i ? .isSelected : [])
            }
        } else if panel == .time {
            ForEach(data.days.indices, id: \.self) { i in
                let step = (w - 28) / CGFloat(data.days.count)
                let amount = index < 0 ? data.days[i].reduce(0, +) : data.days[i][index]
                control(
                    "period." + String(i), data.periods[i] + " " + observationCountLabel(amount),
                    CGRect(x: 14 + CGFloat(i) * step, y: 100, width: step, height: 124)
                ) {
                    let interval = ObservationFocus.interval(data.boundaries[i], data.boundaries[i + 1])
                    focus(history.category, nil, data.period == i ? nil : interval)
                }.disabled(amount == 0 && data.period != i).accessibilityAddTraits(data.period == i ? .isSelected : [])
            }
        }
        control("total", copy("overview_all") + " " + observationCountLabel(data.total), totalRect(w, bottom)) {
            focus(nil, nil, nil)
        }.accessibilityHint(copy("overview_reset"))
        if breakdown >= 0 {
            ForEach(keys.indices, id: \.self) { i in
                let key = keys[i]
                let title = reason(key) + " " + observationCountLabel(parts[key] ?? 0)
                let frame = CGRect(x: 0, y: bottom + 48 + CGFloat(i) * 44, width: w, height: 44)
                if breakdown == 1 {
                    control(key, title, frame) {
                        focus("discarded", history.scope.outcome == key ? nil : key, data.focus)
                    }.accessibilityAddTraits(history.scope.outcome == key ? .isSelected : [])
                } else {
                    Color.clear.frame(width: w, height: 44).accessibilityElement()
                        .accessibilityLabel(title).accessibilityAddTraits(.isStaticText)
                        .accessibilityIdentifier("puntivia.overview.sourceSummary." + key)
                        .position(x: frame.midX, y: frame.midY)
                }
            }
        }
    }
    private func categoryRect(_ k: Int, _ w: CGFloat, _ layout: ObservationChartLayout) -> CGRect {
        switch panel {
        case .overview: return CGRect(x: w * 0.511, y: 56 + CGFloat(k) * 52, width: w * 0.489, height: 52)
        case .time:
            let step = (w - 24) / 3
            return CGRect(x: 12 + CGFloat(k) * step, y: 225, width: step, height: 63)
        case .relations: return CGRect(x: w * 0.7, y: layout.resultCenters[k] - 25, width: w * 0.3, height: 50)
        }
    }
    private func totalRect(_ w: CGFloat, _ bottom: CGFloat) -> CGRect {
        switch panel {
        case .overview: return CGRect(x: 0, y: 54, width: w * 0.51, height: 158)
        case .relations: return CGRect(x: 7, y: bottom - 34, width: w - 14, height: 34)
        case .time: return CGRect(x: 4, y: 51, width: w - 8, height: 48)
        }
    }
    var body: some View {
        let layout = ObservationChartLayout(data)
        let bottom: CGFloat = panel == .relations ? layout.extent : 294
        let height = bottom + 12 + (keys.isEmpty ? 0 : 48 + CGFloat(keys.count) * 44)
        GeometryReader { bounds in
            ZStack(alignment: .topLeading) {
                ObservationDrawing(model: self, mode: panel, reduced: reduced)
                    .frame(width: bounds.size.width, height: height).allowsHitTesting(false).accessibilityHidden(true)
                actions(bounds.size.width, layout, bottom)
            }
        }.frame(height: height)
            .onChange(of: data.hasFlow) { visible in
                if !visible && requested == .relations { requested = .overview }
            }
            .onAppear {
                if data.origin >= 0 && data.hasFlow { requested = .relations }
                if data.period >= 0 { requested = .time }
            }
    }
}
private struct ObserverTouch: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.background(
            RoundedRectangle(cornerRadius: 12)
                .fill(Color(uiColor: .pvSub).opacity(configuration.isPressed ? 0.12 : 0)))
    }
}
extension ObservationDistribution {
    func selectionLabel(_ copy: InspectorText) -> String {
        if case .source(let key) = focus { return copy.observationCaption(key) }
        if period >= 0 { return periods[period] }
        return ""
    }
}

extension InspectorText {
    func reportCategory(_ index: Int) -> String {
        self(["history_accepted", "history_discarded", "overview_no_fix"][index])
    }

    func observationCaption(_ key: String) -> String {
        switch key {
        case "sampleTimeRepeated": return self("history_duplicate")
        case "sampleOutOfOrder": return self("overview_older")
        case "networkCacheReplay": return self("history_cached")
        case "coordinateRejected": return self("history_invalid_coordinate")
        case "system": return self("overview_system")
        case "wifi": return "Wi-Fi"
        case "gnss": return "GNSS"
        case "cellular": return self("overview_cell")
        case "network": return self("track_network_unspecified")
        case "offline": return self("overview_offline")
        case "cache": return self("overview_cache")
        case "": return self("overview_missing")
        default: return self("overview_unknown")
        }
    }

    func reportCount(_ count: Int) -> String {
        String(format: self(count == 1 ? "overview_one" : "overview_count"), observationCountLabel(count))
    }
}
