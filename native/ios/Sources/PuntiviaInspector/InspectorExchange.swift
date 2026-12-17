import SwiftUI
import UIKit

/// A half-turn sends one soft reflection through the material underneath the endpoints.
/// Only the surface and its rim animate. The labels and the button's hit area stay put.
@MainActor final class InspectorExchange {
    static let turnDuration = 0.32
    private static let duration = 0.855
    private static let reach: CGFloat = 460
    private static let steps = Int(ceil(duration * 60))

    private weak var panel: UIView?
    private weak var rim: CAShapeLayer?
    private var contour: CAShapeLayer?
    private var reflection: CAGradientLayer?

    func attach(to panel: UIView, stroke: CAShapeLayer) {
        stop()
        self.panel = panel
        rim = stroke
    }

    func stop() {
        guard let contour else { return }
        self.contour = nil
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if panel?.layer.mask === contour { panel?.layer.mask = nil }
        contour.removeAllAnimations()
        reflection?.removeFromSuperlayer()
        reflection = nil
        rim?.removeAnimation(forKey: "exchange")
        CATransaction.commit()
    }

    /// Both the highlight and the flex arrive 125 ms into the turn, then travel at 1020 pt/s.
    private static func age(_ time: Double, distance: CGFloat) -> Double {
        time - 0.125 - Double(distance) / 1020
    }

    private static let darkColors = colors(dark: true)
    private static let lightColors = colors(dark: false)

    private static func colors(dark: Bool) -> [[CGColor]] {
        let tint = dark ? UIColor(red: 1, green: 247/255, blue: 230/255, alpha: 1) : .white
        let palette = (0...255).map { tint.withAlphaComponent(CGFloat($0) / 255).cgColor }
        func smooth(_ value: Double) -> Double {
            let x = min(1, max(0, value))
            return x * x * (3 - 2 * x)
        }
        return (0...steps).map { index in
            let time = duration * Double(index) / Double(steps)
            let fade = smooth((duration - time) / 0.09)
            return (0..<64).map { sample in
                let fraction = Double(sample) / 63
                let local = age(time, distance: reach * fraction)
                let crest = smooth(local / 0.118) * smooth((0.345 - local) / 0.252)
                let alpha = crest * (1 - smooth(fraction) * 0.45) * fade * (dark ? 0.20 : 0.83)
                return palette[Int((255 * alpha).rounded())]
            }
        }
    }

    private func animation(_ property: String, _ frames: [Any]) -> CAKeyframeAnimation {
        let animation = CAKeyframeAnimation(keyPath: property)
        animation.values = frames
        animation.duration = Self.duration
        return animation
    }

    func play(from key: UIView) {
        stop()
        guard let panel, let rim, let window = key.window, panel.window === window,
              !panel.bounds.isEmpty, !UIAccessibility.isReduceMotionEnabled else { return }
        let center = key.convert(CGPoint(x: key.bounds.midX, y: key.bounds.midY), to: panel)
        let width = panel.bounds.width, height = panel.bounds.height
        let scale = max(1, width / 400)
        let points = outline(panel.bounds, radius: panel.layer.cornerRadius).map { point in
            let x = point.x - center.x, y = point.y - center.y
            return (x, y, hypot(x, y) / scale)
        }
        let paths = (0...Self.steps).map { index -> CGPath in
            let time = Self.duration * Double(index) / Double(Self.steps)
            let path = CGMutablePath()
            let positions = points.map { dx, dy, distance in
                let age = Self.age(time, distance: distance)
                let shift = age <= 0 ? 0 : 10.5 * sin(17 * age) * exp(-9 * age)
                let gain = 1 - CGFloat(shift) / max(1, distance)
                return CGPoint(x: center.x + dx * gain, y: center.y + dy * gain)
            }
            path.addLines(between: positions)
            path.closeSubpath()
            return path
        }
        let colors = panel.traitCollection.userInterfaceStyle == .dark ? Self.darkColors : Self.lightColors
        let contour = CAShapeLayer()
        let front = CAGradientLayer()
        self.contour = contour
        reflection = front
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        CATransaction.setCompletionBlock { [weak self, weak contour] in
            MainActor.assumeIsolated {
                // Completion of an interrupted turn cannot clear a newer one.
                guard let self, let contour, self.contour === contour else { return }
                self.stop()
            }
        }
        contour.frame = panel.bounds
        contour.path = paths.first
        panel.layer.mask = contour
        let outline = animation("path", paths)
        contour.add(outline, forKey: "exchange")
        rim.add(outline, forKey: "exchange")
        front.type = .radial
        front.frame = panel.bounds
        front.startPoint = CGPoint(x: center.x / width, y: center.y / height)
        let reach = Self.reach * scale
        front.endPoint = CGPoint(x: (center.x + reach) / width, y: (center.y + reach) / height)
        front.colors = colors[0]
        panel.layer.addSublayer(front)
        front.add(animation("colors", colors), forKey: "reflection")
        CATransaction.commit()
    }

