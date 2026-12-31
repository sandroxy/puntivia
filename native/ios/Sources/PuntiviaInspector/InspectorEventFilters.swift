import SwiftUI

@MainActor struct InspectorEventFilters: View {
    typealias UI = InspectorToolComponents
    typealias Filter = InspectorEventJournal.Filter
    typealias Kind = InspectorEventJournal.Kind
    let t: InspectorText
    let activity: InspectorHistoryActivity
    @State var draft: Filter
    let close: () -> Void
    let apply: (Filter) -> Void
    @State private var dates = false

    static func summary(_ f: Filter, _ t: InspectorText) -> String {
        var values = [String]()
        if let a = f.time.from, let b = f.time.until { values.append(InspectorHistoryActivity.Span(a,b).label) }
        switch f.time.range {
        case .today: values.append(t("history_range_today"))
        case .fiveMinutes: values.append(t("history_quick_five"))
        case .halfHour: values.append(t("history_quick_thirty"))
        default: break
        }
        if f.kind != .all { values.append(t(f.kind.title)) }
        if !f.search.isEmpty { values.append(f.search) }
        return values.joined(separator:" · ")
    }

    var body: some View {
        InspectorSheet(t:t,title:t("journal_filter"),close:close,confirm:{
            draft.search = draft.search.trimmingCharacters(in:.whitespacesAndNewlines)
            close()
            apply(draft)
        },tallReading:dates) {
            HStack(spacing:6) {
                quick("history_quick_five",.fiveMinutes)
                quick("history_quick_thirty",.halfHour)
                quick("history_range_today",.today)
                quick("history_dates",nil)
            }.padding(.vertical,8)
            if dates {
                InspectorHistoryDates(t:t,activity:activity,draft:$draft.time,journal:true)
            }
            InspectorInputField(t:t,title:t("search_action"),placeholder:t("journal_find"),
                                id:"journalSearch",text:$draft.search,kind:.search)
            Button {
                draft = Filter()
                dates = false
            } label: {
                UI.command(t("history_reset_filter"),icon:"undo")
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.historyResetFilter")
            UI.rule
            InspectorChoiceOptions(names:Kind.allCases.map { t($0.title) },
                ids:Kind.allCases.indices.map { "journalKind.\($0)" },
                index:Kind.allCases.firstIndex(of:draft.kind)!) { index in draft.kind = Kind.allCases[index] }
        }.onAppear { dates = draft.time.until != nil }
    }

    private func quick(_ key:String,_ range:InspectorHistoryFilter.Range?) -> some View {
        let on = range == nil ? draft.time.until != nil : draft.time.range == range
        return Button {
            if let range {
                dates = false
                draft.time = InspectorHistoryFilter()
                draft.time.range = on ? nil : range
            } else { dates.toggle() }
        } label: {
            HStack(spacing:3) {
                Text(t(key)).font(UI.font(13,.semibold)).lineLimit(1).minimumScaleFactor(0.72)
                if range == nil { Image(systemName:dates ? "chevron.up" : "chevron.down").font(.system(size:10,weight:.medium)) }
            }.padding(.horizontal,3).frame(maxWidth:.infinity,minHeight:44)
                .modifier(InspectorButtonSurface(primary:on,radius:11,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityAddTraits(on ? .isSelected : [])
            .accessibilityIdentifier("puntivia." + (range.map { "historyQuick."+String($0.rawValue) } ?? "historyDates"))
    }
}
