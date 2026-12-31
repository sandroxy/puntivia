import SwiftUI

/// Each visit owns its scope and reading boundary. Following a link never changes the history home query.
@MainActor struct InspectorHistoryEvents: View {
    typealias Journal = InspectorEventJournal
    typealias Record = InspectorHistoryRecord
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let scroll: ScrollViewProxy
    @State private var journal: Journal?
    @State private var result = Journal.Selection()
    @State private var filter = Journal.Filter()
    @State private var loading = false
    @State private var error: String?
    @State private var editing = false
    @State private var raw = false
    @State private var groupPage = 0
    @State private var eventPage = 0
    @State private var rows = [String:InspectorJournalRow.State]()
    @Environment(\.accessibilityReduceMotion) private var reduced
    private var t: InspectorText { screen.t }
    private var text: InspectorHistoryText { .init(t:t) }
    private var page: Int { raw ? eventPage : groupPage }
    private var count: Int { raw ? result.events.count : result.groups.count }

    @ViewBuilder var body: some View {
        if !screen.owner.runtime.hasConsent {
            UI.row(t("history_consent")).toolPanel()
        } else {
            VStack(alignment:.leading,spacing:0) {
                if let error {
                    UI.row(t("history_storage_failed"),hint:error)
                    Button(t("history_refresh"),action:load).frame(minHeight:44)
                } else if loading || journal == nil {
                    ProgressView().frame(minHeight:44)
                } else if let journal {
                    controls
                    if count == 0 {
                        UI.row(t(journal.entries.isEmpty ? "history_no_events" : "journal_no_results"),
                               hint:raw && !result.groups.isEmpty ? t("journal_silent") : "")
                            .toolPanel().accessibilityIdentifier("puntivia.historyNoEvents").padding(.top,20)
                    } else {
                        directory(journal)
                    }
                }
            }.foregroundColor(UI.color(.pvInk))
                .onAppear { if journal == nil && error == nil { load() } }
                .sheet(isPresented:$editing) {
                    if let journal {
                        InspectorEventFilters(t:t,activity:journal.activity,draft:filter,
                                              close:{ editing = false },apply:{ apply($0,to:journal) })
                    }
                }
        }
    }
    private func load() {
        guard !loading, screen.owner.runtime.hasConsent else { return }
        error = nil
        loading = true
        screen.owner.history.journal { [weak screen] response in
            loading = false
            guard let screen, screen.owner.runtime.hasConsent else { return }
            switch response {
            case let .success(data): journal = data; apply(filter,to:data)
            case let .failure(problem): error = InspectorHistory.describe(problem)
            }
        }
    }
    private func apply(_ f:Journal.Filter,to data:Journal) {
        filter = f
        rows.removeAll()
        result = data.select(f) { t.serviceEvent($0.outcome) }
        groupPage = 0
        eventPage = 0
        scroll.scrollTo(InspectorReadingAnchor.top,anchor:.top)
    }
    private func option(_ events:Bool) -> some View {
        Button { raw = events } label: {
            Text(t(events ? "journal_events" : "journal_runs")).font(UI.font(13,.semibold))
                .frame(maxWidth:.infinity,minHeight:44)
                .modifier(InspectorButtonSurface(primary:events == raw,radius:11,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityAddTraits(raw == events ? .isSelected : [])
            .accessibilityIdentifier(events ? "puntivia.journalEvents" : "puntivia.journalRuns")
    }
    private func icon(_ symbol:String, name:String,id:String,active:Bool = false,action:@escaping ()->Void) -> some View {
        Button(action:action) {
            Image(systemName:symbol).font(.system(size:17,weight:.medium))
                .frame(width:44,height:44)
                .modifier(InspectorButtonSurface(primary:active,radius:22,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityLabel(t(name)).accessibilityIdentifier("puntivia."+id)
    }
    private var totals: String {
        var value = String(format:t("journal_span"),result.groups.count-result.independent,result.events.count)
        if result.independent > 0 { value += " · "+String(format:t("journal_separate"),result.independent) }
        return value
    }
    @ViewBuilder private var controls: some View {
        HStack(spacing:8) {
            HStack(spacing:6) { option(false); option(true) }
            icon("line.3.horizontal.decrease",name:"journal_filter",id:"journalFilter",active:filter.active) { editing = true }
            icon("arrow.clockwise",name:"journal_updated",id:"journalRefresh",action:load)
        }
        HStack(spacing:6) {
            Text(totals).font(UI.font(14,.semibold)).monospacedDigit().accessibilityIdentifier("puntivia.journalTotals")
            Spacer(minLength:0)
            if !filter.active, result.failures > 0, let journal {
                Button { apply(.init(kind:.failure),to:journal) } label: {
                    HStack(spacing:4) {
                        Text(String(format:t("journal_failed"),result.failures))
                        UI.icon("chevron",11)
                    }.font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvBad))
                        .frame(minHeight:44).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.journalFailures")
            } else {
                Text(t(raw ? "journal_reverse" : "journal_header")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    .multilineTextAlignment(.trailing)
            }
        }.fixedSize(horizontal:false,vertical:true).padding(.top,12)
        if filter.active {
            Button { if let journal { apply(.init(),to:journal) } } label: {
                HStack {
                    Text(InspectorEventFilters.summary(filter,t)).multilineTextAlignment(.leading)
                    Spacer()
                    Text(t("history_reset_filter")).layoutPriority(1)
                }.font(UI.font(13,.medium)).foregroundColor(UI.color(.pvAccent))
                    .frame(minHeight:44).contentShape(Rectangle())
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.journalReset")
        }
    }
    private func time(_ i:Int) -> Int64 {
        raw ? result.events[i].receivedAtMs : result.groups[i].entry.last.receivedAtMs
    }
    private func state(_ match:Journal.Match) -> Binding<InspectorJournalRow.State> {
        let key = match.entry.last.id
        return Binding(get:{
            if let saved = rows[key] { return saved }
            let events = match.entry.events
            let focus = match.emphasis ?? (match.hits.count < events.count ? match.hits.first : nil)
            let i = focus.flatMap { e in events.firstIndex { $0.id == e.id } } ?? 0
            return .init(page:i/12)
        },set:{ rows[key] = $0 })
    }
    private func open(_ request:Record) {
        screen.openHistory(request,link:InspectorHistoryLink(InspectorHistoryFilter()))
    }
    private func locate(_ record:Record, in match:Journal.Match) {
        guard let index = result.groupByEvent[record.id], let i = match.entry.events.firstIndex(where:{ $0.id == record.id }) else { return }
        let key = match.entry.last.id
        var state = rows[key] ?? .init()
        state.page = i/12
        state.expanded = true
        state.eventID = record.id
        rows[key] = state
        groupPage = index/50
        raw = false
        DispatchQueue.main.async {
            if state.members || i%12 >= 5 { scroll.scrollTo(record.id+"-step",anchor:.center) }
            else { scroll.scrollTo(key,anchor:.top) }
        }
    }
    @ViewBuilder private func directory(_ journal:Journal) -> some View {
        ForEach(page*50..<min(count,page*50+50),id:\.self) { i in
            if i == page*50 || InspectorHistoryActivity.midnight(time(i)) != InspectorHistoryActivity.midnight(time(i-1)) {
                HStack(spacing:12) {
                    Text(text.date(time(i))).font(UI.numericSerif(18))
                    Rectangle().fill(UI.color(.pvLine)).frame(height:0.5)
                }.padding(.top,18).padding(.bottom,5)
            }
            if raw {
                let e = result.events[i]
                if let index = result.groupByEvent[e.id] {
                    let match = result.groups[index]
                    InspectorJournalEvent(t:t,record:e,run:match.entry.run,
                        simultaneous:journal.simultaneous.contains(e.receivedAtMs)) { locate(e,in:match) }
                    UI.rule
                }
            } else {
                let match = result.groups[i]
                let key = match.entry.last.id
                InspectorJournalRow(t:t,match:match,index:i,filtered:filter.active,state:state(match),open:open)
                    .id(key)
                    .onChange(of:rows[key]?.expanded ?? false) { expanded in
                        if expanded {
                            withAnimation(reduced ? nil : .easeInOut(duration:0.32)) { scroll.scrollTo(key,anchor:.top) }
                        }
                    }
            }
        }
        if count>50 {
            InspectorPagination(t:t,page:page,pages:(count+49)/50,id:"historyEvents") { next in
                if raw { eventPage = next } else { groupPage = next }
                DispatchQueue.main.async { scroll.scrollTo(InspectorReadingAnchor.top,anchor:.top) }
            }.padding(.top,12)
        }
    }
}
