import SwiftUI
import XCTest
import PuntiviaLocation
@testable import PuntiviaInspector

/// Exercise production pages with no consent, provider client or map. The UI must keep
/// navigation, inputs and explanations usable even when the host has no service access.
final class InspectorWorkspaceLayoutTests: XCTestCase {
    @MainActor func testRouteControlsFitWithoutStartingMap() throws {
        let runtime = try PuntiviaLocation.configure()
        let owner = PuntiviaInspectorController(runtime: runtime, locale: Locale(identifier: "en"))
        owner.loadViewIfNeeded()
        defer { owner.disconnect() }
        let screen = InspectorToolsScreen(owner: owner, page: .routes)
        let inputs = InspectorMapLabPage(screen: screen, state: owner.mapTools(for: .routes))
        let host = UIHostingController(rootView: VStack(spacing: 0) { inputs.routeInputs })
        if #available(iOS 16.0, *) {
            for width in [CGFloat(280), 350] {
                let size = host.sizeThatFits(in: CGSize(width: width, height: 820))
                XCTAssertLessThanOrEqual(size.width, width + 1)
                XCTAssertGreaterThanOrEqual(size.height, 3 * 48)
            }
        }
        XCTAssertFalse(runtime.hasConsent)
    }

    @MainActor func testWorkspacesFitNarrowAndRegularViewports() throws {
        try exercise("zh-Hans", style: .light)
        try exercise("en", style: .dark)
    }

    @MainActor private func exercise(_ language: String, style: UIUserInterfaceStyle) throws {
        let runtime = try PuntiviaLocation.configure()
        XCTAssertFalse(runtime.hasConsent)
        let owner = PuntiviaInspectorController(runtime: runtime, locale: Locale(identifier: language),
                                                allowsConfigurationTests: true)
        owner.loadViewIfNeeded()
        defer { owner.disconnect() }
        let pages: [InspectorToolsScreen.Page] = [
            .settings, .mapSettings, .geocoding, .coordinateConversion, .twoPointDistance, .routes,
            .mapSearch, .mapLab, .fences, .services, .offline, .application, .preferences, .samples,
            .access, .requests
        ]
        for page in pages {
            try autoreleasepool {
                let screen = InspectorToolsScreen(owner: owner, page: page)
                let view = try XCTUnwrap(screen.view)
                let window = UIWindow(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
                window.overrideUserInterfaceStyle = style
                if #available(iOS 17.0, *), language == "en" { window.traitOverrides.preferredContentSizeCategory = .extraExtraExtraLarge }
                window.rootViewController = screen
                defer { window.isHidden = true; window.rootViewController = nil }
                window.isHidden = false
                for width in [CGFloat(320), 430, 390] {
                    let size = CGSize(width: width, height: 844)
                    window.frame = CGRect(origin: .zero, size: size)
                    view.frame = window.bounds
                    view.setNeedsLayout()
                    view.layoutIfNeeded()
                    let scroll = try XCTUnwrap(firstScroll(in: view), page.rawValue)
                    XCTAssertGreaterThan(scroll.frame.height, 240, page.rawValue)
                    XCTAssertLessThanOrEqual(scroll.contentSize.width, width + 1, page.rawValue)
                    XCTAssertGreaterThan(scroll.contentSize.height, 0, page.rawValue)
                }
                if language == "zh-Hans", ProcessInfo.processInfo.environment["PUNTIVIA_REVIEW"] == "1" {
                    let format = UIGraphicsImageRendererFormat()
                    format.scale = 2
                    CATransaction.flush()
                    let image = UIGraphicsImageRenderer(bounds: view.bounds, format: format).image {
                        view.layer.render(in: $0.cgContext)
                    }
                    let attachment = XCTAttachment(image: image, quality: .original)
                    attachment.name = page.rawValue
                    attachment.lifetime = .keepAlways
                    add(attachment)
                }
            }
        }
        XCTAssertFalse(runtime.hasConsent)
    }

    @MainActor private func firstScroll(in view: UIView) -> UIScrollView? {
        if let scroll = view as? UIScrollView, !(scroll is UITextView) { return scroll }
        for child in view.subviews {
            if let scroll = firstScroll(in: child) { return scroll }
        }
        return nil
    }
}
