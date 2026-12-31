import SwiftUI

private struct JournalAnchors: PreferenceKey {
    static let defaultValue: [String:Anchor<CGPoint>] = [:]
    static func reduce(value: inout [String:Anchor<CGPoint>], nextValue: () -> [String:Anchor<CGPoint>]) {
        value.merge(nextValue()) { _,new in new }
    }
}

/// The bracket groups events. Its height follows the rows, not the service duration.
private struct RunBracket: Shape {
    let start, stop: Bool
    func path(in rect:CGRect) -> Path {
        var path = Path()
        if start {
            path.move(to:CGPoint(x:20,y:12))
            path.addQuadCurve(to:CGPoint(x:14,y:18),control:CGPoint(x:14,y:12))
        } else {
            path.move(to:CGPoint(x:14,y:12))
            path.addLine(to:CGPoint(x:14,y:14))
            path.move(to:CGPoint(x:14,y:18))
        }
        path.addLine(to:CGPoint(x:14,y:rect.height-18))
        if stop {
            path.addQuadCurve(to:CGPoint(x:20,y:rect.height-12),control:CGPoint(x:14,y:rect.height-12))
        } else {
            path.move(to:CGPoint(x:14,y:rect.height-14))
            path.addLine(to:CGPoint(x:14,y:rect.height-12))
        }
        return path
    }
}

