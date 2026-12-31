import Foundation

/// A snapshot owns a single receipt or one request at its displayed observation ceiling.
/// Its directory projection never carries the raw positions or configuration dictionaries.
struct InspectorSavedHistory {
    typealias Record = InspectorHistoryRecord

    enum Section: Int, CaseIterable {
        case all, recordings, requests, receipts
        var key: String {
            switch self {
            case .all: return "archive_all"
            case .recordings: return "archive_recordings"
            case .requests: return "archive_requests"
            case .receipts: return "archive_receipts"
            }
        }
    }

    struct Summary: Codable {
        let request, single, same, interrupted, ongoing: Bool
        let outcome, category: String
        let source, code: String?
        let total: Int?
        let accuracy: Double?
        let used, skipped, count: Int
        let marks: Data?
        let end: Int64?
        var incomplete: Bool { request && total.map { $0 > count } == true }

        func caption(_ t: InspectorText) -> String {
            if !request {
                if category == "error" { return t.eventName(outcome) }
                return category == "discarded" ? t.historyOutcome(outcome) : InspectorHistoryText(t:t).source(source)
            }
            if outcome == "failed" { return t("history_failed") }
            if interrupted { return t("history_interrupted") }
            return t(single ? "profile_once":"profile_watch")
        }

        init(_ row: Record, evidence: InspectorRequestEvidence?, interrupted: Bool) {
            let card = evidence?.card
            let fields = row.fields
            request = row.isRequest
            single = fields["profile"] == "single"
            same = card?.samePosition == true
            self.interrupted = interrupted
            end = fields["endedAtMs"].flatMap(Int64.init)
            ongoing = request && end == nil && !interrupted && ["active","waiting"].contains(row.outcome)
            outcome = row.outcome
            category = row.category
            source = card?.source ?? fields["source"]
            code = fields["nativeCode"]
            total = fields["callbackCount"].flatMap(Int.init)
            accuracy = fields["accuracyMeters"].flatMap(Double.init).flatMap { $0.isFinite && $0 >= 0 ? $0 : nil }
            used = card?.accepted ?? 0
            skipped = card?.discarded ?? 0
            count = card?.retained ?? 0
            marks = card.map { Data($0.preview.data) }
        }
    }

    struct Draft {
        let record: Record
        let evidence: InspectorRequestEvidence?
        let summary: Summary

        init(_ record: Record, evidence: InspectorRequestEvidence?, interrupted: Bool) {
            self.record = record
            self.evidence = record.isRequest ? evidence : nil
            summary = Summary(record,evidence:self.evidence,interrupted:interrupted)
        }
    }

    struct Batch {
        let draft: Draft
        let reports: [Data]
        let events: [Record]
        let shared: [String]
    }

    var item: InspectorRecordingArchive.Item
    let record: Record
    let events: [Record]
    let shared: [String]
    let track: InspectorTrack?
}
