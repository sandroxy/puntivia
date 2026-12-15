import SwiftUI
import UIKit

/// Emphasis surfaces share the selected accent; status colors retain their own meaning.
struct InspectorPalette {
  let accent: UIColor
  var onAccent: UIColor { accent.pvForeground }
  var dock: UIColor { .pvGlassSolid }
  var dockText: UIColor { .pvGlassInk }
  var dockLine: UIColor { .pvLine }
  var selected: UIColor { .pvGlassSolidSelected }
  var selectedInk: UIColor {
    let accent = self.accent
    return UIColor { traits in
      let value = accent.resolvedColor(with: traits)
      let pairs: [(UIColor, UIColor)] = [
        (.pvAccent, .themed(0x644221, 0xF0D5B3)),
        (.themed(0x385875, 0xA6BCD4), .themed(0x2E4D67, 0xC7DCF0)),
        (.themed(0x46544E, 0xD4DCD7), .themed(0x344B3F, 0xE7EEE6))
      ]
      if let pair = pairs.first(where: { $0.0.resolvedColor(with: traits) == value }) {
        return pair.1.resolvedColor(with: traits)
      }
      let same = value.pvForeground.resolvedColor(with: traits) == UIColor.pvGlassSolidSelected.pvForeground.resolvedColor(with: traits)
      return same ? UIColor.pvGlassInk.resolvedColor(with: traits) : value
    }
  }
}

extension UIColor {
  var pvForeground: UIColor {
    UIColor { traits in
      var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
      self.resolvedColor(with: traits).getRed(&r, green: &g, blue: &b, alpha: &a)
      func linear(_ value: CGFloat) -> CGFloat {
        value <= 0.04045 ? value / 12.92 : pow((value + 0.055) / 1.055, 2.4)
      }
      return 0.2126 * linear(r) + 0.7152 * linear(g) + 0.0722 * linear(b) > 0.179 ? .black : .white
    }
  }
}

/// Buttons keep the exact accent; secondary actions use a quiet neutral boundary.
struct InspectorButtonSurface: ViewModifier {
  enum Elevation { case raised, navigation, embedded }
  @Environment(\.inspectorPalette) private var palette
  @Environment(\.isEnabled) private var enabled
  @Environment(\.inspectorPressed) private var pressed
  var primary = false
  var destructive = false
  var radius: CGFloat = 10
  var elevation: Elevation = .raised
  func body(content: Content) -> some View {
    let color = destructive ? UIColor.pvDestructive : palette.accent
    let fill: UIColor = !enabled ? .pvDisabledFill : primary ? color : .clear
    let ink: UIColor = !enabled ? .pvDisabledInk : primary ? color.pvForeground : destructive ? .pvDestructive : .pvInk
    let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
    let navigation = elevation != .raised
    content.foregroundColor(Color(uiColor: ink))
      .clipShape(shape)
      .background {
        shape.fill(Color(uiColor: fill))
          .overlay(shape.strokeBorder(Color(uiColor: enabled ? .pvControlLine : .pvDisabledLine), lineWidth: primary ? 0 : 0.8))
          .overlay {
            if primary && enabled {
              shape.strokeBorder(LinearGradient(colors: [.white.opacity(pressed ? 0.1 : 0.38), .clear], startPoint: .top, endPoint: .center), lineWidth: 1)
            }
          }
          .shadow(color: .black.opacity(enabled && primary && elevation != .embedded ? (navigation ? 0.06 : 0.16) : 0),
                  radius: navigation ? (pressed ? 0.5 : 1.5) : (pressed ? 1 : 4),
                  x: 0, y: navigation ? (pressed ? 0 : 0.5) : (pressed ? 1 : 2))
      }
      .contentShape(shape)
  }
}

/// Grouped rows highlight their full hit area without moving adjacent separators.
struct InspectorRowStyle: ButtonStyle {
  var fillsSheet = true
  @Environment(\.inspectorSheetContent) private var sheet
  @Environment(\.colorScheme) private var scheme
  @Environment(\.isEnabled) private var enabled
  func makeBody(configuration: Configuration) -> some View {
    configuration.label
      .padding(.horizontal, sheet && fillsSheet ? 20 : 0)
      .opacity(enabled ? 1 : 0.5)
      .overlay((scheme == .dark ? Color.white : Color.black)
        .opacity(configuration.isPressed && enabled ? 0.06 : 0).allowsHitTesting(false))
      .contentShape(Rectangle())
      .padding(.horizontal, sheet && fillsSheet ? -20 : 0)
  }
}

struct InspectorPressStyle: ButtonStyle {
  @Environment(\.accessibilityReduceMotion) private var reduceMotion
  @Environment(\.isEnabled) private var enabled
  @ViewBuilder func makeBody(configuration: Configuration) -> some View {
    let scale = configuration.isPressed && enabled && !reduceMotion ? 0.985 : 1.0
    if #available(iOS 17.0, *) {
      configuration.label.environment(\.inspectorPressed, configuration.isPressed && enabled).saturation(enabled ? 1 : 0)
        .animation(reduceMotion ? nil : .easeOut(duration: 0.10)) { content in
          content.scaleEffect(scale)
        }
    } else {
      // Keep feedback local on systems without scoped animation; never animate result-driven layout.
      configuration.label.environment(\.inspectorPressed, configuration.isPressed && enabled).saturation(enabled ? 1 : 0).scaleEffect(scale)
    }
  }
}

private struct InspectorPressedKey: EnvironmentKey {
  static let defaultValue = false
}

private struct InspectorPaletteKey: EnvironmentKey {
  static let defaultValue = InspectorPalette(accent: .pvAccent)
}
extension EnvironmentValues {
  var inspectorPressed: Bool {
    get { self[InspectorPressedKey.self] }
    set { self[InspectorPressedKey.self] = newValue }
  }
  var inspectorPalette: InspectorPalette {
    get { self[InspectorPaletteKey.self] }
    set { self[InspectorPaletteKey.self] = newValue }
  }
}

struct InspectorAccentPanel: ViewModifier {
  @Environment(\.inspectorPalette) private var palette
  var primary = false
  var radius: CGFloat = 16
  func body(content: Content) -> some View {
    content.foregroundColor(Color(uiColor: primary ? palette.onAccent : palette.dockText))
      .toolPanel(primary ? palette.accent : palette.dock, line: palette.dockLine,
                 radius: radius, border: !primary)
  }
}
