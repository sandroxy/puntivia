import PuntiviaLocation
import UIKit

/// Short observations are readable without another action inside the expanded map card.
@MainActor final class InspectorMapReadings {
  let star = InspectorActionButton(primary: false, compact: true, elevated: false, onFace: true)
  let nearby = InspectorActionButton(primary: false, compact: true, elevated: false, onFace: true), caption = UILabel()
  let route = InspectorActionButton(compact: true, elevated: false, onFace: true)
  let content = UIStackView(), coordinate = UIStackView(), copy = InspectorActionButton(primary: false, compact: true, elevated: false, onFace: true)
  let addressLink = UIButton(type: .system)
  let address = InspectorAddressView(), radius = InspectorActionButton(primary: false, compact: true, elevated: false, onFace: true), range = UISwitch()
  private let rangeLabel = UILabel(), rangeVisibility = UILabel()
  private let rangeActions = UIStackView(), placeActions = UIStackView()
  private let coordinateLines = UIStackView(), coordinateRule = UIView()
  private let axes = [UILabel(), UILabel()], numbers = [UILabel(), UILabel()]
  private var axisWidths = [NSLayoutConstraint]()
  private let essentials = InspectorMapFacts(), observations = InspectorMapFacts(), technical = InspectorMapFacts(secondary: true)
  private let observationTitle = InspectorMapHeading("mapObservations"), technicalTitle = InspectorMapHeading("mapTechnical")
  private let timingTitle = InspectorMapHeading("mapTiming"), timing = InspectorMapTimeline()
  private let empty = UILabel()
  private var text = InspectorText(locale: nil)
  private var arrangement = ""
  init() {
    content.axis = .vertical; content.spacing = 12
    let lines = coordinateLines; lines.axis = .vertical; lines.spacing = 7
    caption.numberOfLines = 0
    coordinate.axis = .vertical; coordinate.spacing = 7
    coordinateRule.backgroundColor = .pvLine
    coordinateRule.heightAnchor.constraint(equalToConstant: 0.5).isActive = true
    coordinate.addArrangedSubview(coordinateRule)
    coordinate.setCustomSpacing(12, after: coordinateRule)
    let coordinateHeading = UIStackView(arrangedSubviews: [caption, addressLink])
    coordinateHeading.alignment = .center; coordinateHeading.spacing = 8
    caption.setContentHuggingPriority(.defaultLow, for: .horizontal)
    caption.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
    addressLink.setContentHuggingPriority(.required, for: .horizontal)
    addressLink.setContentCompressionResistancePriority(.required, for: .horizontal)
    addressLink.tintColor = .pvEtch
    var link = UIButton.Configuration.plain()
    link.imagePlacement = .trailing
    link.imagePadding = 5
    link.contentInsets = .init(top: 0, leading: 4, bottom: 0, trailing: 0)
    addressLink.configuration = link
    addressLink.accessibilityIdentifier = "puntivia.addressDetailsLink"
    let linkHeight = addressLink.heightAnchor.constraint(greaterThanOrEqualToConstant: 48)
    linkHeight.priority = .init(999); linkHeight.isActive = true
    addressLink.isHidden = true
    coordinate.addArrangedSubview(coordinateHeading)
    for (axis, number) in zip(axes, numbers) {
      axis.font = InspectorStyle.text(12)
      number.textColor = .pvInk; number.adjustsFontForContentSizeCategory = true
      number.adjustsFontSizeToFitWidth = true; number.minimumScaleFactor = 0.55
      let row = UIStackView(arrangedSubviews: [axis, number]); row.alignment = .firstBaseline
      let width = axis.widthAnchor.constraint(equalToConstant: 38); width.isActive = true; axisWidths.append(width)
      lines.addArrangedSubview(row)
    }
    let coordinateValues = UIStackView(arrangedSubviews: [lines, copy])
    coordinateValues.spacing = 8; coordinateValues.alignment = .center
    coordinate.addArrangedSubview(coordinateValues)
    copy.setImage(InspectorStyle.icon("copy", size: 17), for: .normal)
    copy.contentEdgeInsets = .zero
    NSLayoutConstraint.activate([copy.widthAnchor.constraint(equalToConstant: 48), copy.heightAnchor.constraint(equalToConstant: 48)])
    lines.isAccessibilityElement = true; lines.accessibilityTraits = .staticText
    empty.numberOfLines = 0; empty.font = InspectorStyle.text(13); empty.textColor = .pvMuted
    rangeActions.alignment = .center; rangeActions.spacing = 12
    rangeActions.accessibilityIdentifier = "puntivia.referenceRange"
    range.accessibilityIdentifier = "puntivia.rangeToggle"; radius.accessibilityIdentifier = "puntivia.radiusValue"
    rangeLabel.font = InspectorStyle.text(14); rangeLabel.textColor = .pvInk
    rangeVisibility.font = InspectorStyle.text(12); rangeVisibility.textColor = .pvSub
    rangeVisibility.numberOfLines = 0; rangeVisibility.isHidden = true
    rangeVisibility.accessibilityIdentifier = "puntivia.rangeVisibility"
    let caption = UIStackView(arrangedSubviews: [rangeLabel, rangeVisibility])
    caption.axis = .vertical; caption.spacing = 2
    [caption, radius, range].forEach(rangeActions.addArrangedSubview)
    caption.setContentHuggingPriority(.defaultLow, for: .horizontal)
    caption.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
    radius.setContentCompressionResistancePriority(.required, for: .horizontal)
    radius.setContentHuggingPriority(.required, for: .horizontal)
    range.setContentHuggingPriority(.required, for: .horizontal)
    radius.titleLabel?.font = InspectorStyle.text(13, .medium)
    radius.contentEdgeInsets = .init(top: 8, left: 8, bottom: 8, right: 8)
    nearby.accessibilityIdentifier = "puntivia.nearby"
    route.accessibilityIdentifier = "puntivia.routeFromPoint"
    placeActions.spacing = 8; placeActions.distribution = .fillEqually
    for button in [route, nearby, star] {
      button.titleLabel?.font = InspectorStyle.text(13, .semibold)
      button.titleLabel?.numberOfLines = 0
      button.contentEdgeInsets = .init(top: 10, left: 8, bottom: 10, right: 8)
      placeActions.addArrangedSubview(button)
    }
    let touchHeight = rangeActions.heightAnchor.constraint(greaterThanOrEqualToConstant: 48)
    touchHeight.priority = .init(999); touchHeight.isActive = true
    let radiusHeight = radius.heightAnchor.constraint(greaterThanOrEqualToConstant: 48)
    radiusHeight.priority = .init(999); radiusHeight.isActive = true
    content.layoutMargins = .init(top: 0, left: 0, bottom: 8, right: 0)
    content.isLayoutMarginsRelativeArrangement = true
  }
  func render(point: GeoPoint?, picked: Bool, label: String, fields values: [(String, String)],
              technical extra: [(String, String)] = [], sample: InspectorText.MapSample? = nil, text: InspectorText) {
    self.text = text
    rangeLabel.text = text("map_reference_range"); range.accessibilityLabel = text("map_reference_range")
    range.onTintColor = .pvSwitchOn
    axes.forEach { $0.textColor = .pvSub }
    rangeActions.isHidden = !picked; coordinate.isHidden = point == nil
    empty.text = text("no_fix"); empty.isHidden = point != nil
    star.isHidden = point == nil; star.setTitle(text("star"), for: .normal); star.setImage(InspectorStyle.icon("star", size: 17), for: .normal); star.accessibilityIdentifier = "puntivia.starPoint"
    nearby.isHidden = point == nil; nearby.setTitle(text("map_search_nearby"), for: .normal)
    route.isHidden = point == nil || !picked; route.setTitle(text("map_point_route"), for: .normal)
    placeActions.isHidden = point == nil
    if let point {
      InspectorMapCaption.showCoordinates(in: caption, system: point.coordinateSystem.displayName, text: text)
      for (i, v) in [point.longitude, point.latitude].enumerated() {
        axes[i].text = text(i == 0 ? "longitude" : "latitude")
        numbers[i].font = InspectorStyle.monospaced(20, .medium)
        numbers[i].text = String(format: "%.6f°", v)
      }
      let axisWidth = axes.map { ($0.text! as NSString).size(withAttributes: [.font: $0.font!]).width }.max()! + 10
      axisWidths.forEach { $0.constant = axisWidth }
      coordinateLines.accessibilityIdentifier = "puntivia." + (picked ? "selection" : "sample")
      coordinateLines.accessibilityLabel = label
    }
    copy.accessibilityIdentifier = "puntivia." + (picked ? "copyPick" : "copy")
    copy.accessibilityLabel = text(picked ? "copy_pick" : "copy")
    address.accessibilityIdentifier = "puntivia." + (picked ? "pickedAddress" : "deviceAddress")
    let primary = Set(["region_area", "geometry_length"])
    essentials.render(values.filter { primary.contains($0.0) }, text: text)
    observations.render(sample?.observations ?? values.filter { !primary.contains($0.0) },
                        text: text, unavailable: sample?.unavailable ?? [])
    timing.render(sample, text: text)
    timingTitle.render(text("map_timing"), chinese: text.usesChineseLabels)
    timingTitle.isHidden = timing.isHidden
    technical.render(extra, text: text)
    technicalTitle.render(text("history_technical"), chinese: text.usesChineseLabels)
    technicalTitle.isHidden = technical.isHidden
    observationTitle.isHidden = observations.isHidden
  }
  func showGeometry(_ geometry: Bool) {
    content.layoutMargins.bottom = geometry ? 0 : 8
    if geometry { empty.isHidden = true; star.isHidden = false; nearby.isHidden = true; route.isHidden = true; placeActions.isHidden = false }
  }
  func showRange(_ shown: Bool, layerVisible: Bool) {
    rangeActions.isHidden = !shown
    rangeVisibility.isHidden = layerVisible
    rangeVisibility.text = text("range_visibility_note")
    range.accessibilityHint = layerVisible ? nil : text("range_visibility_note")
  }
  func placeStar(in objectActions: UIStackView?) {
    let target = objectActions ?? placeActions
    if star.superview !== target {
      (star.superview as? UIStackView)?.removeArrangedSubview(star); star.removeFromSuperview()
      target.insertArrangedSubview(star, at: objectActions == nil ? target.arrangedSubviews.count : 0)
    }
    placeActions.isHidden = placeActions.arrangedSubviews.allSatisfy(\.isHidden)
  }
  func arrange(picked: Bool, recorded: Bool, geometry: Bool) {
    observationTitle.render(text(recorded ? "map_record_details" : picked ? "map_reference_location" : "map_observations"),
                            chinese: text.usesChineseLabels)
    let key = recorded ? "record" : geometry ? "geometry" : picked ? "place" : "device"
    coordinateRule.isHidden = key != "device" || address.isHidden
    guard key != arrangement else { return }
    arrangement = key
    let order: [UIView]
    switch key {
    case "device": order = [address, coordinate, empty, essentials, observationTitle, observations,
                           timingTitle, timing, placeActions, rangeActions, technicalTitle, technical]
    case "record": order = [coordinate, observationTitle, observations, placeActions, address, essentials, empty, rangeActions, technicalTitle, technical]
    case "geometry": order = [essentials, address, placeActions, coordinate, empty, rangeActions, observationTitle, observations, technicalTitle, technical]
    default: order = [address, placeActions, coordinate, empty, essentials, rangeActions, observationTitle, observations, technicalTitle, technical]
    }
    content.arrangedSubviews.forEach { $0.removeFromSuperview() }
    order.forEach(content.addArrangedSubview)
    content.setCustomSpacing(20, after: coordinate)
    content.setCustomSpacing(6, after: observationTitle)
    content.setCustomSpacing(6, after: technicalTitle)
    if key == "device" {
      content.setCustomSpacing(8, after: address)
      content.setCustomSpacing(20, after: observations)
      content.setCustomSpacing(8, after: timingTitle)
      content.setCustomSpacing(18, after: timing)
    }
  }
  /// Prefer a complete control or fact at rest. A section heading stays with its first row.
  /// Measure in content coordinates so scrolling cannot change the height of the card.
  func readingHeight(limit: CGFloat, in details: UIStackView) -> CGFloat {
    guard !content.isHidden, content.bounds.height > limit,
          abs(content.bounds.width - details.bounds.width) < 1 else { return limit }
    var boundary: CGFloat = 0
    func include(_ item: UIView) {
      guard !item.isHidden, item.bounds.height > 0 else { return }
      let bottom = item.convert(item.bounds, to: details).maxY
      if bottom <= limit { boundary = max(boundary, bottom) }
    }
    for item in content.arrangedSubviews where !item.isHidden {
      if let facts = item as? InspectorMapFacts {
        for row in facts.arrangedSubviews { include(row) }
      } else if !(item is InspectorMapHeading) {
        include(item)
      }
    }
    // A heading plus its first reading can be taller than an action. Keep the
    // preceding group intact unless it would cost most of a short viewport.
    guard boundary > 0, boundary >= limit / 2 else { return limit }
    return boundary
  }

