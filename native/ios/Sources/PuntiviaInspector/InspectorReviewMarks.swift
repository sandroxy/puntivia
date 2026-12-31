import SwiftUI
import SQLite3
import PuntiviaLocation

/// The target is fixed by the archive that opened the player, never by the active tab.
@MainActor struct InspectorReviewContext {
    let archive: InspectorRecording
    let runtime: PuntiviaLocation
    let t: InspectorText
    let target: InspectorReviewMark.Target

    init(_ owner: PuntiviaInspectorController, _ target: InspectorReviewMark.Target) {
        archive = owner.recording
        runtime = owner.runtime
        t = owner.copy
        self.target = target
    }
}

extension InspectorReviewMark {
    func evidence(_ reports: InspectorTrackReports,_ t: InspectorText) -> String {
        let single = first == last
        var parts = [single ? t("review_report")+" #\(first)" : t("review_reports")+" #\(first) → #\(last)"]
        if last-first>1 {
            let counts = reports.counts((first+1)...(last-1))
            var between = [String]()
            for (n,key) in [(counts.accepted,"used"),(counts.discarded,"skipped"),(counts.failed,"failed")] where n>0 {
                between.append(String(format:t("review_"+key),n))
            }
            parts.append(String(format:t("review_span"),between.joined(separator:" · ")))
        }
        return parts.joined(separator:"  ·  ")
    }
}

/// Let the enclosing reading restore its heading after the keyboard scrolled it offscreen.
struct InspectorMarkEditing: PreferenceKey {
    static let defaultValue = false
    static func reduce(value: inout Bool,nextValue: () -> Bool) { value = value || nextValue() }
}

@MainActor struct InspectorMarkEditor: View {
    typealias UI = InspectorToolComponents
    let context: InspectorMarkSession
    let mark: InspectorReviewMark
    var existing: InspectorReviewMark?
    var changed: (() -> Void)?
    @State private var previous: InspectorReviewMark?
    @State private var editing = false
    @State private var removing = false
    @State private var busy = false
    @State private var loaded = false
    @State private var name = ""
    @State private var error: String?
    private var t: InspectorText { context.t }

