import SwiftUI

@MainActor struct InspectorBackgroundDetail: View {
    typealias UI = InspectorToolComponents
    typealias Snapshot = InspectorBackgroundSnapshot
    private let screen: InspectorToolsScreen?
    private let id: String
    private let t: InspectorText
    private let archive: Archive?
    private struct Archive {
        weak var summary: InspectorRecordingScreen?
        let data: Snapshot
        let initial: Int?
    }

    init(screen: InspectorToolsScreen, id: String) {
        self.screen = screen
        self.id = id
        t = screen.t
        archive = nil
    }

    init(summary: InspectorRecordingScreen, data: Snapshot, initial: Int?, returning: Bool) {
        screen = nil
        id = data.id
        t = summary.t
        archive = Archive(summary: summary, data: data, initial: returning ? nil : initial)
        _selection = State(initialValue: returning ? initial : nil)
    }
    @State private var opened = false
    @State private var snapshot: Snapshot?
    @State private var selection: Int?
    @State private var loading = false
    @State private var failure: String?
    @State private var inspection: UUID?
    @State private var reports: Trace?
    @State private var notice: String?
    @State private var readError = false
    private struct Trace: Identifiable {
        let id = UUID()
        let track: InspectorTrack
        let scope: InspectorReviewScope
        let header: InspectorReportSheet.Background
    }

    @Environment(\.accessibilityReduceMotion) private var reduced
    @Environment(\.colorScheme) private var scheme
    private var clock: InspectorHistoryText { .init(t: t) }
    private var blue: Color {
        scheme == .dark ? Color(red: 0.60, green: 0.81, blue: 1) : Color(red: 0.18, green: 0.36, blue: 0.56)
    }

    var body: some View {
        if let screen {
            task(screen)
        } else if let archive, let summary = archive.summary, let owner = summary.owner, owner.runtime.hasConsent {
            let close: () -> Void = { [weak summary] in summary?.dismiss(animated: true) }
            if let reports, let index = reports.track.recording {
                InspectorReportSheet(track: reports.track, origin: reports.scope, pair: nil, readings: [],
                                     journal: .recording(owner.recording, index), t: t, close: close,
                                     reveal: nil, background: reports.header, returnToPeriods: { self.reports = nil })
            } else {
                ScrollViewReader { proxy in
                    InspectorSheet(t: t, title: t("recording_periods"), close: close, tallReading: true) {
                        Color.clear.frame(height: 1).id(InspectorReadingAnchor.top)
                        content(archive.data, proxy)
                    }
                }
                .task {
                    guard !opened, let index = archive.initial else { return }
                    opened = true
                    if !reduced { try? await Task.sleep(nanoseconds: 250_000_000) }
                    if !Task.isCancelled && !touched { select(index) }
                }
                .onDisappear { inspection = nil }
            }
        }
    }

    @State private var touched = false

    private func task(_ screen: InspectorToolsScreen) -> some View {
        ScrollViewReader { proxy in
            InspectorReadingView(screen: screen) {
                if !screen.owner.runtime.hasConsent {
                    UI.row(t("history_consent")).toolPanel()
                } else if let data = snapshot {
                    content(data, proxy)
                } else if let failure {
                    Text(failure).font(UI.font(14)).foregroundColor(UI.color(.pvBad))
                } else {
                    UI.row(t("history_loading")).toolPanel()
                }
            } action: {
                if screen.owner.runtime.hasConsent {
                    InspectorNavigationActions(
                        t: t,
                        secondary: [
                            .init(
                                id: "backgroundRefresh", title: t("background_refresh"), icon: "arrow.clockwise",
                                enabled: !loading,
                                perform: {
                                    proxy.scrollTo(InspectorReadingAnchor.top, anchor: .top)
                                    reload()
                                })
                        ])
                }
            }
        }.onAppear { if snapshot == nil && !loading { reload() } }
        .onDisappear { inspection = nil }
        .sheet(item: $reports) { trace in
            if screen.owner.runtime.hasConsent {
                InspectorReportSheet(track: trace.track, origin: trace.scope, pair: nil, readings: [], journal: .history(screen.owner.history),
                                     t: t, close: { reports = nil }, reveal: nil, background: trace.header)
            }
        }
    }

