import UIKit

/// A screen-space index around the SDK marker. It carries no accuracy, range or heading information.
final class InspectorReticle: UIView {
    private static let radius: CGFloat = 71
    private let engraving = UIBezierPath()
    init() {
        super.init(frame: CGRect(x: 0, y: 0, width: Self.radius * 2, height: Self.radius * 2))
        isOpaque = false
        isHidden = true
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        for radius: CGFloat in [26, 58] {
            engraving.append(UIBezierPath(ovalIn: CGRect(x: -radius,y: -radius,width: 2*radius,height: 2*radius)))
        }
        for i in 0..<60 {
            let angle = CGFloat(i) * .pi / 30
            let start: CGFloat = i % 15 == 0 ? 42 : i % 5 == 0 ? 46 : 49
            let end: CGFloat = i % 15 == 0 ? 70 : 52
            engraving.move(to: CGPoint(x: start*cos(angle),y: start*sin(angle)))
            engraving.addLine(to: CGPoint(x: end*cos(angle),y: end*sin(angle)))
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
    func place(at point: CGPoint?, visibleArea: CGRect) {
        guard let point, visibleArea.width >= bounds.width, visibleArea.height >= bounds.height,
              visibleArea.insetBy(dx: Self.radius,dy: Self.radius).contains(point) else {
            isHidden = true
            return
        }
        center = point
        isHidden = false
    }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) { setNeedsDisplay() }
    }
    override func draw(_ rect: CGRect) {
        guard let context = UIGraphicsGetCurrentContext() else { return }
        context.translateBy(x: Self.radius,y: Self.radius)
        let ink = UIColor.pvEtch.resolvedColor(with: traitCollection)
        let clear = ink.withAlphaComponent(0).cgColor
        let colors = [clear,ink.withAlphaComponent(0.22).cgColor,clear] as CFArray
        if let glow = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),colors: colors,locations: [0,0.46,1]) {
            context.drawRadialGradient(glow,startCenter: .zero,startRadius: 0,endCenter: .zero,endRadius: 64,options: [])
        }
        UIColor.black.withAlphaComponent(0.4).setStroke()
        engraving.lineWidth = 1.75
        engraving.stroke()
        ink.setStroke()
        engraving.lineWidth = 0.85
        engraving.stroke()
    }
}
