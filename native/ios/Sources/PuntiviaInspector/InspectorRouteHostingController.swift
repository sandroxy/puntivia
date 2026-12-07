import SwiftUI

/// A route fragment participates in the existing UIKit map card's measured stack and scroll lifecycle.
@MainActor final class InspectorRouteHostingController: UIHostingController<AnyView> {
    private var fittedHeight: NSLayoutConstraint?
    override init(rootView: AnyView) {
        super.init(rootView: rootView)
        view.backgroundColor = .clear
        if #available(iOS 16.0, *) { sizingOptions = .intrinsicContentSize }
        else {
            let height = view.heightAnchor.constraint(equalToConstant: 1)
            height.isActive = true; fittedHeight = height
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
    override func viewDidLayoutSubviews() {
        super.viewDidLayoutSubviews()
        guard let height = fittedHeight, view.bounds.width > 0 else { return }
        let next = ceil(sizeThatFits(in: CGSize(width: view.bounds.width, height: .greatestFiniteMagnitude)).height)
        if abs(height.constant - next) > 0.5 { height.constant = next }
    }
}
