import UIKit

/// The summary stays reachable while the detail scroll view owns its own pan gesture.
@MainActor final class InspectorMapSheet: UIView {
  let header = InspectorMapHeader(), details = UIStackView(), scroll = UIScrollView()
  let routeJourney = UIStackView()
  let mode = UILabel(), hint = UILabel(), title = UILabel(), subtitle = UILabel(),
    readout = UILabel()
  let metric = UIStackView(), unit = UILabel()
  private let values = UIStackView(), divider = UIView()
  let modeImage = UIImageView(), disclosureImage = UIImageView(), dot = UIView()
  let primary = UIButton(type: .system)
  let retry = InspectorActionButton(primary: false, compact: true, elevated: false, iconOnly: true)
  var onDetent: (() -> Void)?
  private(set) var expanded = false
  private var viewport: NSLayoutConstraint!
  private var summaryBottom: NSLayoutConstraint!
  private var maximum: CGFloat = 210
  private let detailTop: CGFloat = 12
  private var measuredWidth: CGFloat = -1
  private var startHeight: CGFloat = 0
  private var dragging = false
  private var animator: UIViewPropertyAnimator?
  var finalExtra: CGFloat {
    guard expanded else { return 0 }
    let width = scroll.bounds.width - 16
    guard width > 0 else { return maximum }
    let natural = details.systemLayoutSizeFitting(CGSize(width: width, height: 0),
      withHorizontalFittingPriority: .required, verticalFittingPriority: .fittingSizeLevel).height + 16
    let scale = max(1, traitCollection.displayScale)
    return min(maximum, max(1, ceil(natural * scale) / scale))
  }
  var settledTop: CGFloat { frame.minY + scroll.bounds.height - finalExtra }

  /// Both readings and drawing controls live directly on the map, below any modal sheet.
  static func installSurface(on panel: UIView) {
    panel.backgroundColor = .pvFace
    let face = InspectorOpticalSurface(.face, radius: 23)
    face.autoresizingMask = [.flexibleWidth, .flexibleHeight]
    face.frame = panel.bounds
    panel.insertSubview(face, at: 0)
    panel.layer.cornerRadius = face.layer.cornerRadius
    panel.layer.cornerCurve = .continuous
    panel.layer.borderWidth = 1
    panel.layer.shadowRadius = 5
    panel.layer.shadowOpacity = 0.12
    panel.layer.shadowOffset = CGSize(width: 0, height: 2)
    panel.layer.borderColor = UIColor.pvLine.resolvedColor(with: panel.traitCollection).cgColor
  }

