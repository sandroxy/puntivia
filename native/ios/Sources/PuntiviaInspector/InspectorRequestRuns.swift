import SwiftUI

/// Independent of the receipt filter: one service run can also serve requests outside the current selection.
@MainActor struct InspectorRequestRuns: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let record: InspectorHistoryRecord
    let scope: InspectorHistoryLink
    let scroll: ScrollViewProxy
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var runs: [InspectorServiceRun]?
    @State private var loading = false
    @State private var error: String?
    @State private var page = 0
    @State private var expanded = Set<String>()
    private var t: InspectorText { screen.t }

    var body: some View {
        VStack(alignment:.leading,spacing:12) {
            if let runs {
                if runs.isEmpty {
                    Text(t("run_absent")).font(UI.font(14)).foregroundColor(UI.color(.pvSub))
                } else {
                    ForEach(runs.indices.dropFirst(page*6).prefix(6),id:\.self) { i in
                        InspectorRunDisclosure(t:t,run:runs[i],index:i,numbered:runs.count > 1,
                            expanded:Binding(get:{ expanded.contains(runs[i].id) },set:{ show in
                                if show { expanded.insert(runs[i].id) } else { expanded.remove(runs[i].id) }
                            }),canReturn:{ screen.historyParent($0) != nil }) { peer in
                            screen.openHistory(peer,link:InspectorHistoryLink(scope.filter,open:scope.open))
                        }
                        .padding(.top,expanded.contains(runs[i].id) ? 12 : 0)
                        .id(runs[i].id)
                        .onChange(of:expanded.contains(runs[i].id)) { visible in
                            if visible {
                                withAnimation(reduced ? nil : .easeInOut(duration:0.3)) {
                                    scroll.scrollTo(runs[i].id,anchor:.top)
                                }
                            }
                        }
                    }
                    if runs.count > 6 {
                        InspectorPagination(t:t,page:page,pages:(runs.count+5)/6,id:"serviceRuns") { page = $0 }
                    }
                }
            } else if let error {
                UI.row(t("history_storage_failed"),hint:error)
                Button(t("history_refresh"),action:load).frame(minHeight:44)
            } else {
                ProgressView().frame(minHeight:44)
            }
        }.onAppear { if error == nil { load() } }
    }
    private func load() {
        guard runs == nil, !loading, screen.owner.runtime.hasConsent else { return }
        loading = true
        error = nil
        screen.owner.history.runs(record,open:scope.open) { [weak screen] result in
            guard let screen, screen.owner.runtime.hasConsent else { return }
            loading = false
            switch result {
            case .success(let values): runs = values
            case .failure(let failure): error = InspectorHistory.describe(failure)
            }
        }
    }
}

