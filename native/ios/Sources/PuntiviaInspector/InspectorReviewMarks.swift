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
                let add = mark.trial != nil ? "trial_add" : mark.reading == .period ? "review_mark_interval" :
                    mark.first == mark.last || mark.frame != nil ? "review_add" : "review_pair"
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
    var capture: InspectorRecording.Capture?
    var openPeriod: ((InspectorBackgroundSnapshot,Int,InspectorTrack?,InspectorReviewMark.Position?) -> Void)?
    @State private var intervals: InspectorMarkedPeriods?
    @State private var items: [InspectorReviewMark] = []
    @State private var selection: UUID?
    @State private var pin: InspectorRecordingArchive.PinSelection?
    @State private var error: String?
    private var t: InspectorText { context.t }

    @Environment(\.accessibilityReduceMotion) private var reduced

    var body: some View {
        ScrollViewReader { proxy in
            InspectorSheet(t:t,title:t("review_marks"),close:close,tallReading:true) {
                if let error {
                    Text(error).foregroundColor(UI.color(.pvBad))
                    Button(t("retry"),action:load)
                } else {
                    LazyVStack(alignment:.leading,spacing:0) {
                        ForEach(items) { item in
                            InspectorMarkRow(context:context,track:intervals?.track(item) ?? track,item:item,
                                             intervals:intervals,expanded:selection == item.id,
                                             toggle:{ selection = selection == item.id ? nil : item.id },
                                             changed:load,open:open,openPeriod:openPeriod,pin:$pin)
                                .id(item.id)
                            if item.id != items.last?.id { UI.rule }
                        }
                    }
                }
            }
            .onChange(of:selection) { selected in
                guard let selected, let row = items.first(where:{ $0.id == selected }), row.period != nil || row.trial != nil else { return }
                // Keep the origin and its actions together when a late row grows the sheet.
                DispatchQueue.main.async {
                    guard selection == selected else { return }
                    withAnimation(reduced ? nil : .easeInOut(duration:0.35)) {
                        proxy.scrollTo(selected,anchor:.top)
                    }
                }
            }
        }.onAppear(perform:load)
    }

    private func load() {
        guard context.runtime.hasConsent else { return }
        context.archive.access({ db in
            let marks = try db.marks(context.target)
            let periods = try capture.flatMap { source in
                marks.contains(where:{ $0.period != nil }) ? try InspectorMarkedPeriods(db,source,marks:marks) : nil
            }
            return (marks, periods, try db.selection(context.target))
        }) { result in
            guard context.runtime.hasConsent else { return }
            switch result {
            case .failure(let issue): error = issue.localizedDescription
            case .success(let (marks,periods,selectedPin)):
                pin = selectedPin
                intervals = periods
                error = nil
                items = marks
                if marks.isEmpty { close() }
            }
        }
    }
}

@MainActor struct InspectorMarkRow: View {
    typealias UI = InspectorToolComponents
    let context: InspectorReviewContext
    let track: InspectorTrack
    let item: InspectorReviewMark
    let intervals: InspectorMarkedPeriods?
    let expanded: Bool
    let toggle, changed: () -> Void
    let open: (InspectorReviewMark.Position) -> Void
    let openPeriod: ((InspectorBackgroundSnapshot,Int,InspectorTrack?,InspectorReviewMark.Position?) -> Void)?
    @Environment(\.accessibilityReduceMotion) private var reduced
    private var t: InspectorText { context.t }
    @Binding var pin: InspectorRecordingArchive.PinSelection?
    var singleTrial = false
    @State private var job: Task<Void,Never>?
    @State private var revision: InspectorTrial.Calculation?
    @State private var problem: String?

    private var action: String {
        if job != nil { return "trial_running" }
        if revision != nil { return "trial_show" }
        if item.trial != nil { return "trial_run" }
        return item.reading == .period ? "review_open_interval" : "review_open"
    }

    private func enter(_ position: InspectorReviewMark.Position?, _ index: Int?) {
        guard context.runtime.hasConsent else { return }
        if let index, let intervals, !singleTrial {
            openPeriod?(intervals.data,index,position == nil ? nil : track,position)
        } else if let position { open(position) }
    }

    private func activate(_ position: InspectorReviewMark.Position?,_ index: Int?) {
        guard context.runtime.hasConsent, job == nil else { return }
        guard let trial = item.trial, var target = position else { enter(position,index); return }
        if let revision {
            target.calculation = revision
            enter(target,index)
            return
        }
        problem = nil
        job = Task {
            do {
                let result = try await trial.calculate(track)
                guard !Task.isCancelled, context.runtime.hasConsent else { return }
                job = nil
                if trial != result.current.trial || item.span != result.current.span { revision = result }
                else { target.calculation = result; enter(target,index) }
            } catch {
                guard !Task.isCancelled else { return }
                job = nil
                problem = error.localizedDescription
            }
        }
    }