  func setAddress(_ addressLine: String?, status: String? = nil, region: String? = nil,
                  retry: Bool, summary: String, text: InspectorText) {
    let value = addressLine ?? status
    let compact = addressLine != nil && addressLine == summary
    address.isHidden = value == nil || compact
    addressLink.isHidden = !compact
    let title = text("map_address_details")
    if compact, var link = addressLink.configuration {
      let icon = InspectorMapCaption.addressIcon(retry: retry)
      if addressLink.titleLabel?.text != title || link.image !== icon {
        link.attributedTitle = AttributedString(InspectorMapCaption.title(title, chinese: text.usesChineseLabels))
        link.image = icon
        addressLink.configuration = link
        addressLink.accessibilityLabel = title
      }
      return
    }
    guard let value else { return }
    address.render(value, title: title, chinese: text.usesChineseLabels, retry: retry,
                   spoken: text.row("address", value), isStatus: addressLine == nil, region: region)
  }
}

/// Short labels belong to their values and stay smaller than the section headings below.
@MainActor enum InspectorMapCaption {
  static func title(_ string: String, chinese: Bool) -> NSAttributedString {
    NSAttributedString(string: string, attributes: [
      .font: InspectorStyle.text(12, .semibold), .foregroundColor: UIColor.pvEtch,
      .kern: chinese ? 0.96 : 0.3])
  }

