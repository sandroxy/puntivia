import UIKit

/// A floating control owns one system material. Avoid painting a second opaque
/// surface over its content or replacing the backdrop on every map update.
@MainActor enum InspectorGlass {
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
            view.contentView.backgroundColor = lens ? solidColor.withAlphaComponent(0.24) : .clear
        } else {
            if view.effect == nil { view.effect = UIBlurEffect(style: .systemMaterial) }
            view.contentView.backgroundColor = solidColor.withAlphaComponent(lens ? 0.65 : 0.18)
        }
    }
}