    private func reload() {
        guard let screen, !loading, screen.owner.runtime.hasConsent else { return }
        failure = nil
        snapshot = nil
        select(nil)
        guard let run = screen.owner.backgroundTask.runs.first(where: { $0.id == id }) else {
            failure = t("background_not_found")
            return
        }
        loading = true
        screen.owner.history.backgroundSnapshot(run) { result in
            loading = false
            guard screen.owner.runtime.hasConsent else { return }
            switch result {
            case .success(let value): snapshot = value
            case .failure(let error):
                failure = t("history_storage_failed") + " · " + InspectorHistory.describe(error)
            }
        }
    }

    @ViewBuilder private func content(_ data: Snapshot, _ proxy: ScrollViewProxy) -> some View {
        readout(data)
        if let owner = screen?.owner ?? archive?.summary?.owner {
            InspectorCaptureInquiry(owner:owner,t:t,data:data,archived:archive != nil,
                                    source:archive?.summary?.recording.sourceSection)
                .id(data.id)
        }
        if !data.periods.isEmpty {
            UI.section(t(archive == nil ? "background_periods" : "recording_interval_list"), aside: String(data.periods.count))
            LazyVStack(spacing: 0) {
                ForEach(data.periods.indices, id: \.self) { index in
                    row(index, data, proxy)
                }
            }
        }
    }

    private func readout(_ data: Snapshot) -> some View {
        let p = selection.map { data.periods[$0] } ?? data.entire
        return VStack(alignment: .leading, spacing: 0) {
            header(data)
            if data.ordered && data.entire.duration > 0 {
                InspectorBackgroundDistribution(data: data, selection: selection, clock: clock) { i in
                    select(i)
                }.padding(.top, 15)
            }
            scope(data, p).padding(.top, selection == nil ? 0 : 9)
            if p.phase.idle {
                note("recording_idle_note")
            } else {
                HStack(alignment: .top, spacing: 10) {
                    metric("history_accepted", p.accepted)
                    metric("history_discarded", p.discarded)
                    metric("history_error", p.failed)
                }.padding(.bottom, 12)
            }
            if !data.complete {
                note("background_partial")
                if archive == nil && !data.interrupted && data.total > data.rows.count {
                    Text(String(format:t("capture_task_summary"),data.total,data.rows.count)).font(UI.font(13))
                        .foregroundColor(UI.color(.pvSub))
                }
            }
            if !data.ordered {
                note("background_reversed")
            } else if data.periods.isEmpty && data.entire.duration > 0 {
                note("background_no_phase")
            } else if data.periods.first?.phase == .unknown {
                note("background_unknown")
            }
            if data.interrupted && !p.phase.idle { note("background_until_known") }
            if !p.phase.idle && p.count == 0 && data.complete { note("background_no_receipts") }
            if let gap = p.longest {
                UI.rule
                UI.fact(t("background_longest_gap"), value: duration(gap))
            }
            if let lead = p.firstWait {
                UI.rule
                UI.fact(t("background_first_wait"), value: duration(lead))
            }
            if let tail = p.lastWait {
                UI.rule
                UI.fact(t("background_last_wait"), value: duration(tail))
            }
            if let summary = archive?.summary, let owner = summary.owner, let selected = selection,
               let key = summary.recording.capture?.id, data.id == key.uuidString,
               let mark = InspectorReviewMark.interval(data,index:selected) {
                InspectorMarkEditor(context:.init(.init(owner,.init(id:key,recording:true))),mark:mark)
                    .id(mark.readingKey).padding(.vertical,8)
            }
            if p.count > 0 {
                investigations(data, p)
            } else if !data.complete {
                note("background_no_retained")
            }
        }.frame(maxWidth: .infinity, alignment: .leading).inspectorReadingFace()
    }

    private var noPair: String { t(selection == nil ? "background_no_pair" : "background_no_pair_part") }