@MainActor struct InspectorJournalRow: View {
    typealias UI = InspectorToolComponents
    typealias Record = InspectorHistoryRecord
    struct State {
        var expanded = false, members = false
        var selection: Int?, requestPage: Int?
        var eventID: String?
        var page = 0
    }
    let t: InspectorText
    let match: InspectorEventJournal.Match
    let index: Int
    let filtered: Bool
    @Binding var state: State
    let open: (Record)->Void
    @Environment(\.accessibilityReduceMotion) private var reduced
    @Namespace private var lanes
    private var text: InspectorHistoryText { .init(t:t) }
    private var run: InspectorServiceRun? { match.entry.run }
    private var highlight: Record? { run == nil ? match.entry.last : match.emphasis }
    private var ink: Color { UI.color(.pvInk) }
    private var sub: Color { UI.color(.pvSub) }
    private var accent: Color { UI.color(.pvAccent) }
    private var animation: Animation? { reduced ? nil : .easeInOut(duration:0.32) }
    private var visible: Range<Int> { state.page*12..<min(match.entry.events.count,state.page*12+12) }
    private func tone(_ e:Record?) -> Color {
        guard let e else { return sub }
        return InspectorServiceRun.failed(e) ? UI.color(.pvBad) : accent
    }
    private func hit(_ e:Record) -> Bool {
        state.eventID == e.id || (filtered && match.hits.count < match.entry.events.count && match.hits.contains { $0.id == e.id })
    }
    private func time(_ ms:Int64) -> String { text.readingTime(ms,precise:true) }
    private var title: String {
        let at = run?.start ?? match.entry.events[0].receivedAtMs
        let day = InspectorHistoryActivity.midnight(at) == InspectorHistoryActivity.midnight(match.entry.last.receivedAtMs)
            ? "" : InspectorHistoryActivity.date(at,"MM/dd")+" "
        return day+text.readingTime(at,precise:run == nil)
    }
    private var subtitle: String {
        guard let run else { return t("journal_single") }
        var parts = [String]()
        if run.start == nil && run.stop != nil { parts.append(t("journal_missing_start")) }
        else if run.start != nil && run.stop == nil { parts.append(t("journal_missing_end")) }
        else if run.duration == nil { parts.append(t("run_unknown")) }
        let n = run.requests.count
        parts.append(n == 0 ? t("journal_unlinked") : n == 1 ? t("journal_request") : String(format:t("run_shared"),n))
        if match.hits.isEmpty { parts.append(t("journal_silent")) }
        else if filtered && match.hits.count != run.events.count {
            parts.append(String(format:t("journal_match"),match.hits.count,run.events.count))
        } else {
            parts.append(run.events.count == 1 ? t("run_event") : String(format:t("run_events"),run.events.count))
        }
        return parts.joined(separator:"  ·  ")
    }

    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            header
            if state.expanded {
                VStack(alignment:.leading,spacing:0) {
                    if let run {
                        if !run.requests.isEmpty { members(run) }
                        log(run)
                    } else {
                        InspectorEventFacts(t:t,record:match.entry.last,independent:true,simultaneous:false)
                    }
                }.padding(.leading,30).padding(.trailing,10).padding(.bottom,12).transition(.opacity)
            }
        }
        .foregroundColor(ink).multilineTextAlignment(.leading).fixedSize(horizontal:false,vertical:true)
        .background(RoundedRectangle(cornerRadius:16)
            .fill(InspectorRequestDistribution.blue.opacity(state.expanded ? 0.065 : 0)).padding(.vertical,2))
        .overlayPreferenceValue(JournalAnchors.self) { marks in
            GeometryReader { proxy in
                if let anchor = marks["clock"] {
                    bracket(marks,proxy:proxy,y:proxy[anchor].y)
                }
            }.allowsHitTesting(false).accessibilityHidden(true)
        }
    }
    private var header: some View {
        Button { withAnimation(animation) { state.expanded.toggle() } } label: {
            VStack(alignment:.leading,spacing:4) {
                HStack(spacing:8) {
                    Text(title).font(UI.numericSerif(20))
                        .anchorPreference(key:JournalAnchors.self,value:.center) { ["clock":$0] }
                    Spacer(minLength:0)
                    if let length = run?.duration {
                        Text(InspectorRunMembers.duration(length,t:t)).font(UI.font(14)).monospacedDigit()
                    }
                    UI.icon("down",13).foregroundColor(sub).rotationEffect(.degrees(state.expanded ? -180 : 0))
                }
                if let highlight {
                    Text(t.eventCaption(highlight)).font(UI.font(14,.semibold)).foregroundColor(tone(highlight))
                }
                Text(subtitle).font(UI.font(12)).foregroundColor(sub)
            }
            .padding(.leading,30).padding(.trailing,10).padding(.vertical,12)
            .frame(maxWidth:.infinity,alignment:.leading).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.journalRun.\(index)")
            .accessibilityValue(t(state.expanded ? "collapse_short" : "expand_short"))
    }

    @ViewBuilder private func members(_ run:InspectorServiceRun) -> some View {
        Button { withAnimation(animation) { state.members.toggle() } } label: {
            HStack {
                Text(t("journal_linked")+"  \(run.requests.count)").font(UI.font(14,.semibold))
                Spacer()
                UI.icon(state.members ? "up" : "down",13)
            }.frame(minHeight:44).foregroundColor(accent).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.journalLinks.\(index)")
        if state.members {
            if let a = run.start, let b = run.stop, run.duration != nil {
                HStack { Text(time(a)); Spacer(); Text(time(b)) }.font(UI.font(12)).monospacedDigit().foregroundColor(sub)
            }
            InspectorRunMembers(t:t,run:run,index:index,lanes:lanes,selection:$state.selection,
                                requestPage:$state.requestPage,canReturn:{ _ in false },open:open).padding(.bottom,10)
        }
        UI.rule
    }
    @ViewBuilder private func log(_ run: InspectorServiceRun) -> some View {
        if state.page > 0 { Text(t("journal_older")).font(UI.font(12)).foregroundColor(sub) }
        ForEach(visible,id:\.self) { i in
            step(run.events[i],i:i,same:run.simultaneous(i)).id(run.events[i].id+"-step")
        }
        if visible.upperBound < run.events.count { Text(t("journal_later")).font(UI.font(12)).foregroundColor(sub) }
        if run.events.count > 12 {
            InspectorPagination(t:t,page:state.page,pages:(run.events.count+11)/12,id:"journalLog.\(index)") {
                state.page = $0
                state.eventID = nil
            }
        }
    }
    private func step(_ e:Record,i:Int,same:Bool) -> some View {
        let active = e.id == state.eventID
        let failed = InspectorServiceRun.failed(e)
        let matched = hit(e)
        return Button {
            withAnimation(reduced ? nil : .easeOut(duration:0.2)) { state.eventID = active ? nil : e.id }
        } label: {
            VStack(alignment:.leading,spacing:3) {
                HStack(spacing:5) {
                    Text(t.eventCaption(e)).font(UI.font(13,failed || matched ? .semibold : .regular))
                        .foregroundColor(failed ? UI.color(.pvBad) : matched ? InspectorRequestDistribution.blue : ink)
                    Spacer(minLength:0)
                    Text(time(e.receivedAtMs)).font(UI.font(12)).monospacedDigit().layoutPriority(1)
                        .anchorPreference(key:JournalAnchors.self,value:.center) { [e.id:$0] }
                    UI.icon(active ? "up" : "down",11)
                }
                if same { Text(t("journal_same")).font(UI.font(11)) }
                if active { InspectorEventFacts(t:t,record:e,independent:false,simultaneous:same,day:match.entry.last.receivedAtMs) }
            }.foregroundColor(sub).padding(.vertical,6)
                .frame(maxWidth:.infinity,minHeight:46,alignment:.leading).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityAddTraits(active ? .isSelected : [])
            .accessibilityIdentifier("puntivia.journalStep.\(index).\(i)")
    }
    private func node(_ color:Color,emphasized:Bool) -> some View {
        Circle().fill(color).frame(width:emphasized ? 7 : 5.6,height:emphasized ? 7 : 5.6)
            .background(Circle().fill(color.opacity(0.16)).frame(width:12,height:12).opacity(emphasized ? 1 : 0))
            .background(Circle().fill(color.opacity(0.085)).frame(width:20,height:20).opacity(emphasized ? 1 : 0))
    }
    @ViewBuilder private func bracket(_ marks:[String:Anchor<CGPoint>],proxy:GeometryProxy,y:CGFloat) -> some View {
        if let run {
            RunBracket(start:run.start != nil,stop:run.stop != nil)
                .stroke(sub.opacity(state.expanded ? 0.6 : 0.43),style:StrokeStyle(lineWidth:1.45,lineCap:.round,lineJoin:.round))
            if let highlight {
                let target = marks[highlight.id].map { proxy[$0].y }
                node(tone(highlight),emphasized:true).position(x:14,y:target ?? y)
                    .opacity(target == nil && state.expanded ? 0 : 1).animation(animation,value:target)
            } else {
                node(sub,emphasized:false).position(x:14,y:y).opacity(state.expanded ? 0 : 1)
            }
            if state.expanded {
                ForEach(visible,id:\.self) { i in
                    let e = run.events[i]
                    if e.id != highlight?.id, let mark = marks[e.id] {
                        let failed = InspectorServiceRun.failed(e)
                        let match = hit(e)
                        node(failed ? UI.color(.pvBad) : match ? InspectorRequestDistribution.blue : sub,
                             emphasized:failed || match).position(x:14,y:proxy[mark].y)
                    }
                }
            }
        } else {
            Rectangle().stroke(tone(highlight),lineWidth:1.6).frame(width:8,height:8)
                .rotationEffect(.degrees(45)).position(x:14,y:y)
        }
    }
}

private extension InspectorText {
    func eventCaption(_ e:InspectorHistoryRecord) -> String {
        serviceEvent(e.outcome)+(e.fields["nativeCode"].map { " · "+$0 } ?? "")
    }
}

@MainActor private struct InspectorEventFacts: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let record: InspectorHistoryRecord
    let independent, simultaneous: Bool
    var day: Int64?
    var raw = false
    var body: some View {
        VStack(alignment:.leading,spacing:4) {
            Text(details)
            if simultaneous { Text(t("journal_concurrent")) }
        }.font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top,4)
    }
    private var details: String {
        var values = [String]()
        if let day, InspectorHistoryActivity.midnight(day) != InspectorHistoryActivity.midnight(record.receivedAtMs) {
            values.append(InspectorHistoryText(t:t).date(record.receivedAtMs))
        }
        values.append(record.outcome)
        if independent {
            if let n = record.fields["attempt"] { values.append("attempt "+n) }
            if let ms = record.fields["elapsedMs"] { values.append("elapsedMs "+ms) }
        } else {
            if !raw, let n = record.fields["attempt"] { values.append(String(format:t("journal_run_label"),n)) }
            if let ms = record.fields["elapsedMs"] { values.append(t("run_elapsed")+" "+ms+"\u{00a0}ms") }
        }
        if let message = record.fields["diagnosticMessage"] { values.append(message) }
        return values.joined(separator:" · ")
    }
}

