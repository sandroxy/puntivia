@testable import PuntiviaInspector
import UIKit
import XCTest

final class InspectorAddressLayoutTests: XCTestCase {
  @MainActor private func labels(_ view: UIView) -> [UILabel] {
    (view as? UILabel).map { [$0] } ?? view.subviews.flatMap(labels)
  }

  @MainActor func testAddressHeadingRequiresAnExactPrefixAndARemainder() {
    XCTAssertEqual(InspectorAddressLines.region(in: "上海市黄浦区西藏中路18号", province: "上海市", city: "上海市", district: "黄浦区"), "上海市黄浦区")
    XCTAssertEqual(InspectorAddressLines.region(in: "江苏省苏州市相城区澄阳街道澄阳立交", province: "江苏省", city: "苏州市", district: "相城区"), "江苏省苏州市相城区")
    XCTAssertEqual(InspectorAddressLines.region(in: "上海市黄浦区南京东路街道延安东路483号", province: "上海市", city: "上海市",
                                                district: "黄浦区", street: "延安东路"), "上海市黄浦区南京东路街道")
    XCTAssertNil(InspectorAddressLines.region(in: "上海市黄浦区", province: "上海市", city: "上海市", district: "黄浦区"))
    XCTAssertNil(InspectorAddressLines.region(in: "上海市黄浦区西藏中路", province: nil, city: "上海市", district: "浦东新区"))
    XCTAssertNil(InspectorAddressLines.region(in: "Yorkshire", province: nil, city: "York", district: nil))
    XCTAssertNil(InspectorAddressLines.region(in: "西藏中路18号", province: nil, city: nil, district: nil))
  }

  @MainActor func testStreetBreakTracksCardWidthAndPreservesTheSpokenAddress() {
    let region = "上海市黄浦区南京东路街道", street = "延安东路483号306室"
    let address = InspectorAddressView()
    address.render(region + street, title: "地址详情", chinese: true, retry: false, spoken: region + street, region: region)
    for (width, expected) in [(CGFloat(260), region + "\n" + street), (CGFloat(490), region + street)] {
      let size = address.systemLayoutSizeFitting(CGSize(width: width, height: 0),
        withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel)
      address.frame = CGRect(origin: .zero, size: size)
      address.layoutIfNeeded()
      XCTAssertTrue(labels(address).contains { $0.text == expected })
      XCTAssertEqual(address.accessibilityLabel, region + street)
    }
  }

  @MainActor func testLongAddressFitsItsFullHeightInNarrowCards() {
    let longAddress = "上海市浦东新区世纪大道与南泉北路交叉口东北侧，靠近地铁站入口的人行步道"
    for width: CGFloat in [220, 296] {
      for retry in [false, true] {
        let address = InspectorAddressView()
        address.render(longAddress, title: "地址详情", chinese: true, retry: retry, spoken: longAddress)
        let height = address.systemLayoutSizeFitting(CGSize(width: width, height: 0),
          withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel).height
        address.frame = CGRect(x: 0, y: 0, width: width, height: height)
        address.layoutIfNeeded()
        let value = labels(address).first { $0.text == longAddress }!
        XCTAssertGreaterThan(value.bounds.height, value.font.lineHeight * 1.5)
        let required = value.sizeThatFits(CGSize(width: value.bounds.width, height: .greatestFiniteMagnitude))
        XCTAssertGreaterThanOrEqual(value.bounds.height + 1, required.height)
        let visible = value.convert(value.bounds, to: address)
        XCTAssertTrue(address.bounds.insetBy(dx: -1, dy: -1).contains(visible))
        XCTAssertEqual(address.accessibilityTraits, .button)
      }
    }
  }
}
