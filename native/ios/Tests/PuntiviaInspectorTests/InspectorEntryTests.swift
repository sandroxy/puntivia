@testable import PuntiviaInspector
import PuntiviaLocation
import SwiftUI
import XCTest
import UIKit

final class InspectorEntryTests: XCTestCase {
    @MainActor func testSwiftUIStylePreservesTheDisabledSurfaceColor() throws {
        guard #available(iOS 16.0, *) else { throw XCTSkip("Rendering SwiftUI content requires iOS 16") }
        for scheme in [ColorScheme.light, .dark] {
            let button = Button(action: {}) {
                Color.clear.frame(width: 96, height: 48).modifier(InspectorButtonSurface())
            }.buttonStyle(InspectorPressStyle()).disabled(true).environment(\.colorScheme, scheme)
            let image = try XCTUnwrap(ImageRenderer(content: button).cgImage)
            let center = CGRect(x: image.width / 2, y: image.height / 2, width: 1, height: 1)
            let sample = try XCTUnwrap(image.cropping(to: center))
            let context = try XCTUnwrap(CGContext(data: nil, width: 1, height: 1, bitsPerComponent: 8,
                bytesPerRow: 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue))
            context.draw(sample, in: CGRect(x: 0, y: 0, width: 1, height: 1))
            let pixel = try XCTUnwrap(context.data).assumingMemoryBound(to: UInt8.self)
            let expected = UIColor.pvDisabledFill.resolvedColor(with: .init(userInterfaceStyle: scheme == .dark ? .dark : .light))
            let components = try XCTUnwrap(expected.cgColor.components)
            for i in 0..<4 {
                XCTAssertEqual(CGFloat(pixel[i]), components[i] * 255, accuracy: 1, "\(scheme), channel \(i)")
            }
        }
    }

    @MainActor func testSecondaryActionKeepsItsShapeButChangesInkAndFillWhenDisabled() {
        for style in [UIUserInterfaceStyle.light, .dark] {
            let traits = UITraitCollection(userInterfaceStyle: style)
            let button = InspectorActionButton(primary: false)
            button.setTitle("Cancel", for: .normal)
            let enabled = button.backgroundColor?.resolvedColor(with: traits)
            let size = button.intrinsicContentSize
            XCTAssertEqual(enabled, UIColor.pvSecondaryFill.resolvedColor(with: traits))
            XCTAssertEqual(enabled?.cgColor.alpha, 1)
            button.isEnabled = false
            XCTAssertEqual(button.backgroundColor?.resolvedColor(with: traits), UIColor.pvDisabledFill.resolvedColor(with: traits))
            XCTAssertNotEqual(button.backgroundColor?.resolvedColor(with: traits), enabled)
            XCTAssertEqual(button.titleColor(for: .disabled)?.resolvedColor(with: traits), UIColor.pvDisabledInk.resolvedColor(with: traits))
            XCTAssertEqual(button.layer.shadowOpacity, 0)
            XCTAssertEqual(button.layer.borderWidth, 0)
            XCTAssertEqual(button.intrinsicContentSize, size)
            button.isEnabled = true
            XCTAssertEqual(button.backgroundColor?.resolvedColor(with: traits), enabled)
        }
    }