    @ViewBuilder private func investigations(_ data: Snapshot, _ part: Snapshot.Period) -> some View {
        UI.rule
        HStack(spacing: 8) {
            Button { inspect(data, part, replay: false) } label: {
                action(String(format: t("background_reports"), part.count), replay: false)
            }.accessibilityIdentifier("puntivia.backgroundReports")
            if part.accepted >= 2 {
                Button { inspect(data, part, replay: true) } label: {
                    action(t(selection == nil ? "background_replay" : "background_replay_part"), replay: true)
                }.accessibilityIdentifier("puntivia.backgroundReplay")
            }
        }.buttonStyle(InspectorPressStyle()).padding(.top, 12)
        if let text = notice ?? (part.accepted < 2 ? noPair : nil) {
            Text(text).font(UI.font(12)).foregroundColor(UI.color(readError ? .pvBad : .pvSub))
                .fixedSize(horizontal: false, vertical: true).padding(.top, 8)
                .accessibilityIdentifier("puntivia.backgroundNotice")
        }
    }

    private func action(_ label: String, replay: Bool) -> some View {
        HStack(spacing: 7) {
            if replay { Image(systemName: "play.fill").font(.system(size: 12)).accessibilityHidden(true) }
            Text(label).font(UI.font(14, .semibold)).fixedSize(horizontal: false, vertical: true)
        }.padding(.horizontal, 10).padding(.vertical, 6)
            .frame(maxWidth: .infinity, minHeight: 48)
            .modifier(InspectorButtonSurface(elevation: .onFace))
    }

