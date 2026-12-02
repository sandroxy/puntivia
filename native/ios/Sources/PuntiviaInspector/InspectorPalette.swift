import SwiftUI
import UIKit

/// Emphasis surfaces share the selected accent; status colors retain their own meaning.
struct InspectorPalette {
  let accent: UIColor
  var onAccent: UIColor { accent.pvForeground }
  var dock: UIColor { accent }
  var dockText: UIColor { onAccent }
  var dockLine: UIColor { onAccent.withAlphaComponent(0.25) }
  var selected: UIColor { .pvButtonSurface }
  var selectedInk: UIColor { accent }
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

/// Buttons keep the exact accent. A neutral surface keeps outlined actions readable in either appearance.
struct InspectorButtonSurface: ViewModifier {
  @Environment(\.inspectorPalette) private var palette
  @Environment(\.isEnabled) private var enabled
  var primary = false
  var destructive = false
  var radius: CGFloat = 10
  func body(content: Content) -> some View {
    let color = destructive ? UIColor.pvDestructive : palette.accent
    let fill: UIColor = !enabled ? .pvWash : primary ? color : .pvButtonSurface
    let ink: UIColor = !enabled ? .pvMuted : primary ? color.pvForeground : color
    let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
    content.foregroundColor(Color(uiColor: ink))
      .background(Color(uiColor: fill), in: shape)
      .overlay(shape.strokeBorder(Color(uiColor: enabled ? color : .pvLine), lineWidth: primary ? 0 : 1))
      .clipShape(shape).contentShape(shape)
  }
}

struct InspectorPressStyle: ButtonStyle {
  @Environment(\.accessibilityReduceMotion) private var reduceMotion
  @Environment(\.isEnabled) private var enabled
  func makeBody(configuration: Configuration) -> some View {
    configuration.label
      .saturation(enabled ? 1 : 0)
      .scaleEffect(configuration.isPressed && !reduceMotion ? 0.98 : 1)
      .animation(reduceMotion ? nil : .easeOut(duration: 0.14), value: configuration.isPressed)
  }
}

private struct InspectorPaletteKey: EnvironmentKey {
  static let defaultValue = InspectorPalette(accent: .pvAccent)
}
extension EnvironmentValues {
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
