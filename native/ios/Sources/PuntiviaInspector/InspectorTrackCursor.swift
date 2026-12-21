import UIKit

/// The tip follows the recorded path. The center stays on the projected coordinate.
@MainActor final class InspectorTrackCursor {
    struct Pose {
        var angle: CGFloat = 0
        var reach: CGFloat = 0

        /// A seek and normal playback at the same time must agree, including after a camera change.
        static func resolve(_ track: InspectorTrack, projected: [CGPoint], index: Int, progressMs: Int64) -> Self {
            let stops = track.stops
            func connected(_ i: Int) -> Bool {
                i >= 0 && i + 1 < stops.count && stops[i].section == stops[i + 1].section
            }
            func vector(_ i: Int) -> (angle: CGFloat, length: CGFloat) {
                let dx = projected[i + 1].x - projected[i].x
                let dy = projected[i + 1].y - projected[i].y
                return (atan2(dx, -dy), hypot(dx, dy))
            }

            // At a section end use its incoming edge. Never point across a gap.
            let i = connected(index) ? index : index - 1
            guard connected(i) else { return Self() }
            let edge = vector(i)
            // Only the silhouette responds to screen distance. Keep every recorded point.
            var reach = ease((edge.length - 2) / 6)
            guard reach > 0 else { return Self() }
            let span = CGFloat(stops[i + 1].progressMs - stops[i].progressMs)
            let elapsed = CGFloat(progressMs - stops[i].progressMs)
            // Limit turns to 160 ms, a third of the edge and 16 pt of travel.
            let window = min(160, span * 0.32, span * 16 / edge.length)
            var angle = edge.angle
            func turn(_ other: CGFloat) -> CGFloat {
                let delta = other - edge.angle
                return atan2(sin(delta), cos(delta))
            }
            if elapsed < window, connected(i - 1) {
                let previous = vector(i - 1)
                if previous.length <= 2 || abs(turn(previous.angle)) > 2.65 {
                    reach *= ease(elapsed / window)
                }
            }
            if span - elapsed < window, connected(i + 1) {
                let next = vector(i + 1)
                let phase = ease(1 - (span - elapsed) / window)
                let delta = turn(next.angle)
                // A stop or near reversal has no unambiguous side to turn through.
                if next.length <= 2 || abs(delta) > 2.65 {
                    reach *= 1 - phase
                } else {
                    angle += delta * phase
                }
            }
            return Self(angle: angle, reach: reach)
        }
    }

    // Fade within measured time only. A paused frame or manual step always shows the full marker.
    nonisolated static func visibility(_ track: InspectorTrack, index: Int, progress: Int64, rate: Int) -> CGFloat {
        guard rate > 0, track.hasGaps, let playback = track.playback else { return 1 }
        let section = track.stops[index].section
        let left = section > 0 ? track.cuts[section-1] : nil
        let right = section < track.cuts.count ? track.cuts[section] : nil
        let start = left.map { track.stops[$0].progressMs } ?? 0
        let end = right.map { track.stops[$0].progressMs } ?? playback.durationMs
        let window = min(CGFloat(165*rate),CGFloat(end-start)*0.3)
        if let left, CGFloat(progress-start) < window, track.displacesAcrossGap(left) {
            return ease(CGFloat(progress-start)/window)
        }
        if let right, CGFloat(end-progress) < window, track.displacesAcrossGap(right) {
            return ease(CGFloat(end-progress)/window)
        }
        return 1
    }

    nonisolated private static func ease(_ fraction: CGFloat) -> CGFloat {
        let k = max(0, min(1, fraction))
        return k * k * (3 - 2 * k)
    }

    private struct Material {
        let dark: Bool
        let halo: CGGradient
        let surface: CGGradient

