import SwiftUI

@MainActor struct InspectorRequestContext: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let evidence: InspectorRequestEvidence
    let animate: Bool
    let openReports: (Bool) -> Void
    private var text: InspectorHistoryText { .init(t:t) }
    private var scope: InspectorHistoryFilter { evidence.link.filter }
    private var count: Int { evidence.total.count }
    private var ink: Color { UI.color(.pvInk) }
    private var sub: Color { UI.color(.pvSub) }
    private var blue: Color { InspectorRequestDistribution.blue }
    private var conditions: String {
        var parts = [HistoryCondition.summary(scope,t)]
        if case .source(let key) = scope.focus { parts.append(key.isEmpty ? t("request_no_source") : text.source(key)) }
        if scope.task != nil { parts.append(t("request_task_scope")) }
        return parts.filter { !$0.isEmpty }.joined(separator:" · ")
    }
    var body: some View {
        VStack(alignment:.leading,spacing:0) {
            HStack(spacing:10) {
                VStack(alignment:.leading,spacing:4) {
                    Text(text.summary(evidence.request)).font(UI.font(14,.medium))
                    if count > 0 {
                        HStack(alignment:.firstTextBaseline,spacing:8) {
                            Text(String(count)).font(UI.numericSerif(42)).monospacedDigit().fixedSize()
                            Text(t(count == 1 ? "request_kept_one" : "request_kept")).font(UI.font(13)).foregroundColor(sub)
                        }
                    } else {
                        Text(t(evidence.request.fields["callbackCount"] == "0" ? "request_no_reports" : "reading_no_detail"))
                            .font(UI.font(15,.medium)).padding(.vertical,6)
                    }
                    if let total = evidence.request.fields["callbackCount"].flatMap(Int.init), total > count {
                        Text(String(format:t("capture_partial"),total,count)).font(UI.font(12)).foregroundColor(sub)
                    }
                    if evidence.card?.samePosition == true { Text(t("reading_same")).font(UI.font(12)).foregroundColor(sub) }
                }.frame(maxWidth:.infinity,alignment:.leading)
                if let card = evidence.card, card.preview.points > 1 {
                    InspectorRecordingMarks(preview:card.preview).frame(width:114,height:86)
                }
            }.padding(.top,4)
            if count > 0 {
                if evidence.hasDistribution {
                    InspectorRequestDistribution(evidence:evidence,animate:animate)
                    HStack {
                        Text(clock(evidence.start))
                        Spacer()
                        Text(clock(evidence.end))
                    }.font(UI.font(11,.medium)).monospacedDigit().foregroundColor(sub)
                }
                labels.padding(.vertical,12)
            }
            if evidence.link.anchor == nil, let time = evidence.onlyTime {
                Text(t("request_receipt_time") + " · " + text.readingTime(time,precise:true))
                    .font(UI.font(13,.medium)).foregroundColor(sub).padding(.bottom,10)
            }
            if evidence.link.anchor != nil {
                let value = evidence.anchorTime.map { t("request_anchor") + " · " + text.readingTime($0,precise:true) }
                    ?? t("request_anchor_lost")
                Text(value).font(UI.font(13,.medium)).foregroundColor(blue).padding(.bottom,10)
            }
            if evidence.link.narrowed { action(true) }
            action(false)
        }.foregroundColor(ink).multilineTextAlignment(.leading).inspectorReadingFace()
    }
    private func clock(_ ms: Int64) -> String {
        if text.date(evidence.start) != text.date(evidence.end) { return InspectorHistoryActivity.date(ms,"MM/dd HH:mm:ss") }
        return text.readingTime(ms,precise:evidence.end-evidence.start < 1000)
    }
    private var labels: some View {
        let items = [(evidence.total.used,"reading_used",RequestSignal.used),
                     (evidence.total.skipped,"reading_skipped",RequestSignal.skipped),
                     (evidence.total.errors,"reading_error",RequestSignal.error)].filter { $0.0 > 0 }
        return items.enumerated().reduce(Text("")) { previous, pair in
            previous + Text((pair.offset == 0 ? "" : "    ") +
                String(format:t(pair.element.1),pair.element.0)).foregroundColor(pair.element.2)
        }.font(UI.font(13,.semibold)).monospacedDigit().fixedSize(horizontal:false,vertical:true)
    }
    private func action(_ matching: Bool) -> some View {
        let amount = matching ? evidence.hits.count : count
        let title = t(matching ? "request_hits" : "request_all_reports")
        return VStack(spacing:0) {
            UI.separator(inset:0)
            Button { openReports(matching) } label: {
                HStack(spacing:10) {
                    VStack(alignment:.leading,spacing:4) {
                        Text(title).font(UI.font(15,.medium))
                        if matching && !conditions.isEmpty {
                            Text(conditions).font(UI.font(12)).foregroundColor(sub)
                        }
                    }
                    Spacer(minLength:0)
                    Text(String(amount)).font(UI.numericSerif(21)).monospacedDigit().fixedSize()
                    if amount > 0 { Image(systemName:"chevron.right").font(.system(size:12,weight:.medium)) }
                }.frame(minHeight:48).padding(.vertical,4).contentShape(Rectangle())
            }.buttonStyle(InspectorRowStyle()).disabled(amount == 0)
                .foregroundColor(amount == 0 ? sub : matching ? blue : ink)
                .accessibilityIdentifier(matching ? "puntivia.historyRequestMatches" : "puntivia.historyRequestSamples")
                .accessibilityValue(String(amount))
        }
    }
}

