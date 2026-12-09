import UIKit

/// Shared action states keep the accent unchanged and feedback inside one explicit shape.
@MainActor final class InspectorActionButton: UIButton {
  private let primary: Bool
  private let elevated: Bool, iconOnly: Bool
  init(primary: Bool = true, compact: Bool = false, elevated: Bool = true, iconOnly: Bool = false) {
    self.primary = primary
    self.elevated = elevated; self.iconOnly = iconOnly
    super.init(frame: .zero)
    titleLabel?.font = InspectorStyle.text(15, .semibold)
    titleLabel?.adjustsFontForContentSizeCategory = true
    titleLabel?.numberOfLines = 0; titleLabel?.textAlignment = .center
    adjustsImageWhenDisabled = false
    contentEdgeInsets = .init(top: 12, left: 16, bottom: 12, right: 16)
    layer.cornerRadius = 10; layer.cornerCurve = .continuous; clipsToBounds = false
    let minimumHeight = heightAnchor.constraint(greaterThanOrEqualToConstant: compact ? 44 : 48)
    minimumHeight.priority = .init(999); minimumHeight.isActive = true
    updateColors()
  }
  @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

  override var isHighlighted: Bool {
    didSet {
      guard isHighlighted != oldValue else { return }
      let changes = {
        self.transform = self.isHighlighted && self.isEnabled && !UIAccessibility.isReduceMotionEnabled
          ? CGAffineTransform(scaleX: 0.98, y: 0.98) : .identity
        self.updateColors()
      }
      UIView.animate(withDuration: UIAccessibility.isReduceMotionEnabled ? 0 : 0.14,
                     delay: 0, options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseOut], animations: changes)
    }
  }
  override var isEnabled: Bool {
    didSet { if !isEnabled { transform = .identity }; updateColors() }
  }
  override func tintColorDidChange() { super.tintColorDidChange(); updateColors() }
  override func traitCollectionDidChange(_ previous: UITraitCollection?) {
    super.traitCollectionDidChange(previous); updateColors()
  }
  override func layoutSubviews() {
    super.layoutSubviews()
    layer.shadowPath = UIBezierPath(roundedRect: bounds, cornerRadius: layer.cornerRadius).cgPath
  }
  private func updateColors() {
    let accent = (tintColor ?? .pvAccent).resolvedColor(with: traitCollection)
    let foreground = primary ? accent.pvForeground : accent
    setTitleColor(foreground, for: .normal); setTitleColor(foreground, for: .highlighted)
    setTitleColor(.pvDisabledInk, for: .disabled)
    imageView?.tintColor = isEnabled ? foreground : .pvDisabledInk
    backgroundColor = iconOnly ? (isHighlighted && isEnabled ? .pvWash : .clear) : !isEnabled ? .pvDisabledFill : primary ? accent : .pvButtonSurface
    InspectorStyle.elevation(self, active: isEnabled && elevated, pressed: isHighlighted)
    layer.borderWidth = primary || iconOnly ? 0 : 0.5
    layer.borderColor = (isEnabled ? UIColor.pvLine : .pvDisabledLine).withAlphaComponent(0.65).resolvedColor(with: traitCollection).cgColor
  }
}
