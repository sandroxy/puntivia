import SwiftUI

@MainActor struct InspectorBackgroundPage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorBackgroundTask
    private var t: InspectorText { screen.t }
    @State private var archive = [String: InspectorBackgroundSnapshot]()
    @State private var read: UUID?
    @State private var failure: String?

    private var archiveKey: [String] {
        state.runs.dropFirst().map { $0.id + ":" + String($0.total) }
    }

    private func loadArchive() {
        let token = UUID()
        read = token
        failure = nil
        guard state.runs.count > 1, screen.owner.runtime.hasConsent else { archive = [:]; return }
        screen.owner.history.backgroundSnapshots(Array(state.runs.dropFirst())) { [weak screen] result in
            guard token == read, let screen, screen.owner.runtime.hasConsent else { return }
            switch result {
            case .success(let values): archive = values
            case .failure(let error):
                archive = [:]
                failure = t("history_storage_failed") + " · " + InspectorHistory.describe(error)
            }
        }
    }
    var body: some View {
        if screen.owner.runtime.hasConsent {
            content.onAppear { loadArchive() }
                .onChange(of: archiveKey) { _ in loadArchive() }
                .onDisappear { read = nil }
        }
        else {
            VStack(alignment: .leading, spacing: 12) {
                UI.row(t("history_consent")).toolPanel()
                Button { screen.owner.accessAction() } label: { UI.action(t("grant")) }
            }
        }
    }
    private var content: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let run = state.runs.first {
                latest(run)
                HStack(spacing: 10) {
                    UI.section(t("background_current"))
                    Button { screen.openBackgroundDetail(run) } label: { UI.action(t("background_detail"), icon:"pulse") }
                        .fixedSize(horizontal: true, vertical: false)
                        .buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.backgroundDetail")
                        .padding(.top, 16)
                }
                VStack(spacing: 0) {
                    UI.row(t("background_started"), value: clock(run.started)); UI.rule
                    UI.row(t("background_received_count"), value: String(run.total)).accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.backgroundCount").accessibilityValue(String(run.total)); UI.rule
                    UI.row(t("background_background_count"), value: String(run.background)).accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.backgroundReceived").accessibilityValue(String(run.background))
                    if let end = run.ended { UI.rule; UI.row(t("background_ended"), value: clock(end)) }
                    UI.rule
                    Button { screen.openBackgroundHistory(run) } label: { UI.row(t("background_records"), icon: "chevron") }
                        .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.backgroundRecords")
                }.toolPanel()
                if let problem = run.problem { Text(problem).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.top, 10) }
            } else {
                VStack(alignment: .leading, spacing: 16) {
                    Text(t("background_idle")).font(UI.font(15,.semibold)).accessibilityIdentifier("puntivia.backgroundState")
                    InspectorBackgroundStrip(t:t,timeline:nil,visibility:nil,stopped:nil)
                }.inspectorReadingFace()
            }
            Text(t("background_observation_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 12)
            if state.runs.count > 1 {
                UI.section(t("background_previous"))
                LazyVStack(spacing: 0) {
                    ForEach(Array(state.runs.dropFirst())) { run in
                        VStack(spacing: 0) {
                            Button { screen.openBackgroundHistory(run) } label: {
                                HStack(spacing: 12) {
                                    VStack(alignment: .leading, spacing: 3) {
                                        Text(clock(run.started)).font(UI.font(15, .medium))
                                        Text(status(run)).font(UI.font(12, .medium)).monospacedDigit().foregroundColor(.accentColor)
                                        Text(counts(run)).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                                    }
                                    Spacer(minLength: 0)
                                    UI.icon("chevron", 12).foregroundColor(UI.color(.pvSub))
                                }.padding(.top, 14).padding(.bottom, 3).contentShape(Rectangle())
                            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.backgroundRun." + run.id)
                            Button { screen.openBackgroundDetail(run) } label: {
                                HStack(spacing: 12) {
                                    VStack(alignment: .leading, spacing: 0) {
                                        if let data = archive[run.id] { thumbnail(data) }
                                    }.frame(maxWidth: .infinity, alignment: .leading)
                                    UI.icon("pulse", 19).frame(width: 48, height: 48)
                                        .modifier(InspectorButtonSurface(elevation: .embedded))
                                }.contentShape(Rectangle())
                            }.accessibilityLabel(t("background_detail") + " · " + clock(run.started))
                                .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.backgroundPast." + run.id)
                                .padding(.bottom, 12)
                        }
                        if run.id != state.runs.last?.id { UI.rule }
                    }
                }.toolPanel()
                if let failure { Text(failure).font(UI.font(12)).foregroundColor(UI.color(.pvBad)).padding(.top, 12) }
            }
            if let error = state.storageError { Text(t("history_storage_failed") + " · " + error).font(UI.font(12)).foregroundColor(UI.color(.pvBad)).padding(.top, 12) }
        }
    }
    @ViewBuilder private func thumbnail(_ data: InspectorBackgroundSnapshot) -> some View {
        Group {
            if data.rows.isEmpty {
                Text(t(data.complete ? "background_no_receipts" : "background_no_retained"))
            } else if !data.ordered || data.entire.duration <= 0 {
                Text(t("background_unavailable"))
            } else {
                InspectorBackgroundDistribution.Miniature(data: data, selection: nil, trace: false)
                if !data.complete { Text(t("background_partial_short")) }
                else if data.periods.isEmpty { Text(t("background_no_phase")) }
            }
        }.font(UI.font(12)).foregroundColor(UI.color(.pvSub)).fixedSize(horizontal: false, vertical: true)
    }

    private func latest(_ run: InspectorBackgroundTask.Run) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text(t(run.state)).font(UI.font(15, .semibold)).accessibilityIdentifier("puntivia.backgroundState")
            if let ms = run.lastReceived {
                let date = Date(timeIntervalSince1970: ms / 1000)
                VStack(alignment: .leading, spacing: 3) {
                    Text(t("background_last_received") + " · " + date.formatted(Date.FormatStyle(date: .numeric, time: .omitted).locale(t.locale)))
                        .font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    let stamp = InspectorHistoryText(t:t).readingTime(Int64(ms),precise:true)
                    (Text(String(stamp.dropLast(4))).font(UI.numericSerif(34))
                        + Text(String(stamp.suffix(4))).font(UI.numericSerif(21)).foregroundColor(UI.color(.pvSub)))
                        .monospacedDigit().lineLimit(1).minimumScaleFactor(0.5)
                }.accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.backgroundLastReceived")
            } else {
                Text(t(run.state == "background_process_ended" ? "background_no_saved_receipt" : "background_no_observation")).font(UI.font(15))
            }
            if state.active || run.state == "background_process_ended" {
                Text(t(state.active ? "background_lifetime" : "background_saved_totals"))
                    .font(UI.font(13)).foregroundColor(UI.color(.pvSub))
            }
            if let timeline = state.timeline, let visibility = run.visibility {
                InspectorBackgroundStrip(t:t,timeline:timeline,visibility:visibility,stopped:run.ended)
                    .padding(.top,6).padding(.bottom,3)
            }
            UI.rule
            HStack(alignment: .top, spacing: 10) {
                metric("history_accepted", run.accepted)
                metric("history_discarded", run.discarded)
                metric("history_error", run.errors)
            }
        }.frame(maxWidth: .infinity, alignment: .leading).inspectorReadingFace()
    }
    private func metric(_ label: String, _ value: Int) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(String(value)).font(UI.numericSerif(21)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.6)
            HStack(spacing: 4) {
                if state.timeline != nil { InspectorBackgroundStrip.Key(label: label) }
                Text(t(label)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).fixedSize(horizontal: false, vertical: true)
            }
        }.frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
            .accessibilityIdentifier("puntivia.background." + label).accessibilityLabel(t(label)).accessibilityValue(String(value))
    }
    private func clock(_ ms: Double) -> String {
        Date(timeIntervalSince1970: ms / 1000).formatted(Date.FormatStyle(date: .numeric, time: .standard).locale(t.locale))
    }
    private func status(_ run: InspectorBackgroundTask.Run) -> String {
        guard let end = run.ended, end >= run.started else { return t(run.state) }
        let span = Int64(end) - Int64(run.started)
        return t(run.state) + "  ·  " + InspectorTrackRuler.elapsed(span, duration: span)
    }
    private func counts(_ run: InspectorBackgroundTask.Run) -> String {
        t("history_accepted") + " \(run.accepted) · " + t("history_discarded") + " \(run.discarded) · " + t("history_error") + " \(run.errors)"
    }
}

@MainActor struct InspectorBackgroundActions: View {
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorBackgroundTask
    var body: some View {
        if screen.owner.runtime.hasConsent {
            InspectorNavigationActions(t: screen.t, primary: .init(id: "backgroundService", title: screen.t(state.active ? "stop_background" : "open_background"),
                destructive: state.active,
                perform: { if state.active { state.stop() } else { state.start() } }))
        }
    }
}
