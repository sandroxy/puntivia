import SwiftUI
import UIKit

/// App-owned material. Light falls on the surface, independently of the action colour.
final class InspectorOpticalSurface: UIView {
    enum Kind { case canvas, face, bookmark }
    private let kind: Kind
    private let base = CAGradientLayer()
    private let light = CAGradientLayer()
    private let edge = CAGradientLayer()
    private let stroke = CAShapeLayer()
    private let exchange: InspectorExchange?

    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { exchange?.stop() }
    }

    init(_ kind: Kind, radius: CGFloat, exchange: InspectorExchange? = nil) {
        self.kind = kind
        self.exchange = exchange
        super.init(frame: .zero)
        isUserInteractionEnabled = false
        isAccessibilityElement = false
        layer.cornerRadius = radius
        layer.masksToBounds = true
        base.startPoint = .zero
        base.endPoint = CGPoint(x: kind == .canvas ? 0 : 0.6, y: 1)
        light.type = .radial
        light.startPoint = CGPoint(x: kind == .canvas ? 0 : 0.94, y: 0)
        edge.startPoint = .zero
        edge.endPoint = CGPoint(x: 0.23, y: 1)
        stroke.lineWidth = 0.8
        stroke.fillColor = nil
        stroke.strokeColor = UIColor.white.cgColor
        edge.mask = stroke
        layer.addSublayer(base)
        layer.addSublayer(light)
        if kind != .canvas { layer.addSublayer(edge) }
        exchange?.attach(to: self, stroke: stroke)
        refresh()
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }
    override func traitCollectionDidChange(_ previous: UITraitCollection?) {
        super.traitCollectionDidChange(previous)
        if traitCollection.hasDifferentColorAppearance(comparedTo: previous) { refresh() }
    }
    private func refresh() {
        // An offscreen tab can receive its new appearance only when it is shown.
        // Its gradient and the native text must adopt that appearance in the same frame.
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        defer { CATransaction.commit() }
        let dark = traitCollection.userInterfaceStyle == .dark
        let colors: [UIColor]
        switch kind {
        case .canvas: colors = [.pvEnvironmentTop, .pvCanvas, .pvEnvironmentBottom]
        case .face: colors = [.pvFaceStart, .pvFace, .pvFaceEnd]
        case .bookmark: colors = [.pvSurface, .pvCanvas, .pvEnvironmentBottom]
        }
        base.colors = colors.map { $0.resolvedColor(with: traitCollection).cgColor }
        let tint = (kind == .canvas ? UIColor.pvAmbient : UIColor.themed(0xFFFFFF,0xE5D2A7)).resolvedColor(with: traitCollection)
        light.colors = [tint.withAlphaComponent(dark ? 0.11 : 0.47).cgColor,tint.withAlphaComponent(0).cgColor]
        let outline = UIColor.pvLine.resolvedColor(with: traitCollection)
        edge.colors = [tint.withAlphaComponent(0.72).cgColor,outline.withAlphaComponent(0.55).cgColor,outline.cgColor]
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        CATransaction.begin()
        CATransaction.setDisableActions(true)
        if base.frame != bounds { exchange?.stop() }
        base.frame = bounds
        light.frame = bounds
        light.endPoint = CGPoint(x: kind == .canvas ? 0.72 : 0.28, y: 0.7 * bounds.width / max(1,bounds.height))
        edge.frame = bounds
        stroke.path = UIBezierPath(roundedRect: bounds.insetBy(dx: 0.4, dy: 0.4), cornerRadius: layer.cornerRadius).cgPath
        CATransaction.commit()
    }
}

struct InspectorMaterial: UIViewRepresentable {
    let kind: InspectorOpticalSurface.Kind
    var radius: CGFloat = 0
    var exchange: InspectorExchange? = nil
    func makeUIView(context: Context) -> InspectorOpticalSurface {
        InspectorOpticalSurface(kind, radius: radius, exchange: exchange)
    }
    func updateUIView(_ uiView: InspectorOpticalSurface, context: Context) {}
}