  static func showCoordinates(in caption: UILabel, system: String, text: InspectorText) {
    let name = text("geo_axes"), separator = "\u{2002}—\u{2002}"
    guard caption.text != name + separator + system else { return }
    let line = NSMutableAttributedString(attributedString: title(name, chinese: text.usesChineseLabels))
    line.append(NSAttributedString(string: separator, attributes: [
      .font: InspectorStyle.text(12), .foregroundColor: UIColor.pvEtch]))
    line.append(NSAttributedString(string: system, attributes: [
      .font: InspectorStyle.monospaced(12, .medium), .foregroundColor: UIColor.pvSub]))
    caption.attributedText = line
    caption.accessibilityLabel = text.row("geo_axes", system)
  }

  private static let symbol = UIImage.SymbolConfiguration(pointSize: 12, weight: .medium)
  private static let arrow = UIImage(systemName: "arrow.right", withConfiguration: symbol)
  private static let refresh = UIImage(systemName: "arrow.clockwise", withConfiguration: symbol)
  static func addressIcon(retry: Bool) -> UIImage? { retry ? refresh : arrow }
}

@MainActor private final class InspectorMapHeading: UIStackView {
  private let label = UILabel()
  private var chinese: Bool?
  init(_ id: String) {
    super.init(frame: .zero)
    alignment = .center
    spacing = 12
    label.textColor = .pvInk
    label.numberOfLines = 0
    label.accessibilityTraits = .header
    label.accessibilityIdentifier = "puntivia." + id
    label.adjustsFontForContentSizeCategory = true
    let rule = UIView()
    rule.backgroundColor = .pvLine
    rule.heightAnchor.constraint(equalToConstant: 0.5).isActive = true
    addArrangedSubview(label)
    addArrangedSubview(rule)
  }
  @available(*, unavailable) required init(coder: NSCoder) { fatalError() }
  func render(_ title: String, chinese: Bool) {
    if chinese != self.chinese {
      label.font = InspectorStyle.display(19, chinese: chinese)
      self.chinese = chinese
    }
    label.text = title
  }
}

