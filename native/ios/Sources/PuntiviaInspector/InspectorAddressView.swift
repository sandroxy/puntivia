import UIKit

/// The full address opens its contextual details; a failed lookup retries in place.
@MainActor final class InspectorAddressView: UIControl {
  private let heading = UILabel(), value = UILabel()
  private let chevron = UIImageView(image: InspectorStyle.icon("chevron", size: 12))
  private var retryHeight: NSLayoutConstraint!

  init() {
    super.init(frame: .zero)
    heading.font = InspectorStyle.text(12); heading.textColor = .pvSub
    value.font = InspectorStyle.text(14); value.textColor = .pvInk
    for label in [heading, value] {
      label.numberOfLines = 0; label.lineBreakMode = .byWordWrapping
      label.adjustsFontForContentSizeCategory = true
      label.setContentCompressionResistancePriority(.required, for: .vertical)
    }
    let text = UIStackView(arrangedSubviews: [heading, value]); text.axis = .vertical; text.spacing = 2
    let row = UIStackView(arrangedSubviews: [text, chevron]); row.spacing = 8; row.alignment = .center
    row.isUserInteractionEnabled = false; row.translatesAutoresizingMaskIntoConstraints = false
    chevron.tintColor = .pvSub; chevron.contentMode = .scaleAspectFit
    let iconWidth = chevron.widthAnchor.constraint(equalToConstant: 12)
    iconWidth.priority = .defaultHigh; iconWidth.isActive = true
    chevron.heightAnchor.constraint(equalToConstant: 12).isActive = true
    addSubview(row)
    NSLayoutConstraint.activate([
      row.leadingAnchor.constraint(equalTo: leadingAnchor), row.trailingAnchor.constraint(equalTo: trailingAnchor),
      row.topAnchor.constraint(equalTo: topAnchor, constant: 2), row.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -2)
    ])
    retryHeight = heightAnchor.constraint(greaterThanOrEqualToConstant: 44)
    retryHeight.priority = .init(999) // The containing stack may collapse this row when no address is available.
    isAccessibilityElement = true
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  func render(_ address: String, title: String, retry: Bool, spoken: String) {
    heading.text = title; value.text = address
    value.isHidden = address.isEmpty
    chevron.image = InspectorStyle.icon(retry ? "refresh" : "chevron", size: 12)
    chevron.isHidden = false; retryHeight.isActive = true
    isUserInteractionEnabled = true
    accessibilityLabel = spoken; accessibilityTraits = .button
  }
  override var isHighlighted: Bool {
    didSet { backgroundColor = isHighlighted ? tintColor.withAlphaComponent(0.08) : .clear }
  }
}
