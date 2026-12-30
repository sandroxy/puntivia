import SwiftUI

/// The reading unit changes below the chart. Neither the chart nor its selection is replaced.
@MainActor struct InspectorHistoryUnits: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    @ObservedObject var history: InspectorHistoryQuery

    var body: some View {
        HStack(spacing: 16) {
            unit(true,history.page.reading?.total ?? 0)
            unit(false,history.filteredCount)
        }.padding(.top,8)
    }

    private func unit(_ request: Bool, _ count: Int) -> some View {
        let selected = history.byRequest == request
        let ink = UI.color(selected ? .pvAccent : .pvSub)
        let title = t(request ? "reading_requests" : "reading_reports")
        return Button {
            history.byRequest = request
        } label: {
            HStack(spacing: 6) {
                Text(title).font(UI.font(15,.semibold)).fixedSize(horizontal:false,vertical:true)
                Spacer(minLength:0)
                Text(observationCountLabel(count)).font(UI.numericSerif(22)).monospacedDigit()
                    .lineLimit(1).minimumScaleFactor(0.75).layoutPriority(1)
            }.padding(.horizontal,4).foregroundColor(ink)
             .frame(maxWidth:.infinity,minHeight:48)
             .overlay(alignment:.bottom) {
                 Capsule().fill(selected ? ink : UI.color(.pvLine)).frame(height:selected ? 2 : 1)
             }
             .contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle())
            .accessibilityLabel(title).accessibilityValue(String(count))
            .accessibilityAddTraits(selected ? .isSelected : [])
            .accessibilityIdentifier(request ? "puntivia.historyByRequest" : "puntivia.historyByReport")
    }
}