    private var archiving: Bool { context.target == nil }
    var body: some View {
        VStack(alignment:.leading,spacing:8) {
            if editing {
                if archiving, let source = context.request {
                    InspectorMarkPreview(source:source,mark:mark,t:t,persistent:context.archive.persistent)
                }
                InspectorInputField(t:t,title:t("review_name"),placeholder:t("review_name"),id:"reviewMarkName",
                                    text:$name,showsLabel:false)
                HStack(spacing:8) {
                    action("cancel","reviewMarkCancel") { editing = false; error = nil }
                    action(archiving ? "review_archive":"review_saved","reviewMarkSave",primary:true) { update(name) }
                }
                if previous != nil {
                    Button {
                        if removing { update(nil) } else { removing = true }
                    } label: {
                        Text(t(removing ? "review_confirm":"review_remove")).font(UI.font(14,.semibold))
                            .foregroundColor(UI.color(.pvBad)).frame(maxWidth:.infinity,minHeight:44)
                    }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.reviewMarkRemove")
                }
            } else if loaded {
                let add = mark.first == mark.last || mark.frame != nil ? "review_add" : "review_pair"
                let key = archiving ? "review_archive" : existing != nil ? "review_rename" : previous != nil ? "review_edit" : add
                Button {
                    name = previous?.name ?? ""
                    removing = false
                    editing = true
                } label: {
                    HStack(spacing:7) {
                        if existing == nil {
                            Image(systemName:previous == nil ? "bookmark" : "bookmark.fill").font(.system(size:15,weight:.medium))
                        }
                        Text(t(key)).font(UI.font(14,.semibold))
                        if existing == nil, let title = previous?.name, !title.isEmpty {
                            Text(title).font(UI.font(13)).lineLimit(1)
                        }
                    }.padding(.horizontal,12).frame(maxWidth:.infinity,minHeight:46)
                        .modifier(InspectorButtonSurface(elevation:.navigation))
                }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.reviewMark")
            } else if error != nil {
                action("retry","reviewMarkRetry",perform:load)
            }
            if let error { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)) }
        }.disabled(busy).preference(key:InspectorMarkEditing.self,value:editing)
            .onAppear { if !loaded && !busy { load() } }
    }

    private func action(_ key: String, _ id: String, primary: Bool = false,
                        perform: @escaping () -> Void) -> some View {
        Button(action:perform) {
            Text(t(key)).font(UI.font(14,.semibold)).frame(maxWidth:.infinity,minHeight:46)
                .modifier(InspectorButtonSurface(primary:primary,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia."+id)
    }

    private func load() {
        guard context.runtime.hasConsent else { return }
        if let existing { previous = existing; loaded = true; return }
        busy = true
        context.load { result in
            guard context.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .success(let marks):
                previous = marks.first(where:mark.matches)
                error = nil
                loaded = true
            case .failure(let issue): error = describe(issue)
            }
        }
    }

    private func describe(_ issue: Error) -> String {
        if issue is InspectorHistoryDatabase.ReceiptsChanged { return t("archive_changed") }
        let fault = issue as NSError
        return fault.domain == "SQLite" && fault.code == SQLITE_FULL ? t("archive_full") : issue.localizedDescription
    }

    private func update(_ value: String?) {
        guard !busy, context.runtime.hasConsent else { return }
        let old = previous
        busy = true
        context.write(mark,replacing:old,name:value) { result in
            guard context.runtime.hasConsent else { return }
            busy = false
            switch result {
            case .failure(let issue): error = describe(issue)
            case .success:
                error = nil
                editing = false
                previous = value.map { text in
                    var item = old ?? mark
                    item.name = text.trimmingCharacters(in:.whitespacesAndNewlines)
                    return item
                }
                context.archive.libraryChanged()
                changed?()
            }
        }
    }
}

@MainActor struct InspectorMarkDirectory: View {
    typealias UI = InspectorToolComponents
    let context: InspectorReviewContext
    let track: InspectorTrack
    let close: () -> Void
    let open: (InspectorReviewMark.Position) -> Void
    @State private var items: [InspectorReviewMark] = []
    @State private var selection: UUID?
    @State private var error: String?
    private var t: InspectorText { context.t }

    var body: some View {
        InspectorSheet(t:t,title:t("review_marks"),close:close,tallReading:true) {
            if let error {
                Text(error).foregroundColor(UI.color(.pvBad))
                Button(t("retry"),action:load)
            } else {
                LazyVStack(alignment:.leading,spacing:0) {
                    ForEach(items) { item in
                        InspectorMarkRow(context:context,track:track,item:item,expanded:selection == item.id,
                                         toggle:{ selection = selection == item.id ? nil : item.id },
                                         changed:load,open:open)
                        if item.id != items.last?.id { UI.rule }
                    }
                }
            }
        }.onAppear(perform:load)
    }

    private func load() {
        guard context.runtime.hasConsent else { return }
        context.archive.access({ try $0.marks(context.target) }) { result in
            guard context.runtime.hasConsent else { return }
            switch result {
            case .failure(let issue): error = issue.localizedDescription
            case .success(let marks):
                error = nil
                items = marks
                if marks.isEmpty { close() }
            }
        }
    }
}

@MainActor private struct InspectorMarkRow: View {
    typealias UI = InspectorToolComponents
    let context: InspectorReviewContext
    let track: InspectorTrack
    let item: InspectorReviewMark
    let expanded: Bool
    let toggle, changed: () -> Void
    let open: (InspectorReviewMark.Position) -> Void
    @Environment(\.accessibilityReduceMotion) private var reduced
    private var t: InspectorText { context.t }
    private var label: String {
        var text = t(item.reading.title)
        switch item.reading {
        case .changed: text += " · "+t("track_changed")
        case .same: text += " · "+t("track_unchanged")
        case .isolated: text += " · "+t("track_source_only")
        default: break
        }
        return text
    }

    private func value(_ focus: InspectorTrackProfile.Focus) -> String {
        let missing = t("track_report_missing")
        switch focus.metric {
        case .spacing: return focus.pair.map { InspectorTrackAnalysis.distance($0.meters) } ?? missing
        case .accuracy: return track.stops[focus.point].accuracy.map(InspectorTrackAnalysis.distance) ?? missing
        case .intervals:
            return focus.intervalIndex.flatMap { track.profile.intervals[focus.clock].values[$0] }
                .map(InspectorReportSheet.interval) ?? missing
        case .speed:
            return focus.selection.flatMap { track.profile.speeds[focus.speed].values[$0] }
                .map(InspectorTrackSpeeds.format) ?? t(focus.singlePoint ? "track_report_missing" : "track_speed_missing")
        case .sources: return InspectorTrackSourcePlot.name(focus.source.label,t)
        }
    }

    private func summary(_ position: InspectorReviewMark.Position) -> String {
        let first = (track.reports.stop(item.first) ?? position.point)+1
        let last = (track.reports.stop(item.last) ?? position.point)+1
        let text = first == last ? t("review_point")+" \(first)" : t("review_points")+" \(first) → \(last)"
        let clock = InspectorHistoryText(t:t)
        if let frame = position.frame {
            let stop = track.stops[position.point]
            let time = stop.timeMs + (frame-stop.progressMs)
            return text+"  ·  "+t("review_frame")+" "+clock.readingTime(time,precise:true)
        }
        let report = track.reports[item.last]
        let receipt = item.reading == .received || (item.reading != .sampled && track.receiptTimeline)
        let time = receipt ? report.received : report.sampled
        let stamp = time.map { clock.readingTime($0,precise:true) } ?? t("track_report_missing")
        return text+"  ·  "+t(receipt ? "track_receipt_clock" : "track_sample_clock")+" "+stamp
    }

    private var identifier: String {
        let key = "puntivia.reviewMarkRow.\(item.first).\(item.last).\(item.reading.rawValue)"
        return item.frame.map { key+".\($0)" } ?? key
    }

    var body: some View {
        let position = item.resolve(in:track)
        VStack(alignment:.leading,spacing:0) {
            Button(action:toggle) {
                VStack(alignment:.leading,spacing:5) {
                    HStack(alignment:.center,spacing:9) {
                        Image(systemName:"bookmark.fill").font(.system(size:14)).foregroundColor(InspectorRequestDistribution.blue)
                        Text(item.name.isEmpty ? label : item.name).font(UI.font(17,.semibold))
                            .multilineTextAlignment(.leading).foregroundColor(UI.color(.pvInk))
                        Spacer(minLength:4)
                        if let focus = position?.focus {
                            Text(value(focus)).font(UI.font(15,.semibold)).foregroundColor(InspectorRequestDistribution.blue)
                                .multilineTextAlignment(.trailing).fixedSize(horizontal:false,vertical:true)
                        }
                        Image(systemName:expanded ? "chevron.up" : "chevron.down")
                            .font(.system(size:13,weight:.medium)).foregroundColor(UI.color(.pvSub))
                    }
                    if !item.name.isEmpty { Text(label).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvEtch)) }
                    if let position {
                        Text(summary(position)).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).multilineTextAlignment(.leading)
                        InspectorReportFlow(reports:track.reports,focus:item.span,pose:expanded ? 1 : 0,marked:true)
                            .animation(reduced ? nil : .easeOut(duration:0.44),value:expanded)
                    } else { Text(t("review_inactive")).foregroundColor(UI.color(.pvBad)) }
                }.padding(.top,14).padding(.bottom,4).contentShape(Rectangle())
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier(identifier)
            if expanded {
                if let position {
                    Text(item.evidence(track.reports,t)).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvSub))
                        .fixedSize(horizontal:false,vertical:true).padding(.bottom,12)
                        .accessibilityIdentifier("puntivia.reviewMarkSpan")
                    Button { if context.runtime.hasConsent { open(position) } } label: {
                        UI.primary(t("review_open"))
                    }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.reviewMarkOpen")
                }
                InspectorMarkEditor(context:.init(context),mark:item,existing:item,changed:changed).padding(.vertical,10)
            }
        }.monospacedDigit()
    }
}

