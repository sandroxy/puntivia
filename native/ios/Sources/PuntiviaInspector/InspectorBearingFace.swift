import UIKit

/// The fixed rim catches the light of the interface. The graduated scale and the
/// handset beam rotate independently, without capturing or resampling the map.
@MainActor struct InspectorBearingFace {
    static let half: CGFloat = 86
    let dark: Bool
    private let radius: CGFloat = 76
    static let innerRadius: CGFloat = 59.5

    private func ink(_ hex: Int, _ alpha: CGFloat = 1) -> UIColor {
        UIColor(red: CGFloat(hex >> 16) / 255, green: CGFloat((hex >> 8) & 255) / 255,
                blue: CGFloat(hex & 255) / 255, alpha: alpha)
    }
    private func rect(_ r: CGFloat) -> CGRect { CGRect(x: -r, y: -r, width: 2*r, height: 2*r) }

    private func plate(_ draw: (CGContext) -> Void) -> UIImage {
        let h = Self.half
        return UIGraphicsImageRenderer(size: CGSize(width: 2*h, height: 2*h)).image { renderer in
            let c = renderer.cgContext
            c.translateBy(x: h, y: h)
            draw(c)
        }
    }

    private func blend(_ c: CGContext, _ colors: [UIColor], _ stops: [CGFloat],
                       from: CGPoint = .zero, to: CGPoint? = nil, radius: CGFloat = 0) {
        guard let gradient = CGGradient(colorsSpace: CGColorSpaceCreateDeviceRGB(),
                                        colors: colors.map(\.cgColor) as CFArray, locations: stops) else { return }
        if let to {
            c.drawLinearGradient(gradient, start: from, end: to, options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        } else {
            c.drawRadialGradient(gradient, startCenter: from, startRadius: 0, endCenter: from,
                                 endRadius: radius, options: [])
        }
    }

    private func arc(_ c: CGContext, _ r: CGFloat, _ start: CGFloat, _ end: CGFloat,
                     _ width: CGFloat, _ color: UIColor) {
        c.setLineWidth(width)
        c.setStrokeColor(color.cgColor)
        c.addArc(center: .zero, radius: r, startAngle: (start-90)*CGFloat.pi/180,
                 endAngle: (end-90)*CGFloat.pi/180, clockwise: false)
        c.strokePath()
    }

    func frame() -> UIImage {
        plate { c in
            let lip = Self.innerRadius
            let shadow = dark ? 0x080E19 : 0x28434B
            blend(c, [ink(shadow,0),ink(shadow,0.14),ink(shadow,0)],
                  [0.76,0.90,1], from: .init(x: 0, y: 1.8), radius: 83)
            c.saveGState()
            c.addEllipse(in: rect(radius))
            c.addEllipse(in: rect(lip))
            c.clip(using: .evenOdd)
            blend(c, dark
                ? [ink(0x466077,0.65),ink(0x192B3C,0.66),ink(0x292432,0.57),ink(0x765747,0.50)]
                : [ink(0xE5F7F8,0.82),ink(0xD1E3E4,0.68),ink(0xF3F4E9,0.66),ink(0xE0D8C5,0.74)],
                  [0,0.32,0.74,1], from: .init(x: -31,y: -70), to: .init(x: 31,y: 70))
            blend(c, [ink(0xFFFFFF,0.24),ink(0xFFFFFF,0),ink(0xFFFFFF,0),ink(0xFFFFFF,0.24)],
                  [0.78,0.81,0.97,1],radius: radius)
            c.restoreGState()
            arc(c, radius+0.4,0,360,0.9,ink(shadow,dark ? 0.72 : 0.40))
            arc(c, radius-0.5,0,360,0.8,ink(dark ? 0xF9DABB : 0xFFFFFF,dark ? 0.44 : 0.92))
            arc(c, lip,0,360,0.8,ink(dark ? 0xFFDBB8 : 0x516969,dark ? 0.42 : 0.55))
            arc(c, lip+1,0,360,0.75,ink(0xFFFFFF,dark ? 0.10 : 0.88))
            arc(c, radius-0.5,289,332,0.95,ink(0xFFFFFF,0.70))
            let hue = dark ? 0xFFAA63 : 0xE87D30
            blend(c, [ink(hue,0.04),ink(hue,dark ? 0.36 : 0.13),ink(hue,0.08),ink(hue,0)],
                  [0,0.17,0.49,1],radius: lip)
        }
    }

    func scale() -> UIImage {
        plate { c in
            let lip = Self.innerRadius
            let north = dark ? 0xA0DFFF : 0x216481
            let south = dark ? 0xFFBF87 : 0xB96A34
            c.saveGState()
            c.addEllipse(in: rect(radius)); c.addEllipse(in: rect(lip)); c.clip(using: .evenOdd)
            blend(c, [ink(0x6CC8FA,0.36),ink(0x6CC8FA,0)], [0,1],from: .init(x: 0,y: -radius),radius: 36)
            blend(c, [ink(0xFFAA60,0.22),ink(0xFFAA60,0)], [0,1],from: .init(x: 0,y: radius),radius: 36)
            c.restoreGState()
            c.setLineCap(.round)
            // The two pole marks stay diametrically opposite as the map turns.
            let halfArc: CGFloat = 27
            arc(c, radius-0.2, -halfArc, halfArc, 1.45, ink(north,0.98))
            arc(c, radius-0.2, 180-halfArc, 180+halfArc, 1.45, ink(south,0.86))
            for k in 1..<36 {
                c.rotate(by: .pi / 18)
                let cardinal = k % 9 == 0, major = k % 3 == 0
                let end: CGFloat = cardinal ? 72.5 : major ? 70.5 : 67
                c.setLineWidth(cardinal ? 1.65 : major ? 1.25 : 0.86)
                c.setStrokeColor(ink(dark ? 0xF7F4E9 : 0x193E47,cardinal ? 0.98 : major ? 0.85 : 0.57).cgColor)
                c.move(to: CGPoint(x: 0,y: -63)); c.addLine(to: CGPoint(x: 0,y: -end)); c.strokePath()
            }
        }
    }

    func beam() -> UIImage {
        plate { c in
            let lip = Self.innerRadius
            let warm = dark ? 0xFFAD67 : 0xDB681A
            c.saveGState()
            c.move(to: .zero)
            c.addArc(center: .zero, radius: lip, startAngle: -0.625 * .pi, endAngle: -0.375 * .pi, clockwise: false)
            c.closePath(); c.clip()
            blend(c, [ink(warm,0),ink(warm,dark ? 0.61 : 0.46),ink(warm,dark ? 0.34 : 0.23)],
                  [0.14,0.36,1],radius: lip)
            c.restoreGState()
            blend(c,[ink(warm,0.63),ink(warm,0.20),ink(warm,0)],[0,0.46,1],
                  from: .init(x: 0,y: -66),radius: 20)
            arc(c, lip,-22.5,22.5,1.15,ink(dark ? 0xFFCB92 : 0xB95618,0.85))
            c.setLineJoin(.round)
            c.move(to: CGPoint(x: 0,y: -82)); c.addLine(to: CGPoint(x: 5.5,y: -72))
            c.addLine(to: CGPoint(x: -5.5,y: -72)); c.closePath()
            c.setLineWidth(1)
            c.setStrokeColor(ink(dark ? 0x683416 : 0xFFF9E4,0.98).cgColor)
            c.setFillColor(ink(dark ? 0xFFD399 : 0xC95519).cgColor)
            c.drawPath(using: .fillStroke)
        }
    }

    // Keep the warm edge narrow as it travels. Neither it nor the beam inherits the UI accent.
    func pulseStrokes() -> [(width: CGFloat, color: CGColor)] {
        let glow = dark ? 0xFFAF62 : 0xEB7620
        let core = dark ? 0xFFE1AF : 0xC1591C
        return [(5, ink(glow,0.075).cgColor), (3.2, ink(glow,0.14).cgColor),
                (1.95, ink(glow,0.26).cgColor), (1, ink(core,0.92).cgColor)]
    }
}
