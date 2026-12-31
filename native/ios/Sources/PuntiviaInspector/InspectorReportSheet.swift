import SwiftUI

/// A persisted recording has its own record identities, retention and saved configuration.
@MainActor enum InspectorReportSource {
    case history(InspectorHistory)
    case saved(InspectorRecording, UUID)
    case recording(InspectorRecording, InspectorRecordingIndex)

    func observation(_ number: Int, _ id: String,
                     completion: @escaping (Result<InspectorHistoryRecord?,Error>) -> Void) {
        switch self {
        case .saved(let owner,let key):
            owner.access({ try $0.savedReport(key,number:number,expected:id) }) { result in
                completion(result.map { Optional($0) })
            }
        case .history(let history):
            history.observation(id:id,completion:completion)
        case .recording(let owner,let index):
            owner.access({ try $0.observation(index,number:number,expected:id) }) { result in
                completion(result.map { Optional($0) })
            }
        }
    }
}

/// Browse one frozen track in the comparison sheet. Looking at a report never seeks the player.
@MainActor struct InspectorReportSheet: View {
    private typealias UI = InspectorToolComponents
    let track: InspectorTrack
    let origin: InspectorReviewScope
    let pair: InspectorTrackProfile.Pair?
    var point: Int? = nil
    var evidence: ClosedRange<Int>? = nil
    var comparisonTitle = "track_pair_info"
    let readings: [InspectorTrackAnalysis.Reading]
    let journal: InspectorReportSource
    let t: InspectorText
    let close: () -> Void
    let reveal: ((Int) -> Void)?
    struct Background {
        let snapshot: InspectorBackgroundSnapshot
        let selection: Int?
        let title: String
    }
    var editor: InspectorMarkEditor?
    var background: Background?
    var returnToPeriods: (() -> Void)?

    @State private var tracing = false
    @State private var entire = false
    @State private var page = 0
    @State private var localPage = 0
    @State private var localBookmark: Int?
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var pose: CGFloat = -1
    @State private var jump: Int?
    @State private var opened = Set<Int>()
    @State private var current: Int?
    @State private var bookmark: Int?

    private var history: InspectorHistoryText { .init(t:t) }
    private var reports: InspectorTrackReports { track.reports }
    private var focus: ClosedRange<Int>? {
        if let evidence { return evidence }
        if let point {
            let report = track.stops[point].report
            return report...report
        }
        return pair.map { track.stops[$0.end-1].report...track.stops[$0.end].report }
    }
    private var scope: ClosedRange<Int> {
        if !entire, let focus { return focus }
        return 1...reports.count
    }
    private var browsing: Bool { tracing || readings.isEmpty }
    private var title: String {
        if let current { return t("track_report_field")+"  #\(current)" }
        return t(browsing ? "track_reports" : comparisonTitle)
    }

    private var section: Int {
        if let current { return current }
        return browsing ? -1 : 0
    }
    private var navigateBack: (() -> Void)? {
        if current == nil && !tracing { return returnToPeriods }
        return { back() }
    }

    var body: some View {
        ScrollViewReader { reader in
            InspectorSheet(t:t,title:title,close:close,readingSection:section,readingBack:navigateBack,
                           tallReading:browsing || editor?.context.request != nil) {
                reading
            }.onPreferenceChange(InspectorMarkEditing.self) { editing in
                if !editing && current == nil { reader.scrollTo("reportHeader",anchor:.top) }
            }.onChange(of:jump) { n in
                guard let n else { return }
                if n==0 { reader.scrollTo("reportHeader",anchor:.top) }
                else { reader.scrollTo("row\(n)",anchor:.center) }
                jump = nil
            }
        }
    }

