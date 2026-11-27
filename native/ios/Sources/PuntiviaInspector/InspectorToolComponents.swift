import SwiftUI

@MainActor enum InspectorToolComponents {
  static func font(_ size: CGFloat, _ weight: UIFont.Weight = .regular) -> Font {
    Font(InspectorStyle.text(size, weight))
  }
  static func serif(_ size: CGFloat, italic: Bool = false) -> Font {
    Font(InspectorStyle.serif(size, italic: italic))
  }
  static func color(_ value: UIColor) -> Color { value === UIColor.pvAccent ? .accentColor : Color(uiColor: value) }
  static func icon(_ name: String, _ size: CGFloat) -> some View {
    Image("pv_" + name, bundle: .module).renderingMode(.template).resizable().scaledToFit()
      .frame(width: size, height: size).accessibilityHidden(true)
  }
  static func art(_ name: String) -> some View {
    Image("pv_" + name, bundle: .module).resizable().scaledToFit().accessibilityHidden(true)
  }
  static func section(_ name: String, aside: String? = nil) -> some View {
    HStack {
      Text(name).font(font(12, .semibold))
      Spacer()
      if let aside { Text(aside).font(.system(size: 10, design: .monospaced)) }
    }.foregroundColor(color(.pvSub)).padding(.top, 19).padding(.bottom, 8)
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
            Text(crs).font(.system(size: 10, design: .monospaced))
          } else {
            icon("chevron", 14).frame(width: 28, height: 28).overlay(
              Circle().stroke(.white.opacity(0.34)))
          }
        }
        HStack(alignment: .firstTextBaseline, spacing: 4) {
          Text(seconds).font(serif(home ? 57 : 46)).tracking(-1.7)
          if seconds != "—" { Text("s").font(serif(21, italic: true)) }
        }.padding(.top, home ? 10 : 7)
        Text(caption).font(font(home ? 12 : 10.5)).foregroundColor(
          Color(red: 0.77, green: 0.83, blue: 0.75)
        ).padding(.top, 5)
      }.padding(.horizontal, home ? 19 : 17).padding(.vertical, home ? 17 : 13)
    }.frame(maxWidth: .infinity, alignment: .leading).frame(minHeight: home ? 153 : 120)
      .foregroundColor(Color(red: 0.94, green: 0.94, blue: 0.86)).toolPanel(
        .pvHero, line: .pvHeroLine, radius: 17)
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
      icon("chevron", 16).foregroundColor(color(.pvMuted))
    }.padding(13).frame(maxWidth: .infinity, alignment: .leading).frame(minHeight: 108).toolPanel()
  }
  static func row(
    _ name: String, value: String = "", hint: String? = nil, icon image: String? = nil
  ) -> some View {
    HStack(spacing: 12) {
      VStack(alignment: .leading, spacing: 3) {
        Text(name).font(font(15, .semibold))
        if let hint { Text(hint).font(font(12)).foregroundColor(color(.pvSub)) }
      }
      Spacer(minLength: 0)
      if !value.isEmpty {
        Text(value).font(font(12)).multilineTextAlignment(.trailing).foregroundColor(color(.pvSub))
      }
      if let image { icon(image, image == "chevron" || image == "down" ? 12 : 16).foregroundColor(color(.pvSub)) }
    }.padding(.leading, 13).padding(.trailing, 16).padding(.vertical, 9).frame(minHeight: 48).contentShape(Rectangle())
  }
  static func segments(
    _ names: [String], index: Int, ids: [String], choose: @escaping (Int) -> Void
  ) -> some View {
    HStack(spacing: 2) {
      ForEach(names.indices, id: \.self) { i in
        Button {
          choose(i)
        } label: {
          Text(names[i]).font(font(12, .semibold)).frame(maxWidth: .infinity, minHeight: 44)
            .foregroundColor(color(i == index ? .pvInk : .pvMuted))
            .background(
              i == index ? color(.pvSurface) : .clear, in: RoundedRectangle(cornerRadius: 9)
            )
            .contentShape(Rectangle())
        }.accessibilityIdentifier("puntivia." + ids[i]).accessibilityAddTraits(
          i == index ? .isSelected : [])
      }
    }.padding(3).toolPanel(.pvWash, radius: 13)
  }
  static func primary(_ title: String) -> some View {
    Text(title).font(font(14, .semibold)).foregroundColor(Color(white: 0.95)).multilineTextAlignment(.center)
      .padding(.horizontal, 12).frame(maxWidth: .infinity, minHeight: 48).toolPanel(
        .pvHero, line: .pvHeroLine, radius: 13)
  }
  static func action(_ title: String, icon image: String? = nil) -> some View {
    HStack(spacing: 7) {
      if let image { icon(image, 17) }
      Text(title).font(font(14, .semibold))
    }.padding(.horizontal, 8).frame(maxWidth: .infinity, minHeight: 46).toolPanel(
      .pvWash, radius: 13)
  }
  static var rule: some View { color(.pvLine).frame(height: 1).accessibilityHidden(true) }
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
          path, with: .color(color(end ? .pvAccent : major ? .pvMuted : .pvLine)), lineWidth: 1)
      }
      var base = Path()
      base.move(to: .init(x: 0, y: 26))
      base.addLine(to: .init(x: size.width, y: 26))
      ctx.stroke(base, with: .color(color(.pvLine)), lineWidth: 1)
    }.frame(height: 27).accessibilityHidden(true)
  }
}
extension View {
  func toolPanel(_ fill: UIColor = .pvSurface, line: UIColor = .pvLine, radius: CGFloat = 15)
    -> some View
  {
    let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
    return background(Color(uiColor: fill), in: shape).overlay(
      shape.strokeBorder(Color(uiColor: line), lineWidth: 1))
  }
}
