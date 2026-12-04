import UIKit
import SwiftUI

/// Observe taps without delaying button delivery or dismissing a newly focused editor.
@MainActor final class InspectorKeyboardDismissGesture: UITapGestureRecognizer, UIGestureRecognizerDelegate {
    private weak var editing: UIView?
    init() {
        super.init(target: nil, action: nil)
        addTarget(self, action: #selector(finish))
        cancelsTouchesInView = false; delaysTouchesBegan = false; delaysTouchesEnded = false
        delegate = self
    }
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldReceive touch: UITouch) -> Bool {
        var target = touch.view
        while let current = target {
            if current is UITextField || current is UITextView || current is InspectorEditingAccessory { return false }
            target = current.superview
        }
        editing = ((view as? UIWindow) ?? view?.window).flatMap(Self.firstResponder)
        return editing != nil
    }
    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool { true }
    @objc private func finish() {
        guard let prior = editing else { return }
        DispatchQueue.main.async { [weak prior] in
            if prior?.isFirstResponder == true { prior?.resignFirstResponder() }
        }
    }
    private static func firstResponder(_ view: UIView) -> UIView? {
        if view.isFirstResponder { return view }
        for child in view.subviews { if let found = firstResponder(child) { return found } }
        return nil
    }
    static func focusNext(after field: UIView) -> Bool {
        guard let window = field.window else { return false }
        func inputs(_ view: UIView) -> [UIView] {
            guard !view.isHidden && view.alpha > 0 else { return [] }
            if let input = view as? UITextField, input.isEnabled { return [input] }
            if let input = view as? UITextView, input.isEditable { return [input] }
            return view.subviews.flatMap(inputs)
        }
        let fields = inputs(window)
        guard let index = fields.firstIndex(of: field), index + 1 < fields.count else { return false }
        return fields[index + 1].becomeFirstResponder()
    }
}

/// Sheets own a separate hosting surface; observe their window for the lifetime of the presentation.
@MainActor struct InspectorKeyboardDismissArea: UIViewRepresentable {
    func makeUIView(context: Context) -> Surface { Surface() }
    func updateUIView(_ view: Surface, context: Context) {}
    final class Surface: UIView {
        private let dismissal = InspectorKeyboardDismissGesture()
        private weak var attachedWindow: UIWindow?
        override func didMoveToWindow() {
            super.didMoveToWindow()
            attachedWindow?.removeGestureRecognizer(dismissal)
            attachedWindow = window
            window?.addGestureRecognizer(dismissal)
        }
    }
}
