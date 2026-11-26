import XCTest
import CoreLocation
import BaiduLocationDriver
@testable import PuntiviaLocation

final class FixRequestsTests: XCTestCase {
    func testDistanceAcrossTheDateLine() throws {
        let from = try GeoPoint(latitude: 0, longitude: 179.999, coordinateSystem: .wgs84)
        let to = try GeoPoint(latitude: 0, longitude: -179.999, coordinateSystem: .wgs84)
        XCTAssertEqual(try from.distance(to: to), 222.39, accuracy: 0.1)
        XCTAssertThrowsError(try from.distance(to: GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .gcj02)))
    }

    @MainActor func testPassiveAccessReportsInitialSnapshotOnceAndCanClose() async throws {
        let runtime = try PuntiviaLocation.configure()
        let initial = expectation(description: "initial system access")
        var values = [LocationAccess]()
        let observer = runtime.observeAccess { state in
            values.append(state)
            if values.count == 1 { initial.fulfill() }
        }
        await fulfillment(of: [initial], timeout: 5)
        observer.close()
        let current = await runtime.accessState()
        XCTAssertEqual(values.last, current)
    }

    @MainActor func testCoordinatesAndPreflight() throws {
        XCTAssertThrowsError(try GeoPoint(latitude: .nan, longitude: 0, coordinateSystem: .gcj02))
        XCTAssertEqual(try GeoPoint(latitude: 0, longitude: 0, coordinateSystem: .bd09ll).coordinateSystem, .bd09ll)
        let runtime = try PuntiviaLocation.configure()
        XCTAssertEqual(runtime.coordinateSystem, .gcj02)
        XCTAssertThrowsError(try PuntiviaLocation.configure(.bd09ll))
        XCTAssertThrowsError(try runtime.locate(timeoutMs: 1000) { _ in XCTFail() }) {
            XCTAssertEqual(($0 as? LocationProblem)?.code, "consentRequired")
        }
    }

    @MainActor func testConsentGatesCoverageAndRequests() throws {
        let runtime = try PuntiviaLocation.configure()
        runtime.setConsent(true)
        defer { runtime.setConsent(false) }
        try runtime.requireSupportedPoint(GeoPoint(latitude: 39.90882, longitude: 116.39747, coordinateSystem: .gcj02))
        let tokyo = try GeoPoint(latitude: 35.68, longitude: 139.76, coordinateSystem: .gcj02)
        XCTAssertThrowsError(try runtime.requireSupportedPoint(tokyo)) {
            XCTAssertEqual(($0 as? LocationProblem)?.code, "coordinateSystemUnavailable")
        }
        let mixed = try GeoPoint(latitude: 39.9151, longitude: 116.4039, coordinateSystem: .bd09ll)
        XCTAssertThrowsError(try runtime.requireSupportedPoint(mixed)) {
            XCTAssertEqual(($0 as? LocationProblem)?.code, "coordinateSystemMismatch")
        }
        if runtime.accessKey == nil {
            XCTAssertThrowsError(try runtime.watch(firstFixTimeoutMs: 1000) { _ in XCTFail() }) {
                XCTAssertEqual(($0 as? LocationProblem)?.code, "missingKey")
            }
        }
        var withdrawals = 0
        let handle = try runtime.onConsentWithdrawn { withdrawals += 1 }
        runtime.setConsent(false)
        runtime.setConsent(false)
        XCTAssertEqual(withdrawals, 1)
        handle.close()
        XCTAssertThrowsError(try runtime.requireSupportedPoint(tokyo))
    }

    @MainActor func testBaiduProfileAndTransientCoreLocationError() throws {
        let runtime = try PuntiviaLocation.configure()
        runtime.setConsent(true)
        defer { runtime.setConsent(false) }
        XCTAssertTrue(PVLocationDriver.covers(CLLocationCoordinate2D(latitude: 39.91510, longitude: 116.40390), bd09: true))
        XCTAssertFalse(PVLocationDriver.covers(CLLocationCoordinate2D(latitude: 35.68, longitude: 139.76), bd09: true))
        let waiting = NSError(domain: kCLErrorDomain, code: CLError.locationUnknown.rawValue)
        let denied = NSError(domain: kCLErrorDomain, code: CLError.denied.rawValue)
        XCTAssertEqual(PVLocationDriver.disposition(waiting), .retry)
        XCTAssertEqual(PVLocationDriver.disposition(denied), .denied)
        XCTAssertEqual(PVLocationDriver.disposition(NSError(domain: "fixture", code: denied.code)), .failed)
    }

    @MainActor func testFirstDeadlineLeavesOtherListenersActive() async throws {
        let requests = FixRequests()
        let timeout = expectation(description: "First fix deadline")
        let watch = requests.add(once: false, timeoutMs: 5000, callback: { _ in }, expired: { XCTFail() })
        var stopped = 0
        requests.becameEmpty = { stopped += 1 }
        _ = requests.add(once: true, timeoutMs: 20, callback: { result in
            if case .failure(let error) = result {
                XCTAssertEqual(error.code, "timeout")
                XCTAssertEqual(error.stage, "firstFix")
            } else { XCTFail() }
            timeout.fulfill()
        }, expired: {})
        await fulfillment(of: [timeout], timeout: 2)
        XCTAssertEqual(stopped, 0)
        watch.close()
        XCTAssertEqual(stopped, 1)
    }

    @MainActor func testRetryDoesNotJoinFailingProvider() {
        let requests = FixRequests()
        var stopped = 0
        var failures = 0
        requests.becameEmpty = { stopped += 1 }
        var retry: Subscription?
        _ = requests.add(once: true, timeoutMs: 1000, callback: { _ in
            XCTAssertEqual(stopped, 1)
            failures += 1
            retry = requests.add(once: false, timeoutMs: 1000, callback: { _ in XCTFail() }, expired: {})
        }, expired: {})
        _ = requests.add(once: false, timeoutMs: 1000, callback: { _ in failures += 1 }, expired: {})
        requests.failAll(LocationProblem("authenticationFailed", stage: "locationAuthentication", nativeCode: 2))
        XCTAssertEqual(failures, 2)
        retry?.close()
        retry?.close()
        XCTAssertEqual(stopped, 2)
    }

    @MainActor func testRejectedFirstCoordinateUsesEachRequestsOwnDeadline() async throws {
        let requests = FixRequests()
        let outside = LocationProblem("coordinateSystemUnavailable", stage: "location")
        let expired = expectation(description: "First-fix deadlines")
        expired.expectedFulfillmentCount = 2
        var updates = 0
        var watchFailures = 0
        _ = requests.add(once: true, timeoutMs: 20, callback: { result in
            if case .failure(let error) = result { XCTAssertEqual(error.code, outside.code) } else { XCTFail() }
            expired.fulfill()
        }, expired: {})
        _ = requests.add(once: false, timeoutMs: 5000, callback: { result in
            switch result {
            case .success: updates += 1
            case .failure(let error):
                XCTAssertEqual(error.code, outside.code)
                watchFailures += 1
            }
        }, expired: { XCTFail() })
        requests.rejectSample(outside, endsActiveWatch: true)
        XCTAssertEqual(watchFailures, 0)
        _ = requests.add(once: true, timeoutMs: 20, callback: { result in
            if case .failure(let error) = result { XCTAssertEqual(error.code, "timeout") } else { XCTFail() }
            expired.fulfill()
        }, expired: {})
        await fulfillment(of: [expired], timeout: 2)
        let point = try GeoPoint(latitude: 39.9, longitude: 116.4, coordinateSystem: .gcj02)
        let fix = LocationFix(coordinate: point, sampledAtMs: nil, receivedAtMs: 0, horizontalAccuracyMeters: nil)
        requests.deliver(fix)
        XCTAssertEqual(updates, 1)
        requests.rejectSample(LocationProblem("providerFailed", stage: "location", nativeCode: 0), endsActiveWatch: false)
        requests.deliver(fix)
        XCTAssertEqual(updates, 2)
        requests.rejectSample(outside, endsActiveWatch: true)
        XCTAssertEqual(watchFailures, 1)
    }

    @MainActor func testIndependentCancellationAndSingleDelivery() throws {
        let requests = FixRequests()
        var stops = 0, once = 0, updates = 0
        requests.becameEmpty = { stops += 1 }
        let watch = requests.add(once: false, timeoutMs: 1000, callback: { _ in updates += 1 }, expired: {})
        _ = requests.add(once: true, timeoutMs: 1000, callback: { _ in once += 1 }, expired: {})
        let point = try GeoPoint(latitude: 32, longitude: 116, coordinateSystem: .gcj02)
        let fix = LocationFix(coordinate: point, sampledAtMs: nil, receivedAtMs: 100, horizontalAccuracyMeters: nil)
        requests.deliver(fix)
        requests.deliver(fix)
        XCTAssertEqual(once, 1)
        XCTAssertEqual(updates, 2)
        XCTAssertEqual(stops, 0)
        watch.close()
        XCTAssertEqual(stops, 1)
    }
}
