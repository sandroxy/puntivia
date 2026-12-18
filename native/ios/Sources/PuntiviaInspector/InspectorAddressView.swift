import UIKit

/// The full address opens its contextual details; a failed lookup retries in place.
@MainActor final class InspectorAddressView: UIControl {
  private let heading = UILabel(), value = AddressLabel()
  private let indicator = UIImageView()

  init() {
    super.init(frame: .zero)
    value.textColor = .pvInk
    value.lineBreakStrategy = .pushOut
    for label in [heading, value] {
      label.numberOfLines = 0; label.lineBreakMode = .byWordWrapping
      label.adjustsFontForContentSizeCategory = true
      label.setContentCompressionResistancePriority(.required, for: .vertical)
    }
    indicator.tintColor = .pvEtch; indicator.contentMode = .scaleAspectFit
    let title = UIStackView(arrangedSubviews: [heading, indicator, UIView()])
    title.spacing = 5; title.alignment = .center
    heading.setContentHuggingPriority(.required, for: .horizontal)
    let row = UIStackView(arrangedSubviews: [title, value]); row.axis = .vertical; row.spacing = 5
    row.isUserInteractionEnabled = false; row.translatesAutoresizingMaskIntoConstraints = false
    indicator.widthAnchor.constraint(equalToConstant: 14).isActive = true
    indicator.heightAnchor.constraint(equalToConstant: 14).isActive = true
    addSubview(row)
    NSLayoutConstraint.activate([
      row.leadingAnchor.constraint(equalTo: leadingAnchor), row.trailingAnchor.constraint(equalTo: trailingAnchor),
      row.topAnchor.constraint(equalTo: topAnchor, constant: 2), row.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -2)
    ])
    let minimum = heightAnchor.constraint(greaterThanOrEqualToConstant: 48)
    minimum.priority = .init(999) // The containing stack may collapse this row when no address is available.
    minimum.isActive = true
    isAccessibilityElement = true
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  func render(_ address: String, title: String, chinese: Bool, retry: Bool, spoken: String,
              isStatus: Bool = false, region: String? = nil) {
    value.show(address, region: region, isStatus: isStatus)
    if heading.text != title {
      heading.attributedText = InspectorMapCaption.title(title, chinese: chinese)
    }
    value.isHidden = address.isEmpty
    let icon = InspectorMapCaption.addressIcon(retry: retry)
    if indicator.image !== icon { indicator.image = icon }
    isUserInteractionEnabled = true
    accessibilityLabel = spoken; accessibilityTraits = .button
  }
  override var isHighlighted: Bool {
    didSet { backgroundColor = isHighlighted ? tintColor.withAlphaComponent(0.08) : .clear }
  }
}

/// A nested stack can still have its previous width when the enclosing control lays out.
private final class AddressLabel: UILabel {
  private var fullLine = ""
  private var region: String?
  private var measuredWidth: CGFloat = 0
  private var measuredFont: UIFont?
  private var showingStatus: Bool?

  func show(_ line: String, region: String?, isStatus: Bool) {
    guard fullLine != line || self.region != region || showingStatus != isStatus else { return }
    showingStatus = isStatus
    font = isStatus ? InspectorStyle.text(14) : InspectorStyle.text(16, .medium)
    fullLine = line
    self.region = region
    wrapAddress()
  }

  override func layoutSubviews() {
    if measuredWidth != bounds.width || measuredFont != font { wrapAddress() }
    super.layoutSubviews()
  }

  /// Add a break only if the address needs two lines and each part fits a line.
  private func wrapAddress() {
    guard let font else { return }
    measuredWidth = bounds.width
    measuredFont = font
    func fits(_ string: String) -> Bool {
      (string as NSString).size(withAttributes: [.font: font]).width <= measuredWidth
    }
    var display = fullLine
    if let region, measuredWidth > 0, fullLine.hasPrefix(region), !fits(fullLine), fits(region) {
      let street = String(fullLine.dropFirst(region.count))
      if fits(street) { display = region + "\n" + street }
    }
    if display != text { text = display }
  }
}
