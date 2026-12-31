import SwiftUI
import PuntiviaLocation

@MainActor struct InspectorTrackReview: View {
    unowned let screen: InspectorToolsScreen
    let evidence: InspectorRequestEvidence
    let scope: InspectorReviewScope
    let didSave: (InspectorRecordingArchive.SavedResult) -> Void

    @State private var token: UUID?
    @State private var hint: String?
    @State private var loading = false
    @State private var unplayable: InspectorTrack?
    @State private var inspecting = false

    var body: some View {
        Button(action: open) {
            InspectorToolComponents.row(screen.t("track_review"),hint: hint,
                                        status: loading ? screen.t("history_loading") : nil,icon: "chevron")
        }
        .buttonStyle(InspectorRowStyle()).toolPanel().padding(.top,12)
        .accessibilityIdentifier("puntivia.trackReview")
        .accessibilityValue(Text(hint ?? ""))
        .onDisappear { token = nil; loading = false }
        if let track = unplayable {
            Button { inspecting = screen.owner.runtime.hasConsent } label: {
                Text(screen.t("track_inspect_reports")).font(InspectorToolComponents.font(15,.semibold))
                    .frame(maxWidth:.infinity,minHeight:48)
                    .modifier(InspectorButtonSurface(elevation:.navigation))
            }.buttonStyle(InspectorPressStyle()).padding(.top,8)
                .accessibilityIdentifier("puntivia.trackReports")
                .sheet(isPresented:$inspecting) {
                    InspectorReportSheet(track:track,origin:scope,pair:nil,readings:[],journal:.history(screen.owner.history),
                        t:screen.t,close:{ inspecting = false },reveal:nil)
                }
        }
    }

    private func open() {
        guard token == nil, screen.owner.runtime.hasConsent else { return }
        let id = UUID()
        token = id
        hint = nil
        unplayable = nil
        DispatchQueue.main.asyncAfter(deadline: .now()+0.18) { if token == id { loading = true } }
        screen.owner.history.track(evidence) { [weak screen] result in
            guard token == id else { return }
            token = nil
            loading = false
            guard let screen, screen.owner.runtime.hasConsent, screen.presentedViewController == nil,
                  screen.viewIfLoaded?.window?.isKeyWindow == true else { return }
            switch result {
            case .success(let data):
                guard let playback = data.playback, let distance = data.distanceMeters else {
                    if data.retained > 0 { unplayable = data }
                    hint = screen.t(data.retained == 0 ? "track_empty" : "track_untimed")
                    return
                }
                let draft = InspectorSavedHistory.Draft(evidence.request,evidence:evidence,
                    interrupted:InspectorHistoryText(t:screen.t).interrupted(evidence.request))
                let request = InspectorMarkSession.Request(history:screen.owner.history,draft:draft,reports:data.reports,saved:didSave)
                InspectorTrackPlayer.open(screen,track:data,scope:scope,playback:playback,distance:distance,request:request)
            case .failure(let error):
                if error is InspectorHistoryDatabase.ReceiptsChanged { hint = screen.t("capture_changed"); return }
                let reason = (error as? LocationProblem).map(screen.t.problem) ?? error.localizedDescription
                hint = screen.t("history_storage_failed") + " · " + reason
            }
        }
    }
}

/// The clock is scoped to the presentation. No live location subscription is required.
@MainActor final class InspectorTrackPlayer: UIViewController {
    static func open(_ screen: InspectorToolsScreen, track: InspectorTrack, scope: InspectorReviewScope, playback: TrackPlayback, distance: Double,
                     start: InspectorReviewMark.Position? = nil, request: InspectorMarkSession.Request? = nil) {
        let player = InspectorTrackPlayer(owner: screen.owner, track: track, scope: scope, playback: playback, distance: distance, start:start, request:request)
        player.modalPresentationStyle = .fullScreen
        player.view.tintColor = screen.owner.display.accent
        screen.present(player, animated: true) { [weak player] in
            if screen.page == .backgroundDetail { player?.ruler?.markArrival() }
        }
    }

    private let start: InspectorReviewMark.Position?
    private let markContext: InspectorMarkSession?
    private let reviewScope: InspectorReviewScope
    private var stampKind = ""
    private let player: TrackPlayback
    private let meters: Double
    private let runtime: PuntiviaLocation
    private let home: InspectorMapScreen
    private let t: InspectorText
    private let journal: InspectorReportSource
    private let history: InspectorHistoryText
    private var withdrawal: Subscription?
    private let track: InspectorTrack
    private var surface: InspectorTrackMap?
    private var ruler: InspectorTrackRuler?
    private var timer: Timer?
    private var speed = 1, index = 0
    private var at: Int64 = 0, time: Int64 = 0, origin: Int64 = 0
    private var started: TimeInterval = 0
    private var estimated = false, following = false
    private var position: GeoPoint?
    private var lastDate = ""

