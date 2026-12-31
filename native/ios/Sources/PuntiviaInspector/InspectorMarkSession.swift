import SwiftUI
import PuntiviaLocation

/// Retain one request boundary for the lifetime of a player, including subsequent reading sheets.
/// The archive, never the navigation stack, supplies the identity once a copy is found or saved.
@MainActor final class InspectorMarkSession {
    struct Request {
        let history: InspectorHistory
        let draft: InspectorSavedHistory.Draft
        let reports: InspectorTrackReports
        let saved: (InspectorRecordingArchive.SavedResult) -> Void
    }

    let archive: InspectorRecording
    let runtime: PuntiviaLocation
    let t: InspectorText
    let request: Request?
    private(set) var target: InspectorReviewMark.Target?
    private var checked = false

    init(_ context: InspectorReviewContext) {
        archive = context.archive
        runtime = context.runtime
        t = context.t
        target = context.target
        request = nil
    }

    init(_ owner: PuntiviaInspectorController,request: Request) {
        archive = owner.recording
        runtime = owner.runtime
        t = owner.copy
        self.request = request
    }

    func load(_ completion: @escaping (Result<[InspectorReviewMark],Error>) -> Void) {
        if let target {
            archive.access({ try $0.marks(target) },then:completion)
            return
        }
        guard !checked, let request else { completion(.success([])); return }
        let draft = request.draft
        // Avoid collecting thousands of payloads if no saved copy has this report count.
        archive.access({ try $0.related(draft.record).contains { $0.entries == draft.summary.count } }) { [self] result in
            guard runtime.hasConsent else { return }
            do {
                guard try result.get() else { checked = true; completion(.success([])); return }
            } catch { completion(.failure(error)); return }
            request.history.collect(draft) { [self] batch in
                guard runtime.hasConsent else { return }
                archive.access({ try $0.matching(batch.get()) }) { [self] match in
                    guard runtime.hasConsent else { return }
                    do {
                        if let id = try match.get() { target = .init(id:id,recording:false) }
                        checked = true
                        load(completion)
                    } catch { completion(.failure(error)) }
                }
            }
        }
    }

    func write(_ mark: InspectorReviewMark,replacing previous: InspectorReviewMark?,name: String?,
               completion: @escaping (Result<Void,Error>) -> Void) {
        if let target {
            let active = archive.protectedID
            archive.access({ try $0.editMark(target,mark,replacing:previous,name:name,protecting:active) },then:completion)
            return
        }
        guard let request, let name, previous == nil else {
            completion(.failure(CocoaError(.fileNoSuchFile)))
            return
        }
        var named = mark
        named.name = name
        // Confirm the exact displayed prefix again. A later callback never widens the snapshot.
        request.history.collect(request.draft) { [self, named] batch in
            guard runtime.hasConsent else { return }
            archive.access({ try $0.save(batch.get(),name:"",mark:named) }) { [self] result in
                guard runtime.hasConsent else { return }
                do {
                    let saved = try result.get()
                    target = .init(id:saved.id,recording:false)
                    request.saved(saved)
                    completion(.success(()))
                } catch { completion(.failure(error)) }
            }
        }
    }
}

@MainActor struct InspectorMarkPreview: View {
    typealias UI = InspectorToolComponents
    let source: InspectorMarkSession.Request
    let mark: InspectorReviewMark
    let t: InspectorText
    let persistent: Bool
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var expanded = false

    var body: some View {
        let data = source.draft.summary
        VStack(alignment:.leading,spacing:4) {
            if let trial = mark.trial, let point = source.reports.stop(trial.report) {
                Text(trial.caption(point:point,t:t)).font(UI.font(13,.semibold))
            }
            Text(mark.evidence(source.reports,t)).font(UI.font(13,.semibold)).foregroundColor(InspectorRequestDistribution.blue)
            InspectorReportFlow(reports:source.reports,focus:mark.span,pose:expanded || reduced ? 1 : 0,archiving:true)
                .onAppear { withAnimation(reduced ? nil : .easeOut(duration:0.52)) { expanded = true } }
            Text(String(format:t("review_snapshot"),data.count)).font(UI.font(16,.semibold)).foregroundColor(UI.color(.pvInk))
                .accessibilityIdentifier("puntivia.reviewMarkScope")
            Text(t("request_started")+"  "+InspectorHistoryText(t:t).date(source.draft.record.receivedAtMs,precise:true))
            if data.incomplete, let total = data.total {
                Text(String(format:t("archive_lost"),total-data.count)).foregroundColor(UI.color(.pvBad))
            } else if data.total == nil { Text(t("archive_unknown")) }
            if data.ongoing { Text(t("review_cutoff")) }
            Text(t(persistent ? "archive_persistence":"library_storage_memory"))
        }.font(UI.font(13)).monospacedDigit().foregroundColor(UI.color(.pvSub))
            .fixedSize(horizontal:false,vertical:true)
    }
}
