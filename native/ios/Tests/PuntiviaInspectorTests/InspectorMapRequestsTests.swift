@testable import PuntiviaInspector
@testable import PuntiviaLocation
import XCTest

@MainActor final class InspectorMapRequestsTests: XCTestCase {
    @MainActor private final class Fixture {
        var calls: [String] = []
        var single: InspectorMapRequests.Reply?, watch: InspectorMapRequests.Reply?
        var freshness: ((PuntiviaLocation.Freshness) -> Void)?
        var error: LocationProblem?
        var fixes = 0, stale = 0
        var immediate = false
        let fix = LocationFix(coordinate: try! GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02),
                              sampledAtMs: nil, receivedAtMs: 1, horizontalAccuracyMeters: nil)
        lazy var requests = InspectorMapRequests(watch: { [unowned self] freshness, reply in
            calls.append("watch"); self.freshness = freshness; watch = reply
            return Subscription { self.calls.append("closeWatch") }
        }, locate: { [unowned self] reply in
            calls.append("locate"); single = reply
            if immediate { reply(.success(fix)) }
            return Subscription { self.calls.append("closeSingle") }
        }, receive: { [unowned self] event in
            switch event {
            case .result(.success, _): fixes += 1
            case .result(.failure(let error), _): self.error = error
            case .stale: stale += 1
            case .state: break
            }
        })
    }
    func testRefreshReleasesMapWatchAndRestoresItAfterOneOutcome() {
        let f = Fixture()
        f.requests.resume(); f.requests.refresh(); f.requests.refresh()
        XCTAssertEqual(f.calls, ["watch", "closeWatch", "locate"])
        f.single?(.success(f.fix))
        XCTAssertEqual(f.calls, ["watch", "closeWatch", "locate", "watch"])
        XCTAssertEqual(f.fixes, 1)
        XCTAssertEqual(f.requests.phase, .watching)
    }
    func testLeavingDuringRefreshRejectsLateReplyAndNeverRestarts() {
        let f = Fixture(); f.requests.resume()
        let prior = f.watch, stale = f.freshness
        f.requests.refresh(); f.requests.stop()
        f.single?(.success(f.fix)); prior?(.success(f.fix)); stale?(.stale)
        XCTAssertEqual(f.calls, ["watch", "closeWatch", "locate", "closeSingle"])
        XCTAssertEqual(f.fixes, 0); XCTAssertEqual(f.stale, 0)
        XCTAssertFalse(f.requests.running)
    }
    func testRefreshErrorIsReportedAndContinuousAcquisitionResumes() {
        let f = Fixture(); f.requests.refresh()
        f.single?(.failure(LocationProblem("nativeFailure", stage: "test", nativeCode: 7)))
        XCTAssertEqual(f.error?.nativeCode, 7)
        XCTAssertEqual(f.requests.phase, .watching)
    }
    func testTerminalWatchFailureWaitsForAnExplicitLifecycleRestart() {
        let f = Fixture(); f.requests.resume()
        f.watch?(.failure(LocationProblem("timeout", stage: "test")))
        f.requests.resume()
        XCTAssertEqual(f.calls, ["watch"])
        f.requests.stop(); f.requests.resume()
        XCTAssertEqual(f.calls, ["watch", "watch"])
    }
    func testSynchronousCompletionCannotOverwriteTheResumedWatchHandle() {
        let f = Fixture(); f.immediate = true
        f.requests.refresh(); f.requests.stop()
        XCTAssertEqual(f.calls, ["locate", "watch", "closeSingle", "closeWatch"])
    }
}
