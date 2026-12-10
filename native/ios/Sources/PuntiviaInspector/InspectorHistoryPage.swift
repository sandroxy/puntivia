import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorHistoryPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var history: InspectorHistoryQuery
    @State private var filters = false
    @State private var management = false
    @State private var confirmsClear = false
    private var t: InspectorText { screen.t }
    private var text: InspectorHistoryText { .init(t: t) }
    var body: some View {
        ScrollViewReader { proxy in
            reading.onChange(of: history.readingRevision) { _ in proxy.scrollTo("historyTop", anchor: .top) }
        }
    }
    private var reading: some View {
        InspectorReadingView(screen: screen) {
            Color.clear.frame(height: 0).id("historyTop")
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
            InspectorNavigationActions(t: t, secondary: actions)
        }
        .onAppear { history.resume() }.onDisappear { history.suspend() }
        .sheet(isPresented: $filters) { InspectorHistoryFilters(t: t, history: history, close: { filters = false }) }
        .sheet(isPresented: $management) {
            InspectorSheet(t: t, title: t("history_manage"), close: { management = false }) {
                Text(t(history.persistent ? "history_storage_note" : "history_storage_memory"))
                    .font(UI.font(14)).foregroundColor(UI.color(.pvSub)).padding(.vertical, 12)
                Button {
                    management = false
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) { confirmsClear = true }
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
    @ViewBuilder private var content: some View {
        if let title = history.taskTitle { Text(title).font(UI.font(14, .medium)).padding(.bottom, 12) }
        HStack(spacing: 12) {
            Text(
                history.scope.ceiling == nil
                    ? t("history_loading") : String(format: t("history_showing_count"), history.filteredCount)
            ).font(UI.font(14, .medium)).monospacedDigit()
                .accessibilityIdentifier("puntivia.historyCount").accessibilityValue(String(history.filteredCount))
            Spacer()
            Button {
                filters = true
            } label: {
                HStack(spacing: 6) {
                    Text(
                        t("history_filters") + (history.scope.activeCount > 0 ? " (\(history.scope.activeCount))" : "")
                    ).monospacedDigit()
                    Image(systemName: "line.3.horizontal.decrease")
                }.font(UI.font(14, .medium)).frame(minHeight: 44)
            }
            .accessibilityIdentifier("puntivia.historyFilter").accessibilityValue(history.category ?? "all")
        }
        HStack(spacing: 8) {
            if history.loading { ProgressView().scaleEffect(0.8) }
            Text(
                history.loading
                    ? t("history_loading")
                    : history.newer > 0
                        ? String(format: t("history_new_count"), history.newer)
                        : history.changed ? t("history_updates") : t("history_snapshot_hint")
            )
            .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).lineLimit(2)
            Spacer(minLength: 0)
            Button {
                history.refresh()
            } label: {
                Image(systemName: "arrow.clockwise").font(.system(size: 15, weight: .medium)).frame(
                    width: 44, height: 44)
            }
            .disabled(history.loading).accessibilityLabel(t("history_refresh")).accessibilityIdentifier(
                "puntivia.historyRefresh")
        }.frame(height: 52).padding(.bottom, 8)
        if let error = history.error {
            VStack(alignment: .leading, spacing: 6) {
                Text(t("history_storage_failed")).foregroundColor(UI.color(.pvBad))
                Text(error).font(UI.font(12)).textSelection(.enabled)
            }.padding(.bottom, 12)
        }
        if history.page.records.isEmpty && !history.loading && history.error == nil {
            UI.row(t("history_filtered_empty")).toolPanel()
        }
        LazyVStack(spacing: 0) {
            ForEach(Array(history.page.records.enumerated()), id: \.element.id) { index, record in
                let previous = index > 0 ? history.page.records[index - 1] : nil
                let next = index + 1 < history.page.records.count ? history.page.records[index + 1] : nil
                let first = previous.map { text.date($0.receivedAtMs) != text.date(record.receivedAtMs) } ?? true
                let last = next.map { text.date($0.receivedAtMs) != text.date(record.receivedAtMs) } ?? true
                if first {
                    Text(text.date(record.receivedAtMs)).font(UI.font(12, .medium)).foregroundColor(UI.color(.pvSub))
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.top, index == 0 ? 0 : 18).padding(
                            .bottom, 8)
                }
                Button {
                    screen.openHistory(record)
                } label: {
                    HStack(alignment: .center, spacing: 12) {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack(spacing: 8) {
                                Text(text.title(record)).font(UI.font(16, .semibold)).monospacedDigit()
                                Text(text.status(record)).font(UI.font(12, .medium)).foregroundColor(
                                    UI.color(record.category == "error" || record.outcome == "failed" ? .pvBad : .pvSub)
                                )
                            }
                            Text(text.subtitle(record)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).lineLimit(2)
                                .multilineTextAlignment(.leading)
                        }.frame(maxWidth: .infinity, alignment: .leading)
                        if !record.isRequest, let accuracy = text.accuracy(record) {
                            Text(accuracy).font(UI.font(13, .medium)).monospacedDigit()
                        }
                        Image(systemName: "chevron.right").font(.system(size: 12, weight: .medium)).foregroundColor(
                            UI.color(.pvSub))
                    }.padding(.horizontal, 14).padding(.vertical, 14).frame(minHeight: 76).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).background(UI.color(.pvSurface))
                    .clipShape(HistoryRowCorners(first: first, last: last)).accessibilityIdentifier(
                        "puntivia.historyRecord." + record.id)
                if !last { UI.rule.background(UI.color(.pvSurface)) }
            }
        }
        if !history.page.records.isEmpty {
            InspectorPagination(
                t: t, page: history.offset / 50, pages: history.pageCount, loading: history.loading, jump: history.jump
            ).padding(.top, 14)
        }
    }
}

