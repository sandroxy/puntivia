import UIKit

/// Reuse the player's geographic projection. A tolerance change only rebuilds drawing paths.
@MainActor final class InspectorLineMap {
    typealias Layer = InspectorTrackProcessing.Layer
    private let full = UIBezierPath(), rawNodes = UIBezierPath()
    private let reduced = UIBezierPath(), common = UIBezierPath()
    private let arriving = UIBezierPath(), leaving = UIBezierPath()
    private var line: InspectorTrackLine?
    private var prior: InspectorTrackLine?
    private var layer: Layer = .overlay
    private var point = 0
    private var started: CFTimeInterval = 0
    private var dirty = true, rebuild = true, scheduled = false

    func display(_ value: InspectorTrackLine,layer: Layer,point: Int) {
        if !value.matches(line) {
            if value.source !== line?.source { invalidate() }
            if !dirty && layer != .original && !UIAccessibility.isReduceMotionEnabled {
                prior = line
                started = CACurrentMediaTime()
            }
            line = value
            rebuild = true
        }
        self.layer = layer
        self.point = point
    }

    func invalidate() {
        dirty = true
        rebuild = true
        prior = nil
        started = 0
    }

    private func circle(_ p: CGPoint,_ r: CGFloat) -> CGRect {
        CGRect(x:p.x-r,y:p.y-r,width:2*r,height:2*r)
    }

    private func build(_ points: [CGPoint],line: InspectorTrackLine) {
        if dirty { full.removeAllPoints(); rawNodes.removeAllPoints() }
        for path in [reduced,common,arriving,leaving] { path.removeAllPoints() }
        // Only merge coincident marks on screen. Counts and selections still use the original indices.
        var occupied = Set<NSValue>()
        let raw = CGMutablePath(), stable = CGMutablePath(), add = CGMutablePath(), drop = CGMutablePath()
        if dirty {
            for group in line.source.groups {
                guard let first = group.first else { continue }
                var a = points[first]
                full.move(to:a)
                for i in group {
                    let p = points[i]
                    if p != a { full.addLine(to:p); a = p }
                    let key = NSValue(cgPoint:CGPoint(x:(p.x/4).rounded(),y:(p.y/4).rounded()))
                    if occupied.insert(key).inserted { raw.addEllipse(in:circle(p,2.35)) }
                }
            }
            occupied.removeAll(keepingCapacity:true)
        }
        for group in line.groups {
            guard let first = group.first else { continue }
            var previous = points[first]
            reduced.move(to:previous)
            for i in group {
                let p = points[i]
                if p != previous { reduced.addLine(to:p); previous = p }
                let key = NSValue(cgPoint:CGPoint(x:(p.x/6).rounded(),y:(p.y/6).rounded()))
                if occupied.insert(key).inserted {
                    let path = prior?.kept[i] == false ? add : stable
                    path.addEllipse(in:circle(p,3.3))
                }
            }
        }
        if let prior {
            for group in prior.groups {
                for i in group where !line.kept[i] {
                    let p = points[i], key = NSValue(cgPoint:CGPoint(x:(p.x/6).rounded(),y:(p.y/6).rounded()))
                    if occupied.insert(key).inserted { drop.addEllipse(in:circle(p,3.3)) }
                }
            }
        }
        if dirty { rawNodes.cgPath = raw }
        common.cgPath = stable
        arriving.cgPath = add
        leaving.cgPath = drop
        dirty = false
        rebuild = false
    }

