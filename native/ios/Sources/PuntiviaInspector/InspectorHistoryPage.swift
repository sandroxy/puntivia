import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorHistoryPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var history: InspectorHistoryQuery
    @State private var panel = ObservationPanel.overview
    @State private var filters = false
    @State private var management = false
    @State private var pendingClear = false
    @State private var confirmsClear = false
    private var t: InspectorText { screen.t }
    private var text: InspectorHistoryText { .init(t: t) }
    var body: some View {
        ScrollViewReader { proxy in
            reading.onChange(of: history.readingRevision) { _ in proxy.scrollTo(InspectorReadingAnchor.top, anchor: .top) }
        }
    }
    private var reading: some View {
        InspectorReadingView(screen: screen) {
            if !screen.owner.runtime.hasConsent {
                UI.row(t("history_consent")).toolPanel()
                Button {
                    screen.owner.accessAction()
                } label: {
                    UI.action(t("grant"))
                }
            } else {
                content
            }
        } action: {
            HStack(spacing:6) {
                if screen.page == .history && screen.owner.runtime.hasConsent {
                    Button { screen.open(.recordingLibrary) } label: {
                        HStack(spacing:5) {
                            Text(t("library_short")).font(UI.font(14,.semibold))
                            Image(systemName:"chevron.right").font(.system(size:11,weight:.semibold))
                        }.padding(.horizontal,12).frame(minHeight:48)
                            .modifier(InspectorButtonSurface(elevation:.navigation))
                    }.accessibilityIdentifier("puntivia.recordingLibrary")
                        .accessibilityLabel(t("recording_library"))
                }
                InspectorNavigationActions(t:t,secondary:actions)
            }
        }
        .onAppear { history.resume() }.onDisappear { history.suspend() }
        .sheet(isPresented: $filters) { InspectorHistoryFilters(t: t, history: history, close: { filters = false }) }
        .sheet(isPresented: $management, onDismiss: {
            if pendingClear { pendingClear = false; confirmsClear = true }
        }) {
            InspectorSheet(t: t, title: t("history_manage"), close: { management = false }) {
                Text(t(history.persistent ? "history_storage_note" : "history_storage_memory"))
                    .font(UI.font(14)).foregroundColor(UI.color(.pvSub)).padding(.vertical, 12)
                Button {
                    pendingClear = true
                    management = false
                } label: {
                    UI.command(t("history_clear"), icon: "trash", destructive: true)
                }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyClear")
            }
        }.alert(t("history_clear"), isPresented: $confirmsClear) {
            Button(t("history_clear"), role: .destructive) { history.clear() }
            Button(t("cancel"), role: .cancel) {}
        } message: {
            Text(t("history_clear_confirm"))
        }
    }
    private var actions: [InspectorPageAction] {
        guard history.task == nil && history.request == nil else { return [] }
        var items = [InspectorPageAction]()
        if history.requests {
            items.append(
                .init(
                    id: "historyEvents", title: t("history_events"), icon: "list.bullet",
                    perform: { screen.open(.historyEvents) }))
        } else {
            items.append(
                .init(
                    id: "historyDiagnostics", title: t("history_diagnostics"), icon: "waveform.path.ecg",
                    perform: { screen.open(.historyDiagnostics) }))
        }
        items.append(
            .init(id: "historyManage", title: t("history_manage"), icon: "gearshape", perform: { management = true }))
        return items
    }
    private var selection: String {
        if history.page.selectionExpired { return t("overview_range_expired") }
        return history.page.distribution?.selectionLabel(t) ?? ""
    }
    private var updateStatus: String {
        if history.loading { return t("history_loading") }
        if history.snapshotExpired { return t("overview_expired") }
        if history.newer > 0 { return String(format: t("history_new_count"), history.newer) }
        return t(history.changed ? "history_updates" : "history_snapshot_hint")
    }
    @ViewBuilder private var content: some View {
        if screen.page == .history, let graph = history.page.distribution, graph.total > 0 {
            InspectorObservationChart(history: history, data: graph, copy: t, requested: $panel)
        }
        if let title = history.taskTitle { Text(title).font(UI.font(14, .medium)).padding(.bottom, 12) }
        HStack(spacing: 8) {
            VStack(alignment: .leading, spacing: 3) {
                if let reading = history.page.reading, let latest = reading.latest {
                    Button { screen.openHistory(latest) } label: {
                        VStack(alignment:.leading,spacing:3) {
                            HStack(spacing:5) {
                                Text(t(reading.narrowed ? "reading_latest_hit" : "reading_latest")).font(UI.font(13,.medium))
                                Text(text.readingTime(latest.receivedAtMs,precise:false)).font(UI.numericSerif(17))
                                    .monospacedDigit().lineLimit(1).minimumScaleFactor(0.75)
                                Image(systemName:"chevron.right").font(.system(size:10,weight:.medium))
                            }.foregroundColor(UI.color(.pvAccent))
                            Text(updateStatus).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                                .fixedSize(horizontal:false,vertical:true)
                        }.multilineTextAlignment(.leading).frame(maxWidth:.infinity,minHeight:48,alignment:.leading)
                         .contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyLatest")
                        .accessibilityValue(text.date(latest.receivedAtMs,precise:true))
                } else {
                    Text(history.scope.ceiling == nil ? t("history_loading")
                         : history.home ? t("logbook_title") : String(format: t("history_showing_count"), history.filteredCount))
                        .font(UI.font(15,.medium)).monospacedDigit()
                    if history.scope.ceiling != nil {
                        Text(updateStatus).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                            .fixedSize(horizontal:false,vertical:true)
                    }
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityElement(children:.contain)
                .accessibilityIdentifier("puntivia.historyCount").accessibilityValue(String(history.filteredCount))
            Button { filters = true } label: {
                HStack(spacing: 6) {
                    Image(systemName: "line.3.horizontal.decrease").font(.system(size: 16, weight: .medium))
                    Text(t(history.requests ? "history_range" : "history_filter_action"))
                }.font(UI.font(14, .medium)).padding(.horizontal, 12).frame(minHeight: 48)
                    .modifier(InspectorButtonSurface(elevation: .navigation))
            }.buttonStyle(InspectorPressStyle())
                .accessibilityIdentifier("puntivia.historyFilter").accessibilityValue(history.category ?? "all")
            Button { history.refresh() } label: {
                Image(systemName: "arrow.clockwise").font(.system(size: 17, weight: .medium))
                    .frame(width: 48, height: 48)
                    .modifier(InspectorButtonSurface(radius: 24, elevation: .navigation))
            }.buttonStyle(InspectorPressStyle())
                .disabled(history.loading).accessibilityLabel(t("history_refresh"))
                .accessibilityIdentifier("puntivia.historyRefresh")
        }
        let summary = [HistoryCondition.summary(history.scope, t), selection]
            .filter { !$0.isEmpty }.joined(separator:"  ·  ")
        if !summary.isEmpty {
            Text(summary).font(UI.font(13, .medium)).padding(.top, 12)
                .accessibilityIdentifier("puntivia.historySummary")
        }
        if history.home { InspectorHistoryUnits(t:t,history:history) }
        Color.clear.frame(height: 16)
        if let error = history.error {
            VStack(alignment: .leading, spacing: 6) {
                Text(t("history_storage_failed")).foregroundColor(UI.color(.pvBad))
                Text(error).font(UI.font(12)).textSelection(.enabled)
            }.padding(.bottom, 12)
        }
        let directory = history.byRequest ? history.page.reading : nil
        let rows = directory?.rows ?? history.page.records
        if let directory, rows.count < min(50,directory.total-directory.offset) {
            Text(t("reading_no_link")).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvSub))
        } else if rows.isEmpty && !history.loading && history.error == nil {
            let empty = history.home && summary.isEmpty ? "history_empty" : "history_filtered_empty"
            let reason = directory != nil && history.filteredCount > 0 ? "reading_none" :
                history.home && !history.byRequest && (history.page.reading?.total ?? 0) > 0 ? "reading_replies_empty" : empty
            UI.row(t(reason)).toolPanel()
        }
        LazyVStack(spacing: 0) {
            ForEach(Array(rows.enumerated()), id: \.element.id) { index, record in
                let previous = index > 0 ? rows[index - 1] : nil
                let next = index + 1 < rows.count ? rows[index + 1] : nil
                let first = previous.map { text.date($0.receivedAtMs) != text.date(record.receivedAtMs) } ?? true
                let last = next.map { text.date($0.receivedAtMs) != text.date(record.receivedAtMs) } ?? true
                if first {
                    HStack(spacing: 14) {
                        Text(text.date(record.receivedAtMs)).font(UI.numericSerif(21)).monospacedDigit()
                            .fixedSize().layoutPriority(1)
                        UI.separator(inset: 0)
                    }.padding(.top, index == 0 ? 0 : 18).padding(.bottom, 8)
                }
                Button { screen.openHistory(record) } label: {
                    let second = record.receivedAtMs / 1000
                    let sameSecond = previous.map { $0.receivedAtMs / 1000 == second } == true
                        || next.map { $0.receivedAtMs / 1000 == second } == true
                    if let card = directory?.cards[record.id] {
                        InspectorRequestEntry(t:t,card:card,
                                              matched:directory?.narrowed == true ? directory?.matches[record.id] ?? 0 : nil,
                                              sameSecond:sameSecond,last:last)
                    } else {
                        InspectorLogEntry(t: t, record: record, first: first, last: last, sameSecond: sameSecond)
                    }
                }.buttonStyle(InspectorRowStyle())
                    .accessibilityIdentifier((directory == nil ? "puntivia.historyRecord." : "puntivia.historyRequest.") + record.id)
            }
        }
        if !rows.isEmpty {
            InspectorPagination(
                t: t, page: history.listOffset / 50, pages: history.pageCount, loading: history.loading, jump: history.jump
            ).padding(.top, 14)
        }
    }
}

