import Foundation

/// Process-local provider metadata. No coordinates or keys are retained.
public struct DiagnosticEvent {
    public let stage: String
    public let attempt: Int
    public let elapsedMs: Int
    public let recordedAt: Date
    public let nativeCode: Int?
    public let failure: Bool
    let id = UUID()
}

struct DiagnosticJournal {
    private var recent = [DiagnosticEvent]()
    private var firstFailure: DiagnosticEvent?
    private var lastFailure: DiagnosticEvent?
    private var last505: DiagnosticEvent?
    private var firstFix: DiagnosticEvent?

    mutating func record(_ event: DiagnosticEvent) {
        if event.failure {
            if firstFailure == nil { firstFailure = event }
            lastFailure = event
            if event.nativeCode == 505 { last505 = event }
        }
        if event.stage == "fixAccepted", firstFix?.attempt != event.attempt { firstFix = event }
        if recent.count == 32 { recent.removeFirst() }
        recent.append(event)
    }

    var snapshot: [DiagnosticEvent] {
        var result = recent
        for event in [firstFailure, lastFailure, last505, firstFix].compactMap({ $0 }) {
            if !result.contains(where: { $0.id == event.id }) { result.append(event) }
        }
        return result.sorted { $0.recordedAt < $1.recordedAt }
    }
}
