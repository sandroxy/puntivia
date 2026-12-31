import SwiftUI

extension InspectorTrial {
    @MainActor func caption(point: Int,t: InspectorText) -> String {
        var parts = [t("review_point")+" \(point+1)"]
        if base != .rules {
            parts += [t(base == .raw ? "track_line_raw":"track_line_result"),InspectorLineTolerance.decimal(tolerance)+" m"]
        }
        for rule in Processing.Rule.allCases where !rules[rule].isEmpty {
            parts.append(t(rule.key)+" "+rules[rule]+" "+rule.unit)
        }
        return parts.joined(separator:"  ·  ")
    }
}

@MainActor struct InspectorTrialDetail: View {
    typealias UI = InspectorToolComponents
    let trial: InspectorTrial
    let track: InspectorTrack
    let t: InspectorText
    @Environment(\.accessibilityReduceMotion) private var reduced
    @State private var expanded = false
    private let blue = Color(uiColor:InspectorTrackComparisonPlot.blue)
    private let teal = Color(uiColor:InspectorTrackComparisonPlot.result)

    private func count(_ title: String,_ value: Int,_ color: Color) -> some View {
        VStack(spacing:1) {
            Text(t(title)).font(UI.font(12,.semibold)).foregroundColor(UI.color(.pvSub))
            Text(String(value)).font(UI.font(22,.semibold)).foregroundColor(color)
        }.frame(maxWidth:.infinity)
    }

    var body: some View {
        let sketch = InspectorTrialSketch(trial:trial,track:track,t:t,pose:expanded || reduced ? 1 : 0)
        VStack(alignment:.leading,spacing:0) {
            HStack(spacing:4) {
                count("trial_raw",trial.original,blue)
                Image(systemName:"arrow.right")
                if trial.base == .processed {
                    count("trial_basis",trial.baseline,teal)
                    Image(systemName:"arrow.right")
                }
                count(trial.base == .rules ? "trial_kept" : "trial_line",trial.result,teal)
            }.font(UI.font(14)).foregroundColor(UI.color(.pvSub)).padding(.top,6)
            sketch.frame(height:trial.base == .rules ? 88 : 104)
                .accessibilityHidden(true)
            Text(summary(sketch)).font(UI.font(13,.semibold)).foregroundColor(teal)
                .fixedSize(horizontal:false,vertical:true).padding(.bottom,5)
                .accessibilityIdentifier("puntivia.trialEffect")
        }.onAppear {
            withAnimation(reduced ? nil : .easeInOut(duration:0.51).delay(0.115)) { expanded = true }
        }
    }

    private func summary(_ sketch: InspectorTrialSketch) -> String {
        if trial.base == .rules && trial.result == 0 { return t("trial_excluded") }
        if (trial.decision == .spike || trial.decision == .join), let start = trial.samples.first.flatMap(track.reports.stop),
           let end = trial.samples.last.flatMap(track.reports.stop) {
            return String(format:t("trial_link"),start+1,end+1,start+2)
        }
        if trial.decision == .gap || trial.decision == .speedBreak { return t("trial_broken") }
        if trial.decision == .accuracyUnknown || trial.decision == .poorAccuracy { return t("trial_removed") }
        if trial.base != .rules, trial.samples.count>1, let a = trial.samples.first.flatMap(track.reports.stop),
           let b = trial.samples.last.flatMap(track.reports.stop) {
            var label = t("trial_simplified")+"  \(a+1) → \(b+1)  ·  "+String(format:t("track_line_omitted"),trial.skipped)
            if sketch.coincident { label += "\n"+t("trial_coincident") }
            else if trial.samples.count<trial.skipped+2 { label += "\n"+t("trial_sampled") }
            return label
        }
        return t("trial_saved")+"  ·  "+t(trial.decision.title)
    }
}

/// The top and bottom rule rows share receipt order. A line sketch instead preserves the
/// local spatial aspect ratio, including short edges crossing the antimeridian.
@MainActor private struct InspectorTrialSketch: View, Animatable {
    let trial: InspectorTrial
    let t: InspectorText
    let points: [CGPoint]
    let coincident: Bool
    let blue = Color(uiColor:InspectorTrackComparisonPlot.blue)
    let teal = Color(uiColor:InspectorTrackComparisonPlot.result)
    let warm = Color(uiColor:InspectorTrackComparisonPlot.change)
    let paper = Color(uiColor:.pvCanvas)
    var pose: CGFloat
    nonisolated var animatableData: CGFloat {
        get { pose }
        set { pose = newValue }
    }

    init(trial: InspectorTrial,track: InspectorTrack,t: InspectorText,pose: CGFloat) {
        self.trial = trial
        self.t = t
        self.pose = pose
        let coordinates = trial.samples.compactMap(track.reports.stop).map { track.stops[$0].coordinate }
        var west = 0.0, east = 0.0, north = -90.0, south = 90.0, x = 0.0
        var path = [CGPoint]()
        for (i,p) in coordinates.enumerated() {
            if i > 0 { x += (p.longitude-coordinates[i-1].longitude).remainder(dividingBy:360) }
            west = min(west,x)
            east = max(east,x)
            north = max(north,p.latitude)
            south = min(south,p.latitude)
            path.append(.init(x:x,y:p.latitude))
        }
        let cosine = cos((north+south)*Double.pi/360)
        points = path.map { CGPoint(x:($0.x-(west+east)/2)*cosine,y:(north+south)/2-$0.y) }
        coincident = path.count > 1 && east == west && north == south
    }