private enum HistoryCondition: Int, CaseIterable {
    case range, category, source, reason

    var title: String {
        switch self {
        case .range: return "history_range"
        case .category: return "history_filter"
        case .source: return "history_source_filter"
        case .reason: return "history_reason_filter"
        }
    }

    var labels: [String] {
        switch self {
        case .range: return ["history_range_all", "history_range_hour", "history_range_day", "history_range_today", "history_range_week"]
        case .category: return ["history_all", "history_accepted", "history_discarded", "history_error"]
        case .source: return ["history_any", "system_source", "unknown"]
        case .reason: return ["history_any", "history_invalid_coordinate", "history_cached", "history_duplicate", "history_out_of_order"]
        }
    }

    private static let categories: [String?] = [nil, "accepted", "discarded", "error"]
    private static let sources: [String?] = [nil, "system", "unknown"]
    private static let reasons: [String?] = [nil, "coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder"]

    func index(_ scope: InspectorHistoryFilter) -> Int {
        switch self {
        case .range: return scope.range?.rawValue ?? 0
        case .category: return Self.categories.firstIndex(of: scope.category) ?? 0
        case .source: return Self.sources.firstIndex(of: scope.source) ?? 0
        case .reason: return Self.reasons.firstIndex(of: scope.outcome) ?? 0
        }
    }

