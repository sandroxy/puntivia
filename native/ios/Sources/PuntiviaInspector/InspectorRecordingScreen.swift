import SwiftUI
import UIKit
import PuntiviaLocation

/// Views own the temporary map presentation. The inspector owns the recording.
@MainActor final class InspectorRecordingScreen: UIViewController {
    static func open(_ screen: InspectorToolsScreen, archive: InspectorRecording? = nil) {
        let owner = screen.owner
        guard screen.presentedViewController == nil else { return }
        guard owner.runtime.hasConsent else {
            owner.accessAction()
            return
        }
        open(from: screen,owner: owner,archive: archive)
    }

    static func open(from screen: UIViewController, owner: PuntiviaInspectorController,
                     archive: InspectorRecording? = nil, source: InspectorRecordingReturn? = nil,
                     shortcut: (InspectorPinDestination,InspectorReviewMark.Position?)? = nil) {
        let model = archive ?? owner.recording
        model.prepare()
        let controller = InspectorRecordingScreen(owner,recording:model)
        controller.modalPresentationStyle = .fullScreen
        controller.overrideUserInterfaceStyle = owner.display.appearance
        controller.view.tintColor = owner.display.accent
        controller.returnControl = source
        controller.shortcut = shortcut
        if shortcut?.1 != nil { controller.summaryControls.forEach { $0.alpha = 0 } }
        if let source {
            controller.expansion = InspectorRecordingTransition(source:source,in:screen.view,model:model,
                panel:controller.panel,scale:controller.scale,controls:controller.summaryControls)
        }
        screen.present(controller,animated:source == nil)
    }

    private var shortcut: (InspectorPinDestination,InspectorReviewMark.Position?)?
    private var directReading = false
    private var leavingPeriod = false

    private func enterShortcut(_ destination: InspectorPinDestination, _ position: InspectorReviewMark.Position?) {
        directReading = true
        if let intervals = destination.intervals, let index = intervals.index(destination.mark) {
            guard let track = destination.track else { presentPeriods(intervals.data,selection:index,returning:false); return }
            returnPeriod = (intervals.data,index)
            let scope = InspectorReviewScope(data:intervals.data,selection:index,recording:true,name:recordingTitle,t:t)
            showReview(track,reports:false,scope:scope,start:position)
        } else if let track = destination.track {
            review = track
            showReview(track,reports:false,start:position)
        }
        if player == nil { summaryControls.forEach { $0.alpha = 1 } }
    }

    static func scopeButton() -> UIButton {
        let scope = UIButton(type:.system)
        var disclosure = UIButton.Configuration.plain()
        disclosure.imagePlacement = .trailing
        disclosure.imagePadding = 6
        disclosure.contentInsets = .init(top:0,leading:14,bottom:0,trailing:14)
        disclosure.titleLineBreakMode = .byTruncatingTail
        disclosure.image = UIImage(systemName:"chevron.down",withConfiguration:
            UIImage.SymbolConfiguration(pointSize:12,weight:.semibold))?
            .withTintColor(.pvEtch,renderingMode:.alwaysOriginal)
        scope.configuration = disclosure
        InspectorStyle.action(scope,radius:12,fontSize:13,onFace:true)
        scope.titleLabel?.minimumScaleFactor = 0.75
        scope.titleLabel?.adjustsFontSizeToFitWidth = true
        scope.accessibilityIdentifier = "puntivia.recordingScope"
        return scope
    }

    static func status(_ model: InspectorRecording) -> String {
        if model.loading { return "recording_loading" }
        if model.saving { return "recording_saving" }
        if model.renameFailed { return "recording_rename_failed" }
        if model.storageError != nil { return model.ended ? "recording_storage_failed" : "recording_load_failed" }
        switch model.state {
        case .ready: return "recording_ready"
        case .running: return model.capture?.latest == nil ? "recording_waiting" : "recording_running"
        case .paused: return "recording_paused"
        case .background: return "recording_background"
        case .failed: return "recording_failed"
        case .full: return "recording_full"
        case .interrupted: return "recording_interrupted"
        case .ended: return model.persistent ? "recording_saved" : "recording_held"
        }
    }

    private var expansion: InspectorRecordingTransition?
    private weak var returnControl: InspectorRecordingReturn?
    private(set) weak var owner: PuntiviaInspectorController?
    private let runtime: PuntiviaLocation
    private let policy: InspectorRequestPolicy
    let t: InspectorText
    let recording: InspectorRecording
    private let surface: InspectorTrackMap
    private let scale: InspectorReceiptScale
    private let panel = UIScrollView()
    private let face = InspectorOpticalSurface(.face, radius: 23)
    private var withdrawal, compass: Subscription?
    private var timer: Timer?
    private var visible = false, following = true, showingEnd = false
    private var ended: Bool { recording.ended }
    private var hasLiveFrame = false
    private var review: InspectorTrack?
    private var reading = false
    private var readErrorVisible = false
    private var player: InspectorTrackPlayer?
    private var handoff: InspectorReviewTransition?
    private var summaryControls: [UIView] { [back,titleChip,full,target,mapError,face,panel] }
    private let titleChip = UILabel(), mapError = UILabel(), state = UILabel(), age = UILabel()
    private let scope = InspectorRecordingScreen.scopeButton()
    private let background = UILabel()
    private let clock = UILabel(), distance = UILabel(), timeTitle = UILabel(), lengthTitle = UILabel()
    private let total = UILabel(), accepted = UILabel(), discarded = UILabel(), errors = UILabel()
    private let accuracy = UILabel(), speed = UILabel(), source = UILabel()
    private let nameLabel = UILabel(), name = UILabel()
    private var marksOwner: UUID?
    private var marksRevision = -1
    private lazy var marks = icon("Marks","review_marks","bookmark.fill") { $0.read(reports:false,marks:true) }
    private lazy var management = icon("Manage","recording_manage","ellipsis") { $0.manage() }
    private let metrics = [UILabel(),UILabel(),UILabel()]
    private lazy var back = icon("Back","back","chevron.down") { $0.collapse() }