    private final class Controls: UIView {
        override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
            let hit = super.hitTest(point,with: event)
            return hit === self ? nil : hit
        }
    }
    private weak var summary: InspectorRecordingScreen?
    private let canvas = Controls(), panel = UIScrollView()
    private let face = InspectorOpticalSurface(.face, radius: 23)
    private let heading = InspectorDock(), mapError = UILabel()
    private let palette: InspectorPalette
    private var comparison: InspectorTrackComparison?
    private var mode = 0
    private var rangeBar: InspectorPeriodBar?

    struct LocalReading {
        let track: InspectorTrack
        let scope: InspectorReviewScope
        let reading: InspectorReviewMark.Position
        let speed: Int
        let following: Bool
    }

    var currentReading: InspectorReviewMark? {
        guard timer == nil, mode != 2 else { return nil }
        return mode == 1 ? analysis.mark : .replay(track,at:index,frame:estimated ? at : nil)
    }

    func checkpoint() -> LocalReading? {
        guard let focus = currentReading?.resolve(in:track) else { return nil }
        let reading = InspectorReviewMark.Position(point:index,frame:estimated ? at : nil,focus:focus.focus)
        return .init(track:track,scope:reviewScope,reading:reading,speed:speed,following:following)
    }

    func rangeFailure(_ issue: Error? = nil) {
        let alert = UIAlertController(title:t("track_review"),message:issue.map(reason) ?? t("review_no_match"),preferredStyle:.alert)
        alert.addAction(.init(title:t("close"),style:.default))
        present(alert,animated:true)
    }
    private lazy var analysis = InspectorTrackAnalysis(track:track,duration:player.durationMs,t:t)
    private let stamp = UILabel(), length = UILabel(), clock = UILabel(), distance = UILabel()
    private let readout: InspectorTrackReadout
    private lazy var back = action("Back","back","chevron.down") {
        if let summary = $0.summary { summary.returnToSummary() }
        else { $0.dismiss(animated:true) }
    }
    private lazy var full = action("Full","track_full","viewfinder") { $0.follow(false); $0.surface?.overview() }
    private lazy var target: InspectorActionButton = {
        let button = action("Follow","track_follow","location") { $0.follow(!$0.following) }
        button.setImage(UIImage(systemName: "location.fill"),for: .selected)
        return button
    }()
    private lazy var info = action("Details","track_details","info.circle") { $0.details() }
    private lazy var previous = action("Previous","track_previous","backward.end.fill") { $0.sample($0.estimated ? $0.index : $0.index-1) }
    private lazy var nextPoint = action("Next","track_next","forward.end.fill") { $0.sample($0.index+1) }
    private lazy var play = action("Play","track_play","play.fill",playback: true) { $0.toggle() }
    private lazy var rate = action("Rate","track_rate",nil) { $0.changeSpeed() }

    init(owner: PuntiviaInspectorController, track: InspectorTrack, scope: InspectorReviewScope, playback: TrackPlayback, distance: Double,
         start: InspectorReviewMark.Position? = nil, request: InspectorMarkSession.Request? = nil) {
        self.track = track
        reviewScope = scope
        self.start = start
        if let id = scope.savedID { markContext = .init(.init(owner,.init(id:id,recording:false))) }
        else if let id = track.recording?.id, !scope.local || track.recording?.period != nil { markContext = .init(.init(owner,.init(id:id,recording:true))) }
        else if let request { markContext = .init(owner,request:request) }
        else { markContext = nil }
        player = playback
        readout = InspectorTrackReadout(duration: playback.durationMs, t: owner.copy)
        meters = distance
        runtime = owner.runtime
        home = owner.mapScreen
        t = owner.copy
        palette = owner.display.palette
        if let id = scope.savedID { journal = .saved(owner.recording,id) }
        else { journal = track.recording.map { .recording(owner.recording,$0) } ?? .history(owner.history) }
        history = InspectorHistoryText(t: owner.copy)
        super.init(nibName: nil, bundle: nil)
        // Sheets use this controller's explicit override even when the player is a child of a recording.
        overrideUserInterfaceStyle = owner.display.appearance
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    private func action(_ name: String, _ key: String, _ symbol: String?, playback: Bool = false,
                        _ handler: @escaping (InspectorTrackPlayer) -> Void) -> InspectorActionButton {
        let button = InspectorActionButton(primary: playback && !track.singlePlace, onFace: true)
        button.contentEdgeInsets = .zero
        // The same radius gives the 60-point player a rounded square and 48-point controls a circle.
        button.layer.cornerRadius = 24
        button.accessibilityIdentifier = "puntivia.track" + name
        button.accessibilityLabel = t(key)
        button.setPreferredSymbolConfiguration(.init(pointSize: playback ? 23 : 18,weight: .medium), forImageIn: .normal)
        if let symbol { button.setImage(UIImage(systemName: symbol),for: .normal) }
        button.addAction(UIAction { [weak self] _ in if let self { handler(self) } },for: .touchUpInside)
        return button
    }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        traitCollection.userInterfaceStyle == .dark ? .lightContent : .darkContent
    }
    /// The recording owns the map and consent observer for the full presentation.
    func attach(to summary: InspectorRecordingScreen, on map: InspectorTrackMap, replacing prior: LocalReading? = nil) {
        self.summary = summary
        summary.addChild(self)
        view.frame = summary.view.bounds
        view.autoresizingMask = [.flexibleWidth,.flexibleHeight]
        summary.view.addSubview(view)
        if let (data,selection) = summary.returnPeriod, let selection,
           let key = InspectorPeriodKey(data.periods[selection]) {
            let bar = InspectorPeriodBar(parent:self,data:data,index:selection,period:key,local:reviewScope.local,t:t)
            rangeBar = bar
            bar.activate = { [weak self] in
                guard let self else { return }
                self.pause()
                self.summary?.compareInterval(self)
            }
        }
        configure(shared:map)
        didMove(toParent:summary)
        if let prior {
            speed = prior.speed
            updateSpeed()
            if reviewScope.local && prior.following { follow(true) }
        } else if let ruler { summary.transition(view,panel:face,ruler,received:track.reports[track.stops[index].report].received) }
    }

    func detach() {
        willMove(toParent:nil)
        close()
        view.removeFromSuperview()
        removeFromParent()
    }

    override func loadView() { view = Controls() }
    override func viewDidLoad() {
        super.viewDidLoad()
        view.accessibilityIdentifier = "puntivia.trackPlayer"
        view.backgroundColor = summary == nil ? .pvCanvas : .clear
        view.addSubview(canvas)
        canvas.addSubview(back)
        NotificationCenter.default.addObserver(self,selector: #selector(suspend),
            name: UIApplication.willResignActiveNotification,object: nil)
        NotificationCenter.default.addObserver(self,selector: #selector(resume),
            name: UIApplication.didBecomeActiveNotification,object: nil)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        guard summary == nil else { resume(); return }
        guard withdrawal == nil else { resume(); return }
        do {
            withdrawal = try runtime.onConsentWithdrawn { [weak self] in
                self?.close()
                self?.presentingViewController?.dismiss(animated: false)
            }
        } catch { dismiss(animated: true); return }
        configure()
    }
    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        suspend()
    }
    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if summary == nil && (isBeingDismissed || presentingViewController == nil) { close() }
    }
    @objc private func suspend() { pause(); surface?.disappear() }
    @objc private func resume() {
        if viewIfLoaded?.window != nil && runtime.hasConsent { surface?.appear() }
    }
    private func close() {
        pause()
        comparison?.suspend()
        withdrawal?.close()
        withdrawal = nil
        if summary == nil { surface?.close() }
        surface = nil
        NotificationCenter.default.removeObserver(self)
    }
    private func reason(_ error: Error) -> String {
        (error as? LocationProblem).map(t.problem) ?? error.localizedDescription
    }

    private func configure(shared: InspectorTrackMap? = nil) {
        let surface = shared ?? InspectorTrackMap(home: home,runtime: runtime,track: track)
        self.surface = surface
        surface.gesture = { [weak self] in self?.follow(false) }
        surface.failure = { [weak self] error in
            guard let self else { return }
            self.mapError.text = self.t("track_map_error") + " · " + self.reason(error)
            self.mapError.isHidden = false
            self.view.setNeedsLayout()
        }
        if shared == nil { view.insertSubview(surface, at: 0) }
        for item in [heading,full,target,mapError] { canvas.addSubview(item) }
        configureMode(0)
        heading.commit = { [weak self] in self?.showMode($0) }
        mapError.backgroundColor = .pvPane
        mapError.textColor = .pvBad
        mapError.textAlignment = .center
        mapError.numberOfLines = 0
        mapError.font = InspectorStyle.text(14,.medium)
        mapError.isHidden = true
        view.addSubview(face)
        view.addSubview(panel)
        panel.contentInsetAdjustmentBehavior = .never
        panel.delaysContentTouches = false
        let ruler = InspectorTrackRuler(track: track,duration: player.durationMs,title: t("track_seek"))
        self.ruler = ruler
        ruler.seek = { [weak self] in self?.seek($0) }
        for label in [stamp,length,clock,distance] {
            label.textColor = .pvSub
            label.font = InspectorStyle.text(12,.medium)
            label.minimumScaleFactor = 0.65
            label.adjustsFontSizeToFitWidth = true
            panel.addSubview(label)
        }
        for button in [info,previous,play,nextPoint,rate] { panel.addSubview(button) }
        panel.addSubview(ruler)
        panel.addSubview(readout)
        analysis.isHidden = true
        analysis.change = { [weak self] focus, seek in
            guard let self else { return }
            if seek { self.sample(focus.point) }
            self.surface?.compare(focus)
        }
        analysis.chooseMetric = { [weak self] in self?.chooseMetric() }
        analysis.inspect = { [weak self] direct in self?.comparisonDetails(direct:direct) }
        panel.addSubview(analysis)
        if let rangeBar { panel.addSubview(rangeBar) }
        for label in [length,distance] { label.textAlignment = .right }
        stamp.textColor = .pvEtch
        stamp.font = InspectorStyle.text(12,.semibold)
        clock.font = .monospacedDigitSystemFont(ofSize: 29,weight: .medium)
        clock.textColor = .pvInk
        clock.accessibilityIdentifier = "puntivia.trackClock"
        distance.font = InspectorStyle.numericSerif(20)
        distance.textColor = .pvInk
        length.text = t("track_length")
        distance.text = t.distance(meters)
        rate.titleLabel?.numberOfLines = 1
        rate.titleLabel?.adjustsFontSizeToFitWidth = true
        updateSpeed()
        // Attach the shared renderer at its final size, with the visible area already known.
        view.setNeedsLayout()
        view.layoutIfNeeded()
        if shared == nil { surface.open() }
        if let frame = start?.frame { seek(frame) } else { sample(start?.point ?? 0) }
        if let focus = start?.focus { showMode(1, reading:focus) }
        if let calculation = start?.calculation { showMode(2,calculation:calculation) }
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let safe = view.safeAreaLayoutGuide.layoutFrame
        guard safe.width > 0, safe.height > 0 else { return }
        back.frame = CGRect(x:12,y:12,width:48,height:48)
        guard let surface, let ruler else {
            canvas.frame = safe
            return
        }
        let wide = safe.width > safe.height && safe.width >= 550
        let panelWidth = wide ? min(395,max(300,safe.width/2)) : safe.width-20
        let extra = rangeBar?.height(width:panelWidth-32) ?? 0
        let panelHeight = extra == 0 ? min(282,safe.height-16) : min(282+extra,max(200,safe.height-190))
        let base = CGRect(x: wide ? safe.maxX-panelWidth-10 : safe.minX+10,
                          y: wide ? safe.minY+8 : safe.maxY-panelHeight-8,
                          width: panelWidth,height: wide ? safe.height-16 : panelHeight)
        face.frame = base
        panel.frame = base
        panel.contentSize = CGSize(width: panelWidth,height: 282+extra)
        canvas.frame = CGRect(x: safe.minX,y: safe.minY,width: wide ? base.minX-safe.minX-10 : safe.width,
                              height: wide ? safe.height : base.minY-safe.minY)
        let width = canvas.bounds.width
        let titleWidth = min(max(0,width-138),248)
        heading.frame = CGRect(x:(width-titleWidth)/2,y:14,width:titleWidth,height:44)
        full.frame = CGRect(x:width-60,y:12,width:48,height:48)
        target.frame = CGRect(x:width-60,y:canvas.bounds.maxY-108,width:48,height:48)
        // Resizing the container also resizes the SDK view. Capture the old projection first.
        surface.viewableArea(InspectorTrackFraming(area: canvas.frame,
            controlsBottom: canvas.frame.minY + max(back.frame.maxY, heading.frame.maxY, full.frame.maxY),
            follow: target.frame.offsetBy(dx: canvas.frame.minX, dy: canvas.frame.minY), landscape: wide))
        surface.frame = view.bounds
        mapError.frame = canvas.bounds.insetBy(dx: 18,dy: max(0,(canvas.bounds.height-100)/2))
        let w = panelWidth-32, top = extra+max(0,(base.height-282-extra)/2)
        rangeBar?.frame = CGRect(x:16,y:top-extra,width:w,height:extra)
        analysis.frame = CGRect(x:16,y:top+14,width:w,height:254)
        comparison?.frame = analysis.frame
        let right = min(w*0.35,max(76,length.intrinsicContentSize.width))
        let previousWidth = stamp.bounds.width
        stamp.frame = CGRect(x:16,y:top+13,width:w-right-4,height:20)
        if stamp.bounds.width != previousWidth { displayStamp() }
        length.frame = CGRect(x:16+w-right,y:top+13,width:right,height:20)
        clock.frame = CGRect(x:16,y:top+33,width:w*0.72,height:48)
        distance.frame = CGRect(x:16+w*0.72,y:top+33,width:w*0.28,height:48)
        ruler.frame = CGRect(x:16,y:top+81,width:w,height:88)
        readout.frame = CGRect(x:16,y:top+169,width:w,height:20)
        let gap = (w-252)/4
        var x: CGFloat = 16
        for button in [info,previous,play,nextPoint,rate] {
            let size: CGFloat = button === play ? 60 : 48
            button.bounds.size = CGSize(width:size,height:size)
            button.center = CGPoint(x:x+size/2,y:top+236)
            x += size+gap
        }
    }

    private func configureMode(_ index: Int) {
        heading.configure(names:[t("track_replay"),t("track_analysis"),t("track_process")],
                          identifiers:["puntivia.trackReplay","puntivia.trackAnalysis","puntivia.trackProcess"],
                          selected:index,palette:palette,singleRow:true)
    }

    private func showMode(_ destination: Int, reading: InspectorTrackProfile.Focus? = nil, calculation: InspectorTrial.Calculation? = nil) {
        guard let ruler, destination != mode else { return }
        pause()
        if destination == 2, comparison == nil {
            do {
                let data = try calculation?.data ?? InspectorTrackProcessing(track)
                let instrument = InspectorTrackComparison(data,t:t)
                if let line = calculation?.line { instrument.restoreLine(line) }
                instrument.frame = analysis.frame
                instrument.change = { [weak self] result,layer,point,seek in
                    if seek { self?.sample(point) }
                    self?.surface?.processing(result,layer:layer,point:point)
                }
                instrument.chooseMethod = { [weak self] in self?.chooseMethod() }
                instrument.input = { [weak self] in self?.editTolerance($0) }
                instrument.failure = { [weak self] in self?.report($0) }
                instrument.drawLine = { [weak self] line,layer,point,seek in
                    if seek { self?.sample(point) }
                    self?.surface?.simplify(line,layer:layer,point:point)
                }
                instrument.configure = { [weak self] in self?.editRules() }
                instrument.inspect = { [weak self] in self?.decision() }
                panel.addSubview(instrument)
                comparison = instrument
            } catch { configureMode(mode); report(error); return }
        }
        let prior = mode
        mode = destination
        rangeBar?.showAction(mode != 2)
        configureMode(mode)
        for item in [stamp,length,clock,distance,info,previous,play,nextPoint,rate,ruler,readout] as [UIView] {
            item.isHidden = mode != 0
        }
        analysis.isHidden = mode != 1
        if mode != 2 { comparison?.suspend() }
        comparison?.isHidden = mode != 2
        let anchor = estimated ? index+1 : index
        // Inspecting a pair can highlight a different point from the paused clock.
        // Carry that focus between instruments without seeking the player.
        if mode == 2 { comparison?.enter(at:prior == 1 ? analysis.point : anchor) }
        else if mode == 1 {
            if let reading { analysis.restore(reading) }
            else if prior == 2, let comparison { analysis.resume(at:comparison.point) }
            else { analysis.enter(at:anchor) }
        } else { surface?.compare(nil) }
    }

    private func chooseMethod() {
        guard let comparison else { return }
        let data = comparison.data, selected = comparison.methodIndex
        var names = [t("track_rule_view"),t("track_line")+" · "+t("track_line_raw")]
        var hints = [t("track_rule_hint"),t("track_line_hint")]
        if data.rules.count > 0 {
            names.append(t("track_line")+" · "+t("track_line_result"))
            hints.append(t(data.meters == nil ? "track_line_none" : "track_line_post_hint"))
        }
        let sheet = InspectorSheet(t:t,title:t("track_method"),close:{ [weak self] in self?.dismiss(animated:true) }) {
            InspectorChoiceOptions(names:names,ids:["trackRuleView","trackLineRaw","trackLineResult"],
                index:selected,hints:hints,enabled:[true,true,data.meters != nil]) { [weak self] index in
                self?.dismiss(animated:true)
                comparison.switchMethod(index)
            }
        }
        presentTrackSheet(sheet,reading:true)
    }

    private func editTolerance(_ meters: Double) {
        let t = self.t
        let sheet = InspectorSheet(t:t,title:t("track_line_exact"),close:{ [weak self] in self?.dismiss(animated:true) }) {
            InspectorToleranceInput(t:t,text:InspectorLineTolerance.decimal(meters)) { [weak self] value in
                self?.dismiss(animated:true)
                self?.comparison?.adjust(value)
            }
        }
        presentTrackSheet(sheet,reading:true)
    }

    private func editRules() {
        guard let comparison else { return }
        let t = self.t
        let sheet = InspectorSheet(t:t,title:t("track_rules"),close:{ [weak self] in self?.dismiss(animated:true) },tallReading:true) {
            InspectorTrackRules(data:comparison.data,t:t) { [weak self] data in
                self?.dismiss(animated:true)
                comparison.apply(data)
            }
        }
        presentTrackSheet(sheet,reading:true)
    }

    private func decision() {
        guard let comparison else { return }
        let point = comparison.point, data = comparison.data
        let line = comparison.line
        let scope = line?.scope(point,track:track) ?? data.scope(at:point)
        let rows = line?.readings(point,data:data,t:t) ?? data.readings(at:point,t:t)
        let sheet = InspectorReportSheet(track:track,origin:reviewScope,pair:nil,evidence:scope,
            comparisonTitle:line == nil ? "track_processing_info" : "track_line_inspect",readings:rows,journal:journal,t:t,
            close:{ [weak self] in self?.dismiss(animated:true) },reveal:{ [weak self] in self?.reveal($0) },
            editor:markEditor(InspectorTrial.mark(data,line,point)))
        presentTrackSheet(sheet,reading:true)
    }

    private func reveal(_ index: Int) {
        dismiss(animated:true) { [weak self] in
            self?.showMode(0)
            self?.sample(index)
        }
    }

    private func follow(_ value: Bool) {
        following = value
        surface?.follow(value)
        target.isSelected = value
        target.primary = value
        target.accessibilityTraits = value ? [.button,.selected] : .button
    }

    private func sample(_ i: Int) {
        guard track.stops.indices.contains(i) else { return }
        pause()
        let stop = track.stops[i]
        render(i,stop.coordinate,stop.progressMs,stop.timeMs,false)
    }
    private func seek(_ ms: Int64) {
        pause()
        do { display(try player.frame(at: ms)) } catch { report(error) }
    }
    private func display(_ frame: TrackPlayback.Frame) {
        render(track.lastStop(at: frame.progressMs),frame.coordinate,frame.progressMs,frame.sampledAtMs,frame.interpolated)
    }
    private func resumeAt(_ i: Int) -> InspectorRecordingIndex.Resume? {
        guard let recording = track.recording, i > 0 else { return nil }
        let current = track.stops[i]
        guard current.section > 0 else { return nil }
        let start = track.cuts[current.section-1]
        // Frames can skip the exact cut. Keep the cause through the first interval,
        // including coincident samples, without adding a pause to the playback clock.
        guard current.progressMs == track.stops[start].progressMs else { return nil }
        return recording.boundary(previous:track.stops[start-1].report,current:track.stops[start].report)
    }

    private func resumeReason(_ resume: InspectorRecordingIndex.Resume) -> String {
        if resume.reason == .failure { return t("recording_retried") }
        return t(resume.reason == .background ? "recording_foreground" : "recording_resumed")
    }

    private func pauseText(_ resume: InspectorRecordingIndex.Resume) -> String? {
        resume.elapsed < 0 ? nil : InspectorTrackRuler.elapsed(resume.elapsed,duration:resume.elapsed)
    }

    private func render(_ i: Int, _ point: GeoPoint, _ progress: Int64, _ ms: Int64, _ interpolated: Bool) {
        let firstFrame = position == nil
        let resumeChanged = track.recording != nil && index != i &&
            (resumeAt(index) != nil || resumeAt(i) != nil)
        let oldTime = time, oldEstimate = estimated, oldSection = track.stops[index].section
        let oldGroup = track.repeated(at: index,between: estimated)
        let group = track.repeated(at: i,between: interpolated)
        index = i
        position = point
        at = progress
        time = ms
        estimated = interpolated
        let value = history.readingTime(ms,precise: true)
        let face = NSMutableAttributedString(string: value)
        face.addAttributes([.font: UIFont.monospacedDigitSystemFont(ofSize: 18,weight: .medium),
                            .foregroundColor: UIColor.pvEtch],range: NSRange(location: 8,length: face.length-8))
        clock.attributedText = face
        if lastDate.isEmpty || oldTime/1000 != ms/1000 { lastDate = history.date(ms) }
        if oldTime/1000 != ms/1000 || oldEstimate != estimated || oldGroup != group || stamp.text == nil {
            let title = group == nil ? kind(track) : t(track.receiptTimeline ? "track_received" : "track_sampled")
            stampKind = title
            displayStamp()
        }
        if firstFrame || oldSection != track.stops[i].section || oldGroup != group || resumeChanged {
            if let resume = resumeAt(i) {
                readout.showResume(track.stops[i].section+1,of:track.sections,reason:resumeReason(resume),pause:pauseText(resume))
            } else { readout.showSection(track.stops[i].section+1, of: track.sections, repeated: group?.count) }
        }
        readout.display(progress)
        if previous.isEnabled != (i > 0 || estimated) { previous.isEnabled = i > 0 || estimated }
        if nextPoint.isEnabled != (i < track.measured-1) { nextPoint.isEnabled = i < track.measured-1 }
        ruler?.time = at
        surface?.display(point, index: i, interpolated: estimated, progressMs: progress)
    }
    private func kind(_ data: InspectorTrack) -> String {
        let between = data.repeated(at: index,between: true) != nil
        let key = estimated ? (between ? "track_between" : "track_interpolated") : "track_observed"
        return (data.receiptTimeline ? t("track_received") + " · " : "") + t(key)
    }
    private func report(_ error: Error) {
        pause()
        let alert = UIAlertController(title: t("track_review"),message: reason(error),preferredStyle: .alert)
        alert.addAction(.init(title: t("close"),style: .default))
        present(alert,animated: true)
    }
    private func chooseMetric() {
        let names = [t("track_pair"),t("track_accuracy_info"),t("track_intervals"),t("track_speeds"),t("track_sources")]
        let hints = [analysis.pairHint,analysis.pointName,analysis.intervalHint,analysis.speedHint,analysis.pointName]
        let values = [analysis.spacingReading,analysis.accuracyReading,analysis.intervalReading,analysis.speedReading,analysis.sourceReading]
        let selected = analysis.metric.rawValue
        let sheet = InspectorSheet(t:t,title:t("track_metrics"),close:{ [weak self] in self?.dismiss(animated:true) }) {
            InspectorChoiceOptions(names:names,ids:["trackSpacingMetric","trackAccuracyMetric","trackIntervalMetric","trackSpeedMetric","trackSourceMetric"],
                index:selected,hints:hints,readings:values) { [weak self] index in
                self?.dismiss(animated:true)
                if let metric = InspectorTrackProfile.Metric(rawValue:index) { self?.analysis.show(metric) }
            }
        }
        presentTrackSheet(sheet,reading:true)
    }

    private func comparisonDetails(direct:Bool) {
        if analysis.metric == .sources && !direct {
            let t = self.t, track = self.track, point = analysis.point
            let editor = markEditor(analysis.mark)
            let sheet = InspectorSheet(t:t,title:t("track_source_summary"),close:{ [weak self] in self?.dismiss(animated:true) },tallReading:true) {
                InspectorTrackSourceSheet(track:track,point:point,t:t,editor:editor,
                    isolate:{ [weak self] group in
                        self?.dismiss(animated:true)
                        self?.analysis.isolate(group)
                    }, inspect:{ [weak self] end in
                        self?.dismiss(animated:true)
                        self?.analysis.showSpacing(endingAt:end)
                    })
            }
            presentTrackSheet(sheet,reading:true)
            return
        }
        let sheet = InspectorReportSheet(track:track, origin:reviewScope, pair:analysis.pair, point:analysis.singlePoint ? analysis.point : nil,
            comparisonTitle:analysis.detailsTitle,readings:direct ? [] : analysis.readings,
            journal:journal, t:t, close:{ [weak self] in self?.dismiss(animated:true) },
            reveal:{ [weak self] in self?.reveal($0) },editor:markEditor(analysis.mark))
        presentTrackSheet(sheet,reading:true)
    }

    private func markEditor(_ mark: InspectorReviewMark?) -> InspectorMarkEditor? {
        guard let markContext, let mark else { return nil }
        return InspectorMarkEditor(context:markContext,mark:mark)
    }

    private func displayStamp() {
        guard !stampKind.isEmpty else { return }
        let value = lastDate+"  ·  "+stampKind
        let full = reviewScope.label+"  ·  "+value
        let width = (full as NSString).size(withAttributes:[.font:stamp.font.withSize(10)]).width
        stamp.text = width < stamp.bounds.width ? full : value
        stamp.accessibilityLabel = full
    }

    private func details() {
        pause()
        guard let position else { return }
        let t = self.t
        let sample = track.stops[index]
        let group = track.repeated(at: index,between: estimated)
        let source = estimated ? t(group == nil ? "track_interpolation_note" : "track_same_note")
            : history.source(sample.source) + (sample.accuracy.map { " · ± " + t.distance($0) } ?? "")
        let title = history.date(time, precise: true)
        let mode = kind(track)
        let system = position.coordinateSystem.displayName
        let longitude = String(format: "%.8f°",locale: Locale(identifier: "en_US_POSIX"),position.longitude)
        let latitude = String(format: "%.8f°",locale: Locale(identifier: "en_US_POSIX"),position.latitude)
        let scope = reviewScope
        let resume = sample.section > 0 ? resumeAt(track.cuts[sample.section-1]) : nil
        let resumption = resume.map { resumeReason($0)+(pauseText($0).map { " · "+$0 } ?? "") }
        let stats = String(format: t("track_stats"),track.measured,track.retained,track.sections)
        let receiptTimeline = track.receiptTimeline
        let note = t(track.singlePlace ? "track_same_track" : "track_note")
        let hasGaps = track.hasGaps
        let interval: String?
        if let group {
            let first = track.stops[group.lowerBound].timeMs, last = track.stops[group.upperBound].timeMs
            interval = history.date(first) == history.date(last)
                ? history.readingTime(first,precise: true) + " – " + history.readingTime(last,precise: true)
                : history.date(first,precise: true) + " – " + history.date(last,precise: true)
        } else { interval = nil }
        let editor = markEditor(.replay(track,at:index,frame:estimated ? at : nil))
        let span = t("track_elapsed") + "  " + readout.durationText
        let sheet = InspectorSheet(t: t,title: t("track_details"), close: { [weak self] in self?.dismiss(animated: true) },
                                   tallReading: editor?.context.request != nil) {
            VStack(alignment: .leading,spacing: 8) {
                HStack {
                    Text(mode)
                    Spacer()
                    Text(system)
                }.id("playbackReading").font(InspectorToolComponents.font(13,.semibold)).foregroundColor(Color(UIColor.pvEtch))
                Text(title).font(InspectorToolComponents.font(14,.medium)).foregroundColor(Color(UIColor.pvSub))
                VStack(alignment: .leading, spacing: 4) {
                    Self.coordinate(t, t("longitude"),longitude)
                    Self.coordinate(t, t("latitude"),latitude)
                }.padding(.vertical,4)
                Text(source).foregroundColor(Color(UIColor.pvSub))
                editor
                if let interval, let group {
                    Text(String(format: t("track_same_observations"),group.count))
                        .fontWeight(.semibold).foregroundColor(Color(UIColor.pvEtch))
                    Text(interval).foregroundColor(Color(UIColor.pvSub))
                }
                Divider().padding(.vertical,6)
                Text(scope.title).fontWeight(.semibold).foregroundColor(Color(UIColor.pvEtch))
                if !scope.range.isEmpty { Text(scope.range) }
                if scope.partial { Text(t("review_partial")) }
                if let resumption { Text(resumption) }
                Text(stats).font(.system(size: 15,weight: .semibold))
                Text(span)
                if receiptTimeline { Text(t("track_receipt_note")).foregroundColor(Color(UIColor.pvEtch)) }
                Text(note).foregroundColor(Color(UIColor.pvSub))
                if hasGaps { Text(t("track_gap_note")).foregroundColor(Color(UIColor.pvSub)) }
            }.frame(maxWidth: .infinity,alignment: .leading).font(InspectorToolComponents.font(14)).monospacedDigit()
        }
        let reading = ScrollViewReader { proxy in
            sheet.onPreferenceChange(InspectorMarkEditing.self) { editing in
                if !editing { proxy.scrollTo("playbackReading",anchor:.top) }
            }
        }
        presentTrackSheet(reading,reading:editor != nil)
    }

    private static func coordinate(_ t: InspectorText, _ label: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline,spacing: 10) {
            Text(label).font(InspectorToolComponents.font(13)).foregroundColor(Color(UIColor.pvSub))
                .frame(width: t.usesChineseLabels ? 38 : 88,alignment: .leading)
            Text(value).font(.system(size: 19,weight: .medium,design: .monospaced))
                .lineLimit(1).minimumScaleFactor(0.7)
        }
    }

    private func updateSpeed() {
        rate.setTitle("\(speed)×",for: .normal)
        rate.accessibilityValue = "\(speed)×"
    }
    private func changeSpeed() {
        if timer != nil { tick() }
        speed = speed == 4 ? 1 : speed * 2
        if timer != nil { surface?.playbackRate = speed }
        updateSpeed()
        origin = at
        started = ProcessInfo.processInfo.systemUptime
    }
    private func toggle() {
        if timer != nil { tick(); pause(); return }
        if at == player.durationMs { sample(0) }
        origin = at
        started = ProcessInfo.processInfo.systemUptime
        play.setImage(UIImage(systemName: "pause.fill"),for: .normal)
        play.accessibilityLabel = t("track_pause")
        let timer = Timer(timeInterval: 1/30, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.tick() }
        }
        self.timer = timer
        surface?.playbackRate = speed
        RunLoop.main.add(timer,forMode: .common)
    }
    private func pause() {
        guard let timer else { return }
        timer.invalidate()
        self.timer = nil
        surface?.playbackRate = 0
        play.setImage(UIImage(systemName: "play.fill"),for: .normal)
        play.accessibilityLabel = t("track_play")
    }
    private func tick() {
        guard runtime.hasConsent else { pause(); return }
        let delta = Int64((ProcessInfo.processInfo.systemUptime-started)*1000)
        do {
            display(try player.advance(fromMs: origin,elapsedMs: delta,rate: Double(speed)))
            if at == player.durationMs { pause() }
        } catch { report(error) }
    }
}