  init() {
    super.init(frame: .zero)
    Self.installSurface(on: self)
    let detailViewport = UIView()
    scroll.translatesAutoresizingMaskIntoConstraints = false
    detailViewport.addSubview(scroll)
    routeJourney.axis = .vertical; routeJourney.isHidden = true
    let container = UIStackView(arrangedSubviews: [header, routeJourney, primary, detailViewport])
    container.axis = .vertical
    container.translatesAutoresizingMaskIntoConstraints = false
    addSubview(container)
    header.accessibilityIdentifier = "puntivia.details"
    header.isAccessibilityElement = true
    header.accessibilityTraits = .button
    header.addTarget(self, action: #selector(toggle), for: .touchUpInside)
    header.addGestureRecognizer(UIPanGestureRecognizer(target: self, action: #selector(pan(_:))))
    let grip = UIView()
    grip.backgroundColor = .pvLine
    grip.layer.cornerRadius = 1.5
    modeImage.tintColor = .pvMuted
    disclosureImage.tintColor = .pvMuted
    let meta = UIStackView(arrangedSubviews: [modeImage, mode, UIView(), hint, disclosureImage])
    meta.spacing = 5
    meta.alignment = .center
    modeImage.widthAnchor.constraint(equalToConstant: 14).isActive = true
    disclosureImage.widthAnchor.constraint(equalToConstant: 12).isActive = true
    modeImage.contentMode = .scaleAspectFit
    disclosureImage.contentMode = .scaleAspectFit
    mode.font = InspectorStyle.text(11, .semibold)
    hint.font = mode.font
    mode.textColor = .pvMuted
    hint.textColor = .pvMuted
    let freshness = UIStackView(arrangedSubviews: [dot, subtitle])
    freshness.alignment = .center
    freshness.spacing = 6
    dot.widthAnchor.constraint(equalToConstant: 6).isActive = true
    dot.heightAnchor.constraint(equalToConstant: 6).isActive = true
    dot.layer.cornerRadius = 3
    retry.setImage(UIImage(systemName: "arrow.clockwise", withConfiguration: UIImage.SymbolConfiguration(pointSize: 18)), for: .normal)
    retry.contentEdgeInsets = .zero; retry.isHidden = true
    retry.accessibilityIdentifier = "puntivia.retryLocation"
    NSLayoutConstraint.activate([retry.widthAnchor.constraint(equalToConstant: 44), retry.heightAnchor.constraint(equalToConstant: 44)])
    let status = UIStackView(arrangedSubviews: [title, retry]); status.alignment = .center
    let words = UIStackView(arrangedSubviews: [status, freshness])
    words.axis = .vertical
    words.spacing = 7
    title.font = InspectorStyle.text(18, .semibold)
    title.textColor = .pvInk
    title.numberOfLines = 2
    title.lineBreakMode = .byWordWrapping
    title.setContentCompressionResistancePriority(.required, for: .vertical)
    subtitle.font = InspectorStyle.text(12)
    subtitle.textColor = .pvMuted
    subtitle.numberOfLines = 0
    subtitle.lineBreakMode = .byWordWrapping
    subtitle.setContentCompressionResistancePriority(.required, for: .vertical)
    readout.font = InspectorStyle.numericSerif(30)
    readout.textColor = .pvInk
    readout.adjustsFontSizeToFitWidth = true
    readout.minimumScaleFactor = 0.7
    metric.axis = .vertical
    metric.alignment = .trailing
    metric.addArrangedSubview(readout)
    unit.textColor = .pvMuted
    unit.font = InspectorStyle.text(10.5)
    unit.numberOfLines = 0
    metric.addArrangedSubview(unit)
    values.addArrangedSubview(words)
    values.addArrangedSubview(metric)
    adaptSummary()
    values.spacing = 10
    readout.setContentHuggingPriority(.required, for: .horizontal)
    for sub in [grip, meta, values] {
      sub.translatesAutoresizingMaskIntoConstraints = false
      sub.isUserInteractionEnabled = sub === values
      header.addSubview(sub)
    }
    details.axis = .vertical
    details.spacing = 10
    details.translatesAutoresizingMaskIntoConstraints = false
    scroll.contentInsetAdjustmentBehavior = .never
    scroll.accessibilityIdentifier = "puntivia.mapReadings"
    scroll.addSubview(details)
    divider.backgroundColor = .pvLine
    divider.isHidden = true
    divider.accessibilityIdentifier = "puntivia.mapDivider"
    divider.translatesAutoresizingMaskIntoConstraints = false
    addSubview(divider)
    viewport = scroll.heightAnchor.constraint(equalToConstant: 0)
    summaryBottom = values.bottomAnchor.constraint(equalTo: header.bottomAnchor, constant: -2)
    NSLayoutConstraint.activate([
      container.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 19),
      container.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -19),
      container.topAnchor.constraint(equalTo: topAnchor, constant: 6),
      container.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -14),
      header.heightAnchor.constraint(greaterThanOrEqualToConstant: 86),
      grip.topAnchor.constraint(equalTo: header.topAnchor),
      grip.centerXAnchor.constraint(equalTo: header.centerXAnchor),
      grip.widthAnchor.constraint(equalToConstant: 28),
      grip.heightAnchor.constraint(equalToConstant: 3),
      meta.topAnchor.constraint(equalTo: grip.bottomAnchor, constant: 9),
      meta.leadingAnchor.constraint(equalTo: header.leadingAnchor),
      meta.trailingAnchor.constraint(equalTo: header.trailingAnchor),
      values.topAnchor.constraint(equalTo: meta.bottomAnchor, constant: 8),
      values.leadingAnchor.constraint(equalTo: header.leadingAnchor),
      values.trailingAnchor.constraint(equalTo: header.trailingAnchor),
      summaryBottom, viewport,
      divider.topAnchor.constraint(equalTo: scroll.topAnchor),
      scroll.leadingAnchor.constraint(equalTo: detailViewport.leadingAnchor, constant: -8),
      scroll.trailingAnchor.constraint(equalTo: detailViewport.trailingAnchor, constant: 8),
      scroll.topAnchor.constraint(equalTo: detailViewport.topAnchor),
      scroll.bottomAnchor.constraint(equalTo: detailViewport.bottomAnchor),
      divider.leadingAnchor.constraint(equalTo: detailViewport.leadingAnchor),
      divider.trailingAnchor.constraint(equalTo: detailViewport.trailingAnchor),
      divider.heightAnchor.constraint(equalToConstant: 0.5),
      details.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor, constant: 8),
      details.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor, constant: -8),
      details.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor, constant: detailTop),
      details.bottomAnchor.constraint(
        equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -4),
      details.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor, constant: -16),
    ])
    scroll.showsVerticalScrollIndicator = true
    scroll.accessibilityElementsHidden = true
    [title, mode, hint, subtitle, readout].forEach { $0.adjustsFontForContentSizeCategory = true }
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  override func traitCollectionDidChange(_ previous: UITraitCollection?) {
    super.traitCollectionDidChange(previous)
    layer.borderColor = UIColor.pvLine.resolvedColor(with: traitCollection).cgColor
    if previous?.preferredContentSizeCategory != traitCollection.preferredContentSizeCategory {
      adaptSummary()
      contentChanged()
    }
  }
  private func adaptSummary() {
    let large = traitCollection.preferredContentSizeCategory.isAccessibilityCategory
    values.axis = large ? .vertical : .horizontal
    values.alignment = large ? .fill : .center
    metric.axis = large ? .horizontal : .vertical
    metric.alignment = large ? .firstBaseline : .trailing
    metric.spacing = large ? 6 : 0
  }
  func resize(available: CGFloat, readings: InspectorMapReadings) {
    // Measure the summary independently of the changing detail viewport to avoid layout feedback.
    let summary = max(86, header.bounds.height) + 20 + (primary.isHidden ? 0 : primary.bounds.height) + (routeJourney.isHidden ? 0 : routeJourney.bounds.height)
    let compact = (superview?.bounds.width ?? 0) > (superview?.bounds.height ?? 0)
    let budget = available - 112 - 52 - (compact ? 12 : 70) - summary
    let scale = max(1, traitCollection.displayScale)
    let limit = floor(min(max(32, budget), min(280, max(50, available * 0.36))) * scale) / scale
    let next = readings.readingHeight(limit: limit - detailTop, in: details) + detailTop
    guard next != maximum || measuredWidth != scroll.bounds.width else { return }
    maximum = next
    contentChanged()
  }
  func setDetailSpacing(route: Bool) {
    summaryBottom.constant = !route && (expanded || !primary.isHidden) ? -12 : -2
  }
  func contentChanged() {
    measuredWidth = scroll.bounds.width
    guard expanded, !dragging else { return }
    let height = finalExtra
    if abs(viewport.constant - height) >= 0.5 / max(1, traitCollection.displayScale) { viewport.constant = height }
  }
  func allowsDetails(_ allowed: Bool) {
    header.isUserInteractionEnabled = allowed
    header.accessibilityTraits = allowed ? .button : .staticText
    hint.isHidden = !allowed
    disclosureImage.isHidden = !allowed
    if !allowed && expanded { settle(false) }
  }
  func collapse() { if expanded { settle(false, animated: false) } }
  @objc private func toggle() { settle(!expanded) }
  private func settle(_ next: Bool, animated: Bool = true) {
    animator?.stopAnimation(true)
    animator = nil
    expanded = next
    divider.isHidden = !next
    scroll.accessibilityElementsHidden = !next
    onDetent?()
    viewport.constant = finalExtra
    if !animated || UIAccessibility.isReduceMotionEnabled {
      superview?.layoutIfNeeded()
      return
    }
    let motion = UIViewPropertyAnimator(
      duration: 0.24, controlPoint1: CGPoint(x: 0.2, y: 0.8), controlPoint2: CGPoint(x: 0.25, y: 1)
    ) { self.superview?.layoutIfNeeded() }
    if next {
      motion.addCompletion { [weak self] _ in self?.scroll.flashScrollIndicators() }
    }
    animator = motion
    motion.startAnimation()
  }
  @objc private func pan(_ gesture: UIPanGestureRecognizer) {
    switch gesture.state {
    case .began:
      dragging = true
      let height = scroll.layer.presentation()?.bounds.height ?? scroll.bounds.height
      animator?.stopAnimation(true)
      startHeight = height
    case .changed:
      viewport.constant = min(maximum, max(0, startHeight - gesture.translation(in: superview).y))
      superview?.layoutIfNeeded()
    case .ended, .cancelled:
      dragging = false
      let dy = gesture.translation(in: superview).y
      let speed = gesture.velocity(in: superview).y
      let next =
        gesture.state != .cancelled && (abs(dy) > 44 || abs(speed) > 450) ? dy < 0 : expanded
      settle(next)
    default: break
    }
  }
}

/// Labels and stacks defer to the header action; the inline retry keeps its own touch target.
@MainActor final class InspectorMapHeader: UIControl {
  override func hitTest(_ point: CGPoint, with event: UIEvent?) -> UIView? {
    guard let hit = super.hitTest(point, with: event) else { return nil }
    return hit is UIButton ? hit : self
  }
}
