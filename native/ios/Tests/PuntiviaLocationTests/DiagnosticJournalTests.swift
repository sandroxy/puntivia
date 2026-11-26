import XCTest

@testable import PuntiviaLocation

final class DiagnosticJournalTests: XCTestCase {
    func testSlowFixAndOriginalFailureSurviveLongWatch() {
        var journal = DiagnosticJournal()
        journal.record(
            DiagnosticEvent(
                stage: "authenticationResult", attempt: 1, elapsedMs: 12, recordedAt: .distantPast, nativeCode: 505,
                failure: true))
        for i in 0..<200 {
            journal.record(
                DiagnosticEvent(
                    stage: "fixAccepted", attempt: 2, elapsedMs: i + 30,
                    recordedAt: Date(timeIntervalSince1970: Double(i)), nativeCode: nil, failure: false))
        }
        XCTAssertEqual(journal.snapshot.first?.nativeCode, 505)
        XCTAssertEqual(journal.snapshot[1].elapsedMs, 30)
        XCTAssertEqual(journal.snapshot.count, 34)
    }

    @MainActor func testDetachingObserverPreservesOtherObserversAndHistory() async throws {
        let runtime = try PuntiviaLocation.configure()
        var discarded = 0
        let delivered = expectation(description: "Other observer is still attached")
        let first = runtime.observeDiagnostics { discarded += 1 }
        let second = runtime.observeDiagnostics { delivered.fulfill() }
        runtime.recordMapFailure(LocationProblem("authenticationFailed", stage: "mapAuthentication", nativeCode: 505))
        first.close()
        await fulfillment(of: [delivered], timeout: 1)
        second.close()
        XCTAssertEqual(discarded, 0)
        XCTAssertEqual(runtime.recentDiagnostics.last?.attempt, 0)
    }
}