    var body: some View {
        Canvas { ctx,size in
            guard !points.isEmpty, let focus = trial.samples.firstIndex(of:trial.report) else { return }
            if trial.base == .rules { decisions(&ctx,size,focus) }
            else { geometry(&ctx,size,focus) }
        }
    }

    private func dot(_ ctx: inout GraphicsContext,_ p: CGPoint,_ color: Color,_ r: CGFloat,_ hollow: Bool,_ focus: Bool) {
        func disk(_ radius: CGFloat) -> Path {
            Path(ellipseIn:CGRect(x:p.x-radius,y:p.y-radius,width:radius*2,height:radius*2))
        }
        if focus {
            ctx.fill(disk(16),with:.radialGradient(Gradient(colors:[color.opacity(0.34),color.opacity(0)]),
                                                 center:p,startRadius:0,endRadius:16))
            ctx.stroke(disk(8),with:.color(color.opacity(0.65)),lineWidth:1)
        }
        ctx.fill(disk(r),with:.color(hollow ? paper:color))
        if hollow { ctx.stroke(disk(r),with:.color(color),lineWidth:1.6) }
    }

    private func line(_ ctx: inout GraphicsContext,_ a: CGPoint,_ b: CGPoint,_ color: Color,_ width: CGFloat) {
        var p = Path()
        p.move(to:a)
        p.addLine(to:b)
        ctx.stroke(p,with:.color(color),style:StrokeStyle(lineWidth:width,lineCap:.round))
    }

    private func decisions(_ ctx: inout GraphicsContext,_ size: CGSize,_ focus: Int) {
        let a = ctx.resolve(Text(t("trial_before")).font(InspectorToolComponents.font(12,.semibold)).foregroundColor(blue))
        let b = ctx.resolve(Text(t("trial_after")).font(InspectorToolComponents.font(12,.semibold)).foregroundColor(teal))
        let left = min(size.width*0.42,max(a.measure(in:size).width,b.measure(in:size).width)+30)
        let step = (size.width-26-left)/CGFloat(max(points.count-1,1))
        let y = 22+(size.height-44)*pose
        func x(_ i: Int) -> CGFloat { points.count == 1 ? left+step/2 : left+CGFloat(i)*step }
        ctx.draw(a,at:CGPoint(x:0,y:22),anchor:.leading)
        line(&ctx,CGPoint(x:x(0),y:22),CGPoint(x:x(points.count-1),y:22),blue.opacity(0.72),1.5)
        for i in points.indices {
            if y>34 { line(&ctx,CGPoint(x:x(i),y:28),CGPoint(x:x(i),y:y-6),blue.opacity(0.26*pose),1) }
            dot(&ctx,CGPoint(x:x(i),y:22),blue,i == focus ? 4 : 3,false,i == focus)
        }
        ctx.opacity = pose
        ctx.draw(b,at:CGPoint(x:0,y:y),anchor:.leading)
        var previous: Int?
        for i in points.indices where trial.retained & (1 << i) != 0 {
            if let previous {
                if trial.links & (1 << i) != 0 {
                    line(&ctx,CGPoint(x:x(previous),y:y),CGPoint(x:x(i),y:y),teal,2)
                } else if previous == i-1 {
                    for offset in [-2.5,2.5] {
                        let cx = x(i)-step/2+offset
                        line(&ctx,CGPoint(x:cx-2,y:y+5),CGPoint(x:cx+2,y:y-5),warm,1.6)
                    }
                }
            }
            previous = i
        }
        for i in points.indices {
            let removed = trial.retained & (1 << i) == 0
            let lift = removed && i == 1 && trial.links & 4 != 0
            dot(&ctx,CGPoint(x:x(i),y:y-(lift ? 14*pose : 0)),removed ? warm : teal,i == focus ? 4 : 3,removed,i == focus)
        }
    }

    private func geometry(_ ctx: inout GraphicsContext,_ size: CGSize,_ focus: Int) {
        let dx = points.reduce(CGFloat(1e-12)) { max($0,abs($1.x)) }
        let dy = points.reduce(CGFloat(1e-12)) { max($0,abs($1.y)) }
        let reveal = min(1,pose*1.6), chord = max(0,pose*2-1)
        let scale = min((size.width/2-20)/dx,(size.height/2-16)/dy)*(0.72+0.28*reveal)
        var positions = [CGPoint]()
        for (i,p) in points.enumerated() {
            let x = coincident ? 18+(size.width-36)*CGFloat(i)/CGFloat(points.count-1) : size.width/2+p.x*scale
            positions.append(CGPoint(x:x,y:size.height/2+p.y*scale))
        }
        var base = Path()
        base.addLines(positions)
        ctx.opacity = reveal
        ctx.stroke(base,with:.color(blue.opacity(0.08)),lineWidth:6)
        ctx.stroke(base,with:.color(blue.opacity(0.84)),style:StrokeStyle(lineWidth:1.45,lineCap:.round,lineJoin:.round))
        if !coincident,positions.count>1,let a = positions.first,let b = positions.last {
            line(&ctx,a,b,teal.opacity(0.12*chord),6)
            line(&ctx,a,b,teal.opacity(chord),2.25)
        }
        for (i,p) in positions.enumerated() {
            let edge = i == 0 || i == positions.count-1
            let outside = trial.decision == .outside
            dot(&ctx,p,outside ? warm : edge ? teal : blue,edge || i == focus ? 4 : 2.3,
                (!edge && pose > 0.56) || outside,i == focus)
        }
    }
}
