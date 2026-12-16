import UIKit

/// A floating control owns one system material. Avoid painting a second opaque
/// surface over its content or replacing the backdrop on every map update.
@MainActor enum InspectorGlass {
    static func lensTint(pressed: Bool) -> UIColor {
        UIColor { traits in
            let base: UIColor = traits.userInterfaceStyle == .dark ? .white : .black
            return base.withAlphaComponent(pressed ? 0.03 : 0.10)
        }
    }

    static func apply(to view: UIVisualEffectView, solidColor: UIColor, lens: Bool = false) {
        if UIAccessibility.isReduceTransparencyEnabled {
            view.effect = nil
            view.contentView.backgroundColor = solidColor
        } else if #available(iOS 26.0, *) {
            if !(view.effect is UIGlassEffect) {
                let glass = UIGlassEffect(style: lens ? .clear : .regular)
                glass.isInteractive = lens
                view.cornerConfiguration = .capsule()
                view.effect = glass
            }
            view.contentView.backgroundColor = lens ? lensTint(pressed: false) : .clear
        } else {
            if view.effect == nil { view.effect = UIBlurEffect(style: .systemMaterial) }
            view.contentView.backgroundColor = solidColor.withAlphaComponent(lens ? 0.65 : 0.18)
        }
    }
}