@MainActor struct InspectorRunDisclosure: View {
    typealias UI = InspectorToolComponents
    typealias Record = InspectorHistoryRecord
    let t: InspectorText
    let run: InspectorServiceRun
    let index: Int
    let numbered: Bool
    @Binding var expanded: Bool
    let canReturn: (String) -> Bool
    let open: (Record) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduced
    @Namespace private var lanes
    @State private var selection: Int?
    @State private var requestPage: Int?
    @State private var eventPage = 0
    @State private var eventID: String?
    private var text: InspectorHistoryText { .init(t:t) }
    private var blue: Color { InspectorRequestDistribution.blue }
    private var ink: Color { UI.color(.pvInk) }
    private var sub: Color { UI.color(.pvSub) }
    private var shared: Bool { run.requests.count > 1 }
    private var visible: Range<Int> {
        let first = (requestPage ?? max(0,run.current)/6)*6
        return first..<min(first+6,run.requests.count)
    }
    private var title: String {
        let prefix = numbered ? "#" + String(run.id.split(separator:":").last ?? "") + "  " : ""
        return prefix + (shared ? String(format:t("run_shared"),run.requests.count) : t("run_one"))
    }
    private var count: String {
        run.events.count == 1 ? t("run_event") : String(format:t("run_events"),run.events.count)
    }
    private func clock(_ ms: Int64, precise: Bool = false) -> String {
        text.readingTime(ms,precise:precise)
    }
    private func duration(_ ms: Int64) -> String { InspectorRunMembers.duration(ms,t:t) }
    private func duration(_ r: Record) -> String { InspectorRunMembers.duration(r,t:t) }
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            if !shared && run.events.isEmpty {
                Text(title).font(UI.font(15,.semibold))
                Text(t("history_no_events")).font(UI.font(13)).foregroundColor(sub).padding(.top,6)
            } else {
                disclosure
            }
        }.frame(maxWidth:.infinity,alignment:.leading)
            .fixedSize(horizontal:false,vertical:true)
            .multilineTextAlignment(.leading).foregroundColor(ink).inspectorReadingFace()
    }
    @ViewBuilder private var disclosure: some View {
        Button {
            withAnimation(reduced ? nil : .easeInOut(duration:0.32)) { expanded.toggle() }
        } label: {
            header.contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle())
            .accessibilityIdentifier("puntivia.serviceRun.\(index)")
        if expanded {
            if shared {
                InspectorRunMembers(t:t,run:run,index:index,lanes:lanes,selection:$selection,requestPage:$requestPage,
                                    canReturn:canReturn,open:open)
            }
            log.transition(.opacity)
        }
    }
    private var header: some View {
        VStack(alignment:.leading,spacing:6) {
            HStack(spacing:8) {
                Text(title).font(UI.font(16,.semibold))
                Spacer(minLength:0)
                Text(t(expanded ? "collapse_short" : "expand_short")).font(UI.font(13,.medium))
                UI.icon("down",13).rotationEffect(.degrees(expanded ? -180 : 0))
            }.foregroundColor(ink).padding(.top,3)
            HStack(spacing:6) {
                VStack(alignment:.leading,spacing:2) {
                    Text(count)
                    if run.failures > 0 {
                        Text(String(format:t("run_errors"),run.failures)).foregroundColor(UI.color(.pvBad))
                    }
                }
                Spacer(minLength:0)
                if let value = run.duration {
                    Text(duration(value)).font(UI.numericSerif(21)).foregroundColor(ink).layoutPriority(1)
                }
            }.font(UI.font(13))
            if let a = run.start, let b = run.stop, run.duration != nil {
                let crossDay = !Calendar.current.isDate(Date(timeIntervalSince1970:Double(a)/1000),
                                                      inSameDayAs:Date(timeIntervalSince1970:Double(b)/1000))
                HStack(spacing:6) {
                    Text(crossDay ? text.date(a)+"\n"+clock(a,precise:true) : clock(a,precise:true))
                    Spacer(minLength:0)
                    Text(crossDay ? text.date(b)+"\n"+clock(b,precise:true) : clock(b,precise:true)).multilineTextAlignment(.trailing)
                }.font(UI.font(12)).monospacedDigit().padding(.top,5)
                ZStack {
                    if !expanded && shared && !reduced {
                        ForEach(visible,id:\.self) { i in
                            if i != run.current, let span = run.span(run.requests[i]) {
                                InspectorRunRail(span:span,color:sub.opacity(0.32),axis:false,base:false)
                                    .matchedGeometryEffect(id:i,in:lanes,properties:.position)
                            }
                        }
                    }
                    InspectorRunRail(span:run.span(run.requests[run.current]),color:blue,axis:true)
                }.frame(height:22)
            } else {
                Text(t("run_unknown")).font(UI.font(13)).padding(.top,6)
            }
            HStack {
                Text(t(InspectorServiceRun.keys(run.requests[run.current]).count > 1 ? "run_multiple" : "run_current"))
                    .font(UI.font(13,.semibold))
                Spacer(minLength:4)
                Text(duration(run.requests[run.current])).font(UI.font(13,.medium)).monospacedDigit()
            }.foregroundColor(blue)
        }.foregroundColor(sub).padding(.bottom,expanded ? 10 : 3)
    }
    private var log: some View {
        VStack(alignment:.leading,spacing:0) {
            Text(t("run_process")).font(UI.font(15,.semibold)).padding(.bottom,6)
            if run.events.isEmpty {
                Text(t("history_no_events")).foregroundColor(sub).font(UI.font(13))
            } else {
                if shared {
                    Text(t("run_notes")).font(UI.font(12)).foregroundColor(sub)
                        .fixedSize(horizontal:false,vertical:true).padding(.bottom,6)
                }
                let group = run.events.indices.dropFirst(eventPage*12).prefix(12)
                ForEach(group,id:\.self) { i in
                    event(run.events[i],i:i,first:i == group.first,last:i == group.last)
                }
                if run.events.count > 12 {
                    InspectorPagination(t:t,page:eventPage,pages:(run.events.count+11)/12,id:"runEvents.\(index)") {
                        eventPage = $0
                        eventID = nil
                    }.padding(.top,8)
                }
            }
        }.padding(.top,12)
    }
    private func event(_ r: Record,i: Int,first: Bool,last: Bool) -> some View {
        let active = eventID == r.id
        let failed = InspectorServiceRun.failed(r)
        let name = t.serviceEvent(r.outcome)+(run.simultaneous(i) ? " · "+t("journal_same") : "")
        let code = r.fields["nativeCode"].map { " · "+$0 } ?? ""
        return Button { eventID = active ? nil : r.id } label: {
            VStack(alignment:.leading,spacing:5) {
                HStack(spacing:6) {
                    Text(name+code).foregroundColor(failed ? UI.color(.pvBad) : ink)
                    Spacer(minLength:0)
                    Text(clock(r.receivedAtMs,precise:true)).monospacedDigit().font(UI.font(12)).layoutPriority(1)
                        .inspectorTimelineTime()
                    UI.icon(active ? "up" : "down",11)
                }
                if active {
                    Text(text.date(r.receivedAtMs)+"  ·  "+r.outcome).monospacedDigit()
                    if run.simultaneous(i) { Text(t("journal_concurrent")) }
                    if let ms = r.fields["elapsedMs"] { Text(t("run_elapsed")+" "+ms+" ms") }
                    if let message = r.fields["diagnosticMessage"] { Text(message) }
                }
            }.font(UI.font(13)).foregroundColor(sub).padding(.vertical,6)
                .frame(maxWidth:.infinity,minHeight:46,alignment:.leading).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.runEvent.\(index).\(i)")
            .padding(.leading,20).inspectorTimeline(first:first,last:last,ink:failed ? UI.color(.pvBad) : sub)
    }
}


