import PuntiviaLocation
import UIKit

/// The selected point and device share one coordinate header. Address retry and copy remain separate actions.
@MainActor final class InspectorMapReadings {
  let nearby = UIButton(type: .system), caption = UILabel()
  let content = UIStackView(), coordinate = UIStackView(), copy = UIButton(type: .system)
  let address = UIButton(type: .system), radius = UIButton(type: .system), range = UIButton(type: .system)
  private let rangeActions = UIStackView()
  private let axes = [UILabel(), UILabel()], numbers = [UILabel(), UILabel()]
  private let topSpace = UIView(), bottomSpace = UIView(), fields = UIStackView(), empty = UILabel()
  private let meta = UIStackView()
  private var rows: [(name: UILabel, value: UILabel)] = []
  init() {
    content.axis = .vertical
    let rule = UIView()
    rule.backgroundColor = .pvLine
    rule.heightAnchor.constraint(equalToConstant: 1).isActive = true
    let lines = UIStackView()
    lines.axis = .vertical
    lines.spacing = 1
    caption.font = InspectorStyle.text(11, .semibold); caption.textColor = .pvSub
    lines.addArrangedSubview(caption)
    for (axis, number) in zip(axes, numbers) {
      axis.font = InspectorStyle.serif(15, italic: true)
      axis.textColor = .pvAccent
      number.textColor = .pvInk
      number.adjustsFontForContentSizeCategory = true
      number.adjustsFontSizeToFitWidth = true
      number.minimumScaleFactor = 0.75
      let row = UIStackView(arrangedSubviews: [axis, number])
      row.alignment = .firstBaseline
      axis.widthAnchor.constraint(equalToConstant: 24).isActive = true
      lines.addArrangedSubview(row)
    }
    coordinate.addArrangedSubview(lines)
    coordinate.addArrangedSubview(copy)
    coordinate.spacing = 8
    coordinate.alignment = .center
    copy.setImage(InspectorStyle.icon("copy", size: 17), for: .normal)
    copy.tintColor = .pvInk
    copy.layer.cornerRadius = 13
    copy.layer.borderWidth = 1
    NSLayoutConstraint.activate([
      copy.widthAnchor.constraint(equalToConstant: 46),
      copy.heightAnchor.constraint(equalToConstant: 46),
    ])
    lines.isAccessibilityElement = true
    lines.accessibilityTraits = .staticText
    empty.numberOfLines = 0
    empty.font = InspectorStyle.text(12)
    empty.textColor = .pvMuted
    fields.axis = .vertical
    fields.spacing = 5
    meta.axis = .vertical
    meta.spacing = 5
    fields.addArrangedSubview(meta)
    fields.addArrangedSubview(address)
    address.contentHorizontalAlignment = .fill
    address.contentEdgeInsets = .zero
    address.setContentHuggingPriority(.required, for: .vertical)
    rangeActions.distribution = .fillEqually
    range.accessibilityIdentifier = "puntivia.rangeToggle"; radius.accessibilityIdentifier = "puntivia.radiusValue"
    for button in [range, radius] {
      button.titleLabel?.font = InspectorStyle.text(12, .semibold); button.tintColor = .pvAccent
      button.heightAnchor.constraint(greaterThanOrEqualToConstant: 44).isActive = true
      rangeActions.addArrangedSubview(button)
    }
    nearby.contentHorizontalAlignment = .leading; nearby.titleLabel?.font = InspectorStyle.text(13, .semibold)
    nearby.heightAnchor.constraint(greaterThanOrEqualToConstant: 44).isActive = true
    nearby.accessibilityIdentifier = "puntivia.nearby"
    [rule, topSpace, coordinate, empty, bottomSpace, rangeActions, fields, nearby].forEach(content.addArrangedSubview)
    content.setCustomSpacing(10, after: rule)
    content.setCustomSpacing(10, after: coordinate)
    topSpace.heightAnchor.constraint(equalTo: bottomSpace.heightAnchor).isActive = true
    coordinate.setContentHuggingPriority(.required, for: .vertical)
    fields.setContentHuggingPriority(.required, for: .vertical)
    content.layoutMargins = .init(top: 0, left: 0, bottom: 8, right: 0)
    content.isLayoutMarginsRelativeArrangement = true
  }
  private func field() -> (UIStackView, UILabel, UILabel) {
    let name = UILabel()
    let value = UILabel()
    name.font = InspectorStyle.text(11)
    name.textColor = .pvMuted
    value.font = InspectorStyle.text(11)
    value.textColor = .pvInk
    value.numberOfLines = 0
    value.textAlignment = .right
    name.setContentCompressionResistancePriority(.required, for: .horizontal)
    name.setContentHuggingPriority(.required, for: .horizontal)
    let row = UIStackView(arrangedSubviews: [name, value])
    row.spacing = 13
    row.alignment = .firstBaseline
    return (row, name, value)
  }
  func render(
    point: GeoPoint?, picked: Bool, label: String, fields values: [(String, String)],
    text: InspectorText
  ) {
    rangeActions.isHidden = !picked
    coordinate.isHidden = point == nil
    empty.text = text("no_fix")
    empty.isHidden = point != nil
    topSpace.isHidden = !picked
    bottomSpace.isHidden = !picked
    nearby.isHidden = point == nil; nearby.setTitle(text("reverse_pick"), for: .normal)
    if let point {
      caption.text = text("geo_axes") + "  ·  " + point.coordinateSystem.displayName
      for (i, v) in [point.latitude, point.longitude].enumerated() {
        axes[i].text = (i == 0 ? (v < 0 ? "S" : "N") : (v < 0 ? "W" : "E"))
        numbers[i].font = UIFontMetrics.default.scaledFont(
          for: .monospacedSystemFont(ofSize: picked ? 22 : 17, weight: .regular))
        numbers[i].text = String(format: "%.6f°", abs(v))
      }
      coordinate.arrangedSubviews[0].accessibilityIdentifier =
        "puntivia." + (picked ? "selection" : "sample")
      coordinate.arrangedSubviews[0].accessibilityLabel = label
    }
    copy.accessibilityIdentifier = "puntivia." + (picked ? "copyPick" : "copy")
    copy.accessibilityLabel = text(picked ? "copy_pick" : "copy")
    address.accessibilityIdentifier = "puntivia." + (picked ? "pickedAddress" : "deviceAddress")
    while rows.count < values.count {
      let (line, name, value) = field()
      fields.addArrangedSubview(line)
      rows.append((name, value))
    }
    for (i, row) in rows.enumerated() {
      let active = i < values.count
      row.name.superview?.isHidden = !active
      if active {
        row.name.text = text(values[i].0)
        row.value.text = values[i].1
      }
    }
    // CRS and address head the metadata, remaining observations follow them.
    if let row = rows.first?.name.superview, row.superview !== meta {
      fields.removeArrangedSubview(row)
      row.removeFromSuperview()
      meta.addArrangedSubview(row)
    }
    copy.layer.borderColor = UIColor.pvLine.resolvedColor(with: copy.traitCollection).cgColor
  }
  func setAddress(_ value: String?, retry: Bool, text: InspectorText) {
    address.isHidden = value == nil
    guard let value else { return }
    if address.subviews.compactMap({ $0 as? UIStackView }).isEmpty {
      let (row, name, display) = field()
      name.text = text("address")
      display.text = value
      display.tag = 1
      row.isUserInteractionEnabled = false
      row.translatesAutoresizingMaskIntoConstraints = false
      address.addSubview(row)
      NSLayoutConstraint.activate([
        row.leadingAnchor.constraint(equalTo: address.leadingAnchor),
        row.trailingAnchor.constraint(equalTo: address.trailingAnchor),
        row.topAnchor.constraint(equalTo: address.topAnchor),
        row.bottomAnchor.constraint(equalTo: address.bottomAnchor),
      ])
    } else {
      (address.viewWithTag(1) as? UILabel)?.text = value
    }
    address.isUserInteractionEnabled = retry
    address.accessibilityLabel = text.row("address", value)
    address.accessibilityTraits = retry ? .button : .staticText
  }
}
