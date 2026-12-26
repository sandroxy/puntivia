import UIKit

/// Both rows share the original clock. Only the weight of a drawing vertex changes.
/// Reversing a scrub samples the transition in flight, so points never flash back to full size.
@MainActor final class InspectorLinePlot {
    private var line: InspectorTrackLine?
    private struct Mark {
        var raw = -1, vertex = -1
        var from: CGFloat = 0, to: CGFloat = 0
        func amount(_ t: CGFloat) -> CGFloat { to+(from-to)*(1-t)*(1-t)*(1+2*t) }
    }
    private var marks = [Mark]()
    private var extent: CGFloat = 0
    private var started: CFTimeInterval = 0
    private var phase: CGFloat { min(1,max(0,(CACurrentMediaTime()-started)/0.24)) }

    func display(_ result: InspectorTrackLine?) {
        guard result !== line, result?.matches(line) != true else { return }
        let same = result?.source === line?.source
        line = result
        if !same { extent = 0; marks.removeAll() }
        else if let result, extent > 0 { update(result,animate:!UIAccessibility.isReduceMotionEnabled) }
    }

    // Screen buckets represent density only. A bucket in the top row always uses
    // the same original sample, even if a different vertex in it survives.
    private func update(_ line: InspectorTrackLine,animate: Bool) {
        let t = phase
        func bucket(_ i: Int) -> Int { min(marks.count-1,Int(extent*line.source.times[i]/4)) }
        if !animate {
            marks = Array(repeating:Mark(),count:Int(extent/4)+1)
            for run in line.source.groups {
                for i in run {
                    let k = bucket(i)
                    if marks[k].raw < 0 { marks[k].raw = i }
                }
            }
        }
        for k in marks.indices {
            marks[k].from = marks[k].amount(t)
            marks[k].to = 0
        }
        for run in line.groups {
            for i in run {
                let k = bucket(i)
                if marks[k].to == 0 { marks[k].vertex = i; marks[k].to = 1 }
            }
        }
        started = animate ? CACurrentMediaTime() : 0
    }

    private var scheduled = false
    func draw(_ view: UIView,context c: CGContext,width: CGFloat,point: Int) -> Bool {
        guard let line else { return false }
        if extent != width {
            extent = width
            update(line,animate:false)
        }
        let t = phase
        if t < 1 && !scheduled {
            scheduled = true
            DispatchQueue.main.asyncAfter(deadline:.now()+1/60) { [weak self,weak view] in
                self?.scheduled = false
                view?.setNeedsDisplay()
            }
        }
        let blue = InspectorTrackComparisonPlot.blue, teal = InspectorTrackComparisonPlot.result
        func x(_ i: Int) -> CGFloat { 9+width*line.source.times[i] }
        let top: CGFloat = 18, low: CGFloat = 48, p = x(point)
        func link(_ x1: CGFloat,_ y1: CGFloat,_ x2: CGFloat,_ y2: CGFloat,_ ink: UIColor,_ size: CGFloat) {
            c.setStrokeColor(ink.cgColor)
            c.setLineWidth(size)
            c.move(to:CGPoint(x:x1,y:y1))
            c.addLine(to:CGPoint(x:x2,y:y2))
            c.strokePath()
        }
        func disc(_ x: CGFloat,_ y: CGFloat,_ r: CGFloat,_ color: UIColor) {
            c.setFillColor(color.cgColor)
            c.fillEllipse(in:CGRect(x:x-r,y:y-r,width:2*r,height:2*r))
        }
        func light(_ x: CGFloat,_ y: CGFloat,_ r: CGFloat,_ ink: UIColor) {
            let colors = [ink.withAlphaComponent(0.26).cgColor,ink.withAlphaComponent(0).cgColor]
            if let g = CGGradient(colorsSpace:nil,colors:colors as CFArray,locations:[0,1]) {
                let at = CGPoint(x:x,y:y)
                c.drawRadialGradient(g,startCenter:at,startRadius:0,endCenter:at,endRadius:r,options:[])
            }
        }
        let span = line.spans[point]
        if let span {
            let a = x(span.lowerBound), b = x(span.upperBound)
            let colors = [blue.withAlphaComponent(0.055).cgColor,teal.withAlphaComponent(0.16).cgColor]
            if let g = CGGradient(colorsSpace:nil,colors:colors as CFArray,locations:[0,1]) {
                c.saveGState()
                c.clip(to:CGRect(x:a,y:top,width:b-a,height:low-top))
                c.drawLinearGradient(g,start:CGPoint(x:a,y:top),end:CGPoint(x:a,y:low),options:[])
                c.restoreGState()
            }
            link(a,low,b,low,teal,1.8)
            for at in [a,b] {
                light(at,low,18,teal)
                link(at,top,at,low,teal.withAlphaComponent(0.45),1)
            }
        }
        light(p,top,18,blue)
        for group in line.source.groups {
            guard let a = group.first, let b = group.last, a != b else { continue }
            link(x(a),top,x(b),top,blue.withAlphaComponent(0.35),1)
            link(x(a),low,x(b),low,teal.withAlphaComponent(0.4),1)
        }
        for mark in marks where mark.raw >= 0 {
            let selected = span?.contains(mark.raw) == true
            disc(x(mark.raw),top,selected ? 2.4 : 1.75,blue.withAlphaComponent(selected ? 1 : 0.68))
            let amount = mark.amount(t)
            if amount > 0 && mark.vertex >= 0 {
                disc(x(mark.vertex),low,2.65*sqrt(amount),teal.withAlphaComponent(0.88*amount))
            }
        }
        if let span {
            for i in [span.lowerBound,span.upperBound] {
                disc(x(i),low,4.1,teal)
                disc(x(i),low,2.1,.pvCanvas)
            }
        }
        link(p,5,p,60,blue.withAlphaComponent(0.42),1)
        disc(p,top,5.4,blue)
        disc(p,top,3.6,.pvCanvas)
        if line.source.rank[point] >= 0 { disc(p,top,2,blue) }
        return true
    }
}