    func select(_ index: Int, in draft: inout InspectorHistoryFilter) {
        switch self {
        case .range:
            if self.index(draft) != index { draft.focus = nil }
            draft.range = InspectorHistoryFilter.Range.allCases[index]
            draft.from = nil
            draft.until = nil
        case .category:
            draft.category = Self.categories[index]
            if draft.category != "discarded" { draft.outcome = nil }
        case .source:
            if draft.source != Self.sources[index] { draft.focus = nil }
            draft.source = Self.sources[index]
        case .reason:
            draft.outcome = Self.reasons[index]
            if draft.outcome != nil { draft.category = "discarded" }
        }
    }

    var ids: [String] {
        if self == .category { return Self.categories.map { "historyFilter." + ($0 ?? "all") } }
        return labels.indices.map { "historyChoice.\(rawValue).\($0)" }
    }

    @MainActor static func summary(_ scope: InspectorHistoryFilter, _ t: InspectorText) -> String {
        allCases.compactMap { item -> String? in
            let selected = item.index(scope)
            return selected == 0 ? nil : t(item.labels[selected])
        }.joined(separator: "  ·  ")
    }
}

@MainActor private struct InspectorHistoryFilters: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    @ObservedObject var history: InspectorHistoryQuery
    let close: () -> Void
    @State private var draft: InspectorHistoryFilter
    @State private var expanded: HistoryCondition?

    init(t: InspectorText, history: InspectorHistoryQuery, close: @escaping () -> Void) {
        self.t = t
        self.history = history
        self.close = close
        _draft = State(initialValue: history.scope)
    }

    var body: some View {
        InspectorSheet(t: t, title: t(history.requests ? "history_range" : "history_filters"), close: close, confirm: apply) {
            if history.requests {
                options(.range)
            } else {
                if draft.focus != nil || HistoryCondition.allCases.contains(where: { $0.index(draft) != 0 }) {
                    Button {
                        draft.focus = nil
                        for item in HistoryCondition.allCases { item.select(0, in: &draft) }
                        expanded = nil
                    } label: {
                        UI.command(t("history_reset_filter"), icon: "undo")
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyResetFilter")
                    UI.rule
                }
                if draft.focus != nil {
                    let selected = history.page.distribution?.selectionLabel(t) ?? t("overview_range_expired")
                    Button {
                        draft.focus = nil
                        expanded = nil
                    } label: {
                        HStack(spacing:12) {
                            UI.row(t("overview_selection"),value:selected)
                            Image(systemName:"xmark.circle.fill").font(.system(size:16)).foregroundColor(UI.color(.pvSub))
                        }.contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyClearSelection")
                        .accessibilityLabel(t("overview_remove") + " " + selected)
                    UI.rule
                }
                ForEach(HistoryCondition.allCases, id: \.self) { item in
                    if item != .range { UI.rule }
                    Button { expanded = expanded == item ? nil : item } label: {
                        UI.row(t(item.title), value: t(item.labels[item.index(draft)]), icon: expanded == item ? "up" : "down")
                    }.buttonStyle(InspectorRowStyle())
                        .accessibilityIdentifier(item == .category ? "puntivia.historyCategory" : "puntivia.historyFilter.\(item.rawValue)")
                    if expanded == item { options(item) }
                }
            }
        }
    }

    private func options(_ item: HistoryCondition) -> some View {
        InspectorChoiceOptions(names: item.labels.map(t.callAsFunction), ids: item.ids, index: item.index(draft)) {
            item.select($0, in: &draft)
            expanded = nil
        }
    }

    private func apply() {
        close()
        if let focus = draft.focus {
            history.focus(draft.category,reason:draft.outcome,selection:focus)
        } else {
            history.apply(draft)
        }
    }
}
