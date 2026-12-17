import CoreText
import UIKit

extension UIColor {
  static func themed(_ day: Int, _ night: Int) -> UIColor {
    UIColor { traits in
      let rgb = traits.userInterfaceStyle == .dark ? night : day
      return UIColor(
        red: CGFloat((rgb >> 16) & 255) / 255, green: CGFloat((rgb >> 8) & 255) / 255,
        blue: CGFloat(rgb & 255) / 255, alpha: 1)
    }
  }
  static let pvEnvironmentTop = themed(0xF6F3E7, 0x142225)
  static let pvEnvironmentBottom = themed(0xD7E4E6, 0x0C171B)
  static let pvFaceStart = themed(0xE6F0E6, 0x2B4039)
  static let pvFaceEnd = themed(0xD2DFD3, 0x2D3D33)
  static let pvFace = themed(0xD3E3DA, 0x233A34)
  static let pvAmbient = themed(0xFFF9DD, 0xB6B79F)
  static let pvEtch = themed(0x795735, 0xD6B58E)
  static let pvGlassInk = themed(0x223D3A, 0xD1D9D4)
  static let pvGlassSolid = themed(0xEDF2EE, 0x233337)
  static let pvGlassSolidSelected = themed(0xD5E3DE, 0x394A48)
  static let pvSwitchOn = themed(0x386052, 0xB4C8B9)
  static let pvOnSwitch = themed(0xF5F6EF, 0x24352D)
  static let pvAccent = themed(0x65452C, 0xE0C599)
  static let pvButtonSurface = themed(0xF5F6F0, 0x1C2B30)
  static let pvDestructive = themed(0x9A302B, 0xEF9F99)
  static let pvSub = themed(0x405956, 0xB7C4BD)
  static let pvPane = themed(0xF5F6F0, 0x1C2B30)
  static let pvWash = themed(0xDCE6E2, 0x27383D)
  static let pvSuccess = themed(0x2D643E, 0xB6D2A3)
  static let pvBad = themed(0x9A302B, 0xEF9F99)
  static let pvCanvas = themed(0xE6EBE6, 0x111E22)
  static let pvSurface = themed(0xF5F6F0, 0x1C2B30)
  static let pvInk = themed(0x182E32, 0xEEEDE3)
  static let pvMuted = themed(0x4A605F, 0xA8B9B4)
  static let pvControlLine = themed(0x627773, 0x8FA6A2)
  static let pvWarning = themed(0x78531C, 0xE4BF75)
  static let pvInfo = themed(0x245C6F, 0xA3CEDC)
  static let pvLine = themed(0xB8C8C4, 0x39494A)
  static let pvSecondaryFill = themed(0xCEDDD8, 0x34474C)
  static let pvOnFaceFill = themed(0xF7F8EF, 0x40595A)
  static let pvPressedFill = themed(0xACC6BF, 0x526C6E)
  static let pvDestructiveFill = themed(0xF4DFDB, 0x452E30)
  static let pvDisabledFill = themed(0xE4E7E4, 0x222E31)
  static let pvDisabledInk = themed(0x7B8884, 0x72807D)
}

