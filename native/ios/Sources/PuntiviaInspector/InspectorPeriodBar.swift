import SwiftUI

/// The bracket is the launch interval, never a second playback slider.
@MainActor final class InspectorPeriodBar: UIView {
    private let title = UILabel()
    private let times = UILabel()
    private let t: InspectorText
    private let strip: UIHostingController<InspectorBackgroundDistribution.Framed>
    private let action = InspectorActionButton(primary:false,compact:true,onFace:true)
    var activate: (() -> Void)?

    init(parent: UIViewController, data: InspectorBackgroundSnapshot, index: Int,
         period: InspectorPeriodKey, local: Bool, t: InspectorText) {
        self.t = t
        strip = UIHostingController(rootView:.init(data:data,index:index))
        super.init(frame:.zero)
        parent.addChild(strip)
        strip.view.backgroundColor = .clear
        strip.view.isUserInteractionEnabled = false
        addSubview(strip.view)
        strip.didMove(toParent:parent)
        title.textColor = .pvEtch
        title.font = InspectorStyle.text(12,.semibold)
        title.numberOfLines = 0
        title.text = local ? t(period.phaseTitle) : t("review_whole_label")+"  ·  " +
            t(period.background ? "background_phase_back" : "background_phase_front")
        addSubview(title)
        times.text = period.rangeText(t)
        times.font = .monospacedDigitSystemFont(ofSize:12,weight:.regular)
        times.textColor = .pvSub
        times.numberOfLines = 0
        addSubview(times)
        action.accessibilityIdentifier = "puntivia.reviewSwitchRange"
        action.setTitle(t(local ? "review_whole" : "review_local"),for:.normal)
        action.titleLabel?.font = InspectorStyle.text(13,.semibold)
        action.contentEdgeInsets = .init(top:6,left:12,bottom:6,right:12)
        action.layer.cornerRadius = 13
        action.addTarget(self,action:#selector(tap),for:.touchUpInside)
        addSubview(action)
    }

    @available(*,unavailable) required init?(coder:NSCoder) { fatalError() }
    @objc private func tap() { activate?() }

    func showAction(_ visible: Bool) {
        action.isHidden = !visible
    }

    // Both actions reserve the same width so the interval keeps its position in the overview.
    private func sizes(_ width: CGFloat) -> (button: CGSize, title: CGSize, times: CGSize) {
        let font = action.titleLabel?.font ?? InspectorStyle.text(13,.semibold)
        let options = [t("review_whole"),t("review_local")].map { $0 as NSString }
        let attributes: [NSAttributedString.Key:Any] = [.font:font]
        let ideal = options.map { $0.size(withAttributes:attributes).width }.max() ?? 0
        let right = min(width*0.43,126,ceil(ideal)+26)
        let space = CGSize(width:max(1,right-24),height:500)
        let needed = options.map { $0.boundingRect(with:space,options:.usesLineFragmentOrigin,
                                                    attributes:attributes,context:nil).height }.max() ?? 0
        let left = CGSize(width:max(1,width-right-10),height:500)
        return (CGSize(width:right,height:max(44,ceil(needed)+12)),title.sizeThatFits(left),times.sizeThatFits(left))
    }

    func height(width: CGFloat) -> CGFloat {
        let s = sizes(width)
        return 8+max(s.button.height,s.title.height+s.times.height+32)
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let w = bounds.width, h = bounds.height-8, s = sizes(w)
        let left = max(1,w-s.button.width-10)
        let y = 8+(h-32-s.title.height-s.times.height)/2
        title.frame = CGRect(x:0,y:y,width:left,height:s.title.height)
        times.frame = CGRect(x:0,y:title.frame.maxY+2,width:left,height:s.times.height)
        strip.view.frame = CGRect(x:0,y:times.frame.maxY,width:left,height:30)
        action.frame = CGRect(x:w-s.button.width,y:8+(h-s.button.height)/2,width:s.button.width,height:s.button.height)
    }
}
