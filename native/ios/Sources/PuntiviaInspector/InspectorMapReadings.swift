import PuntiviaLocation
import UIKit

/// Short observations are readable without another action inside the expanded map card.
@MainActor final class InspectorMapReadings {
  let star = InspectorActionButton(primary: false, compact: true, elevated: false)
  let nearby = InspectorActionButton(elevated: false), caption = UILabel()
  let content = UIStackView(), coordinate = UIStackView(), copy = InspectorActionButton(primary: false, compact: true, elevated: false, iconOnly: true)
  let address = InspectorAddressView(), radius = InspectorActionButton(primary: false, compact: true, elevated: false), range = InspectorActionButton(primary: false, compact: true, elevated: false)
  private let rangeActions = UIStackView()
  private let axes = [UILabel(), UILabel()], numbers = [UILabel(), UILabel()]
  private let essentials = InspectorMapFacts(), observations = InspectorMapFacts(), technical = InspectorMapFacts()
  private let observationTitle = UILabel(), technicalTitle = UILabel()
  private let empty = UILabel()
  private var text = InspectorText(locale: nil)
  init() {
    content.axis = .vertical; content.spacing = 10
    let lines = UIStackView(); lines.axis = .vertical; lines.spacing = 2
    caption.font = InspectorStyle.text(11, .semibold); caption.textColor = .pvSub
    lines.addArrangedSubview(caption)
    for (axis, number) in zip(axes, numbers) {
      axis.font = InspectorStyle.serif(14, italic: true)
      number.textColor = .pvInk; number.adjustsFontForContentSizeCategory = true
      number.adjustsFontSizeToFitWidth = true; number.minimumScaleFactor = 0.7
      let row = UIStackView(arrangedSubviews: [axis, number]); row.alignment = .firstBaseline
      axis.widthAnchor.constraint(equalToConstant: 24).isActive = true; lines.addArrangedSubview(row)
    }
    coordinate.addArrangedSubview(lines); coordinate.addArrangedSubview(copy)
    coordinate.spacing = 8; coordinate.alignment = .center
    copy.setImage(InspectorStyle.icon("copy", size: 17), for: .normal)
    copy.contentEdgeInsets = .zero
    NSLayoutConstraint.activate([copy.widthAnchor.constraint(equalToConstant: 44), copy.heightAnchor.constraint(equalToConstant: 44)])
    lines.isAccessibilityElement = true; lines.accessibilityTraits = .staticText
    empty.numberOfLines = 0; empty.font = InspectorStyle.text(13); empty.textColor = .pvMuted
    rangeActions.distribution = .fillEqually; rangeActions.spacing = 8
    range.accessibilityIdentifier = "puntivia.rangeToggle"; radius.accessibilityIdentifier = "puntivia.radiusValue"
    for button in [range, radius] { rangeActions.addArrangedSubview(button) }
    nearby.accessibilityIdentifier = "puntivia.nearby"
    for button in [range, radius] {
      button.titleLabel?.font = InspectorStyle.text(12, .semibold); button.titleLabel?.numberOfLines = 0
      button.contentEdgeInsets = .init(top: 9, left: 10, bottom: 9, right: 10)
      button.heightAnchor.constraint(greaterThanOrEqualToConstant: 44).isActive = true
    }
    for title in [observationTitle, technicalTitle] {
      title.font = InspectorStyle.text(11, .semibold); title.textColor = .pvSub
      title.accessibilityTraits = .header; title.adjustsFontForContentSizeCategory = true
    }
    observationTitle.accessibilityIdentifier = "puntivia.mapObservations"
    technicalTitle.accessibilityIdentifier = "puntivia.mapTechnical"
    [coordinate, empty, address, essentials, rangeActions, nearby, star,
      observationTitle, observations, technicalTitle, technical].forEach(content.addArrangedSubview)
    content.layoutMargins = .init(top: 0, left: 0, bottom: 8, right: 0)
    content.isLayoutMarginsRelativeArrangement = true
  }
  func render(point: GeoPoint?, picked: Bool, label: String, fields values: [(String, String)],
              technical extra: [(String, String)] = [], text: InspectorText) {
    self.text = text
    axes.forEach { $0.textColor = content.tintColor }
    rangeActions.isHidden = !picked; coordinate.isHidden = point == nil
    empty.text = text("no_fix"); empty.isHidden = point != nil
    star.isHidden = point == nil; star.setTitle(text("star_point"), for: .normal); star.setImage(UIImage(systemName: "star"), for: .normal); star.accessibilityIdentifier = "puntivia.starPoint"
    nearby.isHidden = point == nil; nearby.setTitle(text("reverse_pick"), for: .normal)
    if let point {
      caption.text = text("geo_axes") + "  ·  " + point.coordinateSystem.displayName
      for (i, v) in [point.longitude, point.latitude].enumerated() {
        axes[i].text = i == 0 ? (v < 0 ? "W" : "E") : (v < 0 ? "S" : "N")
        numbers[i].font = InspectorStyle.monospaced(17, .medium)
        numbers[i].text = String(format: "%.6f°", abs(v))
      }
      coordinate.arrangedSubviews[0].accessibilityIdentifier = "puntivia." + (picked ? "selection" : "sample")
      coordinate.arrangedSubviews[0].accessibilityLabel = label
    }
    copy.accessibilityIdentifier = "puntivia." + (picked ? "copyPick" : "copy")
    copy.accessibilityLabel = text(picked ? "copy_pick" : "copy")
    address.accessibilityIdentifier = "puntivia." + (picked ? "pickedAddress" : "deviceAddress")
    let primary = Set(["region_area", "sampled", "received", "accuracy", "history_sampled", "history_received", "history_accuracy", "history_result", "target_distance", "device_fix", "device_time"])
    essentials.render(values.filter { primary.contains($0.0) }, text: text)
    observations.render(values.filter { !primary.contains($0.0) }, text: text)
    technical.render(extra, text: text)
    updateGroups()
  }
  func showGeometry(_ geometry: Bool) {
    content.layoutMargins.bottom = geometry ? 0 : 8
    if geometry { empty.isHidden = true; star.isHidden = false; nearby.isHidden = true }
  }
  func showRange(_ shown: Bool) { rangeActions.isHidden = !shown }
  private func updateGroups() {
    observationTitle.text = text("map_observations"); technicalTitle.text = text("history_technical")
    observationTitle.isHidden = observations.count == 0; technicalTitle.isHidden = technical.count == 0
    observations.isHidden = observations.count == 0; technical.isHidden = technical.count == 0
  }
  func setAddress(_ value: String?, retry: Bool, text: InspectorText) {
    address.isHidden = value == nil
    guard let value else { return }
    address.render(value, title: text("address"), retry: retry, spoken: text.row("address", value))
  }
}