    @ViewBuilder private var reading: some View {
        if let current {
            Text(origin.title).font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvSub))
                .accessibilityIdentifier("puntivia.trackReviewScope").padding(.bottom,5)
            InspectorReportDetail(number:current,reports:reports,journal:journal,t:t,reveal:reveal)
        } else if browsing {
            timeline
        } else {
            comparison
        }
    }

    private func back() {
        if let current {
            bookmark = current
            self.current = nil
        } else {
            tracing = false
            entire = false
            page = 0
            bookmark = nil
            pose = -1
            opened.removeAll()
        }
    }

    private var comparison: some View {
        VStack(alignment:.leading,spacing:10) {
            Text(origin.title).font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvSub))
                .id("reportHeader").accessibilityIdentifier("puntivia.trackReviewScope")
            ForEach(readings.indices,id:\.self) { i in
                let row = readings[i]
                switch row.kind {
                case .heading:
                    Text(row.text).font(UI.font(15,.semibold)).foregroundColor(UI.color(.pvEtch)).padding(.top,4)
                case .trace:
                    editor
                    let count = scope.count
                    Button { tracing = true } label: {
                        HStack {
                            Spacer(minLength:0)
                            Text(row.text+"   ·   "+(count == 1 ? t("track_report_single") : String(format:t("track_report_count"),count)))
                            Spacer(minLength:0)
                        }.font(UI.font(14,.semibold)).padding(.horizontal,14).frame(minHeight:48)
                            .modifier(InspectorButtonSurface(elevation:.navigation))
                    }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackReports")
                default:
                    Text(row.text).foregroundColor(UI.color(row.kind == .note ? .pvSub : .pvInk))
                }
            }
        }.frame(maxWidth:.infinity,alignment:.leading).font(UI.font(14)).monospacedDigit()
    }

    private var pages: InspectorTrackReports.Pages { .init(scope,focus:entire ? focus : nil) }

    private func turn(_ page: Int) {
        bookmark = nil
        self.page = page
        jump = 0
    }

    private func toggle(_ focus: ClosedRange<Int>) {
        if entire {
            page = localPage
            bookmark = localBookmark
        } else {
            localPage = page
            localBookmark = bookmark
            let anchor = bookmark ?? reports.page(focus,index:page).lowerBound
            page = InspectorTrackReports.Pages(1...reports.count,focus:focus).index(anchor)
        }
        // Groups share their first report because pagination is aligned to the focus.
        entire.toggle()
        withAnimation(reduced ? nil : .easeOut(duration:0.38)) { pose = entire ? 1 : 0 }
    }

    private func locate(_ n: Int) {
        page = pages.index(n)
        bookmark = n
        let span = pages.at(page)
        if let run = reports.rows(span,focus:focus).first(where:{ $0.contains(n) && $0.count>1 }) {
            opened.insert(run.lowerBound)
        }
        jump = n
    }

    private var heading: some View {
        HStack(spacing:6) {
            VStack(alignment:.leading,spacing:3) {
                Text(origin.title+(entire ? " · "+String(format:t("track_report_count"),reports.count) : ""))
                    .font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvEtch))
                    .accessibilityIdentifier("puntivia.trackReviewScope")
                if !origin.range.isEmpty { Text(origin.range) }
                if origin.partial { Text(t("review_partial")) }
            }.font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                .frame(maxWidth:.infinity,alignment:.leading).fixedSize(horizontal:false,vertical:true)
            if let focus, focus.count < reports.count {
                let key = evidence != nil ? "review_return_span" : focus.count == 1 ? "review_return_point" : "review_return_pair"
                Button { toggle(focus) } label: {
                    Text(entire ? t(key) : origin.all(reports.count,t:t))
                        .font(UI.font(13,.semibold)).multilineTextAlignment(.center)
                        .padding(.horizontal,12).frame(minHeight:44)
                        .modifier(InspectorButtonSurface(elevation:.navigation))
                }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackReportAll")
            } else {
                Text(origin.all(reports.count,t:t)).font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvSub))
                    .accessibilityIdentifier("puntivia.trackReportAll")
            }
        }.padding(.bottom,focus==nil ? 12 : 2)
    }

    private func endpoint(_ n: Int, alignment: Alignment, stacked: Bool) -> some View {
        let point = reports.stop(n).map { String(format:t("track_report_point"),$0+1) }
        let label = (point.map { $0+"  ·  " } ?? "")+"#\(n)"
        let lines = (point.map { $0+"\n" } ?? "")+"#\(n)"
        return Button { locate(n) } label: {
            HStack(spacing:4) {
                Text(stacked ? lines : label).font(UI.font(13,.semibold))
                    .multilineTextAlignment(alignment == .trailing ? .trailing : .leading)
                    .lineLimit(stacked ? 2 : 1).minimumScaleFactor(0.8)
                    .fixedSize(horizontal:!stacked,vertical:true)
                Image(systemName:"chevron.down").font(.system(size:9,weight:.medium)).accessibilityHidden(true)
            }.foregroundColor(InspectorRequestDistribution.blue)
                .padding(.horizontal,3).frame(maxWidth:.infinity,minHeight:44,alignment:alignment).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityLabel(label)
            .accessibilityHint(String(format:t("review_locate_report"),n))
            .accessibilityIdentifier(n==focus?.lowerBound ? "puntivia.trackReportStart" : "puntivia.trackReportEnd")
    }

    private func endpoints(_ range: ClosedRange<Int>, stacked: Bool) -> some View {
        HStack(spacing:7) {
            endpoint(range.lowerBound,alignment:range.count==1 ? .center : .leading,stacked:stacked)
            if range.count>1 {
                Text(String(format:t("track_report_count"),range.count))
                    .font(UI.font(12)).foregroundColor(UI.color(.pvSub)).layoutPriority(1)
                    .accessibilityIdentifier("puntivia.trackReportSpan")
                endpoint(range.upperBound,alignment:.trailing,stacked:stacked)
            }
        }
    }

    private func relation(_ focus: ClosedRange<Int>) -> some View {
        VStack(spacing:0) {
            if #available(iOS 16.0, *) {
                ViewThatFits(in:.horizontal) {
                    endpoints(focus,stacked:false)
                    endpoints(focus,stacked:true)
                }
            } else {
                endpoints(focus,stacked:focus.count>1)
            }
            InspectorReportFlow(reports:reports,focus:focus,pose:reduced ? (entire ? 1 : 0) : pose)
                .onAppear {
                    if pose<0 { withAnimation(reduced ? nil : .easeOut(duration:0.42)) { pose = 0 } }
                }
        }
    }

    private var timeline: some View {
        let span = pages.at(page)
        let dates = reports.spansDays(span)
        return VStack(alignment:.leading,spacing:0) {
            Color.clear.frame(height:0).id("reportHeader")
            if let background {
                let data = background.snapshot
                let scope = background.selection.map { data.periods[$0] } ?? data.entire
                Text(origin.title+"\n"+background.title).font(UI.font(13, .semibold)).foregroundColor(UI.color(.pvEtch))
                    .fixedSize(horizontal: false, vertical: true).padding(.bottom, 8)
                    .accessibilityIdentifier("puntivia.backgroundReportScope")
                if data.ordered && scope.duration > 0 {
                    InspectorBackgroundDistribution.Miniature(data: data, selection: background.selection, trace: true,
                                                              highlight: bookmark.map { reports[$0].received })
                        .padding(.bottom, 9)
                }
                if !data.complete {
                    Text(t("background_partial_short")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 8)
                }
            } else {
                heading
                if let focus { relation(focus) }
                if !entire && readings.isEmpty { editor }
            }
            summary
            UI.rule
            if scope.count > InspectorTrackReports.pageSize { pager("trackReport") }
            ForEach(reports.rows(span,focus:focus),id:\.lowerBound) { run in
                if run.count > 1 {
                    bundle(run)
                }
                if run.count == 1 || opened.contains(run.lowerBound) {
                    ForEach(Array(run),id:\.self) { n in
                        report(n,dates:dates).id("row\(n)")
                    }
                }
            }
            Text(t(origin.local ? "background_reports_order" : "track_report_notice")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top,14)
                .fixedSize(horizontal:false,vertical:true)
            if scope.count > InspectorTrackReports.pageSize { pager("trackReportFooter") }
        }.monospacedDigit().onAppear {
            if let bookmark, bookmark > span.lowerBound { jump = bookmark }
        }
    }

    @ViewBuilder private var summary: some View {
        HStack(alignment:.top,spacing:12) {
            if !entire, let focus, focus.count > 1 {
                let delta = InspectorTrackReports.Interval(reports[focus.lowerBound],reports[focus.upperBound])
                metric("track_sample_delta",delta.sampled.map(Self.interval))
                metric("track_receipt_delta",Self.interval(delta.received))
            } else {
                let counts = reports.counts(scope)
                metric("history_accepted",String(counts.accepted))
                metric("history_discarded",String(counts.discarded))
                metric(background == nil ? "track_report_failure" : "history_error",String(counts.failed))
            }
        }.padding(.bottom,14)
    }

    static func interval(_ ms: Int64) -> String {
        (ms < 0 ? "−" : "") + String(format:"%llu.%03llu s",ms.magnitude/1000,ms.magnitude%1000)
    }

    private func metric(_ key: String,_ number: String?) -> some View {
        VStack(alignment:.leading,spacing:4) {
            Text(t(key)).font(UI.font(12,.medium)).foregroundColor(UI.color(.pvSub))
            if let number {
                Text(number).font(UI.numericSerif(23)).lineLimit(1).minimumScaleFactor(0.6)
                    .accessibilityIdentifier("puntivia.trackReportMetric." + key)
            } else {
                Text(t("track_report_missing")).font(UI.font(15,.medium)).foregroundColor(UI.color(.pvSub))
                    .frame(minHeight:26)
            }
        }.frame(maxWidth:.infinity,alignment:.leading)
    }

    private func pager(_ id: String) -> some View {
        InspectorPagination(t:t,page:page,pages:pages.count,id:id,jump:turn)
            .padding(.vertical,10)
    }

    private func bundle(_ run: ClosedRange<Int>) -> some View {
        let first = run.lowerBound, expanded = opened.contains(first)
        return Button {
            if expanded { opened.remove(first) } else { opened.insert(first) }
        } label: {
            HStack {
                VStack(alignment:.leading,spacing:4) {
                    Text("#\(first) – \(run.upperBound)").font(UI.font(14,.semibold))
                    Text(t.historyOutcome(reports[first].outcome)).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                }
                Spacer()
                Text(expanded ? t("track_report_collapse") : String(format:t("track_report_expand"),run.count))
                    .font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvEtch))
            }.padding(.vertical,14).padding(.leading,22).padding(.trailing,4)
                .background {
                    Canvas { ctx,size in
                        let blue = InspectorRequestDistribution.blue
                        let selected = entire && focus?.contains(first)==true
                        if selected { ctx.fill(Path(CGRect(origin:.zero,size:size)),with:.color(blue.opacity(0.07))) }
                        ctx.fill(Path(CGRect(x:5.5,y:0,width:1,height:size.height)),with:.color(selected ? blue : UI.color(.pvLine)))
                        for dy: CGFloat in [-8,0,8] {
                            let dot = Path(ellipseIn:CGRect(x:3.5,y:size.height/2+dy-2.5,width:5,height:5))
                            ctx.fill(dot,with:.color(UI.color(.pvSurface)))
                            ctx.stroke(dot,with:.color(RequestSignal.skipped),lineWidth:1.2)
                        }
                    }
                }
                .contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.trackReportGroup.\(first)")
    }

    private func report(_ n: Int,dates: Bool) -> some View {
        let entry = reports[n]
        let status = reports.label(n,t:t)
        let color = entry.category == "error" ? RequestSignal.error : entry.category == "accepted" ? RequestSignal.used : RequestSignal.skipped
        let selected = entire && focus?.contains(n)==true
        let edge = n==focus?.lowerBound || n==focus?.upperBound
        return Button { current = n } label: {
            HStack(alignment:.top,spacing:10) {
                VStack(alignment:.leading,spacing:6) {
                    HStack(alignment:.firstTextBaseline) {
                        Text("#\(n)").foregroundColor(UI.color(.pvSub))
                        Text(status).foregroundColor(color)
                        Spacer(minLength:0)
                        Image(systemName:"chevron.right").font(.system(size:12,weight:.medium)).foregroundColor(UI.color(.pvSub))
                    }.font(UI.font(13,.semibold))
                    HStack(alignment:.top,spacing:12) {
                        clock("track_report_sample",entry.sampled,dates:dates)
                        clock("track_report_clock",entry.received,dates:dates)
                    }
                    Text(entry.summary(t)).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                }
            }.padding(.vertical,14).padding(.leading,22)
                .overlay(alignment:.bottom) { UI.rule.padding(.leading,22) }
                .background(alignment:.topLeading) {
                    Canvas { ctx,size in
                        let blue = InspectorRequestDistribution.blue
                        if selected || bookmark==n {
                            let top: CGFloat = !selected || n==focus?.lowerBound ? 0 : -10
                            let end = !selected || n==focus?.upperBound ? size.height : size.height+10
                            ctx.clip(to:Path(CGRect(origin:.zero,size:size)))
                            ctx.fill(Path(roundedRect:CGRect(x:0,y:top,width:size.width,height:end-top),cornerRadius:10),
                                     with:.color(blue.opacity(bookmark==n ? 0.13 : 0.07)))
                        }
                        ctx.fill(Path(CGRect(x:5.5,y:0,width:1,height:size.height)),with:.color(selected ? blue : UI.color(.pvLine)))
                        if selected && edge {
                            let ring = Path(ellipseIn:CGRect(x:0.5,y:16.5,width:11,height:11))
                            ctx.fill(ring,with:.color(UI.color(.pvSurface)))
                            ctx.stroke(ring,with:.color(blue),lineWidth:1)
                        }
                        let dot = Path(ellipseIn:CGRect(x:2.5,y:18.5,width:7,height:7))
                        ctx.fill(dot,with:.color(entry.category == "discarded" ? UI.color(.pvSurface) : color))
                        ctx.stroke(dot,with:.color(color),lineWidth:1.3)
                    }
                }.contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.trackReport.\(n)")
    }

    private func clock(_ key: String,_ ms: Int64?,dates: Bool) -> some View {
        VStack(alignment:.leading,spacing:3) {
            Text(t(key)).font(UI.font(11)).foregroundColor(UI.color(.pvSub))
            if dates, let ms {
                Text(history.date(ms)).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
            }
            Text(ms.map { history.readingTime($0,precise:true) } ?? "—")
                .font(Font(InspectorStyle.monospaced(15,.medium))).lineLimit(1).minimumScaleFactor(0.65)
        }.frame(maxWidth:.infinity,alignment:.leading)
    }
}

extension InspectorTrackReports {
    func label(_ n: Int, t: InspectorText) -> String {
        if let index = stop(n) { return String(format:t("track_report_point"),index+1) }
        if self[n].category == "accepted" { return t("track_report_alone") }
        return t(self[n].category == "discarded" ? "history_discarded" : "track_report_failure")
    }
}

extension InspectorTrackReports.Entry {
    func summary(_ t: InspectorText) -> String {
        if category == "error" { return t.eventName(outcome) + (code.map { " · "+$0 } ?? "") }
        let name = source?.lowercased() == "network" ? t("track_network_unspecified") : InspectorHistoryText(t:t).source(source)
        if category == "discarded" { return (source == nil ? "" : name+"  ·  ")+t.historyOutcome(outcome) }
        return name + (accuracy.map { String(format:"  ·  ±%.1f m",locale:t.locale,$0) } ?? "")
    }
}
