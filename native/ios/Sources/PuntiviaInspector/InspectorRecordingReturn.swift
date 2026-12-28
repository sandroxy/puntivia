import SwiftUI
import UIKit

/// Reads only the inspector's foreground capture. Opening this control never starts a watch.
@MainActor final class InspectorRecordingReturn: UIButton {
    enum Place { case map, tools, library }
    let scale: InspectorReceiptScale
    private let model: InspectorRecording
    private let place: Place
    private let status = UILabel(), clock = UILabel()
    private let arrow = UIImageView(image: UIImage(systemName:"chevron.right",
        withConfiguration:UIImage.SymbolConfiguration(pointSize:11,weight:.semibold)))
    private var timer: Timer?
    private var seconds = -1
    private var label = ""
    var t: InspectorText
    var openTask: (() -> Void)?

    init(_ model: InspectorRecording, _ t: InspectorText, _ place: Place) {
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
        for view in [scale,clock,status,arrow] {
            view.isUserInteractionEnabled = false
            addSubview(view)
        }
        for line in [status,clock] {
            line.minimumScaleFactor = 0.72
            line.adjustsFontSizeToFitWidth = true
        }
        addAction(UIAction { [weak self] _ in
            guard let self, self.model.hasTask else { return }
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
        scale.isHidden = width < 28
        scale.frame = CGRect(x:left,y:mid-18,width:width,height:36)
        let origin = scale.isHidden ? left : scale.frame.maxX + (library ? 12 : 6)
        let edge = bounds.width - (place == .map ? 23 : 14)
        arrow.frame = CGRect(x:edge,y:mid-10,width:14,height:20)
        let factor: CGFloat = traitCollection.preferredContentSizeCategory > .large ? 1.12 : 1
        status.font = .systemFont(ofSize:(library ? 13 : 11)*factor,weight:.semibold)
        clock.font = .monospacedDigitSystemFont(ofSize:(library ? 17 : 15)*factor,weight:.medium)
        status.frame = CGRect(x:origin,y:mid-19,width:max(0,edge-origin),height:17)
        clock.frame = CGRect(x:origin,y:mid-2,width:max(0,edge-origin),height:22)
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
        guard window != nil, !isHidden, model.hasTask else { stop(); return }
        update()
        guard model.running, UIApplication.shared.applicationState == .active else { stop(); return }
        if timer == nil {
            let tick = Timer(timeInterval:0.2,repeats:true) { [weak self] source in
                MainActor.assumeIsolated {
                    guard let self else { source.invalidate(); return }
                    guard self.model.running, self.window != nil, !self.isHidden else {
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
        let role = Self.state(model,now:InspectorRecording.now)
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
    let open: () -> Void

    func makeUIView(context: Context) -> InspectorRecordingReturn {
        InspectorRecordingReturn(recording,t,place)
    }

    func updateUIView(_ view: InspectorRecordingReturn, context: Context) {
        view.openTask = open
        view.t = t
        view.refresh()
    }
}
