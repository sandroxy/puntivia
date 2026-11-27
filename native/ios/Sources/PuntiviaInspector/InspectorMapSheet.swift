import UIKit

/// The summary stays reachable while the detail scroll view owns its own pan gesture.
@MainActor final class InspectorMapSheet: UIView {
  let header = UIControl(), details = UIStackView(), scroll = UIScrollView()
  let mode = UILabel(), hint = UILabel(), title = UILabel(), subtitle = UILabel(),
    readout = UILabel()
  let metric = UIStackView(), unit = UILabel()
  let modeImage = UIImageView(), disclosureImage = UIImageView(), dot = UIView()
  let primary = UIButton(type: .system)
  var onDetent: (() -> Void)?
  private(set) var expanded = false
  private var viewport: NSLayoutConstraint!
  private var maximum: CGFloat = 210
  private var startHeight: CGFloat = 0
  private var animator: UIViewPropertyAnimator?
  var finalExtra: CGFloat { expanded ? maximum : 0 }
  var settledTop: CGFloat { frame.minY + scroll.bounds.height - finalExtra }

  init() {
    super.init(frame: .zero)
    backgroundColor = .pvPane
    layer.cornerRadius = 23
    layer.cornerCurve = .continuous
    layer.borderWidth = 1
    layer.shadowRadius = 5
    layer.shadowOpacity = 0.12
    layer.shadowOffset = CGSize(width: 0, height: 2)
    layer.borderColor = UIColor.pvLine.resolvedColor(with: traitCollection).cgColor
    let container = UIStackView(arrangedSubviews: [header, primary, scroll])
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
    let words = UIStackView(arrangedSubviews: [title, freshness])
    words.axis = .vertical
    words.spacing = 7
    title.font = InspectorStyle.text(24, .semibold)
    title.textColor = .pvInk
    title.numberOfLines = 2
    subtitle.font = InspectorStyle.text(12)
    subtitle.textColor = .pvMuted
    subtitle.numberOfLines = 2
    readout.font = InspectorStyle.serif(49)
    readout.textColor = .pvInk
    readout.adjustsFontSizeToFitWidth = true
    readout.minimumScaleFactor = 0.7
    metric.axis = .vertical
    metric.alignment = .trailing
    metric.addArrangedSubview(readout)
    unit.textColor = .pvMuted
    unit.font = InspectorStyle.text(10.5)
    metric.addArrangedSubview(unit)
    let values = UIStackView(arrangedSubviews: [words, metric])
    values.alignment = .bottom
    values.spacing = 10
    readout.setContentHuggingPriority(.required, for: .horizontal)
    for sub in [grip, meta, values] {
      sub.translatesAutoresizingMaskIntoConstraints = false
      sub.isUserInteractionEnabled = false
      header.addSubview(sub)
    }
    details.axis = .vertical
    details.spacing = 0
    details.translatesAutoresizingMaskIntoConstraints = false
    scroll.contentInsetAdjustmentBehavior = .never
    scroll.addSubview(details)
    viewport = scroll.heightAnchor.constraint(equalToConstant: 0)
    NSLayoutConstraint.activate([
      container.leadingAnchor.constraint(equalTo: leadingAnchor, constant: 19),
      container.trailingAnchor.constraint(equalTo: trailingAnchor, constant: -19),
      container.topAnchor.constraint(equalTo: topAnchor, constant: 6),
      container.bottomAnchor.constraint(equalTo: bottomAnchor, constant: -14),
      header.heightAnchor.constraint(greaterThanOrEqualToConstant: 106),
      grip.topAnchor.constraint(equalTo: header.topAnchor),
      grip.centerXAnchor.constraint(equalTo: header.centerXAnchor),
      grip.widthAnchor.constraint(equalToConstant: 28),
      grip.heightAnchor.constraint(equalToConstant: 3),
      meta.topAnchor.constraint(equalTo: grip.bottomAnchor, constant: 9),
      meta.leadingAnchor.constraint(equalTo: header.leadingAnchor),
      meta.trailingAnchor.constraint(equalTo: header.trailingAnchor),
      values.topAnchor.constraint(greaterThanOrEqualTo: meta.bottomAnchor, constant: 8),
      values.leadingAnchor.constraint(equalTo: header.leadingAnchor),
      values.trailingAnchor.constraint(equalTo: header.trailingAnchor),
      values.bottomAnchor.constraint(equalTo: header.bottomAnchor, constant: -2), viewport,
      details.leadingAnchor.constraint(equalTo: scroll.contentLayoutGuide.leadingAnchor),
      details.trailingAnchor.constraint(equalTo: scroll.contentLayoutGuide.trailingAnchor),
      details.topAnchor.constraint(equalTo: scroll.contentLayoutGuide.topAnchor, constant: 4),
      details.bottomAnchor.constraint(
        equalTo: scroll.contentLayoutGuide.bottomAnchor, constant: -4),
      details.widthAnchor.constraint(equalTo: scroll.frameLayoutGuide.widthAnchor),
    ])
    let fill = details.heightAnchor.constraint(
      greaterThanOrEqualTo: scroll.frameLayoutGuide.heightAnchor, constant: -8)
    fill.priority = .defaultHigh
    fill.isActive = true
    scroll.showsVerticalScrollIndicator = false
    scroll.accessibilityElementsHidden = true
    [title, mode, hint, subtitle, readout].forEach { $0.adjustsFontForContentSizeCategory = true }
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
  override func traitCollectionDidChange(_ previous: UITraitCollection?) {
    super.traitCollectionDidChange(previous)
    layer.borderColor = UIColor.pvLine.resolvedColor(with: traitCollection).cgColor
  }
  func resize(available: CGFloat) {
    let newMax = min(210, max(50, available * 0.27))
    guard maximum != newMax else { return }
    maximum = newMax
    if expanded { viewport.constant = maximum }
  }
  func allowsDetails(_ allowed: Bool) {
    header.isUserInteractionEnabled = allowed
    header.accessibilityTraits = allowed ? .button : .staticText
    hint.isHidden = !allowed
    disclosureImage.isHidden = !allowed
    if !allowed && expanded { settle(false) }
  }
  @objc private func toggle() { settle(!expanded) }
  private func settle(_ next: Bool) {
    expanded = next
    scroll.accessibilityElementsHidden = !next
    onDetent?()
    viewport.constant = finalExtra
    if UIAccessibility.isReduceMotionEnabled {
      superview?.layoutIfNeeded()
      return
    }
    let motion = UIViewPropertyAnimator(
      duration: 0.24, controlPoint1: CGPoint(x: 0.2, y: 0.8), controlPoint2: CGPoint(x: 0.25, y: 1)
    ) { self.superview?.layoutIfNeeded() }
    animator = motion
    motion.startAnimation()
  }
  @objc private func pan(_ gesture: UIPanGestureRecognizer) {
    switch gesture.state {
    case .began:
      let height = scroll.layer.presentation()?.bounds.height ?? scroll.bounds.height
      animator?.stopAnimation(true)
      startHeight = height
    case .changed:
      viewport.constant = min(maximum, max(0, startHeight - gesture.translation(in: superview).y))
      superview?.layoutIfNeeded()
    case .ended, .cancelled:
      let dy = gesture.translation(in: superview).y
      let speed = gesture.velocity(in: superview).y
      let next =
        gesture.state != .cancelled && (abs(dy) > 44 || abs(speed) > 450) ? dy < 0 : expanded
      settle(next)
    default: break
    }
  }
}
