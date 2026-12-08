import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorHistoryPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var history: InspectorHistory
    @State private var confirmsClear = false
    private var t: InspectorText { screen.t }
    private let categories: [String?] = [nil, "accepted", "discarded", "error"]
    var body: some View {
        InspectorReadingView(screen: screen) {
            if !screen.owner.runtime.hasConsent {
                UI.row(t("history_consent")).toolPanel()
                Button { screen.owner.accessAction() } label: { UI.action(t("grant")) }
            } else {
                content
            }
        } action: {
            InspectorNavigationActions(t: t, secondary: actions)
        }.alert(t("history_clear"), isPresented: $confirmsClear) {
            Button(t("history_clear"), role: .destructive) { history.clear() }
            Button(t("cancel"), role: .cancel) {}
        } message: { Text(t("history_clear_confirm")) }
    }
    private var actions: [InspectorPageAction] {
        var result = [InspectorPageAction(id: "historyDiagnostics", title: t("history_diagnostics"), icon: "waveform.path.ecg", perform: { screen.open(.historyDiagnostics) })]
        if history.task == nil {
            result.append(.init(id: "historyClear", title: t("history_clear"), icon: "trash", enabled: screen.owner.runtime.hasConsent && history.page.total > 0,
                destructive: true, perform: { confirmsClear = true }))
        }
        return result
    }
    @ViewBuilder private var content: some View {
        if let title = history.taskTitle {
            VStack(alignment: .leading, spacing: 6) {
                Text(title).font(UI.font(15, .semibold))
                Button { history.selectTask(nil) } label: { UI.action(t("background_all_records")) }
                    .accessibilityIdentifier("puntivia.historyClearTaskFilter")
            }.padding(.bottom, 14)
        }
        HStack(alignment: .firstTextBaseline) {
            Text(String(history.page.total)).font(UI.font(28, .semibold)).monospacedDigit()
            Text(t("history_count")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
        }.padding(.bottom, 6).accessibilityIdentifier("puntivia.historyCount")
            .accessibilityElement(children: .combine).accessibilityValue(String(history.page.total))
        Text(["accepted", "discarded", "error"].map { t("history_" + $0) + " " + String(history.page.counts[$0] ?? 0) }.joined(separator: " · "))
            .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 12)
        InspectorChoiceField(t: t, title: t("history_filter"), id: "historyFilter",
            names: [t("history_all"), t("history_accepted"), t("history_discarded"), t("history_error")],
            ids: ["historyFilter.all", "historyFilter.accepted", "historyFilter.discarded", "historyFilter.error"],
            index: categories.firstIndex(of: history.category) ?? 0) { history.filter(categories[$0]) }
        if let error = history.error {
            Text(t("history_storage_failed")).font(UI.font(14, .semibold)).foregroundColor(UI.color(.pvBad)).padding(.top, 12)
            DisclosureGroup(t("history_technical")) { Text(error).textSelection(.enabled) }.font(UI.font(12))
        }
        if history.loading { UI.row(t("history_loading")) }
        else if history.page.records.isEmpty { UI.row(t(history.category == nil ? "history_empty" : "history_filtered_empty")) }
        else {
            LazyVStack(spacing: 0) {
                ForEach(history.page.records) { record in
                    Button { screen.openHistory(record) } label: {
                        UI.row(t.historyOutcome(record.outcome), value: accuracy(record),
                            hint: clock(record.receivedAtMs), icon: "chevron")
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyRecord." + record.id)
                    if record.id != history.page.records.last?.id { UI.rule }
                }
            }.toolPanel().padding(.top, 12)
            HStack(spacing: 8) {
                Button { history.movePage(-1) } label: { UI.action(t("history_previous")) }
                    .disabled(history.offset == 0).opacity(history.offset == 0 ? 0.4 : 1).accessibilityIdentifier("puntivia.historyPrevious")
                Text("\(history.offset + 1)–\(history.offset + history.page.records.count) / \(history.filteredCount)")
                    .font(UI.font(12)).monospacedDigit().fixedSize()
                Button { history.movePage(1) } label: { UI.action(t("history_next")) }
                    .disabled(history.offset + 50 >= history.filteredCount).opacity(history.offset + 50 >= history.filteredCount ? 0.4 : 1).accessibilityIdentifier("puntivia.historyNext")
            }.padding(.top, 12)
        }
        Text(t(history.persistent ? "history_retention" : "history_memory"))
            .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top, 16)
    }
    private func accuracy(_ record: InspectorHistoryRecord) -> String {
        record.fields["accuracyMeters"].flatMap(Double.init).map { String(format: "±%.1f m", $0) } ?? "—"
    }
    private func clock(_ ms: Int64) -> String {
        Date(timeIntervalSince1970: Double(ms) / 1000)
            .formatted(Date.FormatStyle(date: .numeric, time: .standard).locale(t.locale))
    }
}