/// A request has its own lifetime. The two strips refer to retained positions and receipts, never a filtered path.
@MainActor struct InspectorRequestEntry: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let card: InspectorRequestReading.Card
    let matched: Int?
    let sameSecond, last: Bool
    var from, until: Int64?
    private var r: InspectorHistoryRecord { card.request }
    private var text: InspectorHistoryText { .init(t:t) }
    private var multiple: Bool { card.retained > 1 }
    private var sketch: Bool { card.preview.points > 1 }
    private var main: Color { UI.color(.pvInk) }
    private var sub: Color { UI.color(.pvSub) }
    private var accent: Color { UI.color(.pvAccent) }
    private var failed: Bool { r.outcome == "failed" }
    private var mode: String {
        t(r.fields["origin"] == "map" ? "reading_map" : "reading_caller")
            + " · " + t(r.fields["profile"] == "single" ? "profile_once" : "profile_watch")
    }
    private var state: String {
        if failed, r.fields["errorCode"] == "timeout", r.fields["errorStage"] == "firstFix" { return t("first_timeout") }
        return text.status(r) + (failed ? (r.fields["nativeCode"].map { " · "+$0 } ?? "") : "")
    }
    private var elapsed: String? {
        guard let end = r.fields["endedAtMs"].flatMap(Int64.init), end >= r.receivedAtMs else { return nil }
        let ms = end - r.receivedAtMs
        if ms < 1000 { return "\(ms) ms" }
        if ms < 60000 { return String(format:"%.1f s",Double(ms)/1000) }
        let seconds = ms / 1000
        if seconds < 3600 { return String(format:t("reading_minutes"),Int(seconds/60),Int(seconds%60)) }
        return String(format:t("reading_hours"),Int(seconds/3600),Int(seconds/60%60))
    }
    private var mismatch: Bool {
        guard let value = r.fields["callbackCount"] else { return false }
        return Int(value) != card.retained
    }
    private var unit: String {
        t(mismatch ? "reading_kept" : card.retained == 1 ? "reading_single" : "reading_received")
    }
    private var context: String {
        var parts = [mode]
        if card.samePosition { parts.append(t("reading_same")) }
        if card.retained == 1, card.accepted == 1 {
            if let source = card.source { parts.append(t.observationCaption(source.lowercased())) }
            if let value = card.accuracy { parts.append(String(format:"±%.1f m",locale:t.locale,value)) }
        }
        if card.retained == 0, r.fields["callbackCount"] != "0" { parts.append(t("reading_no_detail")) }
        return parts.joined(separator:" · ")
    }
    private var details: Text {
        var labels = [(String, Color)]()
        if mismatch, let count = r.fields["callbackCount"] { labels.append((String(format:t("reading_total"),count),sub)) }
        if multiple && card.accepted > 0 { labels.append((String(format:t("reading_used"),card.accepted),RequestSignal.used)) }
        if card.discarded > 0 { labels.append((String(format:t("reading_skipped"),card.discarded),RequestSignal.skipped)) }
        let errors = card.retained-card.accepted-card.discarded
        if errors > 0 { labels.append((String(format:t("reading_error"),errors),RequestSignal.error)) }
        if let from, r.receivedAtMs < from { labels.append((t("history_span_earlier"),accent)) }
        if let matched {
            let title = matched == 0 && (from != nil || until != nil)
                ? t("history_span_no_receipt") : String(format:t("reading_matched"),matched)
            labels.append((title,accent))
        }
        return labels.enumerated().reduce(Text("")) { prior,item in
            prior + Text((item.offset > 0 ? "    " : "") + item.element.0).foregroundColor(item.element.1)
        }
    }
    private func time(_ compact: Bool) -> some View {
        Text(text.readingTime(r.receivedAtMs,precise:sameSecond)).font(UI.numericSerif(compact ? 18 : 22))
            .monospacedDigit().lineLimit(1).minimumScaleFactor(0.74)
    }
    @ViewBuilder private var duration: some View {
        if let elapsed {
            Text(elapsed).font(UI.font(12,.medium)).monospacedDigit().foregroundColor(sub)
                .lineLimit(1).minimumScaleFactor(0.74)
        }
    }
    private func quantity(_ compact: Bool) -> some View {
        Text(observationCountLabel(card.retained)).font(UI.numericSerif(multiple && !compact ? 28 : 21))
            .monospacedDigit().lineLimit(1).minimumScaleFactor(0.74)
    }
    private var measure: some View {
        Text(unit).font(UI.font(12,.medium)).lineLimit(1).minimumScaleFactor(0.74)
    }
    private func header(stacked: Bool) -> some View {
        HStack(spacing:8) {
            if stacked {
                VStack(alignment:.leading,spacing:2) { time(true); duration }
            } else {
                time(false)
                duration
            }
            RequestSignal(card:card,compact:true,from:from,until:until)
                .frame(minWidth:card.arrival == nil ? 0 : 30,maxWidth:.infinity).frame(height:18)
            Group {
                if stacked {
                    VStack(alignment:.trailing,spacing:2) { quantity(true); measure }
                } else {
                    HStack(alignment:.firstTextBaseline,spacing:4) { quantity(false); measure }
                }
            }.foregroundColor(card.retained == 0 ? sub : main)
            Image(systemName:"chevron.right").font(.system(size:11,weight:.medium)).foregroundColor(sub)
                .accessibilityHidden(true)
        }
    }

    var body: some View {
        VStack(alignment:.leading,spacing:6) {
            if #available(iOS 16, *) {
                ViewThatFits(in:.horizontal) {
                    header(stacked:false)
                    header(stacked:true)
                }
            } else {
                header(stacked:sameSecond || card.retained >= 1000)
            }
            HStack(spacing:10) {
                VStack(alignment:.leading,spacing:4) {
                    Text(context + " · " + state).font(UI.font(13))
                        .foregroundColor(failed ? UI.color(.pvBad) : sub).fixedSize(horizontal:false,vertical:true)
                    if multiple {
                        RequestSignal(card:card,compact:false,from:from,until:until).frame(height:32)
                    }
                    if multiple || card.discarded > 0 || card.retained > card.accepted || matched != nil || mismatch {
                        details.font(UI.font(13,.medium)).monospacedDigit().fixedSize(horizontal:false,vertical:true)
                    }
                }.frame(maxWidth:.infinity, alignment:.leading)
                if sketch {
                    InspectorRecordingMarks(preview:card.preview).frame(width:88,height:68)
                }
            }
        }.foregroundColor(main).multilineTextAlignment(.leading)
         .padding(.vertical,multiple ? 14 : 11).contentShape(Rectangle())
         .overlay(alignment:.bottom) { if !last { UI.separator(inset:0) } }
    }
}

