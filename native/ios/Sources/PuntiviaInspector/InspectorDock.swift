import Fluvetro
import OSLog
import UIKit

/// Binds navigation and inline choices to the same native selection control.
@MainActor final class InspectorDock: UIView {
    static let barHeight: CGFloat = 64
    let control = GlassControl(frame: .zero)
    private var appliedStyle: UIUserInterfaceStyle?
    private var reconfigure: (() -> Void)?
    var commit: ((Int) -> Void)?
    private static let log = Logger(subsystem: "PuntiviaInspector", category: "Selection")

    override init(frame: CGRect) {
        super.init(frame: frame)
        control.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
        control.frame = bounds
        control.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        addSubview(control)
        control.onEvent = { [weak self] kind, index, status, message, _ in
            if kind == "change" { self?.commit?(index) }
            if kind == "error" { Self.log.error("Selection \(status, privacy: .public): \(message, privacy: .public)") }
        }
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func configure(names: [String], identifiers: [String], selected: Int, palette: InspectorPalette,
                   icons: [UIImage?] = [], title: String? = nil) {
        reconfigure = { [weak self] in
            self?.configure(names: names, identifiers: identifiers, selected: selected, palette: palette,
                            icons: icons, title: title)
        }
        let inline = icons.isEmpty
        let labels = names.indices.map { GlassLabel(names[$0], icon: inline ? nil : icons[$0]) }
        let traits = traitCollection
        appliedStyle = traits.userInterfaceStyle
        var options = GlassOptions(.selection(labels, selected: selected, allowVerticalScroll: inline),
                                   dark: traits.userInterfaceStyle == .dark,
                                   color: palette.dockText.resolvedColor(with: traits),
                                   selectedColor: palette.selectedInk.resolvedColor(with: traits),
                                   fallbackColor: palette.dock.resolvedColor(with: traits))
        options.textSize = inline ? 13 : 12
        options.dragReleasePolicy = inline ? .inside : .preview
        do { try control.apply(options) }
        catch { preconditionFailure("Invalid Inspector selection: \(error)") }

        // Keep each native button as the sole accessible target, including during a preview.
        for case let button as UIButton in control.subviews where identifiers.indices.contains(button.tag) {
            let index = button.tag
            button.accessibilityIdentifier = identifiers[index]
            if let title {
                button.accessibilityLabel = title
                button.accessibilityValue = names[index]
            }
        }
    }

    // The controller can apply its override before the dock has inherited the new traits.
    // Fluvetro resolves explicit colors and overrides the style of its own glass surfaces.
    private func synchronizeAppearance() {
        guard window != nil, control.status != "CLOSED", appliedStyle != traitCollection.userInterfaceStyle else { return }
        reconfigure?()
    }

    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        synchronizeAppearance()
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        control.setPresented(window != nil)
        synchronizeAppearance()
    }
}