/// Keep the current receipt at the same instant on each actual parent clock.
@MainActor struct InspectorReceiptParents: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let record: InspectorHistoryRecord
    let parents: [InspectorRequestEvidence]
    let captures: [String:InspectorCaptureLinks.Match]
    let tasks: [InspectorBackgroundTask.Run]
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var joined = false
    let canReturn: (String) -> Bool
    let openParent: (InspectorRequestEvidence) -> Void
    private var text: InspectorHistoryText { .init(t:t) }
    private var count: Int? { record.fields["requestIDs"].map { Set($0.split(separator:"\n")).count } }

    var body: some View {
        let multiple = parents.count > 1
        VStack(alignment:.leading,spacing:0) {
            UI.section(t("request_report_links"),aside:parents.isEmpty ? nil : text.readingTime(record.receivedAtMs,precise:true))
            if parents.isEmpty {
                let key = count == nil ? "request_link_unknown" : count == 0 ? "request_link_absent" : "request_link_only"
                Text(t(key)).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
            } else {
                ForEach(parents) { parent in
                    let returning = canReturn(parent.id)
                    let link = captures[parent.id]
                    let task = tasks.first(where:{ $0.request == parent.id })
                    Button { openParent(parent) } label: {
                        VStack(alignment:.leading,spacing:5) {
                            HStack(spacing:8) {
                                Text(title(parent,link,task)).font(UI.font(15,.semibold))
                                    .frame(maxWidth:.infinity,alignment:.leading)
                                if returning {
                                    Text(t("request_return")).font(UI.font(12,.medium))
                                        .multilineTextAlignment(.trailing).foregroundColor(UI.color(.pvAccent))
                                }
                                Image(systemName:returning ? "arrow.uturn.backward" : "chevron.right")
                                    .font(.system(size:12,weight:.medium))
                                    .foregroundColor(UI.color(returning ? .pvAccent : .pvSub))
                            }
                            Text(text.date(parent.request.receivedAtMs,precise:true) + " · " + text.status(parent.request))
                                .font(UI.font(12)).monospacedDigit().foregroundColor(UI.color(.pvSub))
                            if let link {
                                let role = link.capture.parts.count > 1 ? link.capture.label(link.index,t)+" · " : ""
                                Text(role + t(link.retained ? "capture_saved" : "capture_unverified"))
                                    .font(UI.font(13,.medium)).foregroundColor(UI.color(.pvEtch))
                                    .accessibilityIdentifier("puntivia.captureOwner")
                            }
                            if let task, task.id == record.fields["backgroundTaskID"] {
                                Text(receiptPhase(task)).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvEtch))
                                    .accessibilityIdentifier("puntivia.captureTaskOwner")
                            }
                            if parent.hasDistribution {
                                InspectorRequestDistribution(evidence:parent,compact:true,animate:multiple,connected:multiple)
                            }
                        }.padding(.vertical,11).frame(minHeight:56)
                         .padding(.leading,multiple ? 26 : 0).contentShape(Rectangle())
                         .background(alignment:.leading) {
                             if multiple { branch(first:parent.id == parents.first?.id,last:parent.id == parents.last?.id,plot:parent.hasDistribution) }
                         }
                    }.buttonStyle(InspectorRowStyle()).multilineTextAlignment(.leading)
                        .accessibilityIdentifier("puntivia.historyParent."+parent.id)
                }
                if let count, count > parents.count {
                    Text(t("request_link_lost")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                }
            }
            ForEach(captures.keys.sorted().filter { key in !parents.contains(where:{ $0.id == key }) },id:\.self) { key in
                if let match = captures[key], match.retained {
                    Text(String(format:t("capture_in_archive"),match.capture.name(t))+" · "+t("capture_saved"))
                        .font(UI.font(13,.medium)).foregroundColor(UI.color(.pvEtch))
                }
            }
        }.onAppear {
            if !reduced { withAnimation(.easeOut(duration:0.36)) { joined = true } }
        }
    }

    private func title(_ parent: InspectorRequestEvidence,_ link: InspectorCaptureLinks.Match?,
                       _ task: InspectorBackgroundTask.Run?) -> String {
        if let link {
            if let name = link.capture.item.name { return String(format:t("capture_in_archive"),name) }
            return t("recording_title")
        }
        return task == nil ? text.summary(parent.request) : t("access_background_title")
    }

    private func receiptPhase(_ task: InspectorBackgroundTask.Run) -> String {
        let time = record.receivedAtMs
        guard let visibility = task.visibility, visibility.knownFrom <= time, Int64(task.started) <= time,
              task.ended.map({ Double(time) <= $0 }) ?? true else { return t("capture_in_task") }
        return t(visibility.hidden(at:time) ? "capture_receipt_back" : "capture_receipt_front")
    }

    private func branch(first: Bool,last: Bool,plot: Bool) -> some View {
        Canvas { c,size in
            // The compact signal is centered 16 pt above its 11 pt bottom inset.
            let y = plot ? size.height-27 : size.height/2
            let ink = InspectorRequestDistribution.blue
            var trunk = Path()
            trunk.move(to:.init(x:6,y:first ? 5 : 0))
            trunk.addLine(to:.init(x:6,y:last ? y-11 : size.height))
            trunk.move(to:.init(x:6,y:y-11))
            trunk.addQuadCurve(to:.init(x:17,y:y),control:.init(x:6,y:y))
            if plot { trunk.addLine(to:.init(x:26,y:y)) }
            c.stroke(trunk,with:.color(ink.opacity(0.54)),lineWidth:1.2)
            if first { c.fill(Path(ellipseIn:CGRect(x:2.6,y:2,width:6.8,height:6.8)),with:.color(ink)) }
        }.frame(width:26).accessibilityHidden(true)
            .mask(Rectangle().scaleEffect(x:1,y:joined || reduced ? 1 : 0,anchor:.top))
    }
}