@MainActor struct InspectorJournalEvent: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let record: InspectorHistoryRecord
    let run: InspectorServiceRun?
    let simultaneous: Bool
    let locate: ()->Void
    private var independent: Bool { run == nil }
    private var link: String {
        var label = record.fields["attempt"].map { String(format:t("journal_run_label"),$0) } ?? t("journal_open")
        if let start = run?.start {
            let day = InspectorHistoryActivity.midnight(start) == InspectorHistoryActivity.midnight(record.receivedAtMs)
                ? "" : InspectorHistoryActivity.date(start,"MM/dd")+" "
            let at = day+InspectorHistoryText(t:t).readingTime(start,precise:false)
            label += "  ·  "+String(format:t("journal_start_time"),at)
        }
        return label
    }
    var body: some View {
        Group {
            if independent { item.accessibilityElement(children:.combine) }
            else { Button(action:locate) { item }.buttonStyle(InspectorRowStyle()) }
        }.accessibilityIdentifier("puntivia.historyEvent."+record.id)
    }
    private var item: some View {
        VStack(alignment:.leading,spacing:4) {
            HStack(spacing:6) {
                Text(t.eventCaption(record)).font(UI.font(14,.semibold))
                    .foregroundColor(InspectorServiceRun.failed(record) ? UI.color(.pvBad) : UI.color(.pvInk))
                Spacer(minLength:0)
                Text(InspectorHistoryText(t:t).readingTime(record.receivedAtMs,precise:true))
                    .font(UI.font(12)).monospacedDigit().foregroundColor(UI.color(.pvSub)).layoutPriority(1)
            }
            InspectorEventFacts(t:t,record:record,independent:independent,simultaneous:simultaneous,raw:true)
            if independent { Text(t("journal_unassigned")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)) }
            else {
                HStack(spacing:4) { Text(link); UI.icon("chevron",11) }
                    .font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvAccent))
            }
        }.fixedSize(horizontal:false,vertical:true).multilineTextAlignment(.leading)
            .padding(.vertical,12).contentShape(Rectangle())
    }
}