/// Marks are built in their own bounds and contain no map or measured data.
struct InspectorEngraving: View {
    enum Kind { case gauge, grid, pin, path, track, shapes, globe, blocks, radius, point, line, polygon, circle }
    let kind: Kind
    var body: some View {
        Canvas { context, size in
            let w = size.width, y = size.height / 2
            let ink = GraphicsContext.Shading.color(Color(uiColor: .pvEtch))
            func line(_ points: [CGPoint]) {
                var path = Path()
                path.addLines(points)
                context.stroke(path, with: ink, lineWidth: 0.75)
            }
            func dot(_ x: CGFloat, _ y: CGFloat, _ r: CGFloat, solid: Bool = false) {
                let circle = Path(ellipseIn: CGRect(x: x-r, y: y-r, width: r*2, height: r*2))
                if solid { context.fill(circle, with: ink) }
                else { context.stroke(circle, with: ink, lineWidth: 0.75) }
            }
            switch kind {
            case .gauge, .globe:
                let globe = kind == .globe, r = w * (globe ? 0.385 : 0.4)
                context.translateBy(x: w / 2, y: globe ? y : size.height * 0.78)
                if globe { context.rotate(by: .degrees(-26)) }
                context.opacity = globe ? 0.84 : 0.58
                var arc = Path()
                arc.addArc(center: .zero, radius: r, startAngle: .degrees(180), endAngle: .degrees(globe ? 540 : 360), clockwise: false)
                context.stroke(arc, with: ink, lineWidth: 0.75)
                for i in 0..<(globe ? 72 : 25) {
                    let angle = Double(i) * (globe ? 5 : 7.5) * .pi / 180
                    let x = CGFloat(-cos(angle)), z = CGFloat(-sin(angle)), inner = r + (i % 6 == 0 ? -5 : 2)
                    line([CGPoint(x: (r+4)*x, y: (r+4)*z),CGPoint(x: inner*x, y: inner*z)])
                }
                if globe {
                    for scale in [CGSize(width: 0.45,height: 1),CGSize(width: 1,height: 0.42)] {
                        let a = r*scale.width, b = r*scale.height
                        context.stroke(Path(ellipseIn: CGRect(x: -a,y: -b,width: 2*a,height: 2*b)), with: ink, lineWidth: 0.75)
                    }
                    line([.init(x: 0,y: -r-7),.init(x: 0,y: r+7)])
                    line([.init(x: -r-7,y: 0),.init(x: r+7,y: 0)])
                    dot(r*0.48,0,3,solid: true)
                } else {
                    var inner = Path()
                    inner.addArc(center: .zero,radius: r*0.55,startAngle: .degrees(180),endAngle: .degrees(360),clockwise: false)
                    context.stroke(inner, with: ink, lineWidth: 0.75)
                    line([.zero,.init(x: r*0.48, y: -r*0.65)])
                    context.opacity = 1
                    dot(0,0,2.4,solid: true)
                }
            case .radius:
                context.translateBy(x: w/2, y: y)
                context.scaleBy(x: w/96, y: w/96)
                context.opacity = 0.38
                dot(0,0,12)
                dot(0,0,24)
                context.opacity = 0.7
                dot(0,0,36)
                for i in 0..<36 {
                    line([CGPoint(x: 38, y: 0), CGPoint(x: i % 9 == 0 ? 43 : 40, y: 0)])
                    context.rotate(by: .degrees(10))
                }
                context.opacity = 1
                context.rotate(by: .degrees(-30))
                line([.zero, CGPoint(x: 36, y: 0)])
                dot(0,0,2.5,solid: true)
                dot(36,0,2,solid: true)
            case .blocks:
                context.translateBy(x: w/2, y: y + w*0.09)
                context.scaleBy(x: w/100, y: w/100)
                context.opacity = 0.45
                line([.init(x: 0,y: -23),.init(x: 48,y: 1),.init(x: 0,y: 25),.init(x: -48,y: 1),.init(x: 0,y: -23)])
                line([.init(x: -48,y: 5),.init(x: 0,y: 29),.init(x: 48,y: 5)])
                line([.init(x: -24,y: -11),.init(x: 24,y: 13)])
                line([.init(x: -24,y: 13),.init(x: 24,y: -11)])
                context.opacity = 0.82
                func building(_ x: CGFloat, _ y: CGFloat, _ height: CGFloat) {
                    let top = y - height
                    line([.init(x: x-14,y: top),.init(x: x,y: top-7),.init(x: x+14,y: top),
                          .init(x: x+14,y: y),.init(x: x,y: y+7),.init(x: x-14,y: y),.init(x: x-14,y: top)])
                    line([.init(x: x-14,y: top),.init(x: x,y: top+7),.init(x: x+14,y: top)])
                    line([.init(x: x,y: top+7),.init(x: x,y: y+7)])
                }
                building(-22,0,13)
                building(0,11,8)
                building(22,0,19)
                context.opacity = 1
                line([.init(x: 0,y: -32),.init(x: 0,y: -13)])
                dot(0,-32,3.5,solid: true)
                context.opacity = 0.47
                dot(0,-32,7)
            case .grid:
                context.opacity = 0.64
                for i in 0..<8 {
                    let x = 7 + CGFloat(i)*7
                    line([.init(x: x,y: y-5),.init(x: x-2,y: y-1)])
                }
                line([.init(x: 0,y: y+12),.init(x: w-6,y: y+12)])
            case .pin, .path:
                let end = w-10
                dot(6,y+2,2,solid: true)
                if kind == .pin {
                    line([.init(x: 6,y: y+2),.init(x: end-4,y: y+2)])
                    dot(end,y+2,4)
                    line([.init(x: end,y: y-5),.init(x: end,y: y-1)])
                    line([.init(x: end,y: y+5),.init(x: end,y: y+9)])
                    line([.init(x: end+3,y: y+2),.init(x: end+7,y: y+2)])
                } else {
                    line([.init(x: 6,y: y+2),.init(x: w*0.34,y: y+2),.init(x: w*0.435,y: y-4),.init(x: end-3,y: y-4)])
                    dot(end,y-4,3)
                }
            case .track:
                dot(5,y+8,2,solid: true)
                line([CGPoint(x: 5,y: y+8), CGPoint(x: w*0.32,y: y+8),
                      CGPoint(x: w*0.51,y: y-6),CGPoint(x: w-10,y: y-6)])
                dot(w-8,y-6,5); dot(w-8,y-6,1.8,solid: true)
                for i in 0..<8 {
                    let x = w*0.53 + CGFloat(i)*4
                    line([CGPoint(x:x,y:y+9),CGPoint(x:x,y:y+(i%3 == 0 ? 2 : 6))])
                }
            case .point:
                dot(w/2, y, 2.5, solid: true)
                dot(w/2, y, 7)
            case .line:
                let points = [CGPoint(x: 2, y: y+5), CGPoint(x: 10, y: y-6), CGPoint(x: 21, y: y)]
                line(points)
                for point in points { dot(point.x, point.y, 1.6, solid: true) }
            case .polygon:
                line([.init(x: 3, y: y-8), .init(x: 18, y: y-5), .init(x: 21, y: y+7),
                      .init(x: 6, y: y+9), .init(x: 3, y: y-8)])
                dot(3, y-8, 1.6, solid: true)
                dot(21, y+7, 1.6, solid: true)
            case .circle:
                dot(w/2, y, 9)
                dot(w/2, y, 1.5, solid: true)
                line([.init(x: w/2, y: y), .init(x: w/2+9, y: y)])
            case .shapes:
                context.scaleBy(x: min(1,w/165), y: 1)
                dot(9,y,2,solid: true)
                line([.init(x: 30,y: y+3),.init(x: 45,y: y-10),.init(x: 61,y: y)])
                line([.init(x: 80,y: y-10),.init(x: 101,y: y-6),.init(x: 107,y: y+11),.init(x: 80,y: y+7),.init(x: 80,y: y-10)])
                dot(136,y,11)
                line([.init(x: 121,y: y),.init(x: 151,y: y)])
                line([.init(x: 136,y: y-15),.init(x: 136,y: y+15)])
            }
        }.accessibilityHidden(true)
    }
}
