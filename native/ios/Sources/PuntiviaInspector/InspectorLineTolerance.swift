import SwiftUI

/// Fine control at walking scale. Positions are piecewise linear between the labelled marks.
@MainActor final class InspectorLineTolerance: UIControl {
    private let steps: [CGFloat] = [0,1,2,5,10,20,50]
    private let title = UILabel(), number = UILabel()
    private(set) var value = 0.0
    private let t: InspectorText
    private var waiting: DispatchWorkItem?
    var adjust: ((Double) -> Void)?
    private var length: CGFloat { max(1,bounds.width-28) }
    private var color: UIColor { InspectorTrackComparisonPlot.result }

    init(_ t: InspectorText) {
        self.t = t
        super.init(frame:.zero)
        contentMode = .redraw
        isOpaque = false
        isAccessibilityElement = true
        accessibilityIdentifier = "puntivia.trackTolerance"
        accessibilityLabel = t("track_line_tolerance")
        accessibilityTraits = .adjustable
        title.textColor = .pvSub
        title.font = .systemFont(ofSize:13,weight:.semibold)
        number.textColor = color
        number.textAlignment = .right
        number.font = .monospacedDigitSystemFont(ofSize:19,weight:.medium)
        for label in [title,number] {
            label.adjustsFontSizeToFitWidth = true
            label.minimumScaleFactor = 0.65
            addSubview(label)
        }
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    override func layoutSubviews() {
        super.layoutSubviews()
        title.frame = CGRect(x:0,y:0,width:bounds.midX,height:28)
        number.frame = CGRect(x:bounds.midX,y:0,width:bounds.midX,height:28)
    }

    static func decimal(_ value: Double) -> String {
        let raw = String(value)
        if raw.hasSuffix(".0") { return String(raw.dropLast(2)) }
        let pair = raw.split(separator:"e")
        guard pair.count == 2, let exponent = Int(pair[1]) else { return raw }
        let digits = pair[0].filter { $0 != "." }
        let position = exponent+1
        if position < 1 { return "0."+String(repeating:"0",count:-position)+digits }
        if position >= digits.count { return digits+String(repeating:"0",count:position-digits.count) }
        return digits.prefix(position)+"."+digits.dropFirst(position)
    }
    static func caption(_ value: Double) -> String {
        let text = decimal(value)
        return (text.count > 9 ? String(format:"%.3g",value) : text)+" m"
    }

    func display(_ meters: Double,pending: Bool) {
        value = meters
        if !pending {
            waiting?.cancel()
            waiting = nil
            title.text = t("track_line_tolerance")
        } else if waiting == nil {
            // Avoid flashing a progress label for computations that finish between frames.
            let work = DispatchWorkItem { [weak self] in
                guard let self else { return }
                self.title.text = self.t("track_line_updating")
            }
            waiting = work
            DispatchQueue.main.asyncAfter(deadline:.now()+0.15,execute:work)
        }
        number.text = Self.caption(meters)
        accessibilityValue = Self.decimal(meters)+" m"
        setNeedsDisplay()
    }

    private func tune(_ touch: UITouch) {
        let x = min(6,max(0,(touch.location(in:self).x-14)*6/length))
        let i = min(5,Int(x))
        let meters = steps[i]+(steps[i+1]-steps[i])*(x-CGFloat(i))
        adjust?(Double((meters*10).rounded())/10)
    }
    override func accessibilityIncrement() { adjust?(((value*10).rounded()+1)/10) }
    override func accessibilityDecrement() { adjust?(max(0,((value*10).rounded()-1)/10)) }
    override func beginTracking(_ touch: UITouch,with event: UIEvent?) -> Bool {
        guard touch.location(in:self).y > 26 else { return false }
        tune(touch)
        return true
    }
    override func continueTracking(_ touch: UITouch,with event: UIEvent?) -> Bool { tune(touch); return true }
    override func endTracking(_ touch: UITouch?,with event: UIEvent?) { if let touch { tune(touch) } }

    override func draw(_ rect: CGRect) {
        let v = min(50,CGFloat(value))
        let i = max(0,(steps.firstIndex(where:{ $0 >= v }) ?? 6)-1)
        let x = 14+length*(CGFloat(i)+(v-steps[i])/(steps[i+1]-steps[i]))/6
        func bar(_ rect: CGRect,_ ink: UIColor) { ink.setFill(); UIRectFill(rect) }
        bar(CGRect(x:14,y:39,width:length,height:1.4),.pvLine)
        bar(CGRect(x:14,y:39,width:x-14,height:1.6),color)
        for j in 0...30 {
            let p = 14+length*CGFloat(j)/30
            let major = j%5 == 0
            let alpha = major ? 0.8 : 0.32
            let ink = p <= x+0.1 ? color : UIColor.pvSub
            bar(CGRect(x:p-0.5,y:50,width:1,height:major ? 10 : 4),ink.withAlphaComponent(alpha))
            if major {
                let label = (String(Int(steps[j/5]))+(j == 30 && value > 50 ? "+" : "")) as NSString
                let attrs: [NSAttributedString.Key:Any] = [.font:UIFont.monospacedDigitSystemFont(ofSize:11,weight:.medium),.foregroundColor:ink]
                label.draw(at:CGPoint(x:p-label.size(withAttributes:attrs).width/2,y:64),withAttributes:attrs)
            }
        }
        for (radius,ink) in [(13.0,color.withAlphaComponent(0.09)),(7.5,color),(5.5,UIColor.pvCanvas),(3.5,color)] {
            ink.setFill()
            UIBezierPath(ovalIn:CGRect(x:x-radius,y:40-radius,width:2*radius,height:2*radius)).fill()
        }
    }
}

@MainActor struct InspectorToleranceInput: View {
    private typealias UI = InspectorToolComponents
    let t: InspectorText
    @State var text: String
    let apply: (Double) -> Void
    @State private var submitted = false
    private func validation(_ input: String) -> String? {
        let raw = input.trimmingCharacters(in:.whitespacesAndNewlines)
        return !raw.isEmpty && InspectorTrackProcessing.Rule.accuracy.accepts(raw) ? nil : t("track_line_invalid")
    }
    var body: some View {
        VStack(spacing:16) {
            InspectorInputField(t:t,title:t("track_line_tolerance"),placeholder:"0",id:"trackToleranceValue",
                text:$text,kind:.number,unit:"m",helper:t("track_line_explanation"),
                error:submitted ? validation(text) : nil,validation:validation)
            Button {
                submitted = true
                if validation(text) == nil, let number = Double(text.trimmingCharacters(in:.whitespacesAndNewlines)) { apply(number) }
            } label: { UI.primary(t("apply")) }
                .buttonStyle(InspectorPressStyle()).accessibilityIdentifier("puntivia.trackApplyTolerance")
        }.padding(.top,4)
    }
}