    private func cancel() {
        job?.cancel()
        job = nil
        revision = nil
        problem = nil
    }

    private var label: String { item.reading.caption(t) }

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
        if let trial = item.trial { return trial.caption(point:position.point,t:t) }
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

    private func fullNumbers(_ period: InspectorPeriodKey) -> String {
        let a = period.range.lowerBound+item.first, b = period.range.lowerBound+item.last
        return a == b ? "#\(a)" : "#\(a) → #\(b)"
    }

    private var identifier: String {
        let key = "puntivia.reviewMarkRow.\(item.first).\(item.last).\(item.reading.rawValue)"
        let reading = item.frame.map { key+".\($0)" } ?? key
        return intervals?.index(item).map { reading+".interval.\($0)" } ?? reading
    }

    var body: some View {
        let position = item.resolve(in:track)
        let index = intervals?.index(item)
        let periodOnly = item.reading == .period && index != nil
        VStack(alignment:.leading,spacing:0) {
            Button(action:toggle) {
                VStack(alignment:.leading,spacing:5) {
                    HStack(alignment:.center,spacing:9) {
                        Image(systemName:"bookmark.fill").font(.system(size:14)).foregroundColor(InspectorRequestDistribution.blue)
                        Text(item.name.isEmpty ? label : item.name).font(UI.font(17,.semibold))
                            .multilineTextAlignment(.leading).foregroundColor(UI.color(.pvInk))
                        Spacer(minLength:4)
                        if let trial = item.trial, position != nil {
                            Text(t(trial.decision.title)).font(UI.font(14,.semibold)).foregroundColor(InspectorRequestDistribution.blue)
                                .multilineTextAlignment(.trailing).frame(maxWidth:136,alignment:.trailing)
                        } else if let focus = position?.focus {
                            Text(value(focus)).font(UI.font(15,.semibold)).foregroundColor(InspectorRequestDistribution.blue)
                                .multilineTextAlignment(.trailing).fixedSize(horizontal:false,vertical:true)
                        }
                        if singleTrial || pin?.focus?.mark.id == item.id {
                            Image(systemName:"pin.fill").font(.system(size:14)).foregroundColor(UI.color(.pvEtch))
                                .accessibilityLabel(t("pin_focus_active"))
                        }
                        if !singleTrial {
                            Image(systemName:expanded ? "chevron.up" : "chevron.down")
                                .font(.system(size:13,weight:.medium)).foregroundColor(UI.color(.pvSub))
                        }
                    }
                    if !item.name.isEmpty { Text(label).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvEtch)) }
                    if let intervals, let index, let period = item.period, periodOnly || position != nil {
                        Text(period.caption(t)).font(UI.font(13,.semibold)).foregroundColor(UI.color(.pvEtch))
                            .multilineTextAlignment(.leading)
                        Text(t("review_receipt_axis")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                        InspectorBackgroundDistribution.Framed(data:intervals.data,index:index,
                            focus:periodOnly ? nil : item.span,expanded:expanded)
                        if periodOnly {
                            Text(String(format:t("review_period_count"),period.range.count))
                                .font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                        } else if let position {
                            Text(summary(position)).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                                .multilineTextAlignment(.leading)
                        }
                    } else if let position {
                        Text(summary(position)).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).multilineTextAlignment(.leading)
                        InspectorReportFlow(reports:track.reports,focus:item.span,pose:expanded && item.trial == nil ? 1 : 0,marked:true)
                            .animation(reduced ? nil : .easeOut(duration:0.44),value:expanded)
                    } else { Text(t("review_inactive")).foregroundColor(UI.color(.pvBad)) }
                }.padding(.top,14).padding(.bottom,4).contentShape(Rectangle())
            }.buttonStyle(InspectorRowStyle()).allowsHitTesting(!singleTrial)
                .accessibilityRemoveTraits(singleTrial ? .isButton : []).accessibilityIdentifier(identifier)
            if expanded {
                if let period = item.period, position != nil {
                    Text(t("review_local_order")+"  ·  "+t("review_full_number")+" "+fullNumbers(period))
                        .font(UI.font(12,.medium)).foregroundColor(UI.color(.pvSub)).padding(.top,8)
                }
                if let trial = item.trial, position != nil {
                    InspectorTrialDetail(trial:trial,track:track,t:t)
                } else if item.period != nil, position != nil {
                    InspectorIntervalReports(reports:track.reports,span:item.span)
                }
                if position != nil {
                    Text(item.evidence(track.reports,t)).font(UI.font(13,.medium)).foregroundColor(UI.color(.pvSub))
                        .fixedSize(horizontal:false,vertical:true).padding(.bottom,12)
                        .accessibilityIdentifier("puntivia.reviewMarkSpan")
                }
                if position != nil || periodOnly {
                    if let problem { Text(problem).font(UI.font(14)).foregroundColor(UI.color(.pvBad)).padding(.bottom,10) }
                    if let trial = revision?.current.trial {
                        Text(t("trial_changed")+"\n"+t("trial_new")+"  ·  "+t(trial.decision.title)+"  ·  \(trial.baseline) → \(trial.result)")
                            .font(UI.font(14,.semibold)).foregroundColor(UI.color(.pvEtch)).padding(.bottom,10)
                            .accessibilityIdentifier("puntivia.trialMessage")
                    }
                    Button { activate(position,index) } label: {
                        UI.primary(t(action))
                    }.buttonStyle(InspectorPressStyle()).disabled(job != nil).accessibilityIdentifier("puntivia.reviewMarkOpen")
                }
                if !singleTrial {
                    if position != nil || periodOnly || pin?.focus?.mark.id == item.id {
                        InspectorMarkShortcut(context:context,item:item,position:position,selection:$pin)
                    }
                    InspectorMarkEditor(context:.init(context),mark:item,existing:item,changed:changed).padding(.vertical,10)
                }
            }
        }.monospacedDigit().onDisappear(perform:cancel)
            .onChange(of:expanded) { if !$0 { cancel() } }
    }
}

