import UIKit

/// Derived paths use the replay projection. Selection and layer changes never reproject the track.
@MainActor final class InspectorTrackComparisonMap {
    typealias Data = InspectorTrackProcessing
    let data: Data
    var layer: Data.Layer = .overlay
    var point = 0
    private let retained = UIBezierPath(), removed = UIBezierPath()
    private let singles = UIBezierPath(), holes = UIBezierPath()
    private var dirty = true

    init(_ data: Data) { self.data = data }

    func invalidate() { dirty = true }

    private func build(_ projected: [CGPoint]) {
        for path in [retained,removed,singles,holes] { path.removeAllPoints() }
        // Stationary samples retain all decisions, but need only one mark per place and kind.
        var excluded = Set<NSValue>(), starts = Set<NSValue>()
        var last: Int?
        for (i,p) in projected.enumerated() {
            if let start = data.from[i] {
                if last != start { retained.move(to:projected[start]) }
                if p != projected[start] { retained.addLine(to:p) }
                last = i
            }
            if data.before[i] != nil && data.from[i] != i-1 && p != projected[i-1] {
                removed.move(to:projected[i-1])
                removed.addLine(to:p)
            }
            if data.effects[i].removed {
                if excluded.insert(NSValue(cgPoint:p)).inserted { holes.append(Self.circle(p,3.5)) }
            } else if data.from[i] == nil, starts.insert(NSValue(cgPoint:p)).inserted {
                singles.append(Self.circle(p,2.6))
            }
        }
        dirty = false
    }

    private static func circle(_ p: CGPoint,_ r: CGFloat) -> UIBezierPath {
        UIBezierPath(ovalIn:CGRect(x:p.x-r,y:p.y-r,width:2*r,height:2*r))
    }

    func draw(_ projected: [CGPoint], original: UIBezierPath, gaps: UIBezierPath, edge: UIColor) {
        if dirty { build(projected) }
        let warm = InspectorTrackPlot.tint(for:.changed), teal = InspectorTrackPlot.tint(for:.same)
        let blue = InspectorTrackComparisonPlot.blue
        func line(_ path: UIBezierPath,_ color: UIColor,_ width: CGFloat) {
            path.lineCapStyle = .round
            path.lineJoinStyle = .round
            path.lineWidth = width
            color.setStroke()
            path.stroke()
        }
        if layer != .result { line(gaps,blue.withAlphaComponent(0.65),1.6) }
        if layer == .original {
            line(original,edge,6)
            line(original,blue,3.4)
        } else {
            if layer == .overlay {
                line(removed,edge.withAlphaComponent(0.8),4.6)
                line(removed,warm.withAlphaComponent(0.8),2.3)
            }
            line(retained,edge,6)
            line(retained,teal,3.6)
            teal.setFill()
            singles.fill()
            if layer == .overlay {
                line(holes,edge,3.4)
                line(holes,warm,1.8)
            }
        }
        let excluded = data.effects[point].removed
        if layer == .result && excluded { return }
        let p = projected[point]
        let ink = layer == .original ? blue : layer == .overlay && data.effects[point] != .kept ? warm : teal
        ink.withAlphaComponent(0.19).setFill()
        Self.circle(p,16).fill()
        edge.setFill()
        Self.circle(p,8.5).fill()
        line(Self.circle(p,6.7),ink,2)
        if !excluded || layer == .original {
            ink.setFill()
            Self.circle(p,3.8).fill()
        }
    }
}