    private func collapse() {
        guard let expansion, !ended else { dismiss(animated:returnControl == nil); return }
        guard !expansion.closing else { return }
        expansion.start(in:view) { [weak self] in self?.dismiss(animated:false) }
    }
    private lazy var full = icon("Overview","track_full","viewfinder") { $0.follow(false); $0.surface.overview() }
    private lazy var target = icon("Follow","recording_follow","location") { $0.follow(!$0.following) }
    private let primary = InspectorActionButton(primary:true,onFace:true)
    private let finish: InspectorActionButton
    private let notice = InspectorActionButton(primary:false,compact:true,onFace:true)
    private let noticeText = UILabel()

    private init(_ owner: PuntiviaInspectorController, recording: InspectorRecording) {
        self.owner = owner
        runtime = owner.runtime
        policy = owner.requestPolicy
        t = owner.copy
        self.recording = recording
        finish = InspectorActionButton(primary:false,onFace:true)
        scale = InspectorReceiptScale(recording, owner.copy)
        surface = InspectorTrackMap(home:owner.mapScreen,runtime:owner.runtime,track:nil)
        super.init(nibName:nil,bundle:nil)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    private func icon(_ name: String, _ key: String, _ symbol: String,
                      _ handler: @escaping (InspectorRecordingScreen) -> Void) -> InspectorActionButton {
        let button = InspectorActionButton(primary:false,onFace:true)
        button.contentEdgeInsets = .zero
        button.layer.cornerRadius = 24
        button.accessibilityIdentifier = "puntivia.recording" + name
        button.accessibilityLabel = t(key)
        button.setPreferredSymbolConfiguration(.init(pointSize:18,weight:.medium),forImageIn:.normal)
        button.setImage(UIImage(systemName:symbol),for:.normal)
        button.addAction(UIAction { [weak self] _ in if let self { handler(self) } },for:.touchUpInside)
        return button
    }

    override var preferredStatusBarStyle: UIStatusBarStyle {
        traitCollection.userInterfaceStyle == .dark ? .lightContent : .darkContent
    }

    override func viewDidLoad() {
        super.viewDidLoad()
        scale.openPeriods = { [weak self] time in self?.readPeriods(time) }
        view.accessibilityIdentifier = "puntivia.recording"
        view.backgroundColor = .pvCanvas
        for item in [surface,back,titleChip,full,target,mapError,face,panel] { view.addSubview(item) }
        target.setImage(UIImage(systemName:"location.fill"),for:.selected)
        surface.gesture = { [weak self] in self?.follow(false) }
        surface.failure = { [weak self] error in self?.showError(error) }
        titleChip.text = t("recording_title")
        titleChip.font = InspectorStyle.text(15,.semibold)
        titleChip.textColor = .pvInk
        titleChip.backgroundColor = .pvPane
        titleChip.layer.cornerRadius = 20
        titleChip.clipsToBounds = true
        titleChip.textAlignment = .center
        titleChip.adjustsFontSizeToFitWidth = true
        mapError.backgroundColor = .pvPane
        mapError.textColor = .pvBad
        mapError.textAlignment = .center
        mapError.numberOfLines = 0
        mapError.font = InspectorStyle.text(14,.medium)
        mapError.isHidden = true
        panel.contentInsetAdjustmentBehavior = .never
        panel.layer.cornerRadius = 23
        for label in [state,age,timeTitle,lengthTitle,clock,distance,total,accepted,discarded,errors,accuracy,speed,source] + metrics {
            label.textColor = .pvSub
            label.font = InspectorStyle.text(11,.medium)
            label.minimumScaleFactor = 0.64
            label.adjustsFontSizeToFitWidth = true
            panel.addSubview(label)
        }
        state.font = InspectorStyle.text(13,.semibold)
        state.accessibilityIdentifier = "puntivia.recordingStatus"
        age.font = InspectorStyle.text(12,.medium)
        background.font = InspectorStyle.text(11,.semibold)
        background.textColor = .themed(0x255887,0xa7d4ff)
        background.backgroundColor = UIColor.themed(0x246db8,0x3c85c7).withAlphaComponent(0.15)
        background.textAlignment = .center
        background.layer.cornerRadius = 6
        background.clipsToBounds = true
        background.adjustsFontSizeToFitWidth = true
        background.minimumScaleFactor = 0.75
        background.accessibilityIdentifier = "puntivia.recordingDelivery"
        panel.addSubview(background)
        scope.addAction(UIAction { [weak self] _ in self?.chooseScope(retry:false) },for:.touchUpInside)
        panel.addSubview(scope)
        timeTitle.text = t("recording_time")
        lengthTitle.text = t("track_length")
        clock.font = .monospacedDigitSystemFont(ofSize:34,weight:.medium)
        clock.accessibilityIdentifier = "puntivia.recordingClock"
        distance.font = InspectorStyle.numericSerif(25)
        for label in [accuracy,speed,source] { label.font = InspectorStyle.text(15,.semibold) }
        for label in [clock,distance,accuracy,speed,source] { label.textColor = .pvInk }
        for label in [accepted,discarded,errors] { label.font = InspectorStyle.text(12,.semibold) }
        total.text = t("recording_total")
        accepted.textColor = .themed(0x006878,0x9aeaf3)
        accepted.accessibilityIdentifier = "puntivia.recordingAccepted"
        discarded.accessibilityIdentifier = "puntivia.recordingDiscarded"
        errors.accessibilityIdentifier = "puntivia.recordingErrors"
        distance.accessibilityIdentifier = "puntivia.recordingDistance"
        discarded.textColor = .pvEtch
        for label in [age,distance,lengthTitle,errors,metrics[2],source] { label.textAlignment = .right }
        for label in [discarded,metrics[1],speed] { label.textAlignment = .center }
        for (i,key) in ["accuracy","speed","source"].enumerated() { metrics[i].text = t("recording_"+key) }
        panel.addSubview(scale)
        nameLabel.font = InspectorStyle.text(11,.semibold)
        nameLabel.text = t("recording_name")
        nameLabel.textColor = .pvEtch
        name.font = InspectorStyle.text(17,.semibold)
        name.textColor = .pvInk
        name.accessibilityIdentifier = "puntivia.recordingName"
        name.lineBreakMode = .byTruncatingTail
        name.isUserInteractionEnabled = true
        name.addGestureRecognizer(UITapGestureRecognizer(target:self,action:#selector(editName)))
        marks.layer.cornerRadius = 12
        marks.isHidden = true
        panel.addSubview(marks)
        management.layer.cornerRadius = 12
        for item in [nameLabel,name,management] { panel.addSubview(item) }
        for button in [primary,finish] {
            button.contentEdgeInsets = .init(top:0,left:6,bottom:0,right:6)
            button.layer.cornerRadius = 12
            button.titleLabel?.numberOfLines = 1
            button.titleLabel?.adjustsFontSizeToFitWidth = true
            panel.addSubview(button)
        }
        notice.isHidden = true
        noticeText.font = InspectorStyle.text(13,.semibold)
        noticeText.textColor = .pvInk
        noticeText.numberOfLines = 2
        noticeText.translatesAutoresizingMaskIntoConstraints = false
        notice.addSubview(noticeText)
        notice.accessibilityIdentifier = "puntivia.recordingNotices"
        notice.addAction(UIAction { [weak self] _ in self?.notices() },for:.touchUpInside)
        panel.addSubview(notice)
        let arrow = UIImageView(image: UIImage(systemName:"chevron.right",
            withConfiguration: UIImage.SymbolConfiguration(pointSize:12,weight:.semibold)))
        arrow.tintColor = .pvEtch
        arrow.contentMode = .center
        arrow.setContentHuggingPriority(.required,for:.horizontal)
        arrow.setContentCompressionResistancePriority(.required,for:.horizontal)
        arrow.translatesAutoresizingMaskIntoConstraints = false
        notice.addSubview(arrow)
        NSLayoutConstraint.activate([
            noticeText.leadingAnchor.constraint(equalTo:notice.leadingAnchor,constant:12),
            noticeText.trailingAnchor.constraint(equalTo:arrow.leadingAnchor,constant:-8),
            noticeText.centerYAnchor.constraint(equalTo:notice.centerYAnchor),
            arrow.trailingAnchor.constraint(equalTo:notice.trailingAnchor,constant:-12),
            arrow.centerYAnchor.constraint(equalTo:notice.centerYAnchor)
        ])
        primary.accessibilityIdentifier = "puntivia.recordingPrimary"
        finish.accessibilityIdentifier = "puntivia.recordingFinish"
        primary.addAction(UIAction { [weak self] _ in self?.activate() },for:.touchUpInside)
        finish.addAction(UIAction { [weak self] _ in
            guard let self, !self.reading else { return }
            if self.recording.browsing {
                if self.playable { self.read(reports:true) } else { self.dismiss(animated:true) }
            } else if self.ended { self.review = nil; self.follow(true); self.recording.newRecording() }
            else { self.confirm() }
        },for:.touchUpInside)
        NotificationCenter.default.addObserver(self,selector:#selector(suspend),name:UIApplication.willResignActiveNotification,object:nil)
        NotificationCenter.default.addObserver(self,selector:#selector(resume),name:UIApplication.didBecomeActiveNotification,object:nil)
        render()
    }

    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        let safe = view.safeAreaLayoutGuide.layoutFrame
        guard safe.width > 0, safe.height > 0 else { return }
        let wide = safe.width > safe.height && safe.width >= 550
        let width = wide ? min(395,max(300,safe.width/2)) : safe.width-20
        let extra: CGFloat = notice.isHidden ? 0 : 50
        let header: CGFloat = scope.isHidden ? 0 : 22
        let height = wide ? safe.height-16 : min(324+extra+header,max(220,safe.height-230))
        let base = CGRect(x:wide ? safe.maxX-width-10 : safe.minX+10,y:safe.maxY-height-8,width:width,height:height)
        face.frame = base
        panel.frame = base
        panel.contentSize = CGSize(width:width,height:324+extra+header)
        let area = CGRect(x:safe.minX,y:safe.minY,width:wide ? base.minX-safe.minX-10 : safe.width,
                          height:wide ? safe.height : base.minY-safe.minY)
        back.frame = CGRect(x:area.minX+12,y:area.minY+12,width:48,height:48)
        full.frame = CGRect(x:area.maxX-60,y:area.minY+12,width:48,height:48)
        target.frame = CGRect(x:area.maxX-60,y:area.maxY-108,width:48,height:48)
        let chip = min(max(1,area.width-134),titleChip.intrinsicContentSize.width+28)
        titleChip.frame = CGRect(x:area.midX-chip/2,y:area.minY+16,width:chip,height:40)
        mapError.frame = area.insetBy(dx:18,dy:max(0,(area.height-100)/2))
        if player == nil {
            surface.viewableArea(InspectorTrackFraming(area:area,controlsBottom:back.frame.maxY,
                follow:target.frame,landscape:wide))
            surface.frame = view.bounds
        }

        let y = max(0,(base.height-324-extra-header)/2)+14+header, w = width-34
        func row(_ labels: [UILabel], _ offset: CGFloat, _ h: CGFloat, _ weights: [CGFloat]) {
            var x: CGFloat = 17
            let total = weights.reduce(0,+)
            for (label,weight) in zip(labels,weights) {
                let length = w*weight/total
                label.frame = CGRect(x:x,y:y+offset,width:length,height:h)
                x += length
            }
        }
        if !scope.isHidden {
            let button = min(w*0.62,scope.intrinsicContentSize.width)
            scope.frame = CGRect(x:width-17-button,y:y-header,width:button,height:44)
            state.frame = CGRect(x:17,y:y-header,width:w-button-8,height:44)
        } else if !background.isHidden {
            let badge = min(w*0.32,background.intrinsicContentSize.width+12)
            let label = min(w*0.61-badge-6,state.intrinsicContentSize.width)
            state.frame = CGRect(x:17,y:y,width:label,height:22)
            background.frame = CGRect(x:state.frame.maxX+6,y:y,width:badge,height:22)
            age.frame = CGRect(x:background.frame.maxX+6,y:y,width:w-label-badge-12,height:22)
        } else { row([state,age],0,22,[1,1.18]) }
        row([timeTitle,lengthTitle],22,21,[1,1])
        row([clock,distance],43,43,[1.52,1])
        if total.isHidden { row([accepted,discarded,errors],86,26,[1.32,1.2,1.05]) }
        else { row([total,accepted,discarded,errors],86,26,[0.6,1.32,1.2,1.05]) }
        accepted.frame.size.width -= 3
        discarded.frame = discarded.frame.insetBy(dx:3,dy:0)
        scale.frame = CGRect(x:0,y:y+112,width:width,height:72)
        row(metrics,189,19,[1,1.12,1.16])
        row([accuracy,speed,source],208,23,[1,1.12,1.16])
        let space: CGFloat = marks.isHidden ? 54 : 106
        nameLabel.frame = CGRect(x:17,y:y+191,width:w-space,height:18)
        name.frame = CGRect(x:17,y:y+209,width:w-space,height:27)
        marks.frame = CGRect(x:width-113,y:y+192,width:44,height:44)
        management.frame = CGRect(x:width-61,y:y+192,width:44,height:44)
        notice.frame = CGRect(x:17,y:y+237,width:w,height:44)
        primary.frame = CGRect(x:17,y:y+248+extra,width:finish.isHidden ? w : (w-10)*0.6,height:48)
        finish.frame = CGRect(x:primary.frame.maxX+10,y:y+248+extra,width:(w-10)*0.4,height:48)
    }

    override func viewDidAppear(_ animated: Bool) {
        super.viewDidAppear(animated)
        let opening = withdrawal == nil
        if opening {
            do {
                withdrawal = try runtime.onConsentWithdrawn { [weak self] in
                    self?.close()
                    self?.presentingViewController?.dismiss(animated:false)
                }
            } catch { dismiss(animated:true); return }
            recording.changed = { [weak self] in
                // Freeze controls when a watch stops, even before the app takes its snapshot.
                // Live background reports must not keep painting the map or driving timers.
                guard let self, self.visible || !self.recording.running else { return }
                self.render()
            }
            surface.open()
            follow(!ended)
        }
        resume()
        if opening, !ended { expansion?.start(in:view) }
        if opening, let shortcut {
            self.shortcut = nil
            enterShortcut(shortcut.0,shortcut.1)
        }
    }

    override func viewWillDisappear(_ animated: Bool) {
        super.viewWillDisappear(animated)
        suspend()
    }
    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        if isBeingDismissed || presentingViewController == nil { close() }
    }
    @objc private func suspend() {
        visible = false
        expansion?.finish()
        handoff?.finish()
        scale.stopTransition()
        stopTimers()
        surface.disappear()
    }
    @objc private func resume() {
        guard viewIfLoaded?.window != nil, runtime.hasConsent else { return }
        visible = true
        surface.appear()
        render()
    }

    private func stopTimers() {
        timer?.invalidate()
        timer = nil
        scale.ticking(false)
        compass?.close()
        compass = nil
    }
    private func close() {
        handoff?.finish()
        player?.detach()
        player = nil
        stopTimers()
        recording.changed = nil
        withdrawal?.close()
        withdrawal = nil
        surface.close()
        if returnControl != nil { owner?.mapScreen.restoreAfterRecording() }
        NotificationCenter.default.removeObserver(self)
    }
    private func showError(_ error: Error) {
        readErrorVisible = false
        mapError.text = (error as? LocationProblem).map(t.problem) ?? error.localizedDescription
        mapError.isHidden = false
    }
    private func follow(_ enabled: Bool) {
        following = enabled
        surface.follow(enabled)
        target.isSelected = enabled
        target.primary = enabled
        target.accessibilityTraits = enabled ? [.button,.selected] : .button
    }
    private func activate() {
        if recording.storageError != nil { recording.retryStorage() }
        else if recording.running { recording.stop(.paused) }
        else if recording.backgroundFailure { chooseScope(retry:true) }
        else if ended, recording.capture?.reports.isEmpty == false { read(reports:!playable) }
        else if ended { dismiss(animated:true) }
        else { start() }
    }

    private func chooseScope(retry: Bool) {
        guard presentedViewController == nil, retry ? recording.backgroundFailure : recording.state == .ready else { return }
        let copy = t
        let choice = retry ? -1 : recording.backgroundAllowed ? 1 : 0
        let sheet = InspectorSheet(t:t,title:t(retry ? "recording_scope_retry" : "recording_scope_title"),
                                   close:{ [weak self] in self?.dismiss(animated:true) }) {
            if retry { Text(copy("recording_scope_retry_note")).font(InspectorToolComponents.font(14)) }
            InspectorChoiceOptions(
                names:[copy(retry ? "recording_scope_retry_pause" : "recording_scope_pause"),
                       copy(retry ? "recording_scope_retry_live" : "recording_scope_live")],
                ids:["recordingForeground","recordingBackground"],index:choice,
                hints:retry ? [] : [copy("recording_scope_pause_note"),copy("recording_scope_live_note")]) { [weak self] index in
                    self?.dismiss(animated:true) { [weak self] in
                        guard let self, self.runtime.hasConsent,
                              retry ? self.recording.backgroundFailure : self.recording.state == .ready else { return }
                        self.recording.selectBackground(index == 1)
                        if retry { self.start() }
                    }
                }
        }
        presentTrackSheet(sheet,reading:true)
    }

    private func start() {
        // The full-screen map suspends the presenting controller and clears its
        // service cache. The watch checks the actual service off the main thread.
        if runtime.hasConsent, runtime.accessKey != nil, let owner, owner.authorized {
            recording.start(runtime,policy:policy,delivery:owner.backgroundTask.delivery)
        }
        else { dismiss(animated:true) { [weak owner] in owner?.accessAction() } }
    }

    private func confirm() {
        let message = t(recording.persistent ? "recording_end_body" : "recording_embedded_end")
        let alert = UIAlertController(title:t("recording_end_title"),message:message,preferredStyle:.alert)
        alert.addAction(UIAlertAction(title:t("cancel"),style:.cancel))
        alert.addAction(UIAlertAction(title:t("recording_stop"),style:.default) { [weak self] _ in
            self?.recording.stop(.ended)
        })
        present(alert,animated:true)
    }

    var recordingTitle: String? { name.text }

    private func title(for data: InspectorRecording.Capture) -> String {
        if let title = data.name { return title }
        let formatter = DateFormatter()
        formatter.locale = t.locale
        formatter.dateFormat = t.usesChineseLabels ? "yyyy年M月d日  HH:mm" : "MMM d, yyyy  HH:mm"
        return formatter.string(from:Date(timeIntervalSince1970:Double(data.started)/1000))
    }

    private var playable: Bool { recording.capture?.path.last?.distance != nil }

    private func updateNotice() {
        let count = recording.capture?.interruptions.count ?? 0
        var parts = [String]()
        if recording.storageError != nil { parts.append(t("recording_error_detail")) }
        else if recording.nearLimit { parts.append(t("recording_near_limit")) }
        if count > 0 { parts.append(String(format:t("recording_stops"),count)) }
        notice.isHidden = parts.isEmpty
        let title = parts.joined(separator:"\n")
        if title != noticeText.text {
            noticeText.text = title
            notice.accessibilityLabel = title
        }
    }

    private func notices() {
        guard runtime.hasConsent, !reading, presentedViewController == nil else { return }
        let recording = self.recording, t = self.t, ended = self.ended
        let issues = recording.capture?.interruptions ?? []
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier:"en_US_POSIX")
        formatter.dateFormat = "yyyy-MM-dd  HH:mm:ss.SSS"
        let sheet = InspectorSheet(t:t,title:t("recording_notices"),close:{ [weak self] in self?.dismiss(animated:true) }) {
            VStack(alignment:.leading,spacing:10) {
                if let error = recording.storageError {
                    Text(t(Self.status(recording))).font(InspectorToolComponents.font(15,.semibold))
                    Text(error.localizedDescription)
                    if ended && !recording.renameFailed { Text(t("recording_write_hint")) }
                }
                if recording.nearLimit {
                    Text(t("recording_near_limit")).font(InspectorToolComponents.font(15,.semibold))
                    Text(t("recording_capacity_hint"))
                }
                if !issues.isEmpty {
                    Text(String(format:t("recording_stops"),issues.count)).font(InspectorToolComponents.font(15,.semibold))
                    Text(t("recording_stop_hint"))
                    ForEach(issues.indices.reversed(),id:\.self) { i in
                        let issue = issues[i]
                        let date = Date(timeIntervalSince1970:Double(issue.wall)/1000)
                        Text(formatter.string(from:date)).monospacedDigit().fontWeight(.semibold).padding(.top,6)
                        if let row = issue.row {
                            Text([row.outcome,row.fields["nativeCode"],row.fields["nativeDomain"],row.fields["stage"]]
                                .compactMap { $0 }.joined(separator:" · "))
                        } else { Text(t("recording_cause_missing")) }
                    }
                }
            }.font(InspectorToolComponents.font(14,.regular)).frame(maxWidth:.infinity,alignment:.leading)
        }
        presentTrackSheet(sheet,reading:true)
    }

    private func manage() {
        guard ended, management.isEnabled, !reading else { return }
        let actions = VStack(spacing:10) {
                if let owner, let data = recording.capture, !recording.saving, recording.storageError == nil {
                    InspectorArchivePin(owner:owner,t:t,id:data.id,recording:true)
                }
                managementAction("recording_rename","recordingRename") { $0.editName() }
                if recording.browsing {
                    managementAction("library_delete","libraryDelete",destructive:true) { $0.confirmDelete() }
                } else if playable {
                    managementAction("recording_reports","recordingReports") { $0.read(reports:true) }
                }
            }
        let menu = InspectorSheet(t:t,title:t("recording_manage"),close:{ [weak self] in self?.dismiss(animated:true) }) { actions }
        presentTrackSheet(menu,reading:true)
    }

    private func managementAction(_ key: String, _ id: String, destructive: Bool = false,
                                  action: @escaping (InspectorRecordingScreen) -> Void) -> some View {
        Button { [weak self] in
            self?.dismiss(animated:true) { [weak self] in
                guard let self, self.runtime.hasConsent else { return }
                action(self)
            }
        } label: {
            Text(t(key)).font(InspectorToolComponents.font(15,.semibold))
                .frame(maxWidth:.infinity,minHeight:48)
                .modifier(InspectorButtonSurface(destructive:destructive,elevation:.navigation))
        }.buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia."+id)
    }

    private(set) var returnPeriod: (InspectorBackgroundSnapshot, Int?)?
    private var localReading: InspectorTrackPlayer.LocalReading?

    func compareInterval(_ source: InspectorTrackPlayer) {
        guard player === source, let owner, let capture = recording.capture, runtime.hasConsent else { return }
        if let local = localReading {
            replacePlayer(source,track:local.track,scope:local.scope,start:local.reading,prior:local)
            return
        }
        guard let mark = source.currentReading, mark.period != nil else { source.rangeFailure(); return }
        if let review { compare(source,mark:mark,full:review); return }
        owner.recording.access({ try capture.review($0) }) { [weak self,weak source] result in
            guard let self, let source, self.player === source, self.runtime.hasConsent,
                  capture === self.recording.capture else { return }
            switch result {
            case .failure(let error): source.rangeFailure(error)
            case .success(let full):
                self.review = full
                if let current = source.currentReading, mark.matches(current) {
                    self.compare(source,mark:mark,full:full)
                }
            }
        }
    }

    private func compare(_ source: InspectorTrackPlayer,mark: InspectorReviewMark,full: InspectorTrack) {
        guard let local = source.checkpoint(), let position = mark.inRecording(from:local.track,to:full),
              let (data,_) = returnPeriod else { source.rangeFailure(); return }
        let scope = InspectorReviewScope(data:data,selection:nil,recording:true,name:recordingTitle,t:t)
        replacePlayer(source,track:full,scope:scope,start:position,prior:local)
    }

    private func replacePlayer(_ source: InspectorTrackPlayer,track: InspectorTrack,scope: InspectorReviewScope,
                               start: InspectorReviewMark.Position,prior: InspectorTrackPlayer.LocalReading) {
        guard let owner, let playback = track.playback, let distance = track.distanceMeters else {
            source.rangeFailure()
            return
        }
        do { try surface.beginPlayback(track) }
        catch { source.rangeFailure(error); return }
        handoff?.finish()
        handoff = nil
        source.detach()
        localReading = scope.local ? nil : prior
        let next = InspectorTrackPlayer(owner:owner,track:track,scope:scope,playback:playback,distance:distance,start:start)
        player = next
        next.attach(to:self,on:surface,replacing:prior)
    }

    private func readPeriods(_ time: Int64?) {
        guard !reading, ended, !recording.saving, recording.storageError == nil,
              let capture = recording.capture, let owner, runtime.hasConsent else { return }
        reading = true
        owner.recording.access({ try capture.distribution($0) }) { [weak self] result in
            guard let self, capture === self.recording.capture else { return }
            self.reading = false
            guard self.runtime.hasConsent else { return }
            self.render()
            guard self.visible, self.view.window?.isKeyWindow == true,
                  self.presentedViewController == nil else { return }
            switch result {
            case .failure(let error):
                self.readErrorVisible = true
                self.mapError.text = self.t("recording_read_failed") + " · " + error.localizedDescription
                self.mapError.isHidden = false
            case .success(let data):
                if self.readErrorVisible { self.mapError.isHidden = true; self.readErrorVisible = false }
                self.presentPeriods(data, selection: data.backgroundIndex(at: time), returning: false)
            }
        }
    }

    private func presentPeriods(_ data: InspectorBackgroundSnapshot, selection: Int?, returning: Bool) {
        let detail = InspectorBackgroundDetail(summary:self,data:data,initial:selection,returning:returning)
        presentTrackSheet(detail.onDisappear { [weak self] in
            guard let self, self.directReading, !self.leavingPeriod, self.runtime.hasConsent,
                  !self.isBeingDismissed else { return }
            self.dismiss(animated:true)
        },reading:true)
    }

    func playPeriod(_ track: InspectorTrack, scope: InspectorReviewScope, data: InspectorBackgroundSnapshot, selection: Int?) {
        leavingPeriod = true
        dismiss(animated: true) { [weak self] in
            guard let self, self.visible, self.runtime.hasConsent else { return }
            self.returnPeriod = (data, selection)
            self.showReview(track, reports: false, scope: scope)
            if self.player == nil { self.returnPeriod = nil }
        }
    }

    private func updateMarks(_ id: UUID?) {
        guard let id, let owner else { marks.isHidden = true; marksOwner = nil; return }
        let archive = owner.recording
        guard marksOwner != id || marksRevision != archive.revision else { return }
        marksOwner = id
        marksRevision = archive.revision
        archive.access({ try $0.marks(.init(id:id,recording:true)).count }) { [weak self] result in
            guard let self, self.marksOwner == id, self.runtime.hasConsent else { return }
            switch result {
            case .success(let count):
                self.marks.isHidden = count == 0
                self.marks.accessibilityValue = String(count)
            case .failure:
                // Keep the directory accessible. It presents the actual read error and a retry.
                self.marks.isHidden = false
                self.marks.accessibilityValue = nil
            }
            self.view.setNeedsLayout()
        }
    }

    private func directory(_ track: InspectorTrack) {
        guard let owner, let id = track.recording?.id else { return }
        let sheet = InspectorMarkDirectory(context:.init(owner,.init(id:id,recording:true)),track:track,
            close:{ [weak self] in self?.dismiss(animated:true) { self?.render() } },
            open:{ [weak self] position in
                self?.dismiss(animated:true) {
                    guard let self, self.runtime.hasConsent, self.recording.capture?.id == id else { return }
                    self.showReview(track,reports:false,start:position)
                }
            },capture:recording.capture,openPeriod:{ [weak self] data, index, local, position in
                self?.dismiss(animated:true) {
                    guard let self, self.runtime.hasConsent, self.recording.capture?.id == id else { return }
                    guard let local else { self.presentPeriods(data,selection:index,returning:false); return }
                    let scope = InspectorReviewScope(data:data,selection:index,recording:true,name:self.recordingTitle,t:self.t)
                    self.returnPeriod = (data,index)
                    self.showReview(local,reports:false,scope:scope,start:position)
                    if self.player == nil { self.returnPeriod = nil }
                }
            })
        presentTrackSheet(sheet,reading:true)
    }

    private func read(reports: Bool, marks: Bool = false) {
        guard !reading, ended, !recording.saving, recording.storageError == nil, let data = recording.capture,
              let owner, runtime.hasConsent else { return }
        if let review { if marks { directory(review) } else { showReview(review,reports:reports) }; return }
        if readErrorVisible {
            mapError.isHidden = true
            readErrorVisible = false
        }
        reading = true
        // A normal local lookup completes before the next frame. Avoid flashing a loading title.
        DispatchQueue.main.asyncAfter(deadline:.now()+0.18) { [weak self] in
            if let self, self.reading { self.render() }
        }
        owner.recording.access({ try data.review($0) }) { [weak self] result in
            guard let self, self.runtime.hasConsent, data === self.recording.capture else { return }
            self.reading = false
            self.render()
            switch result {
            case .failure(let error):
                self.readErrorVisible = true
                self.mapError.text = self.t("recording_read_failed")+" · "+error.localizedDescription
                self.mapError.isHidden = false
            case .success(let track):
                self.review = track
                if self.visible, self.view.window?.isKeyWindow == true, self.presentedViewController == nil {
                    if marks { self.directory(track) } else { self.showReview(track,reports:reports) }
                }
            }
        }
    }

    private func showReview(_ track: InspectorTrack, reports: Bool, scope: InspectorReviewScope? = nil, start: InspectorReviewMark.Position? = nil) {
        let origin = scope ?? InspectorReviewScope(recording:recordingTitle,t:t)
        guard let owner, let index = track.recording, player == nil else { return }
        guard !reports, let playback = track.playback, let length = track.distanceMeters else {
            let sheet = InspectorReportSheet(track:track,origin:origin,pair:nil,readings:[],
                journal:.recording(owner.recording,index),t:t,
                close:{ [weak self] in self?.dismiss(animated:true) },reveal:nil)
            presentTrackSheet(sheet,reading:true)
            return
        }
        do { try surface.beginPlayback(track) }
        catch { showError(error); return }
        scale.stopTransition()
        let next = InspectorTrackPlayer(owner:owner,track:track,scope:origin,playback:playback,distance:length,start:start)
        player = next
        next.attach(to:self,on:surface)
    }

    func transition(_ next: UIView, panel nextPanel: UIView, _ ruler: InspectorTrackRuler, received: Int64) {
        if directReading { summaryControls.forEach { $0.alpha = 0 }; return }
        let motion = InspectorReviewTransition(summaryControls,face:face,player:next,ruler:ruler)
        handoff = motion
        motion.begin(in:view,scale:scale,received:received,destination:nextPanel)
    }

    func returnToSummary() {
        if directReading { dismiss(animated:true); return }
        handoff?.finish()
        handoff = nil
        player?.detach()
        player = nil
        localReading = nil
        surface.gesture = { [weak self] in self?.follow(false) }
        surface.failure = { [weak self] error in self?.showError(error) }
        surface.endPlayback()
        for item in summaryControls { item.alpha = 1 }
        render()
        view.setNeedsLayout()
        view.layoutIfNeeded()
        if let (data, selection) = returnPeriod {
            returnPeriod = nil
            if visible && runtime.hasConsent { presentPeriods(data, selection: selection, returning: true) }
        }
    }

    private func confirmDelete() {
        guard runtime.hasConsent, !recording.saving, let data = recording.capture else { return }
        let stamp = InspectorHistoryText(t:t).date(data.started,precise:true)
        let identity = data.name.map { $0+"\n"+stamp } ?? stamp
        let message = identity+"\n\n"+t("library_delete_body")+"\n"+t("archive_remove_pin")
        let alert = UIAlertController(title:t("library_delete_title"),message:message,preferredStyle:.alert)
        alert.addAction(UIAlertAction(title:t("cancel"),style:.cancel))
        alert.addAction(UIAlertAction(title:t("library_delete"),style:.destructive) { [weak self] _ in
            guard let self, self.runtime.hasConsent else { return }
            self.recording.delete { [weak self] error in
                guard let self else { return }
                if let error {
                    self.mapError.text = self.t("library_delete_failed")+"\n"+error.localizedDescription
                    self.mapError.isHidden = false
                } else { self.dismiss(animated:true) }
            }
        })
        present(alert,animated:true)
    }

    @objc private func editName() {
        guard management.isEnabled, let data = recording.capture, ended else { return }
        let id = data.id
        let alert = UIAlertController(title:t("recording_rename"),message:nil,preferredStyle:.alert)
        alert.addTextField { [weak self] field in
            field.text = self?.name.text
            field.accessibilityIdentifier = "puntivia.recordingInput"
            field.clearButtonMode = .whileEditing
        }
        guard let field = alert.textFields?.first else { return }
        let save = UIAlertAction(title:t("save"),style:.default) { [weak self,weak field] _ in
            guard let self, self.recording.capture?.id == id, let value = field?.text else { return }
            self.recording.rename(value)
        }
        field.addAction(UIAction { [weak save,weak field] _ in
            let text = (field?.text ?? "").trimmingCharacters(in:.whitespacesAndNewlines)
            save?.isEnabled = !text.isEmpty && text.utf16.count <= 80
        },for:.editingChanged)
        alert.addAction(UIAlertAction(title:t("cancel"),style:.cancel))
        alert.addAction(save)
        present(alert,animated:true)
    }

    private func render() {
        guard player == nil else { return }
        let data = recording.capture, mode = recording.state
        updateNotice()
        let blocked = recording.storageError != nil
        let busy = recording.loading || recording.saving || reading
        scope.isHidden = mode != .ready || blocked || busy
        scope.setTitle(t(recording.backgroundAllowed ? "recording_scope_allowed" : "recording_scope"),for:.normal)
        age.isHidden = !scope.isHidden
        background.isHidden = !recording.running || !recording.backgroundAllowed
        background.text = t(recording.deliveryReady ? "recording_scope_ready" : "recording_scope_pending")
        let saved = ended && !blocked && !busy
        updateMarks(saved ? data?.id : nil)
        scale.canExplore = saved
        state.text = "●  " + t(Self.status(recording))
        state.textColor = mode == .failed || blocked ? .pvBad :
            mode == .interrupted || mode == .full ? .pvEtch : recording.running || saved ? .pvSuccess : .pvSub
        titleChip.text = t(ended ? "recording_summary" : "recording_title")
        let key = blocked ? "retry" : ended ? "done" : mode == .ready ? "start" :
            mode == .failed ? "retry" : recording.running ? "pause" : "resume"
        primary.setTitle(t("recording_"+key),for:.normal)
        primary.isEnabled = !busy
        finish.isHidden = mode == .ready || blocked
        finish.isEnabled = !busy
        finish.accessibilityIdentifier = ended ? "puntivia.recordingNew" : "puntivia.recordingFinish"
        finish.setTitle(t(ended ? "recording_new" : "recording_stop"),for:.normal)
        primary.accessibilityIdentifier = "puntivia.recordingPrimary"
        if ended, !blocked {
            let hasReports = data?.reports.isEmpty == false
            if recording.browsing {
                primary.accessibilityIdentifier = playable ? "puntivia.recordingReview" :
                    hasReports ? "puntivia.recordingReports" : "puntivia.recordingPrimary"
            }
            primary.setTitle(t(reading ? "history_loading" : playable ? "recording_replay" :
                hasReports ? "recording_reports" : "recording_done"),for:.normal)
            if recording.browsing {
                finish.setTitle(t(playable ? "recording_reports" : recording.sourceSection == nil ? "library_return" : "back"),for:.normal)
                finish.accessibilityIdentifier = playable ? "puntivia.recordingReports" : "puntivia.libraryReturn"
                finish.isHidden = !hasReports
            }
        }
        for item in metrics + [accuracy,speed,source] { item.isHidden = ended }
        for item in [nameLabel,name,management] { item.isHidden = !ended }
        management.isEnabled = saved || recording.renameFailed
        if ended, let data { name.text = title(for:data) }
        full.isHidden = data?.path.isEmpty != false
        target.isHidden = ended || full.isHidden
        distance.text = data?.path.last?.distance.map(t.distance) ?? "—"
        total.isHidden = (data?.reports.count ?? 0) >= 100
        accepted.text = "↑ " + t("recording_accepted") + "  " + String(data?.path.count ?? 0)
        discarded.text = "↓ " + t("recording_discarded") + "  " + String(data?.discarded ?? 0)
        errors.text = "× " + t("recording_errors") + "  " + String(data?.errors ?? 0)
        errors.textColor = (data?.errors ?? 0) == 0 ? .pvSub : .pvBad
        let fix = data?.latest
        accuracy.text = fix?.accuracy.map(t.distance) ?? "—"
        speed.text = fix?.speedMetersPerSecond.map { String(format:"%.1f m/s",locale:t.locale,$0) } ?? "—"
        source.text = fix.map { InspectorTrackSourcePlot.name(InspectorTrackSources.label($0.source),t) } ?? "—"
        view.setNeedsLayout()
        guard visible else { tick(); return }
        scale.presentSummary(animate:hasLiveFrame && !showingEnd)
        hasLiveFrame = mode != .ready && !ended
        if recording.running {
            scale.ticking(true)
            if timer == nil {
                let timer = Timer(timeInterval:0.5,repeats:true) { [weak self] _ in
                    MainActor.assumeIsolated { self?.tick() }
                }
                self.timer = timer
                RunLoop.main.add(timer,forMode:.common)
            }
        } else { stopTimers() }
        tick()
        if ended, !showingEnd, data?.path.isEmpty == false { follow(false); surface.overview() }
        showingEnd = ended
    }

    private func tick() {
        let data = recording.capture, seconds = Int(recording.elapsed)
        let fresh = recording.running && data?.fresh(InspectorRecording.now) == true
        clock.text = String(format:"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
        if let error = recording.storageError { age.text = error.localizedDescription }
        else if recording.backgroundFailure { age.text = t("recording_scope_problem") }
        else if recording.state == .ready { age.text = nil }
        else if recording.state == .interrupted { age.text = t("recording_cutoff") }
        else if ended, data?.reports.isEmpty == true { age.text = t("recording_no_reports") }
        else if ended, !playable { age.text = t(data?.path.isEmpty == true ? "library_no_fix" : "recording_solo") }
        else if ended, let data {
            age.text = String(format:t("recording_segments"),data.sections,data.pauseCount)
        }
        else if let error = recording.error { age.text = (error as? LocationProblem).map(t.problem) ?? error.localizedDescription }
        else if let fix = data?.latest {
            let stamp = fix.sampled ?? fix.received
            if !recording.running { age.text = t("recording_latest") + " · " + t.time(fix.received) }
            else if !fresh { age.text = t("recording_stale") + " · " + t.time(stamp) }
            else {
                let seconds = Int(max(0,InspectorRecording.now-stamp)/1000)
                age.text = String(format:t(fix.sampled == nil ? "received_ago" : "fresh_ago"),t.duration(seconds))
            }
        } else { age.text = t(data?.reports.count == data?.since ? "recording_pending" : "recording_no_fix") }
        age.textColor = recording.running && data?.latest != nil && !fresh ? .pvEtch : .pvSub
        guard visible else { return }
        surface.record(data,fresh:fresh,ended:ended)
        if fresh, compass == nil {
            do { compass = try runtime.observeDeviceHeading { [weak self] in self?.surface.heading($0) } }
            catch { showError(error) }
        } else if !fresh { compass?.close(); compass = nil }
    }
}