    private func inspect(_ data: Snapshot, _ part: Snapshot.Period, replay: Bool) {
        guard inspection == nil, let owner = screen?.owner ?? archive?.summary?.owner,
              owner.runtime.hasConsent else { return }
        let token = UUID()
        inspection = token
        readError = false
        notice = nil
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.18) {
            if inspection == token { notice = t("history_loading") }
        }
        let origin = InspectorReviewScope(data:data, selection:selection, recording:archive != nil,
                                          name:archive?.summary?.recordingTitle, t:t)
        let finish: @MainActor (Result<InspectorTrack, Error>) -> Void = { [weak owner] result in
            guard inspection == token else { return }
            inspection = nil
            notice = nil
            guard owner?.runtime.hasConsent == true else { return }
            if let screen {
                guard screen.presentedViewController == nil, screen.viewIfLoaded?.window?.isKeyWindow == true,
                      screen.navigationController?.topViewController === screen else { return }
            } else if archive?.summary?.presentedViewController?.viewIfLoaded?.window == nil { return }
            switch result {
            case .failure(let error):
                readError = true
                notice = error is InspectorHistoryDatabase.ReceiptsChanged
                    ? t("background_changed") : t("history_storage_failed") + " · " + InspectorHistory.describe(error)
            case .success(let track):
                if track.playback == nil { notice = noPair }
                if replay {
                    guard let playback = track.playback, let distance = track.distanceMeters else { return }
                    if let screen {
                        InspectorTrackPlayer.open(screen, track: track, scope: origin, playback: playback, distance: distance)
                    } else {
                        archive?.summary?.playPeriod(track, scope: origin, data: data, selection: selection)
                    }
                } else {
                    let cross = clock.date(data.entire.start) != clock.date(data.entire.end)
                    @MainActor func stamp(_ time: Int64) -> String {
                        (cross ? clock.date(time) + " " : "") + clock.readingTime(time, precise: true)
                    }
                    let title = (selection == nil ? t("background_all")+"  ·  " : "")
                        + stamp(part.start) + " – " + stamp(part.end)
                    reports = Trace(track: track, scope: origin, header: .init(snapshot: data, selection: selection, title: title))
                }
            }
        }
        if let archive {
            guard let capture = archive.summary?.recording.capture else { inspection = nil; return }
            let scope = selection == nil ? nil : part
            owner.recording.access({ try capture.review($0, period: scope) }, then: finish)
        } else {
            owner.history.backgroundTrack(data, part: part, completion: finish)
        }
    }

    private func header(_ data: Snapshot) -> some View {
        let start = clock.date(data.entire.start)
        let end = clock.date(data.entire.end)
        let live = data.state == "background_running" || data.state == "background_preparing"
        return VStack(alignment: .leading, spacing: 9) {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text(t(data.state)).font(UI.font(14, .semibold))
                Spacer(minLength: 0)
                Text(start == end ? start : start + " – " + end).font(UI.font(12))
                    .foregroundColor(UI.color(.pvSub)).multilineTextAlignment(.trailing)
                    .accessibilityIdentifier("puntivia.backgroundSession." + data.id)
            }
            if archive == nil && data.interrupted { caption("background_saved_totals") }
            if let problem = data.problem, !problem.isEmpty {
                Text(problem).font(UI.font(13)).foregroundColor(UI.color(.pvBad))
                    .fixedSize(horizontal: false, vertical: true)
            }
            HStack(alignment: .top, spacing: 14) {
                VStack(alignment: .leading, spacing: 3) {
                    caption("background_duration")
                    if let ms = data.backgroundDuration {
                        let value = elapsed(ms)
                        (Text(String(value.dropLast(4))).font(UI.numericSerif(33))
                            + Text(String(value.suffix(4))).font(UI.numericSerif(19)).foregroundColor(UI.color(.pvSub)))
                            .lineLimit(1).minimumScaleFactor(0.57)
                    } else {
                        Text("—").font(UI.numericSerif(30))
                    }
                }.frame(maxWidth: .infinity, alignment: .leading)
                VStack(alignment: .trailing, spacing: 5) {
                    caption("background_receipts")
                    (Text(archive != nil && data.backgroundDuration == nil ? "—" : String(data.background)).font(UI.numericSerif(28)).foregroundColor(blue)
                        + Text(" / " + String(data.total)).font(UI.numericSerif(20)).foregroundColor(UI.color(.pvSub)))
                        .lineLimit(1).minimumScaleFactor(0.7)
                }.frame(maxWidth: .infinity, alignment: .trailing)
            }.monospacedDigit()
            if live {
                Text(t("background_as_of") + " " + clock.readingTime(data.captured, precise: false))
                    .font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    .accessibilityIdentifier("puntivia.backgroundSnapshotTime")
            }
        }
    }

    private func scope(_ data: Snapshot, _ p: Snapshot.Period) -> some View {
        HStack(spacing: 9) {
            if selection != nil {
                Text(phase(p) + " · " + duration(p.duration)).font(UI.font(14, .semibold))
            } else {
                Text(t("background_all")).font(UI.font(14, .semibold))
            }
            Text(count(p, data)).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                .accessibilityIdentifier("puntivia.backgroundScopeCount").accessibilityValue(String(p.count))
            Spacer(minLength: 0)
            if selection != nil {
                Button {
                    select(nil)
                } label: {
                    Text(t("background_all")).font(UI.font(14, .semibold)).padding(.horizontal, 13).frame(minHeight: 48)
                        .modifier(InspectorButtonSurface(elevation: .onFace))
                }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.backgroundAll")
            } else if data.periods.count > 1 {
                let ink = data.periods.contains { $0.phase == .background } ? blue : UI.color(.pvSub)
                HStack(spacing: 5) {
                    RoundedRectangle(cornerRadius: 2)
                        .fill(
                            LinearGradient(
                                colors: [ink.opacity(0.67), ink.opacity(0.16)], startPoint: .top, endPoint: .bottom)
                        )
                        .frame(width: 13, height: 10)
                    Text(t("background_explore")).font(UI.font(12)).foregroundColor(ink)
                        .multilineTextAlignment(.trailing).fixedSize(horizontal: false, vertical: true)
                }
            }
        }.frame(minHeight: 44).padding(.bottom, 5)
    }

    private func note(_ key: String) -> some View {
        caption(key).fixedSize(horizontal: false, vertical: true).padding(.bottom, 7)
    }
    private func caption(_ key: String) -> some View {
        Text(t(key)).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
    }
    private func metric(_ label: String, _ value: Int) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(String(value)).font(UI.numericSerif(21)).lineLimit(1).minimumScaleFactor(0.6)
            HStack(spacing: 4) {
                InspectorBackgroundStrip.Key(label: label)
                caption(label).fixedSize(horizontal: false, vertical: true)
            }
        }.frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
            .accessibilityIdentifier("puntivia.backgroundScope." + label).accessibilityLabel(t(label))
            .accessibilityValue(String(value))
    }

    private func row(_ i: Int, _ data: Snapshot, _ proxy: ScrollViewProxy) -> some View {
        let p = data.periods[i]
        let color =
            p.phase == .background
            ? blue : p.phase == .foreground ? InspectorBackgroundStrip.acceptedColor(scheme == .dark) : UI.color(.pvSub)
        let precise = selection == i || p.duration < 1000
        let crossDay = !Calendar.current.isDate(
            Date(timeIntervalSince1970: Double(data.entire.start) / 1000),
            inSameDayAs: Date(timeIntervalSince1970: Double(data.entire.end) / 1000))
        func stamp(_ time: Int64) -> String {
            (crossDay ? clock.date(time) + " " : "") + clock.readingTime(time, precise: precise)
        }
        return Button {
            if data.periods.count > 1 { select(i) }
            withAnimation(reduced ? nil : .easeInOut(duration: 0.32)) {
                proxy.scrollTo(InspectorReadingAnchor.top, anchor: .top)
            }
        } label: {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 4) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text(phase(p)).font(UI.font(15, .semibold)).foregroundColor(color)
                        Text(duration(p.duration)).font(UI.font(14, .medium)).monospacedDigit()
                        Spacer(minLength: 2)
                        Text(count(p, data)).font(UI.font(13, .medium))
                    }
                    Text(stamp(p.start) + " – " + stamp(p.end))
                        .font(Font(InspectorStyle.monospaced(12))).foregroundColor(UI.color(.pvSub))
                        .fixedSize(horizontal: false, vertical: true)
                }
                if data.periods.count > 1 {
                    UI.icon("chevron", 13).foregroundColor(UI.color(.pvSub))
                        .rotationEffect(.degrees(selection == i ? -90 : 0))
                }
            }.padding(.vertical, 12).padding(.leading, 24).frame(maxWidth: .infinity, alignment: .leading)
                .background(alignment: .leading) {
                    Canvas { c, size in
                        let mid = size.height / 2
                        let y: CGFloat = i == 0 ? mid : 0
                        let end = i == data.periods.count - 1 ? mid : size.height
                        c.fill(
                            Path(CGRect(x: 8, y: y, width: 1, height: end - y)),
                            with: .color(UI.color(.pvSub).opacity(0.35)))
                        if selection == i {
                            c.stroke(
                                Path(ellipseIn: CGRect(x: 1, y: mid - 7.5, width: 15, height: 15)), with: .color(color),
                                lineWidth: 1)
                        }
                        c.fill(Path(ellipseIn: CGRect(x: 5, y: mid - 3.5, width: 7, height: 7)), with: .color(color))
                    }.frame(width: 18)
                }.contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle())
            .allowsHitTesting(data.periods.count > 1)
            .accessibilityRemoveTraits(data.periods.count == 1 ? .isButton : [])
            .accessibilityIdentifier("puntivia.backgroundPeriod.\(i)")
            .accessibilityAddTraits(selection == i ? .isSelected : [])
    }

    private func select(_ index: Int?) {
        inspection = nil
        notice = nil
        readError = false
        touched = true
        selection = selection == index ? nil : index
    }
    private func phase(_ p: Snapshot.Period) -> String {
        switch p.phase {
        case .foreground: return t("background_phase_front")
        case .background: return t("background_phase_back")
        case .pause: return t("recording_phase_pause")
        case .automaticPause: return t("recording_phase_auto")
        case .interruption: return t("recording_phase_interruption")
        case .unknown: return t("background_phase_unknown")
        }
    }
    private func count(_ p: Snapshot.Period, _ data: Snapshot) -> String {
        if p.phase.idle { return "" }
        return t(data.complete ? "background_updates" : "background_retained") + " " + String(p.count)
    }
    private func elapsed(_ ms: Int64) -> String {
        let seconds = ms / 1000
        let hours = seconds >= 3600 ? String(format: "%02lld:", seconds / 3600) : ""
        return hours + String(format: "%02lld:%02lld.%03lld", seconds / 60 % 60, seconds % 60, ms % 1000)
    }
    private func duration(_ ms: Int64) -> String {
        if ms >= 60000 { return elapsed(ms) }
        return String(format: "%lld.%03lld s", ms / 1000, ms % 1000)
    }
}
