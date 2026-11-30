import BaiduMapAPI_Map
import BaiduMapDriver
import XCTest

final class MapEventDelegateTests: XCTestCase {
    private final class Observer: NSObject, BMKMapViewDelegate {
        var calls = 0
        func mapViewWillBackground(_ mapView: BMKMapView) { calls += 1 }
    }

    @MainActor func testOptionalEventForwardingSurvivesWeakDelegateRelease() {
        let driver = PVMapDriver()
        let selector = #selector(BMKMapViewDelegate.mapViewWillBackground(_:))
        weak var weakObserver: Observer?
        autoreleasepool {
            let observer = Observer()
            weakObserver = observer
            driver.eventDelegate = observer
            XCTAssertTrue(driver.responds(to: selector))
            // This callback only forwards the map reference; a renderer is unnecessary for the lifecycle test.
            driver.perform(selector, with: nil)
            XCTAssertEqual(observer.calls, 1)
        }
        XCTAssertNil(weakObserver)
        XCTAssertFalse(driver.responds(to: selector))
        // Models the SDK retaining its optional-selector cache after a weak delegate disappears.
        driver.perform(selector, with: nil)
        driver.close()
    }
}
