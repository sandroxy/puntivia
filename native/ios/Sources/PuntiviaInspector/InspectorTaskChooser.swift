import SwiftUI
import UIKit

/// The two streams share the same wall-clock minute. No rescaling to the first or last report.
@MainActor final class InspectorTaskTicks: UIView {
    private let recording: InspectorRecording?
    private let background: InspectorBackgroundTask?
    var now: Int64 = 0
    private var marks = [UInt8]()
    private let teal = UIColor.themed(0x006878, 0x9aeaf3)
    private let blue = UIColor.themed(0x2e5c8f, 0x99ceff)

    init(recording: InspectorRecording?, background: InspectorBackgroundTask?) {
        self.recording = recording
        self.background = background
        super.init(frame: .zero)
        isOpaque = false
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        contentMode = .redraw
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func draw(_ rect: CGRect) {
        guard let c = UIGraphicsGetCurrentContext(), bounds.width > 4 else { return }
        let track = recording?.hasTask == true
        let task = background?.active == true
        let dark = traitCollection.userInterfaceStyle == .dark
        let width = bounds.width - 4
        // Keep nearby strokes separate on a narrow control. Each outcome occupies its own lane.
        let bins = max(2, Int(width / 3.2))
        if marks.count != bins { marks = [UInt8](repeating: 0, count: bins) }
        let height = bounds.height / (track && task ? 2 : 1)
        let h = min(10, height * 0.29)
        c.setLineCap(.round)
        func line(_ x: CGFloat, _ y: CGFloat, _ x2: CGFloat, _ y2: CGFloat, _ color: UIColor, _ weight: CGFloat) {
            c.setStrokeColor(color.cgColor)
            c.setLineWidth(weight)
            c.move(to: CGPoint(x: x, y: y))
            c.addLine(to: CGPoint(x: x2, y: y2))
            c.strokePath()
        }
        func axis(_ y: CGFloat, _ color: UIColor) {
            for i in marks.indices { marks[i] = 0 }
            line(2, y, width + 2, y, color.withAlphaComponent(dark ? 0.48 : 0.40), 0.8)
            for i in 0...4 {
                let x = 2 + width * CGFloat(i) / 4
                line(x, y - 1.6, x, y + 1.6, color.withAlphaComponent(0.53), 0.8)
            }
        }
        func tick(_ y: CGFloat, _ color: UIColor, _ time: Int64, _ category: String) {
            guard time <= now, time >= now - 60_000 else { return }
            let bin = Int(((1 - CGFloat(now - time) / 60_000) * CGFloat(bins - 1)).rounded())
            let bit: UInt8 = category == "accepted" ? 1 : category == "discarded" ? 2 : 4
            guard marks[bin] & bit == 0 else { return }
            marks[bin] |= bit
            let x = 2 + width * CGFloat(bin) / CGFloat(bins - 1)
            switch category {
            case "accepted": line(x, y, x, y - h, color, 1.6)
            case "discarded": line(x, y, x, y + h * 0.82, .pvEtch, 1.5)
            default:
                line(x - 1.6, y - 1.6, x + 1.6, y + 1.6, .pvBad, 1.4)
                line(x - 1.6, y + 1.6, x + 1.6, y - 1.6, .pvBad, 1.4)
            }
        }
        if track, let recording, let data = recording.capture {
            let y = height / 2
            let ink: UIColor = recording.running ? teal : .pvSub
            axis(y, ink)
            for entry in data.reports.reversed() {
                if entry.received < now - 60_000 { break }
                tick(y, ink, entry.received, entry.category)
            }
        }
        if task, let timeline = background?.timeline {
            let y = bounds.height - height / 2
            axis(y, blue)
            for item in timeline.recent { tick(y, blue, item.time, item.category) }
        }
    }
}

@MainActor private struct InspectorTaskMinute: UIViewRepresentable {
    let recording: InspectorRecording?
    let background: InspectorBackgroundTask?
    let now: Int64
    func makeUIView(context: Context) -> InspectorTaskTicks {
        InspectorTaskTicks(recording: recording, background: background)
    }
    func updateUIView(_ view: InspectorTaskTicks, context: Context) {
        view.now = now
        view.setNeedsDisplay()
    }
}

@MainActor struct InspectorTaskChooser: View {
    typealias UI = InspectorToolComponents
    @ObservedObject var recording: InspectorRecording
    @ObservedObject var background: InspectorBackgroundTask
    let t: InspectorText
    let close: (Bool?) -> Void