@MainActor struct InspectorArchiveMarkLink: View {
    typealias UI = InspectorToolComponents
    let context: InspectorReviewContext
    let track: InspectorTrack
    let open: (InspectorReviewMark.Position) -> Void
    @State private var count = 0
    @State private var failure: String?
    @State private var showing = false
    @State private var start: InspectorReviewMark.Position?

    var body: some View {
        VStack(spacing:0) {
            if count > 0 || failure != nil {
                Button { if failure != nil { load() } else { showing = true } } label: {
                    HStack(spacing:9) {
                        Image(systemName:"bookmark.fill").foregroundColor(InspectorRequestDistribution.blue)
                        Text(failure == nil ? context.t("review_marks")+"  ·  \(count)" : context.t("retry"))
                            .font(UI.font(15,.semibold))
                        Spacer()
                        Image(systemName:"chevron.right").font(.system(size:13,weight:.medium))
                    }.frame(minHeight:48).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.reviewMarks")
                if let failure { Text(failure).font(UI.font(13)).foregroundColor(UI.color(.pvBad)) }
            }
        }.onReceive(context.archive.$revision) { _ in load() }
        .sheet(isPresented:$showing,onDismiss:{
            if let start { self.start = nil; open(start) }
        }) {
            InspectorMarkDirectory(context:context,track:track,close:{ showing = false },
                                   open:{ start = $0; showing = false })
        }
    }

    private func load() {
        guard context.runtime.hasConsent else { return }
        context.archive.access({ try $0.marks(context.target).count }) { result in
            guard context.runtime.hasConsent else { return }
            switch result {
            case .success(let number): count = number; failure = nil
            case .failure(let issue): failure = issue.localizedDescription
            }
        }
    }
}