@MainActor private final class InspectorMapFacts: UIStackView {
  private let secondary: Bool
  private var rows: [(row: UIStackView, name: UILabel, value: UILabel, rule: UIView)] = []
  init(secondary: Bool = false) { self.secondary = secondary; super.init(frame: .zero); axis = .vertical }
  @available(*, unavailable) required init(coder: NSCoder) { fatalError() }
  func render(_ values: [(String, String)], text: InspectorText, unavailable: Set<String> = []) {
    isHidden = values.isEmpty
    while rows.count < values.count {
      let name = UILabel(), value = UILabel()
      name.font = InspectorStyle.text(13, .medium); name.textColor = .pvSub; name.numberOfLines = 0
      value.numberOfLines = 0; value.textAlignment = .right
      [name, value].forEach {
        $0.adjustsFontForContentSizeCategory = true; $0.lineBreakMode = .byWordWrapping
        $0.setContentCompressionResistancePriority(.required, for: .vertical)
      }
      let row = UIStackView(arrangedSubviews: [name, value]); row.spacing = 12; row.alignment = .center
      row.isLayoutMarginsRelativeArrangement = true
      row.directionalLayoutMargins = .init(top: 6, leading: 0, bottom: 6, trailing: 0)
      let height = row.heightAnchor.constraint(greaterThanOrEqualToConstant: 36)
      height.priority = .init(999); height.isActive = true
      let rule = UIView()
      rule.backgroundColor = .pvLine; rule.alpha = 0.75
      rule.translatesAutoresizingMaskIntoConstraints = false
      row.addSubview(rule)
      NSLayoutConstraint.activate([
        rule.leadingAnchor.constraint(equalTo: row.leadingAnchor),
        rule.trailingAnchor.constraint(equalTo: row.trailingAnchor),
        rule.bottomAnchor.constraint(equalTo: row.bottomAnchor),
        rule.heightAnchor.constraint(equalToConstant: 0.5),
      ])
      name.setContentHuggingPriority(.defaultHigh, for: .horizontal)
      name.widthAnchor.constraint(lessThanOrEqualTo: row.widthAnchor, multiplier: 0.52).isActive = true
      addArrangedSubview(row); rows.append((row, name, value, rule))
    }
    for (i, row) in rows.enumerated() {
      row.row.isHidden = i >= values.count
      guard i < values.count else { continue }
      let (key, reading) = values[i]
      let missing = unavailable.contains(key)
      row.name.text = text(key)
      row.value.text = reading
      row.value.font = secondary ? InspectorStyle.monospaced(12) : missing ? InspectorStyle.text(13) : InspectorStyle.text(14, .medium)
      row.value.textColor = secondary ? .pvSub : missing ? .pvMuted : .pvInk
      row.value.accessibilityIdentifier = "puntivia.mapFact." + key
      row.rule.isHidden = i == values.count - 1
    }
  }
}
