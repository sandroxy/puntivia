import SwiftUI

extension InspectorCaptureLinks {
    func name(_ t: InspectorText) -> String {
        item.name ?? InspectorHistoryText(t:t).date(item.started,precise:true)
    }

    func label(_ index: Int, _ t: InspectorText) -> String {
        String(format:t("capture_part"),index+1,parts.count)
    }

    func time(_ index: Int, _ t: InspectorText) -> String {
        let part = parts[index], clock = InspectorHistoryText(t:t)
        guard let end = part.end else {
            return clock.date(part.start,precise:true)+" · "+t("capture_no_time")
        }
        if clock.date(part.start) != clock.date(end) {
            return clock.date(part.start,precise:true)+" – "+clock.date(end,precise:true)
        }
        return clock.readingTime(part.start,precise:true)+" – "+clock.readingTime(end,precise:true)
    }
}

/// Kept below the request itself. A background task is linked only through its
/// subscription, never through another request which received the same observation.
@MainActor struct InspectorCaptureContext: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let request: String
    let match: InspectorCaptureLinks.Match?
    @State private var reading = false
    @State private var failure: String?
    private var t: InspectorText { screen.t }

    var body: some View {
        if let match {
            let data = match.capture, i = match.index
            let active = data.item.id == screen.owner.recording.protectedID
            VStack(alignment:.leading,spacing:5) {
                Text(t("capture_attachment")).font(UI.font(12,.semibold)).foregroundColor(UI.color(.pvEtch))
                Button { open(match) } label: {
                    HStack(spacing:8) {
                        Text(data.name(t)).font(UI.font(17,.semibold))
                            .frame(maxWidth:.infinity,alignment:.leading)
                        if !active { Image(systemName:"chevron.right").font(.system(size:13)) }
                    }.frame(minHeight:44).contentShape(Rectangle())
                }.buttonStyle(InspectorRowStyle()).multilineTextAlignment(.leading)
                    .disabled(active || reading).accessibilityIdentifier("puntivia.captureOpen")
                    .accessibilityHint(active ? t("capture_live") : t("capture_open"))
                if active {
                    Text(t("capture_live")).font(UI.font(13)).foregroundColor(UI.color(.pvSub))
                }
                if data.parts.count>1 {
                    Text(data.label(i,t)).font(UI.font(13,.semibold)).foregroundColor(InspectorRequestDistribution.blue)
                        .accessibilityIdentifier("puntivia.capturePart")
                    InspectorCaptureRibbon(capture:data,index:i)
                    Text(data.time(i,t)).font(UI.font(13)).monospacedDigit()
                }
                if let failure { Text(failure).font(UI.font(13)).foregroundColor(UI.color(.pvBad)) }
            }.padding(.top,16).padding(.bottom,6)
        }
        if let task = screen.owner.backgroundTask.runs.first(where:{ $0.request == request }) {
            Button { screen.openBackgroundDetail(task) } label: {
                UI.row(t("capture_session"),hint:InspectorHistoryText(t:t).date(Int64(task.started),precise:true),icon:"chevron")
            }.buttonStyle(InspectorRowStyle()).toolPanel().padding(.top,12)
                .accessibilityIdentifier("puntivia.captureTask")
        }
    }

    private func open(_ match: InspectorCaptureLinks.Match) {
        let model = screen.owner.recording, item = match.capture.item
        guard !reading, screen.owner.runtime.hasConsent, model.protectedID != item.id else { return }
        reading = true
        failure = nil
        model.access({ db in
            let capture = try db.read(item.id)
            guard try db.captureLinks(item.id).item.entries == item.entries else { throw CocoaError(.fileReadCorruptFile) }
            return capture
        }) { [weak screen] result in
            reading = false
            guard let screen, screen.owner.runtime.hasConsent, screen.presentedViewController == nil,
                  screen.viewIfLoaded?.window?.isKeyWindow == true, model.protectedID != item.id else { return }
            switch result {
            case .success(let capture):
                let summary = model.snapshot(item,data:capture)
                summary.sourceSection = match
                InspectorRecordingScreen.open(screen,archive:summary)
            case .failure(let error):
                failure = t("capture_read_error")+" · "+error.localizedDescription
            }
        }
    }
}
