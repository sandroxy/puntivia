import Fluvetro
import UIKit

/// The search and compass live outside the map's gesture surface. Scale controls yield to the sheet.
@MainActor final class InspectorMapActions {
    let search = SearchButton(type: .system)
    let settings = UIButton(type: .system)
    let zoom = UIStackView()
    private let plus = UIButton(type: .system)
    private let minus = UIButton(type: .system)
    private let compassSpace = UIView()
    private var plates: [(GlassSurface, UIView)] = []

    func install(toolbar: UIStackView, in view: UIView,
                 openSearch: @escaping () -> Void, openSettings: @escaping () -> Void,
                 adjustScale: @escaping (Double) -> Void) {
        search.accessibilityIdentifier = "puntivia.mapSearch"
        settings.accessibilityIdentifier = "puntivia.mapOptions"
        search.addAction(UIAction { _ in openSearch() }, for: .touchUpInside)
        settings.addAction(UIAction { _ in openSettings() }, for: .touchUpInside)
        search.contentHorizontalAlignment = .leading
        search.setContentHuggingPriority(.defaultLow, for: .horizontal)
        search.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        var field = UIButton.Configuration.plain()
        field.preferredSymbolConfigurationForImage = .init(pointSize: 17, weight: .medium)
        field.image = UIImage(systemName: "magnifyingglass")
        field.imagePadding = 9
        field.contentInsets = .init(top: 0, leading: 14, bottom: 0, trailing: 8)
        field.titleLineBreakMode = .byTruncatingTail
        search.configuration = field
        var layers = UIButton.Configuration.plain()
        layers.contentInsets = .zero
        layers.preferredSymbolConfigurationForImage = .init(pointSize: 19, weight: .medium)
        layers.image = UIImage(systemName: "square.3.layers.3d")
        settings.configuration = layers
        for item in [search, settings, compassSpace] { toolbar.addArrangedSubview(item) }
        // Hidden arranged subviews must be free to collapse while drawing.
        for constraint in [settings.widthAnchor.constraint(equalToConstant: 48),
                           compassSpace.widthAnchor.constraint(equalToConstant: 49)] {
            constraint.priority = .init(999)
            constraint.isActive = true
        }
        for item in [search, settings] {
            item.heightAnchor.constraint(equalToConstant: 48).isActive = true
            item.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
            InspectorStyle.action(item, radius: 24, fontSize: 14, glass: true)
        }
        zoom.axis = .vertical
        zoom.distribution = .fillEqually
        zoom.translatesAutoresizingMaskIntoConstraints = false
        zoom.isHidden = true
        view.addSubview(zoom)
        for (button, step, id) in [(plus, 1.0, "mapZoomIn"), (minus, -1.0, "mapZoomOut")] {
            button.accessibilityIdentifier = "puntivia." + id
            button.setImage(UIImage(systemName: step > 0 ? "plus" : "minus", withConfiguration: UIImage.SymbolConfiguration(pointSize: 18, weight: .medium)), for: .normal)
            button.tintColor = .pvInk
            button.addAction(UIAction { _ in adjustScale(step) }, for: .touchUpInside)
            zoom.addArrangedSubview(button)
        }
        NSLayoutConstraint.activate([
            zoom.topAnchor.constraint(equalTo: toolbar.bottomAnchor, constant: 12),
            zoom.trailingAnchor.constraint(equalTo: view.safeAreaLayoutGuide.trailingAnchor, constant: -16),
            zoom.widthAnchor.constraint(equalToConstant: 48),
            zoom.heightAnchor.constraint(equalToConstant: 96)
        ])
    }

    // A visual effect inside a configured button can end up above its image and label on iOS 26.
    // Siblings keep the entire foreground outside the blur, including the zoom stack.
    func installBackings(north: UIButton, recenter: UIButton, recording: UIButton) {
        for control in [search, settings, north, recenter, recording, zoom] {
            let plate = GlassSurface(frame: .zero)
            // Fine receipt marks and digits need a steadier backdrop than the icon buttons.
            if control === recording { plate.materialStyle = .regular }
            plate.fallbackColor = .pvGlassSolid
            plate.isUserInteractionEnabled = false
            plate.isAccessibilityElement = false
            plate.translatesAutoresizingMaskIntoConstraints = false
            plate.isHidden = control.isHidden
            plate.active = !control.isHidden
            guard let container = control.superview else { preconditionFailure("Attach map controls before their backings") }
            container.insertSubview(plate, belowSubview: control)
            NSLayoutConstraint.activate([
                plate.leadingAnchor.constraint(equalTo: control.leadingAnchor),
                plate.trailingAnchor.constraint(equalTo: control.trailingAnchor),
                plate.topAnchor.constraint(equalTo: control.topAnchor),
                plate.bottomAnchor.constraint(equalTo: control.bottomAnchor)
            ])
            plates.append((plate, control))
            let actions = control === zoom ? [plus, minus] : [control].compactMap { $0 as? UIButton }
            for button in actions {
                button.addAction(UIAction { [weak plate] _ in plate?.setPressed(true) },
                                 for: [.touchDown, .touchDragEnter])
                button.addAction(UIAction { [weak plate] _ in plate?.setPressed(false) },
                                 for: [.touchUpInside, .touchUpOutside, .touchCancel, .touchDragExit])
            }
        }
    }

    final class SearchButton: UIButton {
        private var full = "", compact = ""

        func localize(_ t: InspectorText) {
            full = t("map_search_prompt")
            compact = t("search_action")
            accessibilityLabel = t("map_search_action")
            configuration?.title = full
        }

        override func layoutSubviews() {
            super.layoutSubviews()
            guard bounds.width > 0, !full.isEmpty, var field = configuration,
                  let font = titleLabel?.font, let image = imageView else { return }
            // Measure against the whole slot, independent of which title was visible last.
            let insets = field.contentInsets
            let available = bounds.width - insets.leading - insets.trailing - field.imagePadding - image.bounds.width
            let width = (full as NSString).size(withAttributes: [.font: font]).width
            let title = ceil(width) <= available ? full : compact
            if field.title != title {
                field.title = title
                configuration = field
            }
        }
    }

    func labels(_ t: InspectorText) {
        search.localize(t)
        settings.accessibilityLabel = t("map_settings")
        plus.accessibilityLabel = t("map_zoom_in")
        minus.accessibilityLabel = t("map_zoom_out")
    }

    func syncBackings() {
        for (plate, control) in plates where plate.isHidden != control.isHidden {
            plate.isHidden = control.isHidden
            plate.active = !control.isHidden
        }
    }

    func editing(_ editing: Bool) {
        for control in [search, settings, compassSpace] { control.isHidden = editing }
        if editing { zoom.isHidden = true }
        syncBackings()
    }

    func updateScale(_ level: Double?, availableHeight: CGFloat, portrait: Bool) {
        defer { syncBackings() }
        guard let level, !search.isHidden, availableHeight >= 120, portrait else {
            zoom.isHidden = true
            return
        }
        plus.isEnabled = level < 22
        minus.isEnabled = level > 4
        zoom.isHidden = false
    }
}
