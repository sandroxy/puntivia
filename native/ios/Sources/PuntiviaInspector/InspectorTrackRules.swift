import SwiftUI
import PuntiviaLocation

/// Editing never changes the preview until the whole draft is valid and applied.
@MainActor struct InspectorTrackRules: View {
    private typealias UI = InspectorToolComponents
    private typealias Rule = InspectorTrackProcessing.Rule
    let data: InspectorTrackProcessing
    let t: InspectorText
    let apply: (InspectorTrackProcessing) -> Void
    @State private var draft: InspectorTrackProcessing.Rules
    @State private var submitted = false
    @State private var error: String?

    init(data: InspectorTrackProcessing, t: InspectorText, apply: @escaping (InspectorTrackProcessing) -> Void) {
        self.data = data
        self.t = t
        self.apply = apply
        _draft = State(initialValue:data.rules)
    }

    private func save() {
        submitted = true
        guard Rule.allCases.allSatisfy({ $0.accepts(draft[$0]) }) else { return }
        do { apply(try InspectorTrackProcessing(data.track,rules:draft)) }
        catch { self.error = (error as? LocationProblem).map(t.problem) ?? error.localizedDescription }
    }

    var body: some View {
        VStack(alignment:.leading,spacing:16) {
            Text(t("track_rules_here")).font(UI.font(14)).foregroundColor(UI.color(.pvSub))
            let total = data.track.profile.all.pairs.count
            if data.timedEdges < total {
                Text(data.timedEdges == 0 ? t("track_timing_unavailable") : String(format:t("track_timed_edges"),data.timedEdges,total))
                    .font(UI.font(13,.medium)).foregroundColor(UI.color(.pvEtch))
            }
            ForEach(Rule.allCases,id:\.rawValue) { rule in
                if rule == .accuracy || data.timedEdges > 0 {
                    let hint = ["track_gap_hint","track_accuracy_hint","track_speed_hint"][rule.rawValue]
                    InspectorInputField(t:t,title:t(rule.key),placeholder:t("track_rules_off"),id:rule.id,
                        text:Binding(get:{ draft[rule] },set:{ draft[rule] = $0 }),kind:.number,unit:rule.unit,
                        helper:t(hint),error:submitted && !rule.accepts(draft[rule]) ? t(rule.error) : nil,
                        validation:{ rule.accepts($0) ? nil : t(rule.error) })
                }
            }
            if let error { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)) }
            HStack(spacing:10) {
                Button { draft = .init(); submitted = false; error = nil } label: { UI.action(t("track_clear_rules")) }
                    .buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackClearRules")
                Button(action:save) { UI.primary(t("apply")) }
                    .buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackApplyRules")
            }
        }.padding(.top,4)
    }
}

extension InspectorTrackProcessing {
    @MainActor func readings(at i: Int, t: InspectorText) -> [InspectorTrackAnalysis.Reading] {
        typealias Format = InspectorTrackAnalysis
        let stop = track.stops[i], effect = effects[i]
        var rows = [InspectorTrackAnalysis.Reading]()
        func value(_ key: String,_ text: String) { rows.append(.init(.value,t(key)+"    "+text)) }
        func note(_ key: String) { rows.append(.init(.note,t(key))) }
        func link(_ key: String, _ a: Int,_ b: Int,_ distance: Double?) {
            guard let ms = Self.interval(track,a,b), let distance else { return }
            let speed = InspectorTrackSpeeds.format(distance/(Double(ms)/1000))
            value(key,"\(a+1) → \(b+1)    "+speed+"  ·  "+InspectorReportSheet.interval(ms))
        }
        rows.append(.init(.heading,String(format:t("track_report_point"),i+1)+"   ·   "+t(effect.key)))
        value(track.receiptTimeline ? "track_received" : "track_sampled",InspectorHistoryText(t:t).date(stop.timeMs,precise:true))
        value("track_accuracy",stop.accuracy.map(Format.distance) ?? t("track_report_missing"))
        switch effect {
        case .gap:
            if let ms = Self.interval(track,i-1,i) { value("track_sample_delta",InspectorReportSheet.interval(ms)) }
            note("track_gap_note_cut")
        case .speedBreak:
            link("track_incoming",i-1,i,before[i])
            note("track_speed_note_cut")
        case .spike:
            link("track_incoming",i-1,i,before[i])
            link("track_outgoing",i,i+1,before[i+1])
            link("track_shortcut",i-1,i+1,after[i+1])
            note("track_spike_note")
        case .accuracyUnknown,.poorAccuracy: note("track_skip_note")
        case .kept:
            if let a = from[i] {
                link(a == i-1 ? "track_incoming" : "track_shortcut",a,i,after[i])
                note(a == i-1 ? "track_kept_note" : "track_joined_note")
            } else { note(before[i] == nil ? "track_kept_note" : "track_resume_note") }
        }
        if unchecked(i) { note("track_unchecked_note") }
        for rule in Rule.allCases where !rules[rule].isEmpty { value(rule.key,rules[rule]+" "+rule.unit) }
        rows.append(.init(.trace,t("track_inspect_reports")))
        rows.append(.init(.heading,t("track_totals")+"    ·    "+t("track_before")+" → "+t("track_after")))
        value("track_pair_total",Format.distance(originalMeters)+" → "+(meters.map(Format.distance) ?? "—"))
        value("track_elapsed",InspectorReportSheet.interval(originalDuration)+" → "+(durationMs.map(InspectorReportSheet.interval) ?? "—"))
        value("track_retained","\(track.measured) → \(retained)")
        value("track_segments","\(track.sections) → \(sections)")
        value("track_singles","0 → \(singles)")
        if track.receiptTimeline { note("track_receipt_duration") }
        if rules.usesClock && timedEdges < track.profile.all.pairs.count {
            rows.append(.init(.note,String(format:t("track_timed_edges"),timedEdges,track.profile.all.pairs.count)))
        }
        note("track_plot_note")
        note("track_process_guide")
        return rows
    }
}
