import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorHistoryPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var history: InspectorHistoryQuery
    @State private var panel = ObservationPanel.overview
    private enum FilterStart: Int, Identifiable {
        case conditions, interval
        var id: Int { rawValue }
    }
    @State private var filters: FilterStart?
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
        .sheet(item: $filters) { start in
            InspectorHistoryFilters(t:t,history:history,interval:start == .interval,close:{ filters = nil })
        }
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
    private func latestTitle(_ instant: Int64, narrowed: Bool) -> some View {
        let today = Calendar.current.isDateInToday(Date(timeIntervalSince1970:Double(instant)/1000))
        let title = Text(t(narrowed ? "reading_latest_hit" : "reading_latest")).font(UI.font(13,.medium))
        let value = today ? text.readingTime(instant,precise:false) : InspectorHistoryActivity.date(instant,"MM/dd HH:mm:ss")
        let clock = HStack(spacing:4) {
            Text(value).font(UI.numericSerif(17)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.75)
            Image(systemName:"chevron.right").font(.system(size:10,weight:.medium))
        }
        let stacked = VStack(alignment:.leading,spacing:2) { title; clock }
        return Group {
            if today {
                if #available(iOS 16, *) {
                    ViewThatFits(in:.horizontal) {
                        HStack(spacing:5) { title; clock }.fixedSize()
                        stacked
                    }
                } else { stacked }
            } else { stacked }
        }.foregroundColor(UI.color(.pvAccent))
    }
    @ViewBuilder private var content: some View {
        if screen.page == .history {
            InspectorHistoryPins(screen:screen,recording:screen.owner.recording)
        }
        if screen.page == .history, let graph = history.page.distribution, graph.total > 0 {
            InspectorObservationChart(history: history, data: graph, copy: t, requested: $panel)
        }
        if let title = history.taskTitle { Text(title).font(UI.font(14, .medium)).padding(.bottom, 12) }
        HStack(spacing: 8) {
            VStack(alignment: .leading, spacing: 3) {
                if let reading = history.page.reading, let latest = reading.latest {
                    Button { screen.openHistory(latest,link:history.link(to:latest)) } label: {
                        VStack(alignment:.leading,spacing:3) {
                            latestTitle(latest.receivedAtMs,narrowed:reading.narrowed)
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
            Button { filters = .conditions } label: {
                HStack(spacing: 6) {
                    Image(systemName: "line.3.horizontal.decrease").font(.system(size: 16, weight: .medium))
                    Text(t(history.home ? "history_time_filter" : history.requests ? "history_range" : "history_filter_action"))
                        .lineLimit(1).minimumScaleFactor(0.8)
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
        let missingSource = history.request != nil && history.scope.focus == .source("") ? t("request_no_source") : ""
        let task = history.task != nil && history.request != nil ? t("request_task_scope") : ""
        let summary = [HistoryCondition.summary(history.scope, t), selection, missingSource, task]
            .filter { !$0.isEmpty }.joined(separator:"  ·  ")
        if !summary.isEmpty {
            HStack(spacing:8) {
                Text(summary).font(UI.font(13,.medium)).fixedSize(horizontal:false,vertical:true)
                    .accessibilityIdentifier("puntivia.historySummary")
                if history.home, case .interval = history.scope.focus, !history.page.selectionExpired {
                    Spacer(minLength:0)
                    Button { filters = .interval } label: {
                        Text(t("history_adjust_time")).font(UI.font(13,.semibold))
                            .foregroundColor(UI.color(.pvAccent)).frame(minHeight:44).contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyAdjustTime")
                }
            }.padding(.top,8)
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
                Button { screen.openHistory(record,link:history.link(to:record)) } label: {
                    let second = record.receivedAtMs / 1000
                    let sameSecond = previous.map { $0.receivedAtMs / 1000 == second } == true
                        || next.map { $0.receivedAtMs / 1000 == second } == true
                    if let card = directory?.cards[record.id] {
                        InspectorRequestEntry(t:t,card:card,
                                              matched:directory?.narrowed == true ? directory?.matches[record.id] ?? 0 : nil,
                                              sameSecond:sameSecond,last:last,from:directory?.from,until:directory?.until)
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

enum HistoryCondition: Int, CaseIterable {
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
        case .range: return ["history_range_all", "history_range_hour", "history_range_day", "history_range_today", "history_range_week", "history_range_five", "history_range_thirty"]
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
            if draft.until != nil || self.index(draft) != index { draft.focus = nil }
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
            if item == .range, let a = scope.from, let b = scope.until, a < b {
                return InspectorHistoryActivity.Span(a,b).label
            }
            if item == .range, !scope.requests,
               let from = scope.from, let range = scope.range, let duration = range.duration, duration <= 3_600_000 {
                let times = InspectorHistoryActivity.date(from,"HH:mm:ss") + " – "
                    + InspectorHistoryActivity.date(from+duration,"HH:mm:ss")
                return t(item.labels[range.rawValue]) + "  ·  " + times
            }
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

    @State private var dates = false
    @State private var activity: InspectorHistoryActivity?
    @State private var error: String?
    @State private var revision = 0

    init(t: InspectorText, history: InspectorHistoryQuery, interval: Bool, close: @escaping () -> Void) {
        self.t = t
        self.history = history
        self.close = close
        var copy = history.scope
        if interval, case let .interval(from,until) = copy.focus {
            copy.from = max(from,copy.from ?? from)
            copy.until = min(until,copy.until ?? until)
            copy.focus = nil
            copy.range = nil
        }
        _draft = State(initialValue:copy)
        _dates = State(initialValue:interval || (history.home && copy.until != nil))
    }

    var body: some View {
        InspectorSheet(t: t, title: t(history.requests ? "history_range" : "history_filters"), close: close, confirm: apply, tallReading: dates) {
            if history.requests {
                options(.range)
            } else {
                if history.home { shortcuts }
                if dates {
                    if let activity {
                        InspectorHistoryDates(t:t,activity:activity,draft:$draft)
                    } else if let error {
                        Text(t("history_storage_failed")+" · "+error).foregroundColor(UI.color(.pvBad))
                    } else { Text(t("history_loading")).padding(.vertical,12) }
                }
                if draft.until != nil || draft.focus != nil || HistoryCondition.allCases.contains(where: { $0.index(draft) != 0 }) {
                    Button {
                        draft.focus = nil
                        dates = false
                        for item in HistoryCondition.allCases { item.select(0, in: &draft) }
                        expanded = nil
                    } label: {
                        UI.command(t("history_reset_filter"), icon: "undo")
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyResetFilter")
                    UI.rule
                }
                if draft.focus != nil {
                    let selected = history.request != nil && draft.focus == .source("")
                        ? t("request_no_source") : history.page.distribution?.selectionLabel(t) ?? t("overview_range_expired")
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
                    Button {
                        dates = false
                        expanded = expanded == item ? nil : item
                    } label: {
                        UI.row(t(item.title), value: label(item), icon: expanded == item ? "up" : "down")
                    }.buttonStyle(InspectorRowStyle())
                        .accessibilityIdentifier(item == .category ? "puntivia.historyCategory" : "puntivia.historyFilter.\(item.rawValue)")
                    if expanded == item { options(item) }
                }
            }
        }.onAppear { if dates { load() } }
    }

    private func label(_ item: HistoryCondition) -> String {
        if item == .range, let a = draft.from, let b = draft.until, a < b {
            return InspectorHistoryActivity.Span(a,b).label
        }
        return t(item.labels[item.index(draft)])
    }
    private func load() {
        revision += 1
        let token = revision
        error = nil
        activity = nil
        history.activity(draft) { result in
            guard token == revision else { return }
            switch result {
            case .success(let value): activity = value
            case .failure(let failure): error = (failure as? InspectorHistoryDatabase.Failure)?.message ?? failure.localizedDescription
            }
        }
    }
    private var shortcuts: some View {
        HStack(spacing:6) {
            quick("history_quick_five",.fiveMinutes)
            quick("history_quick_thirty",.halfHour)
            quick("history_range_today",.today)
            quick("history_dates",nil)
        }.padding(.vertical,8)
    }
    private func quick(_ key: String,_ range: InspectorHistoryFilter.Range?) -> some View {
        let on = range == nil ? draft.until != nil : draft.range == range
        return Button {
            expanded = nil
            if let range {
                dates = false
                draft.focus = nil
                HistoryCondition.range.select(range.rawValue,in:&draft)
            } else {
                dates.toggle()
                if dates { load() }
            }
        } label: {
            HStack(spacing:3) {
                Text(t(key)).font(UI.font(13,.semibold)).lineLimit(1).minimumScaleFactor(0.72)
                if range == nil {
                    Image(systemName:dates ? "chevron.up" : "chevron.down").font(.system(size:10,weight:.medium))
                }
            }.padding(.horizontal,3).frame(maxWidth:.infinity,minHeight:44)
                .modifier(InspectorButtonSurface(primary:on,radius:11,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle())
            .accessibilityAddTraits(on ? .isSelected : [])
            .accessibilityIdentifier("puntivia."+((range.map { "historyQuick."+String($0.rawValue) }) ?? "historyDates"))
    }

    private func options(_ item: HistoryCondition) -> some View {
        InspectorChoiceOptions(names: item.labels.map(t.callAsFunction), ids: item.ids, index: item == .range && draft.until != nil ? -1 : item.index(draft)) {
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
