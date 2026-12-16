@testable import PuntiviaInspector
import PuntiviaLocation
import XCTest

@MainActor final class InspectorPlaceSearchTests: XCTestCase {
    func testStarListSeparatesAxesAndPreservesOriginalCoordinates() throws {
        let place = InspectorPlace(try GeoPoint(latitude: -31.125, longitude: -121.5, coordinateSystem: .gcj02))
        var item = InspectorStar(id: "example", name: "Harbor", kind: 0, points: [place])
        let axes = "121.50000000°W\n31.12500000°S"
        XCTAssertEqual(item.listTitle, "Harbor")
        XCTAssertEqual(item.listDetail, axes + "\nGCJ-02")
        item.name = ""
        XCTAssertEqual(item.listTitle, axes)
        XCTAssertEqual(item.title, "-121.5,-31.125")
    }

    func testPagesAndResumedReadingKeepTheSubmittedCentre() throws {
        let owner = PuntiviaInspectorController(runtime: try PuntiviaLocation.configure())
        defer { owner.disconnect() }
        let search = InspectorPlaceSearch(owner: owner)
        let first = try GeoPoint(latitude: 31.2304, longitude: 121.4737, coordinateSystem: .gcj02)
        let moved = try GeoPoint(latitude: 31.2560, longitude: 121.4270, coordinateSystem: .gcj02)
        XCTAssertEqual(try search.captureCenter(append: false) { first }.latitude, first.latitude)
        search.close()
        XCTAssertEqual(try search.captureCenter(append: true) { XCTFail("Pagination must not resolve a moving location"); return moved }.latitude, first.latitude)
        XCTAssertEqual(try search.captureCenter(append: false) { moved }.latitude, moved.latitude)
        search.edited()
        XCTAssertThrowsError(try search.captureCenter(append: true) { first })
    }
    func testFailedFreshSearchCannotReuseAnOldCentre() throws {
        let owner = PuntiviaInspectorController(runtime: try PuntiviaLocation.configure())
        defer { owner.disconnect() }
        let search = InspectorPlaceSearch(owner: owner)
        let first = try GeoPoint(latitude: 31.2304, longitude: 121.4737, coordinateSystem: .gcj02)
        _ = try search.captureCenter(append: false) { first }
        XCTAssertThrowsError(try search.captureCenter(append: false) { throw LocationProblem("missingCoordinate", stage: "test") })
        XCTAssertThrowsError(try search.captureCenter(append: true) { first })
    }
}