    /// Fill only a shallow, one-sided strip whose projection never doubles back.
    /// No area is inferred for a reversal, loop, crossing or coincident endpoints.
    private func ribbon(_ points: [CGPoint],_ line: InspectorTrackLine,_ span: ClosedRange<Int>) -> UIBezierPath? {
        let a = points[span.lowerBound], b = points[span.upperBound]
        let dx = b.x-a.x, dy = b.y-a.y, length = hypot(dx,dy)
        guard length > 6 else { return nil }
        let shape = UIBezierPath()
        shape.move(to:a)
        var last: CGFloat = 0, side: CGFloat = 0
        for i in span.dropFirst().dropLast() where line.source.rank[i] >= 0 {
            let x = points[i].x-a.x, y = points[i].y-a.y
            let along = (x*dx+y*dy)/length, offset = (x*dy-y*dx)/length
            guard along >= last, along <= length, abs(offset) <= min(48,length*0.5), side*offset >= 0 else { return nil }
            last = along
            if offset != 0 { side = offset }
            shape.addLine(to:points[i])
        }
        shape.addLine(to:b)
        shape.close()
        return shape
    }

    func draw(_ view: UIView,points: [CGPoint],gaps: UIBezierPath,edge: UIColor) {
        guard let line, let c = UIGraphicsGetCurrentContext() else { return }
        if rebuild { build(points,line:line) }
        let blue = InspectorTrackComparisonPlot.blue, teal = InspectorTrackComparisonPlot.result
        let ink = layer == .original ? blue : teal
        func stroke(_ path: UIBezierPath,_ color: UIColor,_ size: CGFloat) {
            path.lineCapStyle = .round
            path.lineJoinStyle = .round
            path.lineWidth = size
            color.setStroke()
            path.stroke()
        }
        func dot(_ p: CGPoint,_ r: CGFloat,_ color: UIColor) {
            c.setFillColor(color.cgColor)
            c.fillEllipse(in:circle(p,r))
        }
        func nodes(_ path: UIBezierPath,_ opacity: CGFloat) {
            guard opacity > 0, !path.isEmpty else { return }
            stroke(path,edge.withAlphaComponent(opacity),2)
            teal.withAlphaComponent(opacity).setFill()
            path.fill()
        }
        if !line.source.processed { stroke(gaps,blue.withAlphaComponent(0.55),1.5) }
        let span = line.spans[point]
        if layer == .overlay, let span, line.skipped(span) > 0, let light = ribbon(points,line,span) {
            teal.withAlphaComponent(0.15).setFill()
            light.fill()
        }
        if layer != .result {
            stroke(full,edge,layer == .original ? 6 : 4.6)
            stroke(full,blue.withAlphaComponent(layer == .original ? 1 : 0.78),layer == .original ? 3.4 : 2.3)
            blue.setFill()
            rawNodes.fill()
        }
        if layer != .original {
            stroke(reduced,edge,5.8)
            stroke(reduced,teal,3.5)
            let u = min(1,(CACurrentMediaTime()-started)/0.24)
            let f = u*u*(3-2*u)
            nodes(common,1)
            nodes(arriving,f)
            nodes(leaving,1-f)
            if u < 1 && (!arriving.isEmpty || !leaving.isEmpty) {
                if !scheduled {
                    scheduled = true
                    DispatchQueue.main.asyncAfter(deadline:.now()+1/60) { [weak self,weak view] in
                        self?.scheduled = false
                        view?.setNeedsDisplay()
                    }
                }
            } else { prior = nil }
        }
        if let span, layer != .original {
            if layer == .overlay && line.skipped(span) > 0 {
                var last: CGPoint?
                for i in span where line.source.rank[i] >= 0 && !line.kept[i] {
                    let p = points[i]
                    if let last, hypot(p.x-last.x,p.y-last.y) < 5 { continue }
                    dot(p,3.4,edge); dot(p,2.3,blue)
                    last = p
                }
            }
            for i in [span.lowerBound,span.upperBound] {
                let p = points[i]
                dot(p,11,teal.withAlphaComponent(0.16))
                dot(p,5.8,edge); dot(p,4.6,teal); dot(p,2,edge)
            }
        }
        guard line.source.rank[point] >= 0, layer != .result || line.kept[point] else { return }
        let p = points[point], color = line.kept[point] ? ink : blue
        dot(p,16,color.withAlphaComponent(0.18))
        dot(p,8.5,edge); dot(p,7,color); dot(p,5,edge); dot(p,3,color)
    }
}
