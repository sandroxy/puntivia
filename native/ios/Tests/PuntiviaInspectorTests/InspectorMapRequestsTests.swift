@testable import PuntiviaInspector
@testable import PuntiviaLocation
import XCTest

@MainActor final class InspectorMapRequestsTests: XCTestCase {
    @MainActor private final class Fixture {
        var watch: InspectorMapRequests.Reply?
        var freshness: ((PuntiviaLocation.Freshness) -> Void)?
        var error: LocationProblem?
        var opened = 0, closed = 0, fixes = 0, stale = 0
        var immediateFailure = false
        let fix = LocationFix(coordinate: try! GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02),
                              sampledAtMs: nil, receivedAtMs: 1, horizontalAccuracyMeters: nil)
        lazy var requests = InspectorMapRequests(watch: { [unowned self] freshness, reply in
            opened += 1; self.freshness = freshness; watch = reply
            if immediateFailure { reply(.failure(LocationProblem("timeout", stage: "firstFix"))) }
            return Subscription { [weak self] in self?.closed += 1 }
        }, receive: { [unowned self] event in
            switch event {
            case .result(.success): fixes += 1
            case .result(.failure(let error)): self.error = error
            case .stale: stale += 1
            case .state: break
            }
        })
    }
    func testResumingMapRejectsProvenReplayWithoutConsumingCameraFocus() throws {
        let f = Fixture()
        func deliver(_ time: Int64?, _ longitude: Double = 0) throws {
            let point = try GeoPoint(latitude: 0, longitude: longitude, coordinateSystem: .gcj02)
            f.watch?(.success(LocationFix(coordinate: point, sampledAtMs: time, receivedAtMs: 9_000,
                                          horizontalAccuracyMeters: 125)))
        }
        f.requests.resume()
        try deliver(100)
        try deliver(101, 1)
        try deliver(102)
        XCTAssertEqual(f.fixes, 3)
        f.requests.stop()
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 0, timeoutMs: 500))
        try deliver(101, 1)
        try deliver(102)
        XCTAssertEqual(f.fixes, 3)
        XCTAssertTrue(f.requests.waitingForCenter)
        try deliver(103)
        XCTAssertEqual(f.fixes, 4)
        XCTAssertTrue(f.requests.takeFocus(fresh: true))
        try deliver(nil, 1)
        XCTAssertEqual(f.fixes, 5)
        f.requests.stop()
        f.requests.clearSamples()
        f.requests.resume()
        try deliver(50)
        XCTAssertEqual(f.fixes, 6)
    }
    func testRepeatedRecenterUsesCurrentFixWithoutInterruptingTheWatch() {
        let f = Fixture()
        f.requests.resume()
        XCTAssertFalse(f.requests.takeFocus(fresh: false))
        XCTAssertTrue(f.requests.takeFocus(fresh: true))
        XCTAssertFalse(f.requests.takeFocus(fresh: true))
        for i in 0..<4 { XCTAssertTrue(f.requests.recenter(current: true, nowMs: i, timeoutMs: 1000)) }
        XCTAssertFalse(f.requests.takeFocus(fresh: true))
        XCTAssertFalse(f.requests.waitingForCenter)
        XCTAssertEqual(f.opened, 1); XCTAssertEqual(f.closed, 0)
    }
    func testStaleWaitUsesOnlyNextFreshFixAndDoesNotExtendDeadline() {
        let f = Fixture()
        f.requests.resume()
        f.freshness?(.stale)
        XCTAssertEqual(f.stale, 1)
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 10, timeoutMs: 1000))
        XCTAssertFalse(f.requests.takeFocus(fresh: false))
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 500, timeoutMs: 1000))
        XCTAssertFalse(f.requests.expireCenter(nowMs: 1009))
        XCTAssertTrue(f.requests.expireCenter(nowMs: 1010))
        XCTAssertFalse(f.requests.takeFocus(fresh: true))
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 1100, timeoutMs: 1000))
        XCTAssertTrue(f.requests.takeFocus(fresh: true))
        XCTAssertFalse(f.requests.takeFocus(fresh: true))
        XCTAssertEqual(f.opened, 1); XCTAssertEqual(f.closed, 0)
    }
    func testGestureAndExitCancelCameraAndRejectLateReplies() {
        let f = Fixture()
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 0, timeoutMs: 1000))
        f.requests.cancelFocus()
        XCTAssertFalse(f.requests.takeFocus(fresh: true))
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 1, timeoutMs: 1000))
        let old = f.watch, stale = f.freshness
        f.requests.stop(); f.requests.resume()
        old?(.success(f.fix)); stale?(.stale)
        XCTAssertEqual(f.closed, 1); XCTAssertEqual(f.fixes, 0); XCTAssertEqual(f.stale, 0)
        XCTAssertFalse(f.requests.takeFocus(fresh: true))
        f.requests.resetCamera()
        XCTAssertTrue(f.requests.takeFocus(fresh: true))
    }
    func testFailureWaitsForExplicitRetryAndHandlesSynchronousCompletion() {
        let f = Fixture()
        f.immediateFailure = true
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 0, timeoutMs: 1000))
        XCTAssertFalse(f.requests.running); XCTAssertFalse(f.requests.waitingForCenter)
        XCTAssertEqual(f.error?.code, "timeout")
        f.requests.resume()
        XCTAssertEqual(f.opened, 1); XCTAssertEqual(f.closed, 1)
        f.immediateFailure = false
        XCTAssertFalse(f.requests.recenter(current: false, nowMs: 1, timeoutMs: 1000))
        XCTAssertTrue(f.requests.running); XCTAssertEqual(f.opened, 2)
        f.watch?(.failure(LocationProblem("providerFailed", stage: "location", nativeCode: 7)))
        XCTAssertEqual(f.error?.nativeCode, 7); XCTAssertFalse(f.requests.waitingForCenter)
        f.requests.stop(); f.requests.resume()
        XCTAssertTrue(f.requests.running)
    }
}
