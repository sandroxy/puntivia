import SwiftUI

/// The lower span is the selected subscription. Its upper edge contracts into
/// the subscription's measured share of the recording, leaving pauses unpainted.
struct InspectorCaptureRibbon: View {
    let capture: InspectorCaptureLinks
    let index: Int
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var settled = false
    var body: some View {
        if capture.drawable {
            CapturePlot(capture:capture,index:index,progress:reduced || settled ? 1 : 0)
                .frame(height:50).accessibilityHidden(true)
                .onAppear { if !reduced { withAnimation(.easeOut(duration:0.48)) { settled = true } } }
        }
    }
}

private struct CapturePlot: View, Animatable {
    let capture: InspectorCaptureLinks
    let index: Int
    var progress: CGFloat
    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }

    var body: some View {
        Canvas { c,size in
            let blue = InspectorRequestDistribution.blue
            let item = capture.item
            let w = size.width-16
            guard w>0, item.updated>item.started else { return }
            let part = capture.parts[index]
            guard let end = part.end else { return }
            func x(_ time: Int64) -> CGFloat { 8+w*CGFloat(time-item.started)/CGFloat(item.updated-item.started) }
            let left = 8+(x(part.start)-8)*progress
            let right = 8+w+(x(end)-8-w)*progress
            let top: CGFloat = 10, base: CGFloat = 40
            var veil = Path()
            veil.move(to:.init(x:8,y:base))
            veil.addCurve(to:.init(x:left,y:top),control1:.init(x:8,y:24),control2:.init(x:left,y:26))
            veil.addLine(to:.init(x:right,y:top))
            veil.addCurve(to:.init(x:8+w,y:base),control1:.init(x:right,y:26),control2:.init(x:8+w,y:24))
            c.fill(veil,with:.linearGradient(Gradient(colors:[blue.opacity(0.24),blue.opacity(0.025)]),
                startPoint:.init(x:0,y:top),endPoint:.init(x:0,y:base)))
            c.stroke(veil,with:.color(blue.opacity(0.52)),lineWidth:1)
            for (i,p) in capture.parts.enumerated() where i != index {
                guard let until = p.end else { continue }
                let width = x(until)-x(p.start)
                let gap = min(1.4,width/4)
                let block = CGRect(x:x(p.start)+gap,y:7,width:max(1,width-2*gap),height:6)
                c.fill(Path(roundedRect:block,cornerRadius:3),with:.color(Color(uiColor:.pvSub).opacity(0.36*progress)))
            }
            let cap = CGRect(x:left,y:6,width:max(1,right-left),height:8)
            c.fill(Path(roundedRect:cap,cornerRadius:4),with:.color(blue))
            c.fill(Path(roundedRect:CGRect(x:8,y:base-0.5,width:w,height:1),cornerRadius:0.5),with:.color(blue.opacity(0.44)))
            for x in [CGFloat(8),8+w] {
                let center = CGPoint(x:x,y:base)
                c.fill(Path(ellipseIn:CGRect(x:x-8,y:base-8,width:16,height:16)),
                       with:.radialGradient(Gradient(colors:[blue.opacity(0.48),.clear]),center:center,startRadius:0,endRadius:8))
                c.fill(Path(ellipseIn:CGRect(x:x-3.2,y:base-3.2,width:6.4,height:6.4)),with:.color(blue))
            }
        }
    }
}