/// A single receipt is located within its known lifetime. Multiple receipts share a clock;
/// used and unused samples grow on opposite sides, with no interpolation across empty bins.
private struct RequestSignal: View {
    let card: InspectorRequestReading.Card
    let compact: Bool
    let from, until: Int64?
    static let used = Color(uiColor:.themed(0x126b59,0x89dfc1))
    static let skipped = Color(uiColor:.themed(0x914807,0xf3b377))
    static let error = Color(uiColor:.themed(0xa12f31,0xff9084))

    var body: some View {
        Canvas { c,size in
            let y = size.height/2, width = size.width
            guard width > 24 else { return }
            func dot(_ x: CGFloat, _ dy: CGFloat, _ radius: CGFloat, _ ink: Color) {
                let box = CGRect(x:x-radius,y:dy-radius,width:radius*2,height:radius*2)
                c.fill(Path(ellipseIn:box),with:.color(ink))
            }
            let rule = Color(uiColor:.pvLine)
            if let timing = card.timing, !compact || card.arrival != nil {
                let lo = from.map(timing.fraction) ?? 0, hi = until.map(timing.fraction) ?? 1
                if (lo > 0 || hi < 1) && hi > lo {
                    let edge: CGFloat = compact ? 4 : 0, extent = width-2*edge, h: CGFloat = compact ? 8 : 15
                    let start = edge+CGFloat(lo)*extent, end = edge+CGFloat(hi)*extent
                    let blue = Color(uiColor:.themed(0x2c6684,0x92caee))
                    let band = CGRect(x:start,y:y-h,width:end-start,height:2*h)
                    c.fill(Path(roundedRect:band,cornerRadius:3),with:.color(blue.opacity(0.13)))
                    for x in [start,end] where x > edge && x < width-edge {
                        c.fill(Path(CGRect(x:x-0.6,y:y-h,width:1.2,height:2*h)),with:.color(blue.opacity(0.56)))
                    }
                }
            }
            if compact {
                guard let fraction = card.arrival else { return }
                let ink = card.accepted > 0 ? Self.used : card.discarded > 0 ? Self.skipped : Self.error
                let x = 4 + (width-8)*CGFloat(fraction)
                c.fill(Path(CGRect(x:4,y:y-0.5,width:width-8,height:1)),with:.color(rule))
                c.fill(Path(CGRect(x:4,y:y-0.65,width:x-4,height:1.3)),
                       with:.linearGradient(.init(colors:[ink.opacity(0.15),ink]),startPoint:.init(x:0,y:y),endPoint:.init(x:x,y:y)))
                dot(x,y,7,ink.opacity(0.12))
                dot(x,y,3.3,ink)
                dot(x,y,1.25,Color(uiColor:.pvEnvironmentTop))
                return
            }
            let step = width/CGFloat(InspectorRecordingPreview.bins)
            c.fill(Path(CGRect(x:0,y:y-0.5,width:width,height:1)),with:.color(rule))
            func pulse(_ n: Int, _ x: CGFloat, _ side: CGFloat, _ ink: Color) {
                if n == 0 { return }
                let h = min(13,4.2+2*log2(CGFloat(n+1)))
                let w = min(3,step*0.76)
                let tip = y+side*(h+1)
                let base = y+side
                let box = CGRect(x:x-w/2,y:min(tip,base),width:w,height:h)
                c.fill(Path(roundedRect:box,cornerRadius:w/2),
                       with:.linearGradient(.init(colors:[ink.opacity(0.32),ink]),startPoint:.init(x:x,y:base),endPoint:.init(x:x,y:tip)))
                if step > 3.8 { dot(x,tip-side,1.35,ink) }
            }
            for i in 0..<InspectorRecordingPreview.bins {
                let flags = card.preview.data[2*i], x = (CGFloat(i)+0.5)*step
                pulse(Int(flags & 63),x,-1,Self.used)
                pulse(Int(card.preview.data[2*i+1]),x,1,Self.skipped)
                if flags & InspectorRecordingPreview.error != 0 { dot(x,y,2,Self.error) }
            }
        }.accessibilityHidden(true)
    }
}