    private func outline(_ bounds: CGRect, radius: CGFloat) -> [CGPoint] {
        let w = bounds.width, h = bounds.height, r = min(radius, min(w, h) / 2)
        let corners = [CGPoint(x: w-r, y: r), CGPoint(x: w-r, y: h-r),
                       CGPoint(x: r, y: h-r), CGPoint(x: r, y: r)]
        var points: [CGPoint] = []
        for j in 0..<4 {
            let angle = CGFloat(j-1) * .pi / 2
            for k in 0..<12 {
                let a = angle + CGFloat(k) * .pi / 24
                points.append(.init(x: corners[j].x + r*cos(a), y: corners[j].y + r*sin(a)))
            }
            let first = corners[j], last = corners[(j + 1) % 4]
            let a = angle + .pi/2
            let count = max(1, Int(ceil(hypot(last.x-first.x, last.y-first.y) / 3.2)))
            for k in 0..<count {
                let t = CGFloat(k) / CGFloat(count)
                points.append(.init(x: first.x + r*cos(a) + (last.x-first.x)*t,
                                    y: first.y + r*sin(a) + (last.y-first.y)*t))
            }
        }
        return points
    }
}

/// The control itself never animates or changes bounds. Only its noninteractive
/// face and glyph move, so another tap can arrive mid-rotation.
@MainActor struct InspectorExchangeKey: UIViewRepresentable {
    let id: String
    let horizontal: Bool
    let label: String
    let exchange: InspectorExchange
    let perform: () -> Void
    @Environment(\.isEnabled) private var enabled
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    func makeUIView(context: Context) -> Key { Key() }
    func updateUIView(_ key: Key, context: Context) {
        key.accessibilityIdentifier = "puntivia." + id
        key.accessibilityLabel = label
        key.motion = exchange
        key.isEnabled = enabled
        key.reduceMotion = reduceMotion
        key.performSwap = perform
        key.setAxis(horizontal: horizontal)
    }

    final class Key: UIButton {
        private let face = UIView()
        private let glyph = UIImageView()
        private var axis: Bool?
        weak var motion: InspectorExchange?
        var reduceMotion = false
        var performSwap: (() -> Void)?

        init() {
            super.init(frame: .zero)
            face.isUserInteractionEnabled = false
            face.layer.borderWidth = 0.8
            glyph.contentMode = .center
            face.addSubview(glyph)
            addSubview(face)
            addAction(UIAction { [weak self] _ in self?.exchange() }, for: .touchUpInside)
            applyPalette()
        }
        @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

        func setAxis(horizontal: Bool) {
            guard axis != horizontal else { return }
            glyph.layer.removeAnimation(forKey: "exchange")
            axis = horizontal
            let name = horizontal ? "arrow.left.arrow.right" : "arrow.up.arrow.down"
            glyph.image = UIImage(systemName: name, withConfiguration: UIImage.SymbolConfiguration(pointSize: 20, weight: .medium))
        }
        override func layoutSubviews() {
            super.layoutSubviews()
            face.bounds = bounds
            face.center = CGPoint(x: bounds.midX, y: bounds.midY)
            face.layer.cornerRadius = min(bounds.width, bounds.height) / 2
            glyph.bounds = face.bounds
            glyph.center = face.center
        }
        override var isEnabled: Bool {
            didSet { if oldValue != isEnabled { applyPalette() } }
        }
        private func applyPalette() {
            face.backgroundColor = isEnabled ? .pvOnFaceFill : .pvDisabledFill
            glyph.tintColor = isEnabled ? .pvInk : .pvDisabledInk
            face.layer.borderColor = UIColor.pvInk.resolvedColor(with: traitCollection).withAlphaComponent(0.13).cgColor
        }
        override func traitCollectionDidChange(_ previous: UITraitCollection?) {
            super.traitCollectionDidChange(previous)
            if traitCollection.hasDifferentColorAppearance(comparedTo: previous) { applyPalette() }
        }
        override var isHighlighted: Bool {
            didSet {
                guard isHighlighted != oldValue else { return }
                let down = isHighlighted && isEnabled
                UIView.animate(withDuration: reduceMotion ? 0 : 0.10, delay: 0,
                               options: [.beginFromCurrentState, .allowUserInteraction, .curveEaseOut]) {
                    self.face.transform = down && !self.reduceMotion ? CGAffineTransform(scaleX: 0.965, y: 0.965) : .identity
                    self.face.alpha = down && self.reduceMotion ? 0.76 : 1
                }
            }
        }
        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window == nil { glyph.layer.removeAnimation(forKey: "exchange") }
        }

        private func exchange() {
            guard isEnabled else { return }
            if reduceMotion || UIAccessibility.isReduceMotionEnabled {
                glyph.layer.removeAnimation(forKey: "exchange")
                motion?.stop()
            } else {
                let turn = CABasicAnimation(keyPath: "transform.rotation.z")
                let current = glyph.layer.presentation()?.affineTransform() ?? .identity
                turn.fromValue = atan2(current.b, current.a)
                turn.toValue = Double.pi
                turn.duration = InspectorExchange.turnDuration
                turn.timingFunction = CAMediaTimingFunction(controlPoints: 0.33, 0, 0.67, 1)
                glyph.layer.add(turn, forKey: "exchange")
                motion?.play(from: self)
            }
            performSwap?()
        }
    }
}
