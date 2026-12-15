import SwiftUI

@MainActor enum InspectorToolComponents {
  static let rowHorizontalInset: CGFloat = 0
  static func font(_ size: CGFloat, _ weight: UIFont.Weight = .regular) -> Font {
    Font(InspectorStyle.text(size, weight))
  }
  static func serif(_ size: CGFloat, italic: Bool = false) -> Font {
    Font(InspectorStyle.serif(size, italic: italic))
  }
  static func numericSerif(_ size: CGFloat) -> Font { Font(InspectorStyle.numericSerif(size)) }
  static func color(_ value: UIColor) -> Color { value === UIColor.pvAccent ? .accentColor : Color(uiColor: value) }
  @ViewBuilder static func icon(_ name: String, _ size: CGFloat) -> some View {
    if ["edit", "star", "star.fill", "trash", "undo", "refresh"].contains(name) {
      Image(uiImage: InspectorStyle.icon(name, size: size)!).renderingMode(.template).resizable().scaledToFit().frame(width: size, height: size).accessibilityHidden(true)
    } else {
    Image("pv_" + name, bundle: .module).renderingMode(.template).resizable().scaledToFit()
      .frame(width: size, height: size).accessibilityHidden(true)
  }
  }
  static func art(_ name: String) -> some View {
    Image("pv_" + name, bundle: .module).resizable().scaledToFit().accessibilityHidden(true)
  }
  static func section(_ name: String, aside: String? = nil) -> some View {
    HStack {
      Text(name).font(Font(InspectorStyle.display(22, chinese: name.unicodeScalars.contains { $0.value >= 0x3400 })))
        .foregroundColor(color(.pvInk)).fixedSize(horizontal: false, vertical: true)
      Spacer()
      if let aside { Text(aside).font(Font(InspectorStyle.monospaced(12))) }
    }.foregroundColor(color(.pvSub)).padding(.top, 26).padding(.bottom, 10)
  }
  static func hero(_ title: String, seconds: String, caption: String, crs: String? = nil)
    -> some View
  {
    let home = crs == nil
    return ZStack(alignment: .bottomTrailing) {
      art("illus_chart").frame(width: home ? 145 : 126).padding(.trailing, home ? 19 : 9).padding(
        .bottom, home ? 8 : 5)
      VStack(alignment: .leading, spacing: 0) {
        HStack {
          Text(title).font(font(home ? 18 : 12, .semibold))
          Spacer()
          if let crs {
            Text(crs).font(Font(InspectorStyle.monospaced(12)))
          } else {
            icon("chevron", 14).frame(width: 28, height: 28).overlay(
              Circle().stroke(.white.opacity(0.34)))
          }
        }
        HStack(alignment: .firstTextBaseline, spacing: 4) {
          Text(seconds).font(numericSerif(home ? 57 : 46)).tracking(-1.7)
          if seconds != "—" { Text("s").font(serif(21, italic: true)) }
        }.padding(.top, home ? 10 : 7)
        Text(caption).font(font(home ? 12 : 10.5)).foregroundColor(
          Color.white.opacity(0.78)
        ).padding(.top, 5)
      }.padding(.horizontal, home ? 19 : 17).padding(.vertical, home ? 17 : 13)
    }.frame(maxWidth: .infinity, alignment: .leading).frame(minHeight: home ? 153 : 120)
      .modifier(InspectorAccentPanel(radius: 17))
  }
  static func shortcut(_ name: String, _ caption: String, _ fact: String, art image: String)
    -> some View
  {
    HStack(spacing: 14) {
      art("illus_" + image).padding(7).frame(width: 58, height: 58).background(
        color(.pvWash), in: RoundedRectangle(cornerRadius: 10))
      VStack(alignment: .leading, spacing: 3) {
        Text(name).font(font(17, .semibold))
        Text(caption).font(font(11.5)).foregroundColor(color(.pvMuted))
        Text(fact).font(font(10.5, .medium)).foregroundColor(color(.pvSub)).padding(.top, 3)
      }
      Spacer(minLength: 0)
      icon("chevron", 12).foregroundColor(color(.pvSub)).frame(width: 16, height: 24)
    }.padding(13).frame(maxWidth: .infinity, alignment: .leading).frame(minHeight: 108).toolPanel()
  }
  static func row(
    _ name: String, value: String = "", hint: String? = nil, status: String? = nil, icon image: String? = nil
  ) -> some View {
    HStack(spacing: 12) {
      VStack(alignment: .leading, spacing: 3) {
        Text(name).font(font(15, .medium))
        if let status, !status.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { Text(status).font(font(12, .medium)).foregroundColor(.accentColor) }
        if let hint, !hint.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { Text(hint).font(font(13)).foregroundColor(color(.pvSub)) }
      }
      Spacer(minLength: 0)
      if !value.isEmpty {
        Text(value).font(font(13)).multilineTextAlignment(.trailing).foregroundColor(color(.pvSub))
          .fixedSize(horizontal: false, vertical: true)
      }
      if let image {
        icon(image, ["chevron", "down", "up"].contains(image) ? 12 : 16)
          .foregroundColor(color(.pvSub)).frame(width: 16, height: 24)
      }
    }.modifier(InspectorRowPadding()).padding(.vertical, 13).frame(minHeight: 52).contentShape(Rectangle())
  }
  /// Commands share a group surface, with accent labels instead of navigation accessories.
  static func command(_ title: String, icon image: String? = nil, hint: String? = nil,
                      destructive: Bool = false) -> some View {
    HStack(spacing: 12) {
      if let image { icon(image, 18).frame(width: 20) }
      VStack(alignment: .leading, spacing: 4) {
        Text(title).font(font(15, .semibold))
        if let hint { Text(hint).font(font(13)).foregroundColor(color(.pvSub)) }
      }
      Spacer(minLength: 0)
    }.foregroundColor(destructive ? color(.pvDestructive) : color(.pvInk))
      .modifier(InspectorRowPadding()).padding(.vertical, 13).frame(minHeight: 52)
      .clipShape(Rectangle()).contentShape(Rectangle())
  }
  static func primary(_ title: String) -> some View {
    Text(title).font(font(14, .semibold)).multilineTextAlignment(.center)
      .padding(.horizontal, 18).padding(.vertical, 12).frame(maxWidth: .infinity, minHeight: 48)
      .modifier(InspectorButtonSurface(primary: true))
  }
  static func fact(_ name: String, value: String, hint: String? = nil) -> some View {
    HStack(alignment: .firstTextBaseline, spacing: 14) {
      VStack(alignment: .leading, spacing: 3) {
        Text(name).font(font(12)).foregroundColor(color(.pvSub))
        if let hint { Text(hint).font(font(11)).foregroundColor(color(.pvMuted)) }
      }
      Spacer(minLength: 0)
      Text(value).font(font(14, .medium)).monospacedDigit().fixedSize(horizontal: false, vertical: true).foregroundColor(color(.pvInk)).multilineTextAlignment(.trailing)
    }.padding(.horizontal, rowHorizontalInset).padding(.vertical, 11).frame(minHeight: 40)
  }
  static func action(_ title: String, icon image: String? = nil, destructive: Bool = false) -> some View {
    HStack(spacing: 7) {
      if let image { icon(image, 17) }
      Text(title).font(font(14, .semibold))
    }.padding(.horizontal, 16).padding(.vertical, 12)
      .frame(maxWidth: .infinity, minHeight: 48).modifier(InspectorButtonSurface(destructive: destructive))
  }
  static func receipt(_ message: String) -> some View {
    VStack(alignment: .leading, spacing: 0) {
      ForEach(Array(message.components(separatedBy: "\n").enumerated()), id: \.offset) { index, line in
        if index > 0 { rule }
        Text(line).font(font(13)).foregroundColor(color(.pvSub))
          .frame(maxWidth: .infinity, alignment: .leading).fixedSize(horizontal: false, vertical: true)
          .padding(.horizontal, rowHorizontalInset).padding(.vertical, 12)
      }
    }.toolPanel().accessibilityElement(children: .combine)
  }
  static var rule: some View { separator(inset: rowHorizontalInset) }
  static func separator(inset: CGFloat) -> some View {
    InspectorRowSeparator(inset: inset)
  }
  static var ruler: some View {
    Canvas { ctx, size in
      for i in 0..<36 {
        let x = CGFloat(i) / 35 * (size.width - 1)
        let end = i == 0 || i == 35
        let major = i % 5 == 0
        var path = Path()
        path.move(to: .init(x: x, y: 26))
        path.addLine(to: .init(x: x, y: end ? 9 : major ? 14 : 20))
        ctx.stroke(
          path, with: .color(color(end ? .pvEtch : major ? .pvMuted : .pvLine)), lineWidth: 1)
      }
      var base = Path()
      base.move(to: .init(x: 0, y: 26))
      base.addLine(to: .init(x: size.width, y: 26))
      ctx.stroke(base, with: .color(color(.pvLine)), lineWidth: 1)
    }.frame(height: 27).accessibilityHidden(true)
  }
}
extension View {
  func inspectorReadingFace() -> some View {
    self.padding(.horizontal, 16).padding(.vertical, 12)
      .background(InspectorMaterial(kind: .face, radius: 18))
      .clipShape(RoundedRectangle(cornerRadius: 18, style: .continuous))
  }
  func toolPanel(_ fill: UIColor = .pvSurface, line: UIColor = .pvLine, radius: CGFloat = 16, border: Bool = true)
    -> some View
  {
    modifier(InspectorPanelSurface(fill: fill, line: line, radius: radius, border: border))
  }
}

