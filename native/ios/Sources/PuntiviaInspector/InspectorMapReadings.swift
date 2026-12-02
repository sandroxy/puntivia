import PuntiviaLocation
import UIKit

/// Short observations are readable without another action inside the expanded map card.
@MainActor final class InspectorMapReadings {
  let nearby = UIButton(type: .system), caption = UILabel()
  let content = UIStackView(), coordinate = UIStackView(), copy = UIButton(type: .system)
  let address = UIButton(type: .system), radius = UIButton(type: .system), range = UIButton(type: .system)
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
      axis.font = InspectorStyle.serif(14, italic: true); axis.textColor = .pvAccent
      number.textColor = .pvInk; number.adjustsFontForContentSizeCategory = true
      number.adjustsFontSizeToFitWidth = true; number.minimumScaleFactor = 0.7
      let row = UIStackView(arrangedSubviews: [axis, number]); row.alignment = .firstBaseline
      axis.widthAnchor.constraint(equalToConstant: 24).isActive = true; lines.addArrangedSubview(row)
    }
    coordinate.addArrangedSubview(lines); coordinate.addArrangedSubview(copy)
    coordinate.spacing = 8; coordinate.alignment = .center
    copy.setImage(InspectorStyle.icon("copy", size: 17), for: .normal); copy.tintColor = .pvInk
    copy.layer.cornerRadius = 12; copy.backgroundColor = .pvWash
    NSLayoutConstraint.activate([copy.widthAnchor.constraint(equalToConstant: 46), copy.heightAnchor.constraint(equalToConstant: 46)])
    lines.isAccessibilityElement = true; lines.accessibilityTraits = .staticText
    empty.numberOfLines = 0; empty.font = InspectorStyle.text(13); empty.textColor = .pvMuted
    address.contentHorizontalAlignment = .leading
    rangeActions.distribution = .fillEqually; rangeActions.spacing = 8
    range.accessibilityIdentifier = "puntivia.rangeToggle"; radius.accessibilityIdentifier = "puntivia.radiusValue"
    for button in [range, radius] { rangeActions.addArrangedSubview(button) }
    nearby.accessibilityIdentifier = "puntivia.nearby"
    for button in [range, radius, nearby] {
      button.titleLabel?.font = InspectorStyle.text(12, .semibold); button.titleLabel?.numberOfLines = 0
      button.tintColor = .pvInk; button.backgroundColor = .pvWash
      button.layer.cornerRadius = 12; button.layer.borderWidth = 0
      button.contentEdgeInsets = .init(top: 9, left: 10, bottom: 9, right: 10)
      button.heightAnchor.constraint(greaterThanOrEqualToConstant: 44).isActive = true
    }
    for title in [observationTitle, technicalTitle] {
      title.font = InspectorStyle.text(11, .semibold); title.textColor = .pvSub
      title.accessibilityTraits = .header; title.adjustsFontForContentSizeCategory = true
    }
    observationTitle.accessibilityIdentifier = "puntivia.mapObservations"
    technicalTitle.accessibilityIdentifier = "puntivia.mapTechnical"
    [coordinate, empty, address, essentials, rangeActions, nearby,
      observationTitle, observations, technicalTitle, technical].forEach(content.addArrangedSubview)
    content.layoutMargins = .init(top: 0, left: 0, bottom: 8, right: 0)
    content.isLayoutMarginsRelativeArrangement = true
  }
  func render(point: GeoPoint?, picked: Bool, label: String, fields values: [(String, String)],
              technical extra: [(String, String)] = [], text: InspectorText) {
    self.text = text
    rangeActions.isHidden = !picked; coordinate.isHidden = point == nil
    empty.text = text("no_fix"); empty.isHidden = point != nil
    nearby.isHidden = point == nil; nearby.setTitle(text("reverse_pick"), for: .normal)
    if let point {
      caption.text = text("geo_axes") + "  ·  " + point.coordinateSystem.displayName
      for (i, v) in [point.latitude, point.longitude].enumerated() {
        axes[i].text = i == 0 ? (v < 0 ? "S" : "N") : (v < 0 ? "W" : "E")
        numbers[i].font = UIFontMetrics.default.scaledFont(for: .monospacedSystemFont(ofSize: 17, weight: .medium))
        numbers[i].text = String(format: "%.6f°", abs(v))
      }
      coordinate.arrangedSubviews[0].accessibilityIdentifier = "puntivia." + (picked ? "selection" : "sample")
      coordinate.arrangedSubviews[0].accessibilityLabel = label
    }
    copy.accessibilityIdentifier = "puntivia." + (picked ? "copyPick" : "copy")
    copy.accessibilityLabel = text(picked ? "copy_pick" : "copy")
    address.accessibilityIdentifier = "puntivia." + (picked ? "pickedAddress" : "deviceAddress")
    let primary = Set(["sampled", "received", "accuracy", "history_sampled", "history_received", "history_accuracy", "history_result", "target_distance", "device_fix", "device_time"])
    essentials.render(values.filter { primary.contains($0.0) }, text: text)
    observations.render(values.filter { !primary.contains($0.0) }, text: text)
    technical.render(extra, text: text)
    updateGroups()
    for button in [copy, range, radius, nearby] {
      button.layer.borderColor = UIColor.pvLine.resolvedColor(with: button.traitCollection).cgColor
    }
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
    var style = UIButton.Configuration.plain()
    style.title = text("address"); style.subtitle = value
    style.titleTextAttributesTransformer = .init { var a = $0; a.font = InspectorStyle.text(11); a.foregroundColor = UIColor.pvSub; return a }
    style.subtitleTextAttributesTransformer = .init { var a = $0; a.font = InspectorStyle.text(13); a.foregroundColor = UIColor.pvInk; return a }
    style.contentInsets = .init(top: 2, leading: 0, bottom: 2, trailing: 0)
    if retry { style.image = InspectorStyle.icon("chevron", size: 12); style.imagePlacement = .trailing; style.imagePadding = 8 }
    address.configuration = style; address.isUserInteractionEnabled = retry
    address.accessibilityLabel = text.row("address", value)
    address.accessibilityTraits = retry ? .button : .staticText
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