/// The service directory has no originating request. Leave every lane neutral until the reader selects one.
@MainActor struct InspectorRunMembers: View {
    typealias UI = InspectorToolComponents
    typealias Record = InspectorHistoryRecord
    let t: InspectorText
    let run: InspectorServiceRun
    let index: Int
    let lanes: Namespace.ID
    @Binding var selection: Int?
    @Binding var requestPage: Int?
    let canReturn: (String) -> Bool
    let open: (Record) -> Void
    private var text: InspectorHistoryText { .init(t:t) }
    private var blue: Color { InspectorRequestDistribution.blue }
    private var ink: Color { UI.color(.pvInk) }
    private var sub: Color { UI.color(.pvSub) }
    private var selected: Int { selection ?? run.current }
    private var page: Int { requestPage ?? max(0,run.current)/6 }
    private var visible: Range<Int> { (page*6)..<min(run.requests.count,page*6+6) }
    private func clock(_ ms: Int64, precise: Bool = false) -> String {
        text.readingTime(ms,precise:precise)
    }
    static func duration(_ ms: Int64,t:InspectorText) -> String {
        if ms < 60000 { return String(format:"%.3f s",locale:t.locale,Double(ms)/1000) }
        return String(format:"%02lld:%02lld.%03lld",ms/60000,ms/1000%60,ms%1000)
    }
    static func duration(_ r: Record,t:InspectorText) -> String {
        if let a = r.fields["startedAtMs"].flatMap(Int64.init), let b = r.fields["endedAtMs"].flatMap(Int64.init), b >= a {
            return duration(b-a,t:t)
        }
        if !InspectorHistoryText(t:t).interrupted(r), ["waiting","active"].contains(r.outcome) { return t("request_ongoing") }
        return t("run_unscaled")
    }
    private func role(_ r: Record) -> String {
        t(r.fields["origin"] == "map" ? "reading_map" : "reading_caller")
    }
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            ForEach(visible,id:\.self) { i in lane(i) }
            if run.requests.count > 6 {
                InspectorPagination(t:t,page:page,pages:(run.requests.count+5)/6,id:"runRequests.\(index)") { next in
                    requestPage = next
                    selection = run.current < 0 ? nil : next*6
                }.padding(.vertical,8)
            }
            if selected >= 0 { focus(run.requests[selected]) }
        }.transition(.opacity)
    }
    private func lane(_ i: Int) -> some View {
        let r = run.requests[i]
        let color = i == run.current ? blue : i == selected ? UI.color(.pvAccent) : sub
        return Button { selection = i } label: {
            VStack(alignment:.leading,spacing:2) {
                HStack(spacing:6) {
                    Circle().fill(i == selected ? color : Color.clear)
                        .overlay(Circle().stroke(color,lineWidth:1)).frame(width:7,height:7)
                    Text(i == run.current ? t("run_current") : role(r)).font(UI.font(13,.semibold))
                    if let a = r.fields["startedAtMs"].flatMap(Int64.init) { Text(clock(a)) }
                    Spacer(minLength:0)
                    Text(Self.duration(r,t:t)).font(UI.font(12,.medium))
                }.font(UI.font(12)).monospacedDigit()
                if let span = run.span(r) {
                    InspectorRunRail(span:span,color:color,axis:false)
                        .matchedGeometryEffect(id:i,in:lanes,properties:.position).frame(height:16)
                } else if run.duration != nil && InspectorServiceRun.keys(r).count > 1 {
                    Text(t("run_unscaled")).font(UI.font(12))
                }
            }.foregroundColor(color).padding(.vertical,6)
                .frame(maxWidth:.infinity,minHeight:48,alignment:.leading).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.runRequest.\(index).\(i)")
            .accessibilityAddTraits(i == selected ? .isSelected : [])
    }
    private func focus(_ r: Record) -> some View {
        VStack(alignment:.leading,spacing:6) {
            Rectangle().fill(UI.color(.pvLine)).frame(height:0.5)
            HStack {
                Text(text.summary(r)).font(UI.font(14,.semibold)).fixedSize(horizontal:false,vertical:true)
                Spacer(minLength:4)
                Text(text.status(r)).font(UI.font(13)).foregroundColor(sub).layoutPriority(1)
            }.padding(.top,6)
            let stamps = ["startedAtMs","endedAtMs"].map { field in
                r.fields[field].flatMap(Int64.init).map { clock($0,precise:true) } ?? "—"
            }
            Text(stamps.joined(separator:"  →  ")).font(UI.font(13,.medium)).monospacedDigit()
            Text(t("history_callbacks_count")+"  "+(r.fields["callbackCount"] ?? "—")).font(UI.font(13)).foregroundColor(sub)
            if selected != run.current {
                Button { open(r) } label: {
                    HStack {
                        Text(t(canReturn(r.id) ? "request_return" : "run_switch")).font(UI.font(14,.semibold))
                        Spacer()
                        UI.icon("chevron",13)
                    }.foregroundColor(UI.color(.pvAccent)).frame(minHeight:44).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.runOpen.\(index)")
            }
        }.padding(.top,6)
    }
}

/// All tracks share one inset and one clock. A short subscription gets a glint, never a fictitious minimum duration.
private struct InspectorRunRail: View {
    let span: ClosedRange<Double>?
    let color: Color
    let axis: Bool
    var base = true
    var body: some View {
        Canvas { ctx, size in
            let mid = size.height/2, length = max(0,size.width-10)
            func stroke(_ x: CGFloat,_ end: CGFloat,_ width: CGFloat,_ tone: Color) {
                var path = Path()
                path.move(to:CGPoint(x:x,y:mid))
                path.addLine(to:CGPoint(x:end,y:mid))
                ctx.stroke(path,with:.color(tone),style:StrokeStyle(lineWidth:width,lineCap:.round))
            }
            if base {
                let tint = Color(uiColor:.pvSub)
                stroke(5,length+5,axis ? 3 : 1,tint.opacity(axis ? 0.34 : 0.2))
                for x in [5,5+length] {
                    let height: CGFloat = axis ? 11 : 6
                    ctx.fill(Path(roundedRect:CGRect(x:x-0.65,y:mid-height/2,width:1.3,height:height),cornerRadius:1),
                             with:.color(tint.opacity(axis ? 0.64 : 0.28)))
                }
            }
            guard let span else { return }
            let x = 5+CGFloat(span.lowerBound)*length, end = 5+CGFloat(span.upperBound)*length
            for (width,alpha) in [(14.0,0.045),(9.0,0.12),(5.0,0.22)] {
                stroke(x,end,width,color.opacity(alpha))
            }
            stroke(x,end,axis ? 3.5 : 2.5,color)
            for p in [x,end] {
                let radius: CGFloat = axis ? 3.6 : 2.4
                let disk = CGRect(x:p-radius,y:mid-radius,width:2*radius,height:2*radius)
                ctx.fill(Path(ellipseIn:disk),with:.color(color))
                if axis { ctx.fill(Path(ellipseIn:disk.insetBy(dx:2,dy:2)),with:.color(.white)) }
            }
        }.accessibilityHidden(true)
    }
}
