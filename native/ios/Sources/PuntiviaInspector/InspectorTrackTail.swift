import UIKit

/// The wake belongs to the played interval. Its head stays on the seek position, even at a section cut.
@MainActor enum InspectorTrackTail {
    private static let length: CGFloat = 60
    private static let day = texture(dark: false)
    private static let night = texture(dark: true)

    static func draw(from start: CGFloat, to x: CGFloat, at y: CGFloat, dark: Bool) {
        let span = min(length, x - start)
        guard span > 0 else { return }
        let image = dark ? night : day
        let frame = CGRect(x: x - span, y: y - image.size.height / 2,
                           width: span * image.size.width / length, height: image.size.height)
        image.draw(in: frame, blendMode: .normal, alpha: min(1, span / 26))
    }

    static func headColor(played: CGFloat, dark: Bool) -> UIColor {
        // A short wake has too little contrast for a white tip on a light surface.
        let t = dark ? 1 : min(1, max(0, played / 26))
        return UIColor(red: (186 + 69*t)/255, green: (105 + 149*t)/255, blue: (24 + 225*t)/255, alpha: 1)
    }

    // Sample once per appearance at 3x. The same falloff is used on Android.
    private static func texture(dark: Bool) -> UIImage {
        func smooth(_ value: Double) -> Double {
            let t = min(1, max(0, value))
            return t*t*(3 - 2*t)
        }
        let scale = 3, width = (Int(length) + 3)*scale, height = 20*scale
        var pixels = [UInt8](repeating: 0, count: width*height*4)
        for column in 0..<width {
            let back = Double(length) - (Double(column) + 0.5)/Double(scale)
            // On a pale rail the light opens out behind the tip, leaving the core sharp.
            let spread = dark ? 1.15 + 2.28*smooth((back + 5)/40) : 1.26 + 3.60*smooth((back + 1)/32)
            let glow = dark ? smooth((58 - back)/41) * (0.74*smooth((back + 1.6)/14))
                            : smooth((58 - back)/38) * (0.50*smooth((back + 2)/15))
            let strength = smooth((49 - back)/39)
            // Let the rail warm to gold before reaching ivory. The halo has no separate contour.
            let ivory = dark ? 1 : smooth((36 - back)/28)
            for row in 0..<height {
                let y = abs((Double(row) + 0.5)/Double(scale) - 10)
                let radius = back < 0 ? hypot(y, back) : y
                let core = strength*smooth((1.73 - radius)/0.43)
                // Feather the wider daylight halo to zero before reaching the texture boundary.
                let falloff = dark ? 1 : smooth((10 - y)/4)
                let haze = (1 - core)*glow*exp(-0.5*y*y/(spread*spread))*falloff
                let k = 4*(row*width + column)
                pixels[k]   = UInt8((255*core + (dark ? 255 : 228)*haze).rounded())
                pixels[k+1] = UInt8(((191 + 63*ivory)*core + (dark ? 237 : 151)*haze).rounded())
                pixels[k+2] = UInt8(((98 + 151*ivory)*core + (dark ? 205 : 63)*haze).rounded())
                pixels[k+3] = UInt8(((core + haze)*255).rounded())
            }
        }
        let source = CGDataProvider(data: Data(pixels) as CFData)!
        let image = CGImage(width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32,
                            bytesPerRow: width*4, space: CGColorSpaceCreateDeviceRGB(),
                            bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue),
                            provider: source, decode: nil, shouldInterpolate: true, intent: .defaultIntent)!
        return UIImage(cgImage: image, scale: CGFloat(scale), orientation: .up)
    }
}
