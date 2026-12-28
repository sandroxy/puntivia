import UIKit

/// The map extends behind the player. Only the overview camera avoids the controls.
struct InspectorTrackFraming: Equatable {
    let area: CGRect
    let follow: CGRect
    let available: CGRect

    init(area: CGRect, controlsBottom: CGFloat, follow: CGRect, landscape: Bool) {
        self.area = area
        self.follow = follow
        let side = min(32, area.width / 6)
        let top = min(controlsBottom - area.minY + 26, area.height / 3)
        // The native scale sits higher when it shares the left edge with the logo.
        let bottom = min(landscape ? 80 : 56, area.height / 4)
        available = area.inset(by: UIEdgeInsets(top: top, left: side, bottom: bottom, right: side))
    }

    /// Called once with the SDK's projection. Test each continuous edge, since the
    /// cursor can cross a control even if both samples are outside the control.
    func adjustment(_ points: [CGPoint], stops: [InspectorTrack.Stop]) -> CGRect? {
        adjustment(points) { stops[$0].section == stops[$0-1].section }
    }

    func adjustment(_ points: [CGPoint], connected: (Int) -> Bool) -> CGRect? {
        guard let first = points.first else { return nil }
        let x = follow.midX, y = follow.midY
        let radius = max(follow.width, follow.height) / 2 + 28
        var minX = first.x, maxX = first.x, minY = first.y, maxY = first.y
        var blocked = false
        for (i, point) in points.enumerated() {
            minX = min(minX, point.x)
            maxX = max(maxX, point.x)
            minY = min(minY, point.y)
            maxY = max(maxY, point.y)
            if blocked { continue }
            let from = i > 0 && connected(i) ? points[i - 1] : point
            if max(from.x, point.x) < x - radius || max(from.y, point.y) < y - radius { continue }
            let dx = point.x - from.x, dy = point.y - from.y
            let lengthSquared = dx * dx + dy * dy
            let t = lengthSquared > 0 ? max(0, min(1, ((x - from.x) * dx + (y - from.y) * dy) / lengthSquared)) : 0
            blocked = hypot(from.x + t * dx - x, from.y + t * dy - y) < radius
        }
        guard blocked else { return nil }
        // Keep the existing scale whenever the path fits to the left or above.
        // Otherwise give the SDK the rectangle that retains the most detail.
        let width = x - radius - available.minX
        let height = y - radius - available.minY
        guard width > 0 || height > 0 else { return nil }
        let horizontal = min(1, width / max(1, maxX - minX))
        let vertical = min(1, height / max(1, maxY - minY))
        var result = available
        if horizontal > vertical || (horizontal == vertical && available.width - width <= available.height - height) {
            result.size.width = width
        } else {
            result.size.height = height
        }
        return result
    }
}
