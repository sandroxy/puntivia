import UIKit

/// The pan only previews the selection. UIKit buttons retain taps and accessibility activation.
@MainActor final class InspectorDock: UIStackView {
    let lens = UIView()
    var commit: ((Int) -> Void)?
    private var origin: Int?
    private var initialFrame = CGRect.zero
    private var committed = 0
    private lazy var pan = UIPanGestureRecognizer(target: self, action: #selector(drag(_:)))

    func installLens(above material: UIView) {
        lens.isUserInteractionEnabled = false
        lens.isAccessibilityElement = false
        insertSubview(lens, aboveSubview: material)
        pan.maximumNumberOfTouches = 1
        addGestureRecognizer(pan)
    }

    func position(at index: Int, animated: Bool) {
        guard arrangedSubviews.indices.contains(index) else { return }
        let frame = arrangedSubviews[index].frame
        if origin != nil {
            if index == committed && frame == initialFrame { return }
            origin = nil
        }
        committed = index
        guard !frame.isEmpty, frame != lens.frame else { return }
        lens.layer.cornerRadius = frame.height / 2
        let move = { self.lens.frame = frame }
        if animated && !UIAccessibility.isReduceMotionEnabled {
            UIView.animate(withDuration: 0.22, delay: 0,
                           options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseInOut], animations: move)
        } else { move() }
    }

    override func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
        guard gestureRecognizer === pan else { return super.gestureRecognizerShouldBegin(gestureRecognizer) }
        let velocity = pan.velocity(in: self)
        let delta = pan.translation(in: self)
        let point = pan.location(in: self)
        return abs(velocity.x) > abs(velocity.y) && arrangedSubviews.indices.contains(committed)
            && arrangedSubviews[committed].frame.contains(CGPoint(x: point.x - delta.x, y: point.y - delta.y))
    }

    @objc private func drag(_ sender: UIPanGestureRecognizer) {
        switch sender.state {
        case .began: beginPreview(); preview(sender.translation(in: self).x)
        case .changed: preview(sender.translation(in: self).x)
        case .ended: finish(at: sender.location(in: self))
        default: finish(at: nil)
        }
    }

    func beginPreview() {
        guard arrangedSubviews.indices.contains(committed) else { return }
        origin = committed
        initialFrame = arrangedSubviews[committed].frame
        lens.layer.removeAllAnimations()
    }

    func preview(_ distance: CGFloat) {
        guard origin != nil else { return }
        let left = max(layoutMargins.left, min(initialFrame.minX + distance,
            bounds.width - layoutMargins.right - initialFrame.width))
        lens.frame.origin.x = left
    }

    func finish(at point: CGPoint?) {
        guard let start = origin else { return }
        origin = nil
        if let point, let button = arrangedSubviews.first(where: { $0.frame.contains(point) }) as? UIButton,
           button.tag != start, button.isEnabled {
            commit?(button.tag)
        }
        position(at: committed, animated: true)
    }

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { finish(at: nil) }
    }
}
