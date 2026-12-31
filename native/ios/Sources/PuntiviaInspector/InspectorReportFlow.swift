import SwiftUI

/// X encodes receipt order. Keep the two endpoints exact and cap the marks painted per frame.
struct InspectorReportFlow: View, Animatable {
    private struct Mark {
        let middle: CGFloat
        let counts: InspectorTrackReports.Counts
        let inside: Bool
    }
    private let focus: ClosedRange<Int>
    private let total: Int
    private let marks: [Mark]
    private var pose: CGFloat
    var animatableData: CGFloat {
        get { pose }
        set { pose = newValue }
    }

    init(reports: InspectorTrackReports, focus: ClosedRange<Int>, pose: CGFloat) {
        self.focus = focus
        total = reports.count
        self.pose = pose
        var result = [Mark]()
        func add(_ first: Int,_ last: Int,_ limit: Int,_ inside: Bool) {
            let count = last-first+1, bins = min(count, limit)
            guard bins > 0 else { return }
            for i in 0..<bins {
                let a = first+count*i/bins, b = first+count*(i+1)/bins-1
                result.append(.init(middle: CGFloat(a+b)/2, counts: reports.counts(a...b), inside: inside))
            }
        }
        add(focus.lowerBound+1,focus.upperBound-1,42,true)
        add(1,focus.lowerBound-1,max(1,54*(focus.lowerBound-1)/reports.count),false)
        add(focus.upperBound+1,reports.count,max(1,54*(reports.count-focus.upperBound)/reports.count),false)
        marks = result
    }

    var body: some View {
        Canvas { context, size in
            let w = size.width, d = w-32
            guard d > 0 else { return }
            let opening = 1+min(0,pose), zoom = max(0,pose)
            let y = 5+opening*26, unit = d/CGFloat(max(1,total-1))
            let a: CGFloat = focus.count==1 ? w/2 : 16, b = w-a
            let left = a+(16+unit*CGFloat(focus.lowerBound-1)-a)*zoom
            let right = b+(16+unit*CGFloat(focus.upperBound-1)-b)*zoom
            let blue = InspectorRequestDistribution.blue
            let rise = min(13,(y-1)*0.48)
            var ribbon = Path()
            ribbon.move(to:.init(x:a,y:1))
            ribbon.addCurve(to:.init(x:left,y:y),control1:.init(x:a,y:1+rise),control2:.init(x:left,y:y-rise))
            ribbon.addLine(to:.init(x:right,y:y))
            ribbon.addCurve(to:.init(x:b,y:1),control1:.init(x:right,y:y-rise),control2:.init(x:b,y:1+rise))
            if focus.count>1 {
                context.fill(ribbon,with:.linearGradient(Gradient(colors:[blue.opacity(0.02),blue.opacity(0.19)]),
                                                          startPoint:.zero,endPoint:.init(x:0,y:37)))
            }
            context.stroke(ribbon,with:.color(blue.opacity(0.54)),lineWidth:1)
            if zoom>0 && right-left<10 {
                let beam = CGRect(x:(left+right)*0.5-1,y:y-11,width:2,height:22)
                context.fill(Path(roundedRect:beam,cornerRadius:1),with:.color(blue.opacity(0.81*zoom)))
            }
            context.fill(Path(CGRect(x:16,y:y-0.5,width:d,height:1)),with:.color(blue.opacity(0.28*zoom)))
            for mark in marks {
                let x: CGFloat
                var opacity = zoom*0.45
                if mark.inside {
                    let fraction = (mark.middle-CGFloat(focus.lowerBound))/CGFloat(focus.count-1)
                    x = left+(right-left)*(0.5+(fraction-0.5)*opening)
                    // Let nearby marks fade under the pin instead of popping at the edge.
                    opacity = opening*min(1,max(0,(min(x-left,right-x)-4)/2))
                } else {
                    if zoom<=0 { continue }
                    x = mark.middle<CGFloat(focus.lowerBound)
                        ? left-(CGFloat(focus.lowerBound)-mark.middle)*unit*zoom
                        : right+(mark.middle-CGFloat(focus.upperBound))*unit*zoom
                }
                var ink = context
                ink.opacity = opacity
                let dense = mark.inside ? (right-left)/CGFloat(focus.count-1)<12 : unit<12
                Self.draw(mark.counts, in:&ink, x:x, y:y, dense:dense)
            }
            Self.pin(in:&context,x:right-left<10 ? (left+right)*0.5 : left,y:y)
            if right-left>=10 { Self.pin(in:&context,x:right,y:y) }
        }.frame(height:51).accessibilityHidden(true)
    }

    private static func pin(in c: inout GraphicsContext, x: CGFloat, y: CGFloat) {
        func dot(_ r: CGFloat) -> Path { Path(ellipseIn:CGRect(x:x-r,y:y-r,width:r*2,height:r*2)) }
        let blue = InspectorRequestDistribution.blue
        c.fill(dot(13),with:.radialGradient(Gradient(colors:[blue.opacity(0.32),.clear]),
                                            center:.init(x:x,y:y),startRadius:0,endRadius:13))
        c.fill(dot(5.4),with:.color(blue))
        c.fill(dot(3.9),with:.color(Color(uiColor:.pvSurface)))
        c.fill(dot(2.6),with:.color(RequestSignal.used))
    }

    private static func draw(_ counts: InspectorTrackReports.Counts, in c: inout GraphicsContext,
                             x: CGFloat, y: CGFloat, dense: Bool) {
        let amount = CGFloat(counts.accepted+counts.discarded+counts.failed)
        if dense || amount>1 {
            if counts.accepted>0 {
                let h = 2+10*CGFloat(counts.accepted)/amount
                c.fill(Path(roundedRect:CGRect(x:x-1.35,y:y-h,width:2.7,height:h+0.5),cornerRadius:1.3),with:.color(RequestSignal.used))
            }
            if counts.discarded>0 {
                let h = 2+10*CGFloat(counts.discarded)/amount
                c.fill(Path(roundedRect:CGRect(x:x-1.35,y:y-0.5,width:2.7,height:h+0.5),cornerRadius:1.3),with:.color(RequestSignal.skipped))
            }
            if counts.failed>0 {
                c.fill(Path(ellipseIn:CGRect(x:x-2.25,y:y-2.25,width:4.5,height:4.5)),with:.color(RequestSignal.error))
            }
        } else {
            let path = Path(ellipseIn:CGRect(x:x-3.2,y:y-3.2,width:6.4,height:6.4))
            if counts.discarded>0 {
                c.fill(path,with:.color(Color(uiColor:.pvSurface)))
                c.stroke(path,with:.color(RequestSignal.skipped),lineWidth:1.55)
            } else {
                c.fill(path,with:.color(counts.accepted>0 ? RequestSignal.used : RequestSignal.error))
            }
        }
    }
}