private struct InspectorRowPadding: ViewModifier {
  @Environment(\.inspectorSheetContent) private var sheet
  func body(content: Content) -> some View {
    content.padding(.horizontal, sheet ? 0 : InspectorToolComponents.rowHorizontalInset)
  }
}

/// Sheets already own their surface; grouped rows become flat content bands there.
private struct InspectorPanelSurface: ViewModifier {
  @Environment(\.inspectorSheetContent) private var sheet
  let fill, line: UIColor
  let radius: CGFloat
  let border: Bool
  @ViewBuilder func body(content: Content) -> some View {
    if sheet { content }
    else if fill === UIColor.pvSurface && (radius == 16 || radius == 0) {
      content.overlay(alignment: .bottom) {
        if border { InspectorToolComponents.separator(inset: 0).allowsHitTesting(false) }
      }
    } else {
      let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
      content.background(Color(uiColor: fill), in: shape).clipShape(shape)
        .overlay(shape.strokeBorder(Color(uiColor: line).opacity(0.55), lineWidth: border ? 0.5 : 0))
    }
  }
}

/// Binary controls act in place; default inheritance is represented separately when it exists.
@MainActor struct InspectorToggleRow: View {
  let title: String
  var hint: String? = nil
  var status: String? = nil
  let id: String
  @Binding var isOn: Bool
  @Environment(\.inspectorAccent) private var accent
  var body: some View {
    Toggle(isOn: $isOn) {
      VStack(alignment: .leading, spacing: 4) {
        Text(title).font(InspectorToolComponents.font(15, .medium))
        if let status { Text(status).font(InspectorToolComponents.font(12, .medium)).foregroundColor(accent) }
        if let hint { Text(hint).font(InspectorToolComponents.font(12)).foregroundColor(Color(uiColor: .pvSub)) }
      }
    }.toggleStyle(SwitchToggleStyle(tint: Color(uiColor: .pvSwitchOn))).modifier(InspectorRowPadding()).padding(.vertical, 12)
      .frame(minHeight: 52).accessibilityIdentifier("puntivia." + id)
  }
}

private struct InspectorRowSeparator: View {
  @Environment(\.inspectorSheetContent) private var sheet
  let inset: CGFloat
  var body: some View {
    Color(uiColor: .pvLine).opacity(0.65).frame(height: 0.5)
      .padding(.horizontal, sheet ? 0 : inset).accessibilityHidden(true)
  }
}
