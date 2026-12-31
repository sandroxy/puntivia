import Foundation

/// The launch boundary travels with the review, independently of its backing store and playback clock.
struct InspectorReviewScope {
    private enum Owner { case request, task, recording }
    private let owner: Owner
    let label: String
    let title: String
    let range: String
    let local: Bool
    let partial: Bool
    private(set) var savedID: UUID?

    init(saved: InspectorSavedHistory, t: InspectorText) {
        owner = .request
        savedID = saved.item.id
        label = t("archive_projection")
        title = [label,saved.item.name].compactMap { $0 }.joined(separator:" · ")
        range = InspectorHistoryText(t:t).date(saved.item.started,precise:true)
        local = false
        partial = saved.item.saved?.incomplete == true
    }

    init(requestStart: Int64, t: InspectorText) {
        owner = .request
        label = t("review_request")
        title = label
        range = InspectorHistoryText(t:t).date(requestStart,precise:true)
        local = false
        partial = false
    }

    init(recording name: String?, t: InspectorText) {
        owner = .recording
        label = t("recording_title")
        title = [label,name].compactMap { $0 }.joined(separator:" · ")
        range = ""
        local = false
        partial = false
    }

    init(data: InspectorBackgroundSnapshot, selection: Int?, recording: Bool, name: String?, t: InspectorText) {
        owner = recording ? .recording : .task
        local = selection != nil
        partial = !data.complete
        let part = selection.map { data.periods[$0] } ?? data.entire
        let phase = part.phase == .foreground ? "review_phase_front" :
            part.phase == .background ? "review_phase_back" : "background_phase_unknown"
        label = t(recording ? "recording_title" : "access_background_title") + (local ? " · "+t(phase) : "")
        title = [label,name].compactMap { $0 }.joined(separator:" · ")
        let clock = InspectorHistoryText(t:t)
        let day = clock.date(part.start)
        if day == clock.date(part.end) {
            range = day+"\n"+clock.readingTime(part.start,precise:true)+" – "+clock.readingTime(part.end,precise:true)
        } else {
            range = clock.date(part.start,precise:true)+" –\n"+clock.date(part.end,precise:true)
        }
    }

    func all(_ count: Int, t: InspectorText) -> String {
        let key = local ? "review_interval_all" : owner == .request ? "review_request_all" :
            owner == .task ? "review_task_all" : "review_recording_all"
        return String(format:t(key),count)
    }
}
