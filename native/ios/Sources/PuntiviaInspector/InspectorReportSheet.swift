import SwiftUI

/// A persisted recording has its own record identities, retention and saved configuration.
@MainActor enum InspectorReportSource {
    case history(InspectorHistory)
    case recording(InspectorRecording, InspectorRecordingIndex)

    func observation(_ number: Int, _ id: String,
                     completion: @escaping (Result<InspectorHistoryRecord?,Error>) -> Void) {
        switch self {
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
    var background: Background?
    var returnToPeriods: (() -> Void)?


    @State private var tracing = false
    @State private var entire = false
    @State private var page = 0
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
        return browsing ? -(scope.lowerBound + page * InspectorTrackReports.pageSize) : 0
    }
    private var navigateBack: (() -> Void)? {
        if current == nil && !tracing { return returnToPeriods }
        return { back() }
    }

    var body: some View {
        InspectorSheet(t:t,title:title,close:close,readingSection:section,readingBack:navigateBack,tallReading:browsing) {
            reading
        }
    }

    @ViewBuilder private var reading: some View {
        if let current {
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
            turn(0)
        }
    }

    private var comparison: some View {
        VStack(alignment:.leading,spacing:10) {
            ForEach(readings.indices,id:\.self) { i in
                let row = readings[i]
                switch row.kind {
                case .heading:
                    Text(row.text).font(UI.font(15,.semibold)).foregroundColor(UI.color(.pvEtch)).padding(.top,4)
                case .trace:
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

    private func turn(_ page: Int) {
        bookmark = nil
        self.page = page
        opened.removeAll()
    }

    private var timeline: some View {
        let span = reports.page(scope,index:page)
        let dates = reports.spansDays(span)
        return ScrollViewReader { reader in
            VStack(alignment:.leading,spacing:0) {
                if let background {
                    let data = background.snapshot
                    let scope = background.selection.map { data.periods[$0] } ?? data.entire
                    Text(background.title).font(UI.font(13, .semibold)).foregroundColor(UI.color(.pvEtch))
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
                    HStack(spacing:8) {
                        Text(scope.count == 1 ? t("track_report_single") : String(format:t("track_report_range"),scope.lowerBound,scope.upperBound))
                            .font(UI.font(15,.semibold)).foregroundColor(UI.color(.pvEtch))
                        Spacer(minLength:0)
                        if let focus {
                            Button {
                                turn(entire ? 0 : (focus.lowerBound-1)/InspectorTrackReports.pageSize)
                                entire.toggle()
                            } label: {
                                Text(entire ? t(focus.count == 1 ? "track_point_selected" : evidence != nil ? comparisonTitle : "track_report_pair") : t("track_report_all")+" · \(reports.count)")
                                    .font(UI.font(13,.semibold)).padding(.horizontal,12).frame(minHeight:44)
                                    .modifier(InspectorButtonSurface(elevation:.navigation))
                            }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackReportAll")
                        }
                    }.padding(.bottom,12)
                }
                summary
                UI.rule
                if scope.count > InspectorTrackReports.pageSize { pager("trackReport") }
                ForEach(reports.rows(span),id:\.lowerBound) { run in
                    if run.count > 1 {
                        bundle(run)
                    }
                    if run.count == 1 || opened.contains(run.lowerBound) {
                        ForEach(Array(run),id:\.self) { n in
                            report(n,dates:dates).id("row\(n)")
                        }
                    }
                }
                Text(t(background?.selection == nil ? "track_report_notice" : "background_reports_order")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.top,14)
                    .fixedSize(horizontal:false,vertical:true)
                if scope.count > InspectorTrackReports.pageSize { pager("trackReportFooter") }
            }.monospacedDigit().onAppear {
                if let bookmark, bookmark > span.lowerBound {
                    reader.scrollTo("row\(bookmark)",anchor:.center)
                }
            }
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
        let size = InspectorTrackReports.pageSize
        return InspectorPagination(t:t,page:page,pages:(scope.count+size-1)/size,id:id,jump:turn)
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
            }.padding(.vertical,12).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.trackReportGroup.\(first)")
    }

    private func report(_ n: Int,dates: Bool) -> some View {
        let entry = reports[n]
        let status = reports.label(n,t:t)
        let color: UIColor = entry.category == "error" ? .pvDestructive : entry.category == "accepted" ? .pvEtch : .pvSub
        return Button { current = n } label: {
            HStack(alignment:.top,spacing:10) {
                VStack(alignment:.leading,spacing:6) {
                    HStack(alignment:.firstTextBaseline) {
                        Text("#\(n)").foregroundColor(UI.color(.pvSub))
                        Text(status).foregroundColor(UI.color(color))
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
                        let center = CGPoint(x:6,y:22)
                        ctx.fill(Path(CGRect(x:5.5,y:0,width:1,height:size.height)),with:.color(UI.color(.pvLine)))
                        let dot = Path(ellipseIn:CGRect(x:2.5,y:center.y-3.5,width:7,height:7))
                        ctx.fill(dot,with:.color(UI.color(entry.category == "discarded" ? .pvSurface : color)))
                        ctx.stroke(dot,with:.color(UI.color(color)),lineWidth:1.3)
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