@MainActor private struct InspectorMarkShortcut: View {
    typealias UI = InspectorToolComponents
    typealias Selection = InspectorRecordingArchive.PinSelection
    let context: InspectorReviewContext
    let item: InspectorReviewMark
    let position: InspectorReviewMark.Position?
    @Binding var selection: Selection?
    @State private var confirming = false
    @State private var saving = false
    @State private var issue: String?
    private var t: InspectorText { context.t }

    var body: some View {
        if let selection {
            let current = selection.focus?.mark.id == item.id
            let replacing = !current && selection.focus != nil
            let key = current ? "pin_remove_focus" : replacing ? "pin_replace_focus" : selection.pinned ? "pin_focus":"pin_with_focus"
            VStack(spacing:4) {
                if confirming, let old = selection.focus {
                    Text(String(format:t("pin_replace_question"),old.title(t)+" · "+old.detail(t)))
                        .font(UI.font(14)).foregroundColor(UI.color(.pvSub)).padding(.top,8)
                }
                HStack(spacing:8) {
                    if confirming {
                        Button { confirming = false } label: {
                            Text(t("cancel")).font(UI.font(14,.semibold)).padding(.horizontal,14).frame(minHeight:46)
                                .modifier(InspectorButtonSurface(elevation:.navigation))
                        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.pinFocusCancel")
                    }
                    Button {
                        if replacing && !confirming { confirming = true; return }
                        update(selection,current ? nil : .make(item,position))
                    } label: {
                        HStack(spacing:7) {
                            Image(systemName:current ? "pin.fill":"pin").font(.system(size:14,weight:.medium))
                            Text(t(key)).font(UI.font(14,.semibold)).fixedSize(horizontal:false,vertical:true)
                        }.foregroundColor(InspectorRequestDistribution.blue)
                            .frame(maxWidth:.infinity,minHeight:46).contentShape(Rectangle())
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier(confirming ? "puntivia.pinFocusConfirm":"puntivia.pinFocus")
                }.disabled(saving)
                if let issue { Text(issue).font(UI.font(13)).foregroundColor(UI.color(.pvBad)) }
            }
        }
    }

    private func update(_ previous: Selection, _ next: InspectorPinFocus?) {
        guard context.runtime.hasConsent, !saving else { return }
        saving = true
        let target = context.target, active = context.archive.protectedID
        context.archive.access({ try $0.choose(target,previous:previous,next:next,protecting:active) }) { result in
            guard context.runtime.hasConsent else { return }
            saving = false
            confirming = false
            switch result {
            case .success:
                issue = nil
                selection = Selection(pinned:true,focus:next)
                context.archive.libraryChanged()
            case .failure(let error): issue = error.localizedDescription
            }
        }
    }
}

private struct InspectorIntervalReports: View {
    let reports: InspectorTrackReports
    let span: ClosedRange<Int>
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var opened = false

    var body: some View {
        InspectorReportFlow(reports:reports,focus:span,pose:opened ? 1 : 0,marked:true)
            .onAppear {
                if reduced { opened = true }
                else { withAnimation(.easeOut(duration:0.4).delay(0.24)) { opened = true } }
            }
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
