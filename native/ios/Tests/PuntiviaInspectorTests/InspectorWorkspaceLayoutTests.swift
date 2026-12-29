import SwiftUI
import XCTest
import PuntiviaLocation
@testable import PuntiviaInspector

/// Exercise production pages with no consent, provider client or map. The UI must keep
/// navigation, inputs and explanations usable even when the host has no service access.
final class InspectorWorkspaceLayoutTests: XCTestCase {
    @MainActor func testRecordingScopeKeepsTitleAndArrowCenteredWhenItsChoiceChanges() throws {
        for language in ["zh-Hans", "en"] {
            let copy = InspectorText(locale: Locale(identifier: language))
            let button = InspectorRecordingScreen.scopeButton()
            if #available(iOS 17.0, *) { button.traitOverrides.preferredContentSizeCategory = .accessibilityExtraExtraExtraLarge }
            for width in [CGFloat(320), 414] {
                for key in ["recording_scope", "recording_scope_allowed", "recording_scope"] {
                    button.setTitle(copy(key), for: .normal)
                    button.updateConfiguration()
                    button.frame = CGRect(x: 0, y: 0, width: min((width - 54) * 0.62, button.intrinsicContentSize.width), height: 44)
                    button.layoutIfNeeded()
                    let title = try XCTUnwrap(button.titleLabel)
                    let icon = try XCTUnwrap(button.imageView)
                    let text = title.convert(title.bounds, to: button)
                    let arrow = icon.convert(icon.bounds, to: button)
                    XCTAssertGreaterThan(text.width, 0)
                    XCTAssertGreaterThan(arrow.width, 0)
                    XCTAssertGreaterThanOrEqual(arrow.minX - text.maxX, 4)
                    XCTAssertEqual(text.midY, button.bounds.midY, accuracy: 2)
                    XCTAssertEqual(arrow.midY, button.bounds.midY, accuracy: 2)
                }
            }
        }
    }

    @MainActor func testEventAxisIsContinuousAndEndsAtItsNodes() throws {
        guard #available(iOS 16, *) else { throw XCTSkip("Uses ImageRenderer") }
        let group = VStack(spacing: 0) {
            ForEach([52, 107, 68], id: \.self) { height in
                Color.clear.frame(width: 280, height: CGFloat(height))
                    .inspectorTimeline(first: height == 52, last: height == 68, ink: .black)
            }
        }
        let renderer = ImageRenderer(content: group)
        renderer.scale = 2
        let image = try XCTUnwrap(renderer.cgImage)
        let context = try XCTUnwrap(CGContext(data: nil, width: image.width, height: image.height,
                                              bitsPerComponent: 8, bytesPerRow: image.width * 4,
                                              space: CGColorSpaceCreateDeviceRGB(),
                                              bitmapInfo: CGBitmapInfo.byteOrder32Big.rawValue |
                                                  CGImageAlphaInfo.premultipliedLast.rawValue))
        context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        let alpha = try XCTUnwrap(context.data).assumingMemoryBound(to: UInt8.self)
        let axis = (0..<image.height).map { alpha[$0 * context.bytesPerRow + 8 * 4 + 3] }
        XCTAssertEqual(axis.first, 0)
        XCTAssertEqual(axis.last, 0)
        XCTAssertFalse(axis[52..<(image.height - 68)].contains(0), "Gap at a row boundary")
    }

    @MainActor func testLogNodeAlignsWithTheTimestampForDifferentRowHeights() throws {
        guard #available(iOS 16, *) else { throw XCTSkip("Uses ImageRenderer") }
        let t = InspectorText(locale: Locale(identifier: "en"))
        for address in ["Park", String(repeating: "Long street address ", count: 4)] {
            let record = InspectorHistoryRecord(id: "1", receivedAtMs: 1_700_000_000_000, outcome: "fixAccepted",
                                                fields: ["address": address], arguments: [:], actual: [:])
            let row = InspectorLogEntry(t: t, record: record, first: true, last: true,
                                        sameSecond: address != "Park").frame(width: 280)
            let render = ImageRenderer(content: row)
            render.scale = 2
            let image = try XCTUnwrap(render.cgImage)
            let context = try XCTUnwrap(CGContext(data: nil, width: image.width, height: image.height,
                                                 bitsPerComponent: 8, bytesPerRow: image.width * 4,
                                                 space: CGColorSpaceCreateDeviceRGB(),
                                                 bitmapInfo: CGBitmapInfo.byteOrder32Big.rawValue |
                                                     CGImageAlphaInfo.premultipliedLast.rawValue))
            context.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
            let pixels = try XCTUnwrap(context.data).assumingMemoryBound(to: UInt8.self)
            func inkRows(_ range: Range<Int>) -> [Int] {
                (0..<(image.height / 2)).filter { y in
                    let offset = y * context.bytesPerRow + 3
                    return range.contains { x in pixels[offset + x * 4] > 32 }
                }
            }
            let node = inkRows(0..<16)
            let text = inkRows(44..<170)
            let top = try XCTUnwrap(text.first)
            let timestampEnd = text.firstIndex { $0 > top + 32 } ?? text.endIndex
            let stampCenter = Double(top + text[timestampEnd - 1]) / 2
            let nodeCenter = Double(try XCTUnwrap(node.first) + XCTUnwrap(node.last)) / 2
            XCTAssertEqual(nodeCenter, stampCenter, accuracy: 3)
        }
    }

    @MainActor func testDisconnectDetachesPublishedContentAndAllowsReentry() throws {
        let runtime = try PuntiviaLocation.configure()
        let owner = PuntiviaInspectorController(runtime: runtime)
        owner.loadViewIfNeeded()
        let navigation = try XCTUnwrap(owner.selectedViewController as? UINavigationController)
        let screen = InspectorToolsScreen(owner: owner, page: .services)
        navigation.pushViewController(screen, animated: false)
        screen.loadViewIfNeeded()
        let content = try XCTUnwrap(screen.children.first as? UIHostingController<InspectorToolsPage?>)
        XCTAssertNotNil(content.rootView)
        navigation.popViewController(animated: false)
        XCTAssertNil(content.rootView)
        navigation.pushViewController(screen, animated: false)
        screen.beginAppearanceTransition(true, animated: false)
        screen.endAppearanceTransition()
        XCTAssertNotNil(content.rootView)
        screen.refreshValues()
        owner.disconnect()
        XCTAssertNil(content.rootView)
    }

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
