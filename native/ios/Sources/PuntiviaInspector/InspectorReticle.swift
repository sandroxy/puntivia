import UIKit

/// A screen-space bearing scale around the existing device point. Only the map
/// owns the geographic accuracy circle. This view never handles map gestures.
@MainActor final class InspectorReticle: UIView {
    private let face = UIImageView(), scale = UIImageView(), beam = UIImageView()
    private let pulse = UIView()
    private let north = UILabel()
    private let highlights = (0..<5).map { _ in UIView() }
    private var target: Double?, shown: Double?
    private var northAngle: Double = 0
    private var clock: CADisplayLink?
    private var lastFrame: CFTimeInterval = 0
    private var dark: Bool?
    private static let half = InspectorBearingFace.half

    init() {
        super.init(frame: CGRect(x: 0, y: 0, width: Self.half*2, height: Self.half*2))
        isHidden = true
        isUserInteractionEnabled = false
        accessibilityElementsHidden = true
        for layer in [face, pulse, scale, beam] { layer.frame = bounds; addSubview(layer) }
        beam.isHidden = true
        for mark in highlights { scale.addSubview(mark); mark.isHidden = true }
        north.text = "N"
        north.font = .monospacedSystemFont(ofSize: 10, weight: .bold)
        north.textAlignment = .center
        north.frame = CGRect(x: Self.half - 8, y: Self.half - 75, width: 16, height: 16)
        scale.addSubview(north)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    private func prepare() {
        let night = traitCollection.userInterfaceStyle == .dark
        guard dark != night else { return }
        dark = night
        let art = InspectorBearingFace(dark: night)
        face.image = art.frame()
        scale.image = art.scale()
        beam.image = art.beam()
        pulse.layer.sublayers?.forEach { $0.removeFromSuperlayer() }
        for stroke in art.pulseStrokes() {
            let ring = CAShapeLayer()
            ring.frame = pulse.bounds
            ring.contentsScale = traitCollection.displayScale
            ring.fillColor = nil
            ring.lineWidth = stroke.width
            ring.strokeColor = stroke.color
            ring.opacity = 0
            pulse.layer.addSublayer(ring)
        }
        north.textColor = night ? UIColor(red: 0.76, green: 0.92, blue: 1, alpha: 1)
                                : UIColor(red: 0.05, green: 0.29, blue: 0.4, alpha: 1)
        for mark in highlights {
            mark.backgroundColor = night ? UIColor(red: 1, green: 0.84, blue: 0.60, alpha: 1)
                                         : UIColor(red: 0.71, green: 0.29, blue: 0.05, alpha: 1)
        }
    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if !isHidden { prepare() }
    }

    func hide() {
        guard !isHidden else { return }
        isHidden = true
        pulse.layer.sublayers?.forEach { $0.removeAnimation(forKey: "arrival") }
        setHeading(nil)
    }
    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { hide() }
    }

    // Move with the SDK annotation. Screen coordinates decide only whether the
    // complete scale fits between the controls, never its position.
    func attach(to marker: UIView) {
        if superview !== marker { marker.addSubview(self) }
        let origin = CGPoint(x: marker.bounds.midX, y: marker.bounds.midY)
        if center != origin { center = origin }
    }

    func update(in viewport: UIView, visibleArea: CGRect, northAngle: Double?) {
        guard let northAngle, northAngle.isFinite, isDescendant(of: viewport),
              visibleArea.contains(convert(bounds, to: viewport)) else { hide(); return }
        if isHidden { prepare(); isHidden = false }
        guard northAngle != self.northAngle else { return }
        self.northAngle = northAngle
        let turn = CGAffineTransform(rotationAngle: northAngle * .pi / 180)
        scale.transform = turn
        north.transform = turn.inverted()
        if let shown { rotateBeam(shown) }
    }

    func signalFix() {
        guard !isHidden, !UIAccessibility.isReduceMotionEnabled else { return }
        // Animate the path, never the line width. Stop the light at the inner lip.
        func circle(_ radius: CGFloat) -> CGPath {
            let inset = Self.half - radius
            return CGPath(ellipseIn: pulse.bounds.insetBy(dx: inset, dy: inset), transform: nil)
        }
        let duration = 0.66
        let spread = CABasicAnimation(keyPath: "path")
        spread.fromValue = circle(10.5)
        spread.toValue = circle(InspectorBearingFace.innerRadius)
        spread.duration = duration
        spread.timingFunction = CAMediaTimingFunction(name: .easeOut)
        let gain = CAKeyframeAnimation(keyPath: "opacity")
        gain.values = [0, 0.92, 0.64, 0]
        gain.keyTimes = [0, 0.17, 0.53, 1]
        gain.duration = duration
        let group = CAAnimationGroup()
        group.duration = duration
        group.animations = [spread, gain]
        pulse.layer.sublayers?.forEach { $0.add(group, forKey: "arrival") }
    }

    // Filter only the visual angle. A map gesture moves the whole scale immediately.
    func setHeading(_ value: Double?) {
        guard value != target else { return }
        target = value
        guard let value else {
            stopClock()
            shown = nil
            beam.isHidden = true
            for mark in highlights { mark.isHidden = true }
            return
        }
        beam.isHidden = false
        if shown == nil || UIAccessibility.isReduceMotionEnabled || window == nil {
            stopClock()
            show(value)
        } else if clock == nil {
            lastFrame = CACurrentMediaTime()
            clock = CADisplayLink(target: self, selector: #selector(advance))
            clock?.add(to: .main, forMode: .common)
        }
    }
    private func stopClock() {
        clock?.invalidate()
        clock = nil
    }
    @objc private func advance(_ link: CADisplayLink) {
        guard let target, let shown, !isHidden else { stopClock(); return }
        let dt = max(0, link.targetTimestamp - lastFrame)
        lastFrame = link.targetTimestamp
        let next = UIAccessibility.isReduceMotionEnabled
            ? target : Self.nextHeading(from: shown, to: target, elapsed: dt)
        show(next)
        if next == target { stopClock() }
    }
    // Keep the angle continuous across north until the beam settles on the sensor reading.
    static func nextHeading(from shown: Double, to target: Double, elapsed: TimeInterval) -> Double {
        let gap = (target - shown).remainder(dividingBy: 360)
        if abs(gap) < 0.12 { return target }
        return shown + gap * (1 - exp(-elapsed / 0.055))
    }
    private func rotateBeam(_ value: Double) {
        beam.transform = CGAffineTransform(rotationAngle: (northAngle + value) * .pi / 180)
    }
    private func show(_ value: Double) {
        shown = value
        rotateBeam(value)
        let closest = Int((value / 10).rounded())
        for (index, mark) in highlights.enumerated() {
            let tick = closest + index - 2
            let delta = abs(Double(tick * 10) - value)
            mark.isHidden = tick % 36 == 0 || delta >= 23
            if mark.isHidden { continue }
            let angle = Double(tick) * .pi / 18
            let length: CGFloat = tick % 9 == 0 ? 9.5 : tick % 3 == 0 ? 7.5 : 4
            let r = 63 + length / 2
            mark.bounds = CGRect(x: 0,y: 0,width: 1.7,height: length + 1)
            mark.layer.cornerRadius = 0.85
            mark.center = CGPoint(x: Self.half + sin(angle)*r,y: Self.half - cos(angle)*r)
            mark.transform = CGAffineTransform(rotationAngle: angle)
            mark.alpha = 1 - pow(delta / 23, 2)
        }
    }
}
