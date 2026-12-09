@testable import PuntiviaInspector
import PuntiviaLocation
import PuntiviaMap
import XCTest

@MainActor final class InspectorAddressTests: XCTestCase {
    func testCooldownAndKnownAddressRejectCancelledCallbacks() throws {
        let address = InspectorAddress()
        let first = try GeoPoint(latitude: 31, longitude: 121, coordinateSystem: .gcj02)
        let far = try GeoPoint(latitude: 31.01, longitude: 121, coordinateSystem: .gcj02)
        var reply: ((Result<PlaceAddress, LocationProblem>) -> Void)?
        var calls = 0, closed = 0
        func update(_ point: GeoPoint, _ now: TimeInterval, known: String? = nil) {
            address.update(point: point, device: true, knownAddress: known, now: now, lookup: {
                calls += 1; reply = $0; return Subscription { closed += 1 }
            }, changed: {})
        }
        update(first, 0); let old = reply
        update(far, 1)
        XCTAssertEqual(address.state, .waiting); XCTAssertEqual(closed, 1)
        old?(.failure(LocationProblem("late", stage: "test")))
        XCTAssertEqual(address.state, .waiting); XCTAssertEqual(calls, 1)
        update(far, 30); XCTAssertEqual(calls, 2); XCTAssertEqual(address.state, .querying)
        update(far, 31, known: "Sample address")
        XCTAssertEqual(address.state, .available); XCTAssertEqual(address.address, "Sample address")
        reply?(.failure(LocationProblem("late", stage: "test")))
        XCTAssertEqual(address.address, "Sample address"); XCTAssertFalse(address.failed)
    }
    func testEqualPointIsReusedButAnotherCoordinateSystemIsNot() throws {
        let address = InspectorAddress(); var calls = 0
        for system: CoordinateSystem in [.gcj02, .gcj02, .bd09ll] {
            address.update(point: try GeoPoint(latitude: 31, longitude: 121, coordinateSystem: system),
                           device: false, knownAddress: nil, now: 0, lookup: { _ in calls += 1; return Subscription {} }, changed: {})
        }
        XCTAssertEqual(calls, 2); address.clear()
    }
}
