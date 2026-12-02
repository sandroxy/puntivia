@testable import PuntiviaInspector
import UIKit
import XCTest

final class InspectorAddressLayoutTests: XCTestCase {
  @MainActor func testLongAddressFitsItsFullHeightInNarrowCards() {
    let longAddress = "上海市浦东新区世纪大道与南泉北路交叉口东北侧，靠近地铁站入口的人行步道"
    for width: CGFloat in [220, 296] {
      for retry in [false, true] {
        let address = InspectorAddressView()
        address.render(longAddress, title: "地址", retry: retry, spoken: longAddress)
        let height = address.systemLayoutSizeFitting(CGSize(width: width, height: 0),
          withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel).height
        address.frame = CGRect(x: 0, y: 0, width: width, height: height)
        address.layoutIfNeeded()
        func labels(_ view: UIView) -> [UILabel] {
          (view as? UILabel).map { [$0] } ?? view.subviews.flatMap(labels)
        }
        let value = labels(address).first { $0.text == longAddress }!
        XCTAssertGreaterThan(value.bounds.height, value.font.lineHeight * 1.5)
        let required = value.sizeThatFits(CGSize(width: value.bounds.width, height: .greatestFiniteMagnitude))
        XCTAssertGreaterThanOrEqual(value.bounds.height + 1, required.height)
        let visible = value.convert(value.bounds, to: address)
        XCTAssertTrue(address.bounds.insetBy(dx: -1, dy: -1).contains(visible))
        XCTAssertEqual(address.accessibilityTraits, retry ? .button : .staticText)
      }
    }
  }
}