@MainActor enum InspectorStyle {
  static let maximumTextScale: CGFloat = 1.3
  // Native alerts accept discrete categories. Keep every semantic text style below the same ceiling.
  static let nativeTextSizeLimit: UIContentSizeCategory = {
    let styles: [UIFont.TextStyle] = [.largeTitle, .title1, .title2, .title3, .headline, .body,
                                     .callout, .subheadline, .footnote, .caption1, .caption2]
    let normal = UITraitCollection(preferredContentSizeCategory: .large)
    return [UIContentSizeCategory.extraExtraExtraLarge, .extraExtraLarge, .extraLarge].first { category in
      let traits = UITraitCollection(preferredContentSizeCategory: category)
      return styles.allSatisfy { style in
        UIFont.preferredFont(forTextStyle: style, compatibleWith: traits).pointSize <=
          UIFont.preferredFont(forTextStyle: style, compatibleWith: normal).pointSize * maximumTextScale
      }
    } ?? .large
  }()
  private static let fonts: Void = {
    for name in ["InstrumentSerif-Regular", "InstrumentSerif-Italic", "PuntiviaDisplaySC-Regular"] {
      if let url = Bundle.module.url(forResource: name, withExtension: "ttf") {
        CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
      }
    }
  }()
  /// The subset is reserved for curated, fixed Chinese titles. User text always uses the system font.
  static func display(_ size: CGFloat, chinese: Bool) -> UIFont {
    _ = fonts
    if chinese, let font = UIFont(name: "PuntiviaDisplaySC-Regular", size: size) {
      return scaled(font, style: .title2)
    }
    return serif(size)
  }
  static func serif(_ size: CGFloat, italic: Bool = false) -> UIFont {
    _ = fonts
    let name = italic ? "InstrumentSerif-Italic" : "InstrumentSerif-Regular"
    let font = UIFont(name: name, size: size) ?? .systemFont(ofSize: size)
    return scaled(font, style: .title2)
  }
  static func numericSerif(_ size: CGFloat) -> UIFont {
    // Instrument Serif has proportional figures only; use the system serif for changing measurements.
    let base = UIFont.monospacedDigitSystemFont(ofSize: size, weight: .regular)
    let descriptor = base.fontDescriptor.withDesign(.serif) ?? base.fontDescriptor
    return scaled(UIFont(descriptor: descriptor, size: size), style: .title2)
  }
  static func monospaced(_ size: CGFloat, _ weight: UIFont.Weight = .regular) -> UIFont {
    scaled(.monospacedSystemFont(ofSize: size, weight: weight))
  }
  private static func scaled(_ font: UIFont, style: UIFont.TextStyle = .body) -> UIFont {
    let traits = UITraitCollection(preferredContentSizeCategory: UIApplication.shared.preferredContentSizeCategory)
    return UIFontMetrics(forTextStyle: style).scaledFont(for: font, maximumPointSize: font.pointSize * maximumTextScale,
                                                       compatibleWith: traits)
  }
  static func art(_ name: String) -> UIImage? {
    UIImage(named: "pv_art_" + name, in: .module, compatibleWith: nil)
  }
  static func icon(_ name: String, size: CGFloat) -> UIImage? {
    if ["star", "star.fill", "trash"].contains(name) { return UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .medium)) }
    if name == "edit" {
      return UIGraphicsImageRenderer(size: CGSize(width: size, height: size)).image { context in
        context.cgContext.scaleBy(x: size / 24, y: size / 24)
        let path = UIBezierPath()
        path.move(to: CGPoint(x: 4, y: 16)); path.addLine(to: CGPoint(x: 4, y: 20)); path.addLine(to: CGPoint(x: 8, y: 20))
        path.addLine(to: CGPoint(x: 18, y: 10)); path.addLine(to: CGPoint(x: 14, y: 6)); path.close()
        path.move(to: CGPoint(x: 15.5, y: 4.5)); path.addLine(to: CGPoint(x: 17, y: 3)); path.addLine(to: CGPoint(x: 21, y: 7))
        path.addLine(to: CGPoint(x: 19.5, y: 8.5)); path.close(); UIColor.black.setFill(); path.fill()
      }.withRenderingMode(.alwaysTemplate)
    }
    if name == "refresh" { return UIImage(systemName: "arrow.clockwise", withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .medium)) }
    if name == "undo" { return UIImage(systemName: "arrow.uturn.backward", withConfiguration: UIImage.SymbolConfiguration(pointSize: size, weight: .medium)) }
    guard let source = UIImage(named: "pv_" + name, in: .module, compatibleWith: nil) else {
      return nil
    }
    let rect = CGRect(origin: .zero, size: CGSize(width: size, height: size))
    return UIGraphicsImageRenderer(size: rect.size).image { _ in source.draw(in: rect) }
      .withRenderingMode(.alwaysTemplate)
  }
  static func text(_ size: CGFloat, _ weight: UIFont.Weight = .regular) -> UIFont {
    scaled(.monospacedDigitSystemFont(ofSize: size, weight: weight))
  }
  static func brand(size: CGFloat = 29) -> UIStackView {
    let image = UIImageView(image: art("brand")?.withRenderingMode(.alwaysTemplate))
    image.contentMode = .scaleAspectFit
    image.widthAnchor.constraint(equalToConstant: size == 29 ? 25 : 22).isActive = true
    let name = UILabel()
    name.font = serif(size, italic: true)
    name.textColor = .pvInk
    name.attributedText = NSAttributedString(string: "Puntivia", attributes: [.kern: -1.05])
    let row = UIStackView(arrangedSubviews: [image, name])
    row.spacing = 7
    row.alignment = .center
    return row
  }
  static func capsule(_ button: UIButton, title: String? = nil, symbol: String, primary: Bool = false, loading: Bool? = nil, glass: Bool = false) {
    var config = button.configuration ?? UIButton.Configuration.plain()
    config.cornerStyle = .capsule
    config.image = icon(symbol, size: title == nil ? 23 : 18)
    config.titleTextAttributesTransformer = .init { input in
      var value = input
      value.font = text(13, .semibold)
      return value
    }
    config.imagePadding = 6
    config.title = title
    config.showsActivityIndicator = loading ?? false
    config.contentInsets = .init(
      top: 0, leading: title == nil ? 0 : 12, bottom: 0, trailing: title == nil ? 0 : 12)
    button.configuration = config
    if let loading { button.isEnabled = !loading }
    action(button, primary: primary, radius: 24, fontSize: 13, glass: glass)
  }

  static func elevation(_ button: UIButton, active: Bool, pressed: Bool) {
    button.layer.shadowColor = UIColor.black.cgColor
    button.layer.shadowOpacity = active ? 0.16 : 0
    button.layer.shadowRadius = pressed ? 1 : 4
    button.layer.shadowOffset = CGSize(width: 0, height: pressed ? 1 : 2)
  }

  static func action(_ button: UIButton, primary: Bool = false, radius: CGFloat = 10, fontSize: CGFloat = 14, elevated: Bool = true, glass: Bool = false, onFace: Bool = false) {
    button.clipsToBounds = false; button.layer.cornerRadius = radius; button.layer.cornerCurve = .continuous
    button.configurationUpdateHandler = { control in
      let accent = control.tintColor ?? .pvAccent
      let inactive = !control.isEnabled && control.configuration?.showsActivityIndicator != true
      if !control.isEnabled { control.transform = .identity }
      if !glass { elevation(control, active: !inactive, pressed: control.isHighlighted) }
      if glass || !elevated || !primary { control.layer.shadowOpacity = 0 }
      let idle: UIColor = onFace ? .pvOnFaceFill : .pvSecondaryFill
      let secondary: UIColor = control.isHighlighted ? .pvPressedFill : idle
      let fill: UIColor = inactive ? .pvDisabledFill : primary ? accent : glass ? .clear : secondary
      let ink: UIColor = inactive ? .pvDisabledInk : primary ? accent.pvForeground : .pvInk
      var config = control.configuration ?? .plain()
      config.baseBackgroundColor = fill; config.baseForegroundColor = ink
      config.background = .clear()
      config.background.backgroundColor = fill
      config.background.backgroundColorTransformer = .init { _ in fill }
      config.background.cornerRadius = radius; config.cornerStyle = .fixed
      config.background.strokeWidth = control.isFocused && !inactive ? 2 : 0
      config.background.strokeColor = accent
      config.imageColorTransformer = .init { _ in ink }
      config.activityIndicatorColorTransformer = .init { _ in ink }
      config.titleTextAttributesTransformer = .init { attributes in
        var result = attributes; result.font = text(fontSize, .semibold); result.foregroundColor = ink; return result
      }
      control.configuration = config
    }
    if glass {
      button.updateConfiguration()
      return
    }
    for (id, events, pressed) in [("puntivia.press", UIControl.Event([.touchDown, .touchDragEnter]), true),
                                 ("puntivia.release", UIControl.Event([.touchUpInside, .touchUpOutside, .touchCancel, .touchDragExit]), false)] {
      let identifier = UIAction.Identifier(id)
      button.removeAction(identifiedBy: identifier, for: events)
      button.addAction(UIAction(identifier: identifier) { action in
        guard let control = action.sender as? UIButton else { return }
        UIView.animate(withDuration: UIAccessibility.isReduceMotionEnabled ? 0 : 0.10,
                       delay: 0, options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseOut]) {
          control.transform = pressed && control.isEnabled && !UIAccessibility.isReduceMotionEnabled ? .init(scaleX: 0.965, y: 0.965) : .identity
        }
      }, for: events)
    }
    button.updateConfiguration()
  }
}
