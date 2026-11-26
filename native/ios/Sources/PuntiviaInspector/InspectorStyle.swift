import CoreText
import UIKit

extension UIColor {
    private static func themed(_ day: Int, _ night: Int) -> UIColor {
        UIColor { traits in
            let rgb = traits.userInterfaceStyle == .dark ? night : day
            return UIColor(
                red: CGFloat((rgb >> 16) & 255) / 255, green: CGFloat((rgb >> 8) & 255) / 255,
                blue: CGFloat(rgb & 255) / 255, alpha: 1)
        }
    }
    static let pvAccent = themed(0xAD3E1C, 0xFF9D6C)
    static let pvCanvas = themed(0xF5F3EB, 0x17231F)
    static let pvSurface = themed(0xFCFBF5, 0x23312A)
    static let pvInk = themed(0x1A3028, 0xEFF0DF)
    static let pvMuted = themed(0x59695E, 0xA6B7A8)
    static let pvLine = themed(0xCED2C4, 0x425246)
    static let pvDock = themed(0x21372E, 0x17251F)
    static let pvDockText = themed(0xD3DDD1, 0xC5D4C6)
    static let pvSelected = themed(0xEFF2E2, 0xDCE4CC)
}

@MainActor enum InspectorStyle {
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
        return UIFontMetrics(forTextStyle: .title2).scaledFont(for: font, maximumPointSize: size * 1.45)
    }
    static func art(_ name: String) -> UIImage? {
        UIImage(named: "pv_art_" + name, in: .module, compatibleWith: nil)
    }
    static func brand() -> UIStackView {
        let image = UIImageView(image: art("brand")?.withRenderingMode(.alwaysTemplate))
        image.tintColor = .pvAccent
        image.contentMode = .scaleAspectFit
        image.widthAnchor.constraint(equalToConstant: 22).isActive = true
        let name = UILabel()
        name.font = serif(29, italic: true)
        name.textColor = .pvInk
        name.text = "Puntivia"
        let row = UIStackView(arrangedSubviews: [image, name])
        row.spacing = 6
        row.alignment = .center
        return row
    }
    static func capsule(_ button: UIButton, title: String? = nil, symbol: String) {
        var config = UIButton.Configuration.filled()
        config.baseBackgroundColor = .pvSurface
        config.baseForegroundColor = .pvAccent
        config.cornerStyle = .capsule
        config.image = UIImage(systemName: symbol)
        config.imagePadding = 6
        config.title = title
        config.background.strokeWidth = 1
        config.background.strokeColor = .pvLine
        config.contentInsets = .init(top: 0, leading: title == nil ? 0 : 12, bottom: 0, trailing: title == nil ? 0 : 12)
        button.configuration = config
    }
}