    static func open(from screen: UIViewController, owner: PuntiviaInspectorController,
                     record: @escaping () -> Void, services: @escaping () -> Void) {
        guard screen.presentedViewController == nil, owner.runtime.hasConsent else { return }
        let background = owner.backgroundTask
        if !background.active { if owner.recording.hasTask { record() }; return }
        if !owner.recording.hasTask { services(); return }
        let trackID = owner.recording.capture?.id, taskID = background.runs.first?.id
        let sheet = Self(recording: owner.recording, background: background, t: owner.copy) { [weak screen, weak owner] target in
            guard let screen, let modal = screen.presentedViewController, !modal.isBeingDismissed else { return }
            screen.dismiss(animated: true) {
                guard let owner, let target, owner.runtime.hasConsent, screen.viewIfLoaded?.window != nil else { return }
                if target {
                    if owner.recording.hasTask && owner.recording.capture?.id == trackID { record() }
                } else if owner.backgroundTask.active && owner.backgroundTask.runs.first?.id == taskID { services() }
            }
        }
        // The map and tools inherit their style from the inspector, not from the host window.
        screen.presentTrackSheet(sheet, reading: true, appearance: owner.display.appearance)
    }

    var body: some View {
        InspectorSheet(t: t, title: t("recording_tasks"), close: { close(nil) }) {
            Text(t("recording_recent_minute")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
            TimelineView(.periodic(from: .now, by: 1)) { _ in
                let now = InspectorRecording.now
                if let capture = recording.capture, let run = background.runs.first {
                    let state = InspectorRecordingReturn.state(recording, now: now)
                    row(true, t(state == "active" ? "recording_running" : "recording_return_" + state),
                        capture.reports.last?.received, capture.reports.count, now)
                    UI.rule
                    row(false, t(run.state), run.lastReceived.map { Int64($0) }, run.total, now)
                }
            }
        }
        .onChange(of: recording.hasTask && background.active) { if !$0 { close(nil) } }
    }

    private func row(_ track: Bool, _ state: String, _ last: Int64?, _ count: Int, _ now: Int64) -> some View {
        let stamp = last.map { t("background_last_received") + " " + InspectorHistoryText(t: t).readingTime($0, precise: false) }
        let ink = track ? UIColor.themed(0x006878, 0x9aeaf3) : UIColor.themed(0x2e5c8f, 0x99ceff)
        return Button { close(track) } label: {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 5) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text(t(track ? "recording_title" : "provider_services")).font(UI.font(17, .semibold))
                        Spacer(minLength: 2)
                        Text(state).font(UI.font(12, .medium)).foregroundColor(Color(uiColor: ink))
                    }
                    InspectorTaskMinute(recording: track ? recording : nil, background: track ? nil : background,
                                        now: now).frame(height: 28)
                    HStack(spacing: 8) {
                        Text(stamp ?? t("recording_wait_reports"))
                        Spacer(minLength: 2)
                        Text(String(format: t("recording_task_total"), count)).fixedSize()
                    }.font(UI.font(12)).monospacedDigit().foregroundColor(UI.color(.pvSub))
                }
                UI.icon("chevron", 14).foregroundColor(UI.color(.pvSub))
            }.fixedSize(horizontal: false, vertical: true).padding(.vertical, 15).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle())
            .accessibilityIdentifier("puntivia.task." + (track ? "recording" : "background"))
    }
}