@MainActor extension UIViewController {
    func presentTrackSheet<Content: View>(_ sheet: Content, reading: Bool = false,
                                          appearance: UIUserInterfaceStyle? = nil) {
        // UIKit owns this presentation. Use the same content measurement as a SwiftUI sheet.
        let host = UIHostingController(rootView:sheet.onPreferenceChange(InspectorSheetSize.self) { [weak self] sizes in
            guard #available(iOS 16.0,*), reading, sizes["content"] != nil, sizes["header"] != nil,
                  let presented = self?.presentedViewController, let panel = presented.sheetPresentationController,
                  !presented.isBeingDismissed else { return }
            let height = ceil(InspectorSheetSize.naturalHeight(sizes))
            guard abs(height-presented.preferredContentSize.height) > 1 else { return }
            presented.preferredContentSize.height = height
            panel.animateChanges { panel.invalidateDetents() }
        })
        host.overrideUserInterfaceStyle = appearance ?? overrideUserInterfaceStyle
        if #available(iOS 16.0,*), reading {
            host.sheetPresentationController?.detents = [.custom { [weak host] context in
                let limit = context.maximumDetentValue * 0.78
                let measured = host?.preferredContentSize.height ?? 0
                return measured > 0 ? min(limit,max(180,measured)) : limit
            },.large()]
        } else {
            host.sheetPresentationController?.detents = [.medium(),.large()]
        }
        host.sheetPresentationController?.prefersGrabberVisible = true
        host.sheetPresentationController?.preferredCornerRadius = 28
        present(host,animated: true)
    }
}
