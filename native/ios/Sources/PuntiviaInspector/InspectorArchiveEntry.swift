import SwiftUI

/// Stable column widths let the eye scan times and names across unlike kinds of evidence.
@MainActor struct InspectorArchiveEntry: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let summary: InspectorSavedHistory.Summary
    let start: Int64
    var name: String?
    var navigable = false
    var busy = false
    var pinned = false
    var match: String?
    @Environment(\.sizeCategory) private var sizeCategory
    private var text: InspectorHistoryText { .init(t:t) }
    private var compact: Bool { sizeCategory > .large || UIScreen.main.bounds.width < 365 }
    private var failed: Bool { summary.category == "error" || summary.outcome == "failed" }
    private var tone: Color { failed ? UI.color(.pvBad) : UI.color(.pvEtch) }
    private var kind: String { t(summary.request ? "archive_request" : "archive_receipt") }

    private var interval: String {
        guard summary.request else { return text.readingTime(start,precise:true) }
        let begin = text.readingTime(start,precise:false)
        guard let end = summary.end else {
            return begin+" · "+t(summary.ongoing ? "archive_open_at_save" : "archive_missing_end")
        }
        let day = text.date(end)
        let prefix = day == text.date(start) ? "" : String(day.suffix(5))+" "
        let precise = start/1000 == end/1000
        return text.readingTime(start,precise:precise)+" – "+prefix+text.readingTime(end,precise:precise)
    }

    private var title: String { name ?? summary.caption(t) }

    private var breakdown: Bool { summary.request && summary.skipped > 0 && summary.skipped >= summary.used }
    private var count: String { String(format:t(summary.count == 1 ? "archive_one_count":"archive_count"),summary.count) }

    private var facts: String {
        if !summary.request {
            let value = t("history_"+summary.category)
            if let source = summary.source, name != nil || summary.category != "accepted" {
                return value+" · "+text.source(source)
            }
            return value
        }
        if summary.count == 0 { return t(summary.total == 0 ? "archive_no_reports":"archive_no_details") }
        var labels = [count]
        if summary.same { labels.append(t("reading_same")) }
        if summary.skipped > 0 { labels.append(String(format:t("archive_skip"),summary.skipped)) }
        let errors = summary.count-summary.used-summary.skipped
        if errors > 0 { labels.append(String(format:t("archive_error"),errors)) }
        if labels.count == 1, summary.count == 1, let source = summary.source { labels.append(text.source(source)) }
        return labels.joined(separator:" · ")
    }

    var body: some View {
        HStack(spacing:compact ? 10 : 15) {
            ArchiveMark(summary:summary,t:t).frame(width:compact ? 76 : 94,height:78)
            VStack(alignment:.leading,spacing:5) {
                HStack {
                    Text(kind).font(UI.font(12,.semibold)).foregroundColor(tone).tracking(0.6)
                    if pinned { InspectorPinSymbol(t:t) }
                    Spacer(minLength:6)
                    if !navigable || breakdown {
                        Text(navigable ? count : text.date(start)).monospacedDigit().font(UI.font(12,.medium))
                            .foregroundColor(UI.color(.pvSub))
                    }
                    if busy { ProgressView() }
                    else if navigable {
                        Image(systemName:"chevron.right").font(.system(size:12,weight:.medium)).foregroundColor(UI.color(.pvSub))
                    }
                }
                Text(title).font(UI.font(17,.semibold)).lineLimit(navigable ? 2 : nil)
                    .fixedSize(horizontal:false,vertical:true)
                Text(interval).font(UI.font(12)).monospacedDigit().foregroundColor(UI.color(.pvSub))
                if breakdown {
                    let accepted = Text(String(format:t("archive_used"),summary.used)).foregroundColor(RequestSignal.used)
                    let skipped = Text(String(format:t("archive_skip"),summary.skipped)).foregroundColor(RequestSignal.skipped)
                    let errors = summary.count-summary.used-summary.skipped
                    let details = accepted + Text("    ") + skipped
                    Group {
                        if errors > 0 {
                            details + Text("    ") + Text(String(format:t("archive_error"),errors)).foregroundColor(RequestSignal.error)
                        } else { details }
                    }.font(UI.font(13,.medium)).monospacedDigit().fixedSize(horizontal:false,vertical:true)
                    if !navigable { Text(count).font(UI.font(12)).foregroundColor(UI.color(.pvSub)) }
                } else {
                    Text(facts).font(UI.font(13,.medium)).monospacedDigit().foregroundColor(failed ? tone : UI.color(.pvInk))
                        .fixedSize(horizontal:false,vertical:true)
                }
                if let match, !title.contains(match), !facts.contains(match) {
                    Text(match).font(UI.font(12,.semibold)).foregroundColor(UI.color(.pvEtch))
                }
            }.frame(maxWidth:.infinity,alignment:.leading)
        }.multilineTextAlignment(.leading).padding(.vertical,navigable ? 16 : 4)
            .contentShape(Rectangle()).accessibilityElement(children:.combine)
    }
}

