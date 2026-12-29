import SwiftUI
import UIKit

/// Library shortcuts are recording-only. Map and tools may also lead to an independent background watch.
@MainActor final class InspectorRecordingReturn: UIButton {
    enum Place { case map, tools, library }
    let scale: InspectorReceiptScale
    private let model: InspectorRecording
    private let background: InspectorBackgroundTask?
    private let tasks: InspectorTaskTicks
    private var hasWatch: Bool { background?.active == true }
    private var dual: Bool { hasWatch && model.hasTask }
    private var ticking: Bool { model.running || hasWatch }
    private var showingWatch = false
    private let place: Place
    private let status = UILabel(), clock = UILabel()
    private let arrow = UIImageView(image: UIImage(systemName:"chevron.right",
        withConfiguration:UIImage.SymbolConfiguration(pointSize:11,weight:.semibold)))
    private var timer: Timer?
    private var seconds = -1
    private var label = ""
    var t: InspectorText
    var openTask: (() -> Void)?

    init(_ model: InspectorRecording, _ t: InspectorText, _ place: Place, background: InspectorBackgroundTask? = nil) {
        self.background = background
        tasks = InspectorTaskTicks(recording: model, background: background)
        tasks.isHidden = true
        self.model = model
        self.place = place
        self.t = t
        scale = InspectorReceiptScale(model,t)
        super.init(frame:.zero)
        accessibilityIdentifier = "puntivia." + (place == .map ? "mapRecording" :
            place == .tools ? "toolsRecording" : "libraryRecording")
        isAccessibilityElement = true
        scale.miniature = true
        scale.isAccessibilityElement = false
        arrow.tintColor = .pvSub
        arrow.contentMode = .center
        clock.textColor = .pvInk
        for view in [scale,tasks,clock,status,arrow] {
            view.isUserInteractionEnabled = false
            addSubview(view)
        }
        for line in [status,clock] {
            line.minimumScaleFactor = 0.72
            line.adjustsFontSizeToFitWidth = true
        }
        addAction(UIAction { [weak self] _ in
            guard let self, self.model.hasTask || self.hasWatch else { return }
            self.openTask?()
        },for:.touchUpInside)
        NotificationCenter.default.addObserver(self,selector:#selector(refresh),name:UIApplication.didBecomeActiveNotification,object:nil)
        NotificationCenter.default.addObserver(self,selector:#selector(stop),name:UIApplication.willResignActiveNotification,object:nil)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override var isHighlighted: Bool {
        didSet {
            if place != .map { alpha = isHighlighted ? 0.58 : 1 }
        }
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        let library = place == .library
        let left: CGFloat = place == .map ? 11 : 0
        let mid = bounds.midY - (library ? 4 : 0)
        let width = library ? min(80,bounds.width*0.31) : place == .tools ? 48 : min(48,max(0,bounds.width-116))
        let available = hasWatch && place == .map ? min(48, max(0, bounds.width-107)) : width
        let show = available >= 26
        scale.isHidden = !show || hasWatch
        tasks.isHidden = !show || !hasWatch
        scale.frame = CGRect(x:left,y:mid-18,width:available,height:36)
        tasks.frame = scale.frame
        let origin = show ? scale.frame.maxX + (library ? 12 : 6) : left
        let edge = bounds.width - (place == .map ? 23 : 14)
        arrow.frame = CGRect(x:edge,y:mid-10,width:14,height:20)
        let factor: CGFloat = traitCollection.preferredContentSizeCategory > .large ? 1.12 : 1
        status.font = .systemFont(ofSize:(library ? 13 : dual ? 12 : 11)*factor,weight:.semibold)
        clock.font = dual ? status.font : .monospacedDigitSystemFont(ofSize:(library ? 17 : 15)*factor,weight:.medium)
        status.frame = CGRect(x:origin,y:mid-18,width:max(0,edge-origin),height:18)
        clock.frame = CGRect(x:origin,y:mid+(dual ? 0 : -2),width:max(0,edge-origin),height:dual ? 18 : 22)
    }

    static func state(_ model: InspectorRecording, now: Int64) -> String {
        if model.storageError != nil { return "unsaved" }
        if model.saving { return "saving" }
        if model.state == .failed { return "failed" }
        guard model.running else { return "paused" }
        guard let data = model.capture, data.latest != nil else { return "waiting" }
        return data.fresh(now) ? "active" : "stale"
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        refresh()
    }

    @objc private func stop() {
        timer?.invalidate()
        timer = nil
    }

    @objc func refresh() {
        guard window != nil, !isHidden, model.hasTask || hasWatch else { stop(); return }
        update()
        guard ticking, UIApplication.shared.applicationState == .active else { stop(); return }
        if timer == nil {
            let tick = Timer(timeInterval:0.2,repeats:true) { [weak self] source in
                MainActor.assumeIsolated {
                    guard let self else { source.invalidate(); return }
                    guard self.ticking, self.window != nil, !self.isHidden else {
                        self.stop()
                        return
                    }
                    self.update()
                }
            }
            timer = tick
            RunLoop.main.add(tick,forMode:.common)
        }
    }

    private func update() {
        let now = InspectorRecording.now
        let role = Self.state(model,now:now)
        if hasWatch, let run = background?.runs.first {
            let next = max(0, Int((Double(now) - run.started)/1000))
            let title = dual ? t(role == "active" ? "recording_compact" : "recording_return_" + role)
                             : t("recording_background_compact")
            if !showingWatch || seconds != next || label != title {
                showingWatch = true
                label = title
                seconds = next
                let blue = UIColor.themed(0x2e5c8f,0x99ceff)
                status.text = title
                status.textColor = dual ? (role == "active" ? UIColor.themed(0x006878,0x9aeaf3)
                                           : role == "failed" || role == "unsaved" ? .pvBad : .pvSub) : blue
                clock.textColor = dual ? blue : .pvInk
                clock.text = dual ? t("recording_background_compact")
                    : String(format:"%02d:%02d:%02d",next/3600,next/60%60,next%60)
                accessibilityLabel = dual ? t("recording_tasks") : t("provider_services")
                accessibilityValue = (dual ? t("recording_return_" + role) + ", " : "") + t(run.state)
                    + ", " + (clock.text ?? "")
                setNeedsLayout()
            }
            tasks.now = now
            tasks.setNeedsDisplay()
            return
        }
        if showingWatch {
            showingWatch = false
            seconds = -1
            clock.textColor = .pvInk
            setNeedsLayout()
        }
        let next = Int(model.elapsed)
        let title = t("recording_return_" + role)
        if next != seconds || label != title {
            seconds = next
            label = title
            status.text = title
            clock.text = String(format:"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60)
            switch role {
            case "failed", "unsaved": status.textColor = .pvBad
            case "stale": status.textColor = .pvEtch
            case "active": status.textColor = UIColor.themed(0x006878,0x9aeaf3)
            default: status.textColor = .pvSub
            }
            accessibilityLabel = t("recording_return_open")
            accessibilityValue = (model.state == .background ? t("recording_background") : title) + ", " + (clock.text ?? "")
        }
        scale.setNeedsDisplay()
    }
}

@MainActor struct InspectorRecordingShortcut: UIViewRepresentable {
    let recording: InspectorRecording
    let t: InspectorText
    let place: InspectorRecordingReturn.Place
    var background: InspectorBackgroundTask? = nil
    let open: () -> Void

    func makeUIView(context: Context) -> InspectorRecordingReturn {
        InspectorRecordingReturn(recording,t,place,background:background)
    }

    func updateUIView(_ view: InspectorRecordingReturn, context: Context) {
        view.openTask = open
        view.t = t
        view.refresh()
    }
}
