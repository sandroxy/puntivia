import UIKit

/// Shared action states keep the accent unchanged and feedback inside one explicit shape.
@MainActor final class InspectorActionButton: UIButton {
  /// Emphasis may change independently of the control's size, shape and hit area.
  var primary: Bool {
    didSet { if primary != oldValue { updateColors() } }
  }
  private let elevated: Bool, iconOnly: Bool, onFace: Bool, destructive: Bool
  init(primary: Bool = true, compact: Bool = false, elevated: Bool = true, iconOnly: Bool = false, onFace: Bool = false, destructive: Bool = false) {
    self.primary = primary
    self.onFace = onFace; self.destructive = destructive
    self.elevated = elevated; self.iconOnly = iconOnly
    super.init(frame: .zero)
    titleLabel?.font = InspectorStyle.text(15, .semibold)
    titleLabel?.adjustsFontForContentSizeCategory = true
    titleLabel?.numberOfLines = 0; titleLabel?.textAlignment = .center
    adjustsImageWhenDisabled = false
    contentEdgeInsets = .init(top: 12, left: 16, bottom: 12, right: 16)
    layer.cornerRadius = iconOnly ? 22 : 10; layer.cornerCurve = .continuous; clipsToBounds = false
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
          ? CGAffineTransform(scaleX: 0.965, y: 0.965) : .identity
        self.updateColors()
      }
      UIView.animate(withDuration: UIAccessibility.isReduceMotionEnabled ? 0 : 0.10,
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
    let foreground: UIColor = primary ? accent.pvForeground : destructive ? .pvDestructive : .pvInk
    setTitleColor(foreground, for: .normal); setTitleColor(foreground, for: .highlighted)
    setTitleColor(.pvDisabledInk, for: .disabled)
    imageView?.tintColor = isEnabled ? foreground : .pvDisabledInk
    let base: UIColor = primary ? accent : destructive ? .pvDestructiveFill : onFace ? .pvOnFaceFill : .pvSecondaryFill
    if !isEnabled { backgroundColor = iconOnly ? .clear : .pvDisabledFill }
    else if iconOnly { backgroundColor = isHighlighted ? .pvPressedFill : .clear }
    else if isHighlighted && !primary && !destructive { backgroundColor = .pvPressedFill }
    else { backgroundColor = base }
    InspectorStyle.elevation(self, active: isEnabled && elevated && primary, pressed: isHighlighted)
    layer.borderWidth = isEnabled && isFocused ? 2 : 0
    layer.borderColor = accent.cgColor
  }
}