    @MainActor func testDockMaterialAndHitRegionsAtNarrowAndRegularWidths() throws {
        let runtime = try PuntiviaLocation.configure()
        let inspector = PuntiviaInspectorController(runtime: runtime, locale: Locale(identifier: "en"))
        defer { inspector.disconnect() }
        inspector.loadViewIfNeeded()
        let dock = try XCTUnwrap(inspector.view.subviews.first { $0.accessibilityIdentifier == "puntivia.dock" } as? UIStackView)
        let backing = try XCTUnwrap(dock.subviews.compactMap { $0 as? UIVisualEffectView }.first)
        let lens = try XCTUnwrap((dock as? InspectorDock)?.lens.subviews.compactMap { $0 as? UIVisualEffectView }.first)
        XCTAssertFalse(backing.isUserInteractionEnabled)
        if UIAccessibility.isReduceTransparencyEnabled {
            XCTAssertNil(backing.effect)
        } else if #available(iOS 26.0, *) {
            XCTAssertTrue(backing.effect is UIGlassEffect)
            XCTAssertTrue(try XCTUnwrap(lens.effect as? UIGlassEffect).isInteractive)
            XCTAssertEqual(backing.contentView.backgroundColor?.cgColor.alpha, 0)
        } else {
            XCTAssertTrue(backing.effect is UIBlurEffect)
        }
        for width in [CGFloat(320), 390] {
            inspector.view.frame = CGRect(x: 0, y: 0, width: width, height: 844)
            inspector.view.setNeedsLayout()
            inspector.view.layoutIfNeeded()
            XCTAssertEqual(dock.bounds.width, min(360, width - 32), accuracy: 1)
            XCTAssertEqual(dock.bounds.height, 64, accuracy: 1)
            XCTAssertEqual(backing.frame, dock.bounds)
            // A full-height scroll viewport can still be hidden by an opaque
            // overlay. Check the actual reading mask as well as the viewport.
            let layers = inspector.view.subviews.flatMap { $0.layer.sublayers ?? [] }
            let fade = try XCTUnwrap(layers.first { $0.name == "puntivia.readingFade" } as? CAGradientLayer)
            let band = fade.convert(fade.bounds, to: inspector.view.layer)
            XCTAssertEqual(band.maxY, inspector.view.bounds.maxY, accuracy: 1)
            XCTAssertGreaterThanOrEqual(band.minY, dock.frame.maxY)
            let stops = try XCTUnwrap(fade.colors as? [CGColor])
            XCTAssertEqual(stops.first?.alpha, 0)
            XCTAssertTrue(stops.allSatisfy { $0.alpha < 0.65 })
            XCTAssertEqual(dock.arrangedSubviews.count, 4)
            for (index, view) in dock.arrangedSubviews.enumerated() {
                let button = try XCTUnwrap(view as? UIButton)
                XCTAssertFalse(button.configuration?.title?.isEmpty ?? true)
                XCTAssertNotNil(button.configuration?.image)
                XCTAssertEqual(button.accessibilityTraits.contains(.selected), index == inspector.selectedIndex)
                XCTAssertGreaterThanOrEqual(button.bounds.width, 44)
                XCTAssertGreaterThanOrEqual(button.bounds.height, 44)
                XCTAssertTrue(dock.hitTest(button.center, with: nil) === button)
            }
        }
    }

    @MainActor func testDockCommitsOnlyAfterReleasingInsideADifferentTab() throws {
        let runtime = try PuntiviaLocation.configure()
        let inspector = PuntiviaInspectorController(runtime: runtime)
        inspector.loadViewIfNeeded()
        defer { inspector.disconnect() }
        inspector.view.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
        inspector.view.layoutIfNeeded()
        let dock = try XCTUnwrap(inspector.view.subviews.compactMap { $0 as? InspectorDock }.first)
        let start = dock.arrangedSubviews[1].frame
        let last = dock.arrangedSubviews[3].frame
        dock.beginPreview()
        dock.preview(500)
        XCTAssertEqual(dock.lens.frame.maxX, last.maxX, accuracy: 1)
        XCTAssertEqual(inspector.selectedIndex, 1)
        dock.finish(at: nil)
        XCTAssertEqual(dock.lens.frame.minX, start.minX, accuracy: 1)
        dock.beginPreview()
        dock.preview(150)
        dock.finish(at: CGPoint(x: last.midX, y: -24))
        XCTAssertEqual(inspector.selectedIndex, 1)
        dock.beginPreview()
        dock.preview(150)
        dock.finish(at: CGPoint(x: last.midX, y: last.midY))
        XCTAssertEqual(inspector.selectedIndex, 3)
        XCTAssertEqual(dock.lens.frame.minX, last.minX, accuracy: 1)
        XCTAssertFalse(runtime.hasConsent)
    }

    @MainActor func testMapControlsKeepTheirContentInsideTheTargetAtLargeType() throws {
        let view = UIView(frame: CGRect(x: 0, y: 0, width: 390, height: 844))
        if #available(iOS 17.0, *) {
            view.traitOverrides.preferredContentSizeCategory = .accessibilityExtraExtraExtraLarge
        }
        let toolbar = UIStackView(frame: CGRect(x: 16, y: 20, width: 358, height: 48))
        toolbar.spacing = 8
        view.addSubview(toolbar)
        let actions = InspectorMapActions()
        actions.install(toolbar: toolbar, in: view, openSearch: {}, openSettings: {}, adjustScale: { _ in })
        for locale in ["zh-Hans", "en"] {
            let text = InspectorText(locale: Locale(identifier: locale))
            actions.labels(text)
            view.layoutIfNeeded()
            for button in [actions.search, actions.settings] {
                button.layoutIfNeeded()
                XCTAssertEqual(button.maximumContentSizeCategory, InspectorStyle.nativeTextSizeLimit)
                let icon = try XCTUnwrap(button.imageView)
                XCTAssertNotNil(icon.image)
                XCTAssertGreaterThan(icon.bounds.height, 0)
                XCTAssertLessThan(icon.intrinsicContentSize.height, button.bounds.height - 12)
                XCTAssertTrue(button.bounds.contains(icon.convert(icon.bounds, to: button)))
            }
            let label = try XCTUnwrap(actions.search.titleLabel)
            XCTAssertEqual(label.text, text("map_search_action"))
            XCTAssertLessThanOrEqual(label.font.pointSize, 14 * InspectorStyle.maximumTextScale + 0.5)
            XCTAssertLessThanOrEqual(label.intrinsicContentSize.height, actions.search.bounds.height)
        }
    }

    @MainActor func testMapActionsYieldSpaceAndStayOnMapStack() throws {
        let runtime = try PuntiviaLocation.configure()
        let inspector = PuntiviaInspectorController(runtime: runtime, locale: Locale(identifier: "en"))
        defer { inspector.disconnect() }
        inspector.loadViewIfNeeded()
        inspector.selectTab(0)
        let map = inspector.mapScreen
        let view = try XCTUnwrap(map.view)
        let toolbar = try XCTUnwrap(view.subviews.first { $0.accessibilityIdentifier == "puntivia.toolbar" } as? UIStackView)
        let search = try XCTUnwrap(toolbar.arrangedSubviews.first { $0.accessibilityIdentifier == "puntivia.mapSearch" })
        let options = try XCTUnwrap(toolbar.arrangedSubviews.first { $0.accessibilityIdentifier == "puntivia.mapOptions" })
        for width in [CGFloat(320), 390] {
            view.frame = CGRect(x: 0, y: 0, width: width, height: 844)
            view.setNeedsLayout()
            view.layoutIfNeeded()
            XCTAssertGreaterThanOrEqual(search.frame.width, 150)
            XCTAssertGreaterThanOrEqual(options.frame.width, 48)
            XCTAssertFalse(options.frame.intersects(search.frame))
            for button in [search, options] {
                let glass = try XCTUnwrap(toolbar.subviews.compactMap { $0 as? UIVisualEffectView }
                    .first { $0.frame == button.frame })
                XCTAssertFalse(glass.isUserInteractionEnabled)
                XCTAssertLessThan(try XCTUnwrap(toolbar.subviews.firstIndex(of: glass)),
                                  try XCTUnwrap(toolbar.subviews.firstIndex(of: button)))
            }
        }
        let scale = InspectorMapActions()
        scale.updateScale(10, availableHeight: 200, portrait: true)
        XCTAssertFalse(scale.zoom.isHidden)
        scale.updateScale(10, availableHeight: 90, portrait: true)
        XCTAssertTrue(scale.zoom.isHidden)
        scale.updateScale(nil, availableHeight: 300, portrait: true)
        XCTAssertTrue(scale.zoom.isHidden)
        inspector.openPointSearch()
        XCTAssertEqual((map.navigationController?.viewControllers.last as? InspectorToolsScreen)?.page, .mapSearch)
        inspector.selectTab(0)
        inspector.openMapPreferences()
        XCTAssertEqual((map.navigationController?.viewControllers.last as? InspectorToolsScreen)?.page, .mapSettings)
        XCTAssertEqual(inspector.selectedIndex, 0)
        XCTAssertFalse(runtime.hasConsent)
    }

    @MainActor func testIndependentHostStartsInToolsWithoutProviderOrConsentChanges() throws {
        let runtime = try PuntiviaLocation.configure()
        let before = runtime.recentDiagnostics.count
        let consent = runtime.hasConsent
        let inspector = PuntiviaInspectorController(runtime: runtime, locale: Locale(identifier: "zh-Hans"))
        inspector.loadViewIfNeeded()
        XCTAssertEqual(inspector.selectedIndex, 1)
        XCTAssertEqual(inspector.tabBar.items?.map(\.title), ["地图", "工具", "历史", "设置"])
        XCTAssertEqual(runtime.recentDiagnostics.count, before)
        XCTAssertEqual(runtime.hasConsent, consent)
        inspector.disconnect()
    }
}