        init(dark: Bool) {
            self.dark = dark
            let colors = dark ? [0xc7ffff, 0x73e8ed, 0x36afbe] : [0x1098a4, 0x006b79, 0x004256]
            func rgb(_ value: Int) -> CGColor {
                UIColor(red: CGFloat(value >> 16) / 255, green: CGFloat(value >> 8 & 255) / 255,
                        blue: CGFloat(value & 255) / 255, alpha: 1).cgColor
            }
            let space = CGColorSpaceCreateDeviceRGB()
            surface = CGGradient(colorsSpace: space, colors: colors.map(rgb) as CFArray, locations: [0, 0.54, 1])!
            let glow = dark ? UIColor(red: 0.27, green: 0.93, blue: 1, alpha: 1)
                            : UIColor(red: 0, green: 0.40, blue: 0.49, alpha: 1)
            let shades = [CGFloat(0.24), 0.18, 0].map { glow.withAlphaComponent($0).cgColor }
            halo = CGGradient(colorsSpace: space, colors: shades as CFArray, locations: [0, 0.47, 1])!
        }
    }

    private var material: Material?
    private let outline = UIBezierPath()
    private var lastReach: CGFloat = -1

    // Extend the upper half of the circle, keeping its other half anchored at the sample.
    private func updateOutline(_ reach: CGFloat) {
        guard reach != lastReach else { return }
        lastReach = reach
        let tip = -11 - 10 * reach
        let shoulder = 6.075 - 3.875 * reach
        let side = -6.075 + 0.875 * reach
        outline.removeAllPoints()
        outline.move(to: CGPoint(x: 0, y: tip))
        outline.addCurve(to: CGPoint(x: 11, y: 0), controlPoint1: CGPoint(x: shoulder, y: tip),
                         controlPoint2: CGPoint(x: 11, y: side))
        outline.addCurve(to: CGPoint(x: 0, y: 11), controlPoint1: CGPoint(x: 11, y: 6.075),
                         controlPoint2: CGPoint(x: 6.075, y: 11))
        outline.addCurve(to: CGPoint(x: -11, y: 0), controlPoint1: CGPoint(x: -6.075, y: 11),
                         controlPoint2: CGPoint(x: -11, y: 6.075))
        outline.addCurve(to: CGPoint(x: 0, y: tip), controlPoint1: CGPoint(x: -11, y: side),
                         controlPoint2: CGPoint(x: -shoulder, y: tip))
        outline.close()
    }

    func draw(_ context: CGContext, at point: CGPoint, pose: Pose, ink: UIColor, edge: UIColor, dark: Bool,
              visibility: CGFloat = 1) {
        guard visibility > 0 else { return }
        if material?.dark != dark { material = Material(dark: dark) }
        guard let material else { return }
        updateOutline(pose.reach * Self.ease((visibility - 0.34) / 0.66))
        context.saveGState()
        context.translateBy(x: point.x, y: point.y)
        if visibility < 1 {
            context.setAlpha(visibility)
            context.beginTransparencyLayer(in: CGRect(x: -24, y: -24, width: 48, height: 48), auxiliaryInfo: nil)
        }
        context.drawRadialGradient(material.halo, startCenter: .zero, startRadius: 0,
                                   endCenter: .zero, endRadius: 23, options: [])
        context.saveGState()
        context.rotate(by: pose.angle)
        context.setLineJoin(.round)
        context.setStrokeColor(edge.cgColor)
        context.setLineWidth(3.6)
        context.addPath(outline.cgPath)
        context.strokePath()
        context.addPath(outline.cgPath)
        context.clip()
        context.drawLinearGradient(material.surface, start: CGPoint(x: -4, y: -18), end: CGPoint(x: 4, y: 11),
                                   options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        context.restoreGState()
        context.setFillColor(edge.cgColor)
        context.fillEllipse(in: CGRect(x: -8.2, y: -8.2, width: 16.4, height: 16.4))
        context.setFillColor(ink.cgColor)
        context.fillEllipse(in: CGRect(x: -5, y: -5, width: 10, height: 10))
        if visibility < 1 { context.endTransparencyLayer() }
        context.restoreGState()
    }
}