@MainActor struct ArchiveMark: View {
    typealias UI = InspectorToolComponents
    let summary: InspectorSavedHistory.Summary
    let t: InspectorText
    var compact = false
    var body: some View {
        if let marks = summary.marks, marks.count >= 128, summary.count > 0 {
            if summary.skipped > 0 && summary.skipped >= summary.used {
                distribution(marks)
            } else if summary.same {
                ZStack {
                    distribution(marks).frame(height:22).offset(y:27)
                    stationary.offset(y:-9)
                }
            } else if let sketch = try? InspectorRecordingPreview(distance:nil,data:Array(marks)), sketch.points > 0 {
                InspectorRecordingMarks(preview:sketch)
            } else { distribution(marks) }
        } else {
            let failed = summary.outcome == "failed" || summary.category == "error"
            let ink = failed ? UI.color(.pvBad) : RequestSignal.used
            VStack(spacing:3) {
                if let code = summary.code, failed {
                    Text(code).font(UI.numericSerif(compact ? 18:30)).lineLimit(1).minimumScaleFactor(0.5)
                } else if let accuracy = summary.accuracy {
                    Text("±"+String(format:"%.1f",accuracy)).font(UI.numericSerif(compact ? 17:25)).lineLimit(1).minimumScaleFactor(0.6)
                    Text(compact && !t.usesChineseLabels ? "m":t("archive_accuracy")+" · m")
                        .font(UI.font(compact ? 10:11,.medium))
                        .lineLimit(1).minimumScaleFactor(0.75)
                } else if summary.request && summary.total == 0 {
                    Text("0").font(UI.numericSerif(compact ? 21:34))
                } else {
                    Image(systemName:failed ? "exclamationmark.circle":"waveform.path")
                        .font(.system(size:24,weight:.regular))
                }
            }.foregroundColor(ink).background(
                RadialGradient(colors:[ink.opacity(0.11),.clear],center:.center,startRadius:0,endRadius:compact ? 24:36)
                    .frame(width:compact ? 48:76,height:compact ? 44:76))
        }
    }

    // A registration mark has no distance scale. The strip below it retains every time bin.
    private var stationary: some View {
        Canvas { c,size in
            let ink = RequestSignal.used
            c.translateBy(x:size.width/2,y:size.height/2)
            c.fill(Path(ellipseIn:.init(x:-27,y:-27,width:54,height:54)),with:
                .radialGradient(.init(colors:[ink.opacity(0.24),.clear]),center:.zero,startRadius:0,endRadius:27))
            for _ in 0..<4 {
                c.rotate(by:.degrees(90))
                c.fill(Path(roundedRect:.init(x:-0.8,y:10,width:1.6,height:9),cornerRadius:0.8),with:.color(ink.opacity(0.74)))
                var arc = Path()
                arc.addArc(center:.zero,radius:15,startAngle:.degrees(13),endAngle:.degrees(77),clockwise:false)
                c.stroke(arc,with:.color(ink.opacity(0.4)),lineWidth:1)
            }
            c.stroke(Path(ellipseIn:.init(x:-6,y:-6,width:12,height:12)),with:.color(ink.opacity(0.55)),lineWidth:1)
            c.fill(Path(ellipseIn:.init(x:-3.4,y:-3.4,width:6.8,height:6.8)),with:.color(ink))
        }
    }

    private func distribution(_ marks: Data) -> some View {
        Canvas { c,size in
            let unit = size.width/32, y = size.height/2
            c.fill(Path(CGRect(x:0,y:y-0.5,width:size.width,height:1)),with:.color(Color(uiColor:.pvLine)))
            for i in 0..<32 {
                let j = 4*i, x = (CGFloat(i)+0.5)*unit
                let used = Int(marks[j]&63)+Int(marks[j+2]&63)
                let skip = Int(marks[j+1])+Int(marks[j+3])
                for (count,side,tone) in [(used,-1.0,RequestSignal.used),(skip,1.0,RequestSignal.skipped)] where count > 0 {
                    let h = min(y-2,(y-2)*(0.20+0.15*log2(CGFloat(count)+1)))
                    let box = CGRect(x:x-unit*0.33,y:side > 0 ? y+1 : y-h-1,width:unit*0.66,height:h)
                    c.fill(Path(roundedRect:box,cornerRadius:1),with:.linearGradient(
                        .init(colors:[tone.opacity(0.3),tone]),startPoint:.init(x:x,y:y),endPoint:.init(x:x,y:y+side*h)))
                }
                if (marks[j]|marks[j+2]) & 64 != 0 {
                    c.fill(Path(ellipseIn:CGRect(x:x-1.5,y:y-1.5,width:3,height:3)),with:.color(RequestSignal.error))
                }
            }
        }.accessibilityHidden(true)
    }
}