@MainActor struct InspectorHistoryDetail: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let record: InspectorHistoryRecord
    @State private var mapProblem: LocationProblem?
    private var t: InspectorText { screen.t }
    private var point: String? {
        guard let lat = record.fields["latitude"], let lon = record.fields["longitude"], record.fields["coordinateSystem"] != nil else { return nil }
        return lon + "," + lat
    }
    private var displayPoint: String? {
        guard let lat = record.fields["latitude"].flatMap(Double.init), let lon = record.fields["longitude"].flatMap(Double.init) else { return nil }
        return String(format: "%.8f,%.8f", locale: Locale(identifier: "en_US_POSIX"), lon, lat)
            + " · " + InspectorCoordinateText.systemName(record.fields["coordinateSystem"] ?? "")
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if !screen.owner.runtime.hasConsent { UI.row(t("history_consent")) }
            else {
                Text(t.historyOutcome(record.outcome)).font(UI.font(23, .semibold)).padding(.bottom, 12).accessibilityIdentifier("puntivia.historyDetail")
                if let mapProblem {
                    Text(t("history_map_unavailable")).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.bottom, 10)
                    UI.receipt(t.problem(mapProblem))
                        .accessibilityIdentifier("puntivia.historyMapError").padding(.bottom, 10)
                }
                UI.section(t("history_position"))
                VStack(spacing: 0) {
                    UI.row(displayPoint ?? t("history_no_coordinate")).accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.historyPosition")
                    if (try? record.coordinate()) != nil {
                        UI.rule
                        Button {
                            do { try screen.owner.mapScreen.showHistory(record); mapProblem = nil }
                            catch let error as LocationProblem { mapProblem = error }
                            catch { mapProblem = LocationProblem("historyDisplayFailed", stage: "history") }
                        } label: { UI.command(t("show_on_map"), icon: "map") }
                            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyShowMap")
                    }
                    if let point {
                        UI.rule
                        Button { UIPasteboard.general.string = point; screen.notification.show(t("copied"), kind: .success) } label: { UI.command(t("history_copy"), icon: "copy") }
                            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyCopy")
                    }
                    UI.rule
                    UI.row(t("history_accuracy"), value: record.fields["accuracyMeters"].flatMap(Double.init)
                        .map { String(format: "%.1f m", locale: t.locale, $0) } ?? t("field_absent"))
                    UI.rule
                    UI.row(t("history_permission"), value: permission)
                }.toolPanel()
                UI.section(t("history_times"))
                VStack(spacing: 0) {
                    UI.row(t("history_sampled"), value: time(record.fields["sampledAtMs"].flatMap(Int64.init)))
                    UI.rule
                    UI.row(t("history_received"), value: time(record.receivedAtMs))
                }.toolPanel()
                UI.section(t("history_actual"))
                UI.row(t("configuration_scope"), value: t(record.fields["profile"] == "single" ? "profile_once" : record.fields["profile"] == "watch" ? "profile_watch" : "field_absent"),
                       hint: record.fields["configurationSystem"].map(InspectorCoordinateText.systemName)).toolPanel()
                disclosure("history_actual", record.actual, options: true)
                disclosure("history_arguments", record.arguments, options: true)
                disclosure("history_technical", record.fields.merging(["outcome": record.outcome, "recordID": record.id]) { _, value in value }, options: false)
            }
        }
    }
    private var permission: String {
        switch record.fields["permission"]?.lowercased() {
        case "precise": return t("precise")
        case "approximate", "reduced": return t("approx")
        case "denied": return t("denied")
        default: return t("field_absent")
        }
    }
    private func time(_ ms: Int64?) -> String {
        guard let ms else { return t("field_absent") }
        let format = DateFormatter(); format.locale = t.locale; format.dateFormat = "yyyy-MM-dd HH:mm:ss.SSS"
        return format.string(from: Date(timeIntervalSince1970: Double(ms) / 1000))
    }
    private func disclosure(_ key: String, _ fields: [String: String], options: Bool) -> some View {
        DisclosureGroup(t(key)) {
            if fields.isEmpty { UI.row(t("field_absent")) }
            ForEach(fields.keys.sorted(), id: \.self) { name in
                let option = options ? BaiduLocationSettings.Option(rawValue: name) : nil
                let title = option.map { t.usesChineseLabels ? $0.metadata.chinese : $0.metadata.english } ?? name
                let raw = fields[name] ?? "—"
                UI.row(title, value: !options && ["coordinateSystem", "configurationSystem"].contains(name)
                    ? InspectorCoordinateText.systemName(raw) : raw)
            }
        }.font(UI.font(14, .semibold)).padding(13).toolPanel().padding(.top, 10)
    }
}
