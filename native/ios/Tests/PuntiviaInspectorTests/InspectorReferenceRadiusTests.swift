@testable import PuntiviaInspector
import XCTest

final class InspectorReferenceRadiusTests: XCTestCase {
    func testOnlyWholeMetersInTheSupportedRangeCanBeConfirmed() {
        XCTAssertEqual(InspectorReferenceRadius(""), .empty)
        XCTAssertEqual(InspectorReferenceRadius("0"), .minimum)
        XCTAssertEqual(InspectorReferenceRadius("-1"), .minimum)
        XCTAssertEqual(InspectorReferenceRadius("2147483648"), .tooLarge)
        for invalid in ["1.5", "2m", "1e3"] {
            XCTAssertEqual(InspectorReferenceRadius(invalid), .wholeNumber)
        }
        for value in [1, 125, Int(Int32.max)] {
            XCTAssertEqual(InspectorReferenceRadius(String(value)), .valid(value))
        }
    }
}