private struct HistoryRowCorners: Shape {
    let first: Bool, last: Bool
    func path(in rect: CGRect) -> Path {
        var corners: UIRectCorner = []
        if first { corners.formUnion([.topLeft, .topRight]) }
        if last { corners.formUnion([.bottomLeft, .bottomRight]) }
        return Path(
            UIBezierPath(roundedRect: rect, byRoundingCorners: corners, cornerRadii: CGSize(width: 15, height: 15))
                .cgPath)
    }
}

@MainActor private struct InspectorHistoryFilters: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    @ObservedObject var history: InspectorHistoryQuery
    let close: () -> Void
    @State private var range = 0
    @State private var category = 0
    @State private var source = 0
    @State private var reason = 0
    private let ranges = [
        "history_range_all", "history_range_hour", "history_range_day", "history_range_today", "history_range_week",
    ]
    private let categories = ["history_all", "history_accepted", "history_discarded", "history_error"]
    private let sources = ["history_any", "system_source", "unknown"]
    private let sourceValues: [String?] = [nil, "system", "unknown"]
    private let reasons = [
        "history_any", "history_invalid_coordinate", "history_cached", "history_duplicate", "history_out_of_order",
    ]
    private let reasonValues: [String?] = [
        nil, "coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder",
    ]
    var body: some View {
        InspectorSheet(t: t, title: t("history_filters"), close: close, confirm: apply) {
            choice("history_range", ranges, index: range) { range = $0 }
            if !history.requests {
                UI.rule
                choice("history_filter", categories, index: category) { category = $0 }
                UI.rule
                choice("history_source_filter", sources, index: source) { source = $0 }
                UI.rule
                choice("history_reason_filter", reasons, index: reason) { reason = $0 }
            }
            Button {
                range = 0
                category = 0
                source = 0
                reason = 0
            } label: {
                UI.command(t("history_reset_filter"), icon: "undo")
            }.buttonStyle(InspectorRowStyle()).padding(.top, 16)
        }.onAppear {
            category = [nil, "accepted", "discarded", "error"].firstIndex(of: history.category) ?? 0
            source = sourceValues.firstIndex(of: history.scope.source) ?? 0
            reason = reasonValues.firstIndex(of: history.scope.outcome) ?? 0
            if let from = history.scope.from {
                let age = Int64(Date().timeIntervalSince1970 * 1000) - from
                let today = Int64(Calendar.current.startOfDay(for: Date()).timeIntervalSince1970 * 1000)
                range = from == today ? 3 : age <= 3_660_000 ? 1 : age <= 86_460_000 ? 2 : 4
            }
        }
    }
    private func choice(_ key: String, _ keys: [String], index: Int, choose: @escaping (Int) -> Void) -> some View {
        InspectorChoiceField(
            t: t, title: t(key), id: key == "history_filter" ? "historyCategory" : key,
            names: keys.map(t.callAsFunction),
            ids: key == "history_filter"
                ? ["historyFilter.all", "historyFilter.accepted", "historyFilter.discarded", "historyFilter.error"]
                : keys.map { "historyChoice." + $0 }, index: index, embedded: true, choose: choose)
    }
    private func apply() {
        var f = history.scope
        let now = Int64(Date().timeIntervalSince1970 * 1000)
        f.from =
            range == 0
            ? nil
            : range == 3
                ? Int64(Calendar.current.startOfDay(for: Date()).timeIntervalSince1970 * 1000)
                : now - (range == 1 ? 3_600_000 : range == 2 ? 86_400_000 : 604_800_000)
        f.until = nil
        f.category = history.requests ? nil : [nil, "accepted", "discarded", "error"][category]
        f.source = history.requests ? nil : sourceValues[source]
        f.outcome = history.requests ? nil : reasonValues[reason]
        close()
        history.apply(f)
    }
}
