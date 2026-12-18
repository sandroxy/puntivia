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

/// Primary actions use the accent. Secondary and disabled actions each own their fill and ink.
struct InspectorButtonSurface: ViewModifier {
  enum Elevation { case raised, navigation, embedded, onFace }
  @Environment(\.inspectorPalette) private var palette
  @Environment(\.isEnabled) private var enabled
  @Environment(\.inspectorPressed) private var pressed
  var primary = false
  var destructive = false
  var radius: CGFloat = 10
  var elevation: Elevation = .raised
  func body(content: Content) -> some View {
    let color = destructive ? UIColor.pvDestructive : palette.accent
    let secondary: UIColor = pressed ? .pvPressedFill : elevation == .onFace ? .pvOnFaceFill : .pvSecondaryFill
    let fill: UIColor = !enabled ? .pvDisabledFill : primary ? color : destructive ? .pvDestructiveFill : secondary
    let ink: UIColor = !enabled ? .pvDisabledInk : primary ? color.pvForeground : destructive ? .pvDestructive : .pvInk
    let shape = RoundedRectangle(cornerRadius: radius, style: radius == 24 ? .circular : .continuous)
    let navigation = elevation != .raised
    content.foregroundColor(Color(uiColor: ink))
      .clipShape(shape)
      .background {
        shape.fill(Color(uiColor: fill))
          .overlay {
            if primary && enabled {
              shape.strokeBorder(LinearGradient(colors: [.white.opacity(pressed ? 0.1 : 0.38), .clear], startPoint: .top, endPoint: .center), lineWidth: 1)
            }
          }
          .shadow(color: .black.opacity(enabled && primary && elevation != .embedded ? (navigation ? 0.06 : 0.16) : 0),
                  radius: navigation ? (pressed ? 0.5 : 1.5) : (pressed ? 1 : 4),
                  x: 0, y: navigation ? (pressed ? 0 : 0.5) : (pressed ? 1 : 2))
      }
      .overlay(shape.fill(Color.primary.opacity(enabled && pressed && (primary || destructive) ? 0.10 : 0)).allowsHitTesting(false))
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
    let scale = configuration.isPressed && enabled && !reduceMotion ? 0.965 : 1.0
    // A filter on the entire label would recolor even an explicit disabled surface.
    let label = configuration.label.environment(\.inspectorPressed, configuration.isPressed && enabled)
    if #available(iOS 17.0, *) {
      label
        .animation(reduceMotion ? nil : .easeOut(duration: 0.10)) { content in
          content.scaleEffect(scale)
        }
    } else {
      // Keep feedback local on systems without scoped animation; never animate result-driven layout.
      label.scaleEffect(scale)
    }
  }
}

private struct InspectorPressedKey: EnvironmentKey {
  static let defaultValue = false
}

/// Sheets get a separate presentation host. Carry the presenter's effective appearance across
/// that boundary without overriding the window of an embedding application.
struct InspectorTheme: ViewModifier {
  let palette: InspectorPalette
  @Environment(\.colorScheme) private var scheme

  func body(content: Content) -> some View {
    let accent = Color(uiColor: palette.accent)
    content.environment(\.inspectorPalette, palette)
      .environment(\.inspectorAccent, accent)
      .environment(\.inspectorSheetScheme, scheme)
      .accentColor(accent)
  }
}

private struct InspectorSheetSchemeKey: EnvironmentKey {
  static let defaultValue: ColorScheme? = nil
}
private struct InspectorAccentKey: EnvironmentKey {
  static let defaultValue = Color(uiColor: .pvAccent)
}
private struct InspectorPaletteKey: EnvironmentKey {
  static let defaultValue = InspectorPalette(accent: .pvAccent)
}
extension EnvironmentValues {
  var inspectorPressed: Bool {
    get { self[InspectorPressedKey.self] }
    set { self[InspectorPressedKey.self] = newValue }
  }
  var inspectorSheetScheme: ColorScheme? {
    get { self[InspectorSheetSchemeKey.self] }
    set { self[InspectorSheetSchemeKey.self] = newValue }
  }
  var inspectorAccent: Color {
    get { self[InspectorAccentKey.self] }
    set { self[InspectorAccentKey.self] = newValue }
  }
  var inspectorPalette: InspectorPalette {
    get { self[InspectorPaletteKey.self] }
    set { self[InspectorPaletteKey.self] = newValue }
  }
}
