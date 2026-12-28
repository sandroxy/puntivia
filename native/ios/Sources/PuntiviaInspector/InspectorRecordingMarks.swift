import SwiftUI

/// Static ink only. Registration dots have no geographic scale and the time strip has no playhead.
struct InspectorRecordingMarks: View {
    let preview: InspectorRecordingPreview
    var timeline = false
    @Environment(\.colorScheme) private var scheme
    private var ink: Color { Color(uiColor:.themed(0x006878,0x9aeaf3)) }

    var body: some View {
        Canvas { context,size in
            if timeline { ticks(&context,size) }
            else { sketch(&context,size) }
        }.accessibilityHidden(true)
    }

    private func sketch(_ c: inout GraphicsContext,_ size: CGSize) {
        let scale = min((size.width-14)/80,(size.height-14)/60)
        c.translateBy(x:size.width/2,y:size.height/2)
        c.scaleBy(x:scale,y:scale)
        let dark = scheme == .dark
        let sub = Color(uiColor:.pvSub)
        for i in -4...4 {
            for j in -3...3 {
                let r: CGFloat = i == 0 || j == 0 ? 0.85 : 0.63
                c.fill(Path(ellipseIn:CGRect(x:CGFloat(i*10)-r,y:CGFloat(j*10)-r,width:r*2,height:r*2)),
                       with:.color(sub.opacity(0.24)))
            }
        }
        guard preview.points > 0 else {
            c.fill(Path(roundedRect:CGRect(x:-7,y:-1,width:14,height:2),cornerRadius:1),with:.color(sub))
            return
        }
        let wash = Color(uiColor:.themed(0x43b4bd,0x39cadf))
        c.fill(Path(ellipseIn:CGRect(x:-43,y:-43,width:86,height:86)),with:
            .radialGradient(Gradient(colors:[wash.opacity(dark ? 0.13 : 0.12),.clear]),center:.zero,startRadius:0,endRadius:43))
        func point(_ i: Int) -> CGPoint {
            CGPoint(x:CGFloat(preview.x(i))/2-40,y:CGFloat(preview.y(i))/2-30)
        }
        func dot(_ p: CGPoint,_ r: CGFloat) -> Path {
            Path(ellipseIn:CGRect(x:p.x-r,y:p.y-r,width:2*r,height:2*r))
        }
        var line = Path()
        for i in 0..<preview.points {
            let p = point(i)
            if preview.starts(i) {
                line.move(to:p)
                if i+1 == preview.points || preview.starts(i+1) {
                    c.fill(dot(p,1.8),with:.color(ink))
                }
            } else { line.addLine(to:p) }
        }
        if dark { c.stroke(line,with:.color(wash.opacity(0.15)),style:.init(lineWidth:5,lineCap:.round,lineJoin:.round)) }
        c.stroke(line,with:.color(ink),style:.init(lineWidth:1.85,lineCap:.round,lineJoin:.round))
        let first = point(0), end = point(preview.points-1)
        let close = hypot(first.x-end.x,first.y-end.y)<10
        let paper = Color(uiColor:.pvCanvas)
        if close {
            c.fill(dot(first,7),with:.color(ink.opacity(0.13)))
            c.fill(dot(first,4.7),with:.color(paper))
            c.fill(dot(first,3.35),with:.color(ink))
        } else {
            c.fill(dot(first,4),with:.color(paper))
            c.stroke(dot(first,3.8),with:.color(ink),lineWidth:2)
            let square = Path(roundedRect:CGRect(x:end.x-3.7,y:end.y-3.7,width:7.4,height:7.4),cornerRadius:1.6)
            c.stroke(square,with:.color(paper),lineWidth:2)
            c.fill(square,with:.color(ink))
        }
    }

    private func ticks(_ c: inout GraphicsContext,_ size: CGSize) {
        let sub = Color(uiColor:.pvSub), unused = Color(uiColor:.pvEtch)
        let unit = size.width/CGFloat(InspectorRecordingPreview.bins)
        let y = size.height*0.55
        func stroke(_ x: CGFloat,_ a: CGFloat,_ b: CGFloat,_ color: Color,dense: Bool = false) {
            var p = Path()
            p.move(to:CGPoint(x:x,y:y+a))
            p.addLine(to:CGPoint(x:x,y:y+b))
            c.stroke(p,with:.color(color),style:.init(lineWidth:dense ? min(1.35,unit*0.48) : min(1.75,unit*0.59),lineCap:.round))
        }
        c.fill(Path(CGRect(x:0,y:y-0.4,width:size.width,height:0.8)),with:.color(sub.opacity(0.32)))
        var start: CGFloat?
        var cross: CGFloat = -10
        for i in 0..<InspectorRecordingPreview.bins {
            let x = (CGFloat(i)+0.5)*unit
            let marks = preview.data[i*2], accepted = marks & 63, discarded = preview.data[i*2+1]
            if marks & InspectorRecordingPreview.pause != 0 {
                if start == nil { start = x-unit/2 }
                let next = i+1
                if next == InspectorRecordingPreview.bins || preview.data[2*next] & InspectorRecordingPreview.pause == 0 {
                    let left = start ?? x-unit/2, width = x+unit/2-left
                    c.fill(Path(roundedRect:CGRect(x:left,y:y-8,width:width,height:16),cornerRadius:2),with:.color(sub.opacity(0.1)))
                    if width >= 10 {
                        for offset: CGFloat in [-1.45,1.45] { stroke(left+width/2+offset,-2.7,2.7,sub.opacity(0.78)) }
                    }
                    start = nil
                }
            }
            let dense = accepted > 0 && i > 0 && i+1 < InspectorRecordingPreview.bins &&
                preview.data[2*i-2] & 63 > 0 && preview.data[2*i+2] & 63 > 0
            if accepted > 0 {
                let top = -6.7-0.8*log2(CGFloat(accepted)+1)
                stroke(x,-1.3,top,ink,dense:dense)
                if !dense, unit >= 3 {
                    c.fill(Path(ellipseIn:CGRect(x:x-1.15,y:y+top-1.15,width:2.3,height:2.3)),with:.color(ink))
                }
            }
            if discarded > 0 { stroke(x,1.4,4.7+0.51*log2(CGFloat(discarded)+1),unused,dense:dense) }
            if marks & InspectorRecordingPreview.error != 0, x-cross >= 7 {
                var p = Path()
                p.move(to:CGPoint(x:x-1.8,y:y-2)); p.addLine(to:CGPoint(x:x+1.8,y:y+2))
                p.move(to:CGPoint(x:x+1.8,y:y-2)); p.addLine(to:CGPoint(x:x-1.8,y:y+2))
                c.stroke(p,with:.color(Color(uiColor:.pvBad)),lineWidth:1.4)
                cross = x
            }
        }
    }
}
