import SwiftUI

/// Both directions use the same clock. Dim the whole population before painting its matching subset.
struct InspectorRequestDistribution: View {
    let evidence: InspectorRequestEvidence
    var compact = false
    var animate = true
    var connected = false
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var expanded = false
    static let blue = Color(uiColor:.themed(0x286589,0x97d7ff))
    var body: some View {
        RequestSignalPlot(evidence:evidence,compact:compact,connected:connected,progress:expanded || reduced || !animate ? 1 : 0)
            .frame(height:compact ? 32 : 78)
            .onAppear {
                if !reduced && animate { withAnimation(.easeOut(duration:0.38)) { expanded = true } }
            }.accessibilityHidden(true)
    }
}

/// Grow the time axis around the selected receipt without stretching the focal ring.
private struct RequestSignalPlot: View, Animatable {
    let evidence: InspectorRequestEvidence
    let compact: Bool
    let connected: Bool
    var progress: CGFloat
    var animatableData: CGFloat {
        get { progress }
        set { progress = newValue }
    }
    private typealias Bin = InspectorRequestEvidence.Bin
    private static let blue = InspectorRequestDistribution.blue
    private var focused: Bool { evidence.link.narrowed && !compact }

    var body: some View {
        Canvas { c,size in
            let mid = size.height/2 * (0.42 + 0.58*progress)
            let width = (size.width-16) * (0.67 + 0.33*progress)
            guard width > 0 else { return }
            let pivot = CGFloat(evidence.focus ?? 0)
            let origin = 8+(size.width-16-width)*pivot
            if connected {
                c.fill(Path(CGRect(x:0,y:size.height/2-0.5,width:origin,height:1)),with:.color(Self.blue.opacity(0.54)))
            }
            c.translateBy(x:origin,y:size.height/2)
            let line = Color(uiColor:.pvLine)
            let filter = evidence.link.filter
            if focused && evidence.end > evidence.start {
                let left = CGFloat(filter.from.map(evidence.fraction) ?? 0)
                let right = CGFloat(filter.until.map(evidence.fraction) ?? 1)
                if right > left && (left > 0 || right < 1) {
                    let band = CGRect(x:left*width,y:3-mid,width:max(1,(right-left)*width),height:2*mid-6)
                    c.fill(Path(roundedRect:band,cornerRadius:4),with:.linearGradient(
                        Gradient(colors:[Self.blue.opacity(0.05),Self.blue.opacity(0.21),Self.blue.opacity(0.05)]),
                        startPoint:.init(x:0,y:-mid),endPoint:.init(x:0,y:mid)))
                    for x in [band.minX,band.maxX] where x > 0 && x < width {
                        c.fill(Path(CGRect(x:x-0.5,y:3-mid,width:1,height:2*mid-6)),with:.color(Self.blue.opacity(0.54)))
                    }
                }
            }
            c.fill(Path(CGRect(x:0,y:-0.5,width:width,height:1)),with:.color(line))
            let step = width/CGFloat(evidence.bins.count)
            for i in 0..<evidence.bins.count {
                let x = (CGFloat(i)+0.5)*step
                if !compact && i%8 == 0 {
                    c.fill(Path(CGRect(x:CGFloat(i)*step-0.5,y:-4,width:1,height:8)),with:.color(line))
                }
                let bin = evidence.bins[i]
                guard bin.count > 0 else { continue }
                if focused {
                    var base = c
                    base.opacity = 0.23
                    draw(bin,at:x,step:step,in:&base)
                    draw(evidence.matches[i],at:x,step:step,in:&c)
                } else {
                    draw(bin,at:x,step:step,in:&c)
                }
            }
            if let focus = evidence.focus {
                let x = CGFloat(focus)*width
                let top = mid-2
                c.fill(Path(CGRect(x:x-7,y:-top,width:14,height:2*top)),with:.linearGradient(
                    Gradient(colors:[.clear,Self.blue.opacity(0.24),.clear]),
                    startPoint:.init(x:x-7,y:0),endPoint:.init(x:x+7,y:0)))
                let gap = min(top-1,compact ? 6 : 10)
                for y in [-top,gap] {
                    c.fill(Path(CGRect(x:x-0.8,y:y,width:1.6,height:top-gap)),with:.color(Self.blue))
                }
                let tint = evidence.anchorKind == "accepted" ? RequestSignal.used
                    : evidence.anchorKind == "discarded" ? RequestSignal.skipped : RequestSignal.error
                func disk(_ radius: CGFloat, _ color: Color) {
                    c.fill(Path(ellipseIn:CGRect(x:x-radius,y:-radius,width:2*radius,height:2*radius)),with:.color(color))
                }
                disk(compact ? 4.5 : 5.4,Self.blue)
                disk(compact ? 3.2 : 3.8,Color(uiColor:.pvSurface))
                disk(compact ? 1.95 : 2.45,tint)
            }
        }
    }

    private func draw(_ bin: Bin, at x: CGFloat, step: CGFloat, in c: inout GraphicsContext) {
        func stroke(_ count: Int, _ sign: CGFloat, _ color: Color) {
            guard count > 0 else { return }
            let h = min(33,5+5.2*log2(CGFloat(count+1)))*(compact ? 0.39 : 0.39+0.61*progress)
            let tip = sign*(h+1)
            let w = min(compact ? 2.4 : 3.6,step*0.74)
            let rect = CGRect(x:x-w/2,y:min(tip,sign),width:w,height:h)
            let colors = [color.opacity(0.32),color]
            c.fill(Path(roundedRect:rect,cornerRadius:w/2),
                   with:.linearGradient(Gradient(colors:colors),startPoint:.init(x:x,y:0),endPoint:.init(x:x,y:tip)))
            if !compact {
                let center = CGPoint(x:x,y:tip-sign*w/2)
                c.fill(Path(ellipseIn:CGRect(x:x-7,y:center.y-7,width:14,height:14)),
                       with:.radialGradient(Gradient(colors:[color.opacity(0.25),.clear]),center:center,startRadius:0,endRadius:7))
            }
        }
        stroke(bin.used,-1,RequestSignal.used)
        stroke(bin.skipped,1,RequestSignal.skipped)
        if bin.errors > 0 {
            let radius = min(2.6,step*0.47)
            c.fill(Path(ellipseIn:CGRect(x:x-radius,y:-radius,width:2*radius,height:2*radius)),with:.color(RequestSignal.error))
        }
    }
}
