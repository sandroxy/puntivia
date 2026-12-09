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
  static let pvAccent = themed(0x42180B, 0x42180B)
  static let pvButtonSurface = themed(0xFAF9F2, 0xFAF9F2)
  static let pvDestructive = themed(0xA6382C, 0xA6382C)
  static let pvSub = themed(0x43594E, 0xC2CFBE)
  static let pvPane = themed(0xFAF9F2, 0x23312B)
  static let pvWash = themed(0xE8EADF, 0x2C3C32)
  static let pvSuccess = themed(0x32634E, 0xB4CC9C)
  static let pvBad = themed(0xA6382C, 0xFF9C83)
  static let pvCanvas = themed(0xF5F3EB, 0x17231F)
  static let pvSurface = themed(0xFCFBF5, 0x23312A)
  static let pvInk = themed(0x1A3028, 0xEFF0DF)
  static let pvMuted = themed(0x59695E, 0xA6B7A8)
  static let pvLine = themed(0xCED2C4, 0x425246)
  // Neutral equivalents of the established SwiftUI disabled appearance, shared with UIKit.
  static let pvDisabledFill = themed(0xE9E9E9, 0x383838)
  static let pvDisabledInk = themed(0x656565, 0xB2B2B2)
  static let pvDisabledLine = themed(0xD0D0D0, 0x4E4E4E)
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
    for name in ["InstrumentSerif-Regular", "InstrumentSerif-Italic"] {
      if let url = Bundle.module.url(forResource: name, withExtension: "ttf") {
        CTFontManagerRegisterFontsForURL(url as CFURL, .process, nil)
      }
    }
  }()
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
  static func capsule(_ button: UIButton, title: String? = nil, symbol: String, primary: Bool = false, loading: Bool? = nil) {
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
    action(button, primary: primary, radius: 24, fontSize: 13)
  }

  static func elevation(_ button: UIButton, active: Bool, pressed: Bool) {
    button.layer.shadowColor = UIColor.black.cgColor
    button.layer.shadowOpacity = active ? 0.16 : 0
    button.layer.shadowRadius = pressed ? 1 : 4
    button.layer.shadowOffset = CGSize(width: 0, height: pressed ? 1 : 2)
  }

  static func action(_ button: UIButton, primary: Bool = false, radius: CGFloat = 10, fontSize: CGFloat = 14, elevated: Bool = true) {
    button.clipsToBounds = false; button.layer.cornerRadius = radius; button.layer.cornerCurve = .continuous
    button.configurationUpdateHandler = { control in
      let accent = control.tintColor ?? .pvAccent
      let inactive = !control.isEnabled && control.configuration?.showsActivityIndicator != true
      if !control.isEnabled { control.transform = .identity }
      elevation(control, active: !inactive, pressed: control.isHighlighted)
      if !elevated { control.layer.shadowOpacity = 0 }
      let fill: UIColor = inactive ? .pvDisabledFill : primary ? accent : .pvButtonSurface
      let ink: UIColor = inactive ? .pvDisabledInk : primary ? accent.pvForeground : accent
      var config = control.configuration ?? .plain()
      config.baseBackgroundColor = fill; config.baseForegroundColor = ink
      config.background = .clear()
      config.background.backgroundColor = fill
      config.background.backgroundColorTransformer = .init { _ in fill }
      config.background.cornerRadius = radius; config.cornerStyle = .fixed
      config.background.strokeWidth = primary ? 0 : 0.5
      config.background.strokeColor = (inactive ? UIColor.pvDisabledLine : .pvLine).withAlphaComponent(0.65)
      config.imageColorTransformer = .init { _ in ink }
      config.activityIndicatorColorTransformer = .init { _ in ink }
      config.titleTextAttributesTransformer = .init { attributes in
        var result = attributes; result.font = text(fontSize, .semibold); result.foregroundColor = ink; return result
      }
      control.configuration = config
    }
    for (id, events, pressed) in [("puntivia.press", UIControl.Event([.touchDown, .touchDragEnter]), true),
                                 ("puntivia.release", UIControl.Event([.touchUpInside, .touchUpOutside, .touchCancel, .touchDragExit]), false)] {
      let identifier = UIAction.Identifier(id)
      button.removeAction(identifiedBy: identifier, for: events)
      button.addAction(UIAction(identifier: identifier) { action in
        guard let control = action.sender as? UIButton else { return }
        UIView.animate(withDuration: UIAccessibility.isReduceMotionEnabled ? 0 : 0.14,
                       delay: 0, options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseOut]) {
          control.transform = pressed && control.isEnabled && !UIAccessibility.isReduceMotionEnabled ? .init(scaleX: 0.98, y: 0.98) : .identity
        }
      }, for: events)
    }
    button.updateConfiguration()
  }
}
