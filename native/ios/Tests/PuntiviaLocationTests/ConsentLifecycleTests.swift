import XCTest
import PuntiviaLocation

final class ConsentLifecycleTests: XCTestCase {
    @MainActor func testRegrantFromCloseWaitsForCompleteWithdrawal() async throws {
        let runtime = try PuntiviaLocation.configure()
        runtime.setConsent(false)
        var events = [Bool](), during = [Bool]()
        let observer = runtime.observeConsent { events.append($0) }
        runtime.setConsent(true)
        let release = try runtime.onConsentWithdrawn {
            runtime.setConsent(true)
            during.append(runtime.hasConsent)
        }
        runtime.setConsent(false)
        release.close()
        await withCheckedContinuation { continuation in DispatchQueue.main.async { continuation.resume() } }
        XCTAssertEqual(during, [false])
        XCTAssertTrue(runtime.hasConsent)
        XCTAssertEqual(events, [true, false, true])
        observer.close()
        runtime.setConsent(false)
    }

    @MainActor func testFinalRefusalInsideCleanupWinsWithoutReopening() throws {
        let runtime = try PuntiviaLocation.configure()
        runtime.setConsent(true)
        var calls = 0
        let release = try runtime.onConsentWithdrawn {
            calls += 1
            if calls == 1 {
                runtime.setConsent(true)
                runtime.setConsent(false)
            }
        }
        runtime.setConsent(false)
        release.close()
        XCTAssertFalse(runtime.hasConsent)
        XCTAssertEqual(calls, 1)
    }
}