@MainActor private final class InspectorMapFacts: UIStackView {
  private var rows: [(UIView, UILabel, UILabel)] = []
  private(set) var count = 0
  init() { super.init(frame: .zero); axis = .vertical; spacing = 6 }
  @available(*, unavailable) required init(coder: NSCoder) { fatalError() }
  func render(_ values: [(String, String)], text: InspectorText) {
    count = values.count; isHidden = values.isEmpty
    while rows.count < count {
      let name = UILabel(), value = UILabel()
      name.font = InspectorStyle.text(12); name.textColor = .pvSub; name.numberOfLines = 0
      value.font = InspectorStyle.text(12, .medium); value.textColor = .pvInk; value.numberOfLines = 0; value.textAlignment = .right
      [name, value].forEach {
        $0.adjustsFontForContentSizeCategory = true; $0.lineBreakMode = .byWordWrapping
        $0.setContentCompressionResistancePriority(.required, for: .vertical)
      }
      let row = UIStackView(arrangedSubviews: [name, value]); row.spacing = 12; row.alignment = .firstBaseline
      name.setContentHuggingPriority(.defaultHigh, for: .horizontal)
      name.widthAnchor.constraint(lessThanOrEqualTo: row.widthAnchor, multiplier: 0.52).isActive = true
      addArrangedSubview(row); rows.append((row, name, value))
    }
    for (i, row) in rows.enumerated() {
      row.0.isHidden = i >= count
      if i < count { row.1.text = text(values[i].0); row.2.text = values[i].1 }
    }
  }
}
