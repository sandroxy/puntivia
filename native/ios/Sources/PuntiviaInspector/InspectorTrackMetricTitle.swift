import UIKit

/// Separate the switchable metric from the point identifiers. The containing control owns the full hit area.
@MainActor final class InspectorTrackMetricTitle: UIView {
    private let name = UILabel(), reference = UILabel()
    private let pill = UIView()
    private let arrow = UIImageView(image:UIImage(systemName:"chevron.down",
        withConfiguration:UIImage.SymbolConfiguration(pointSize:9,weight:.bold)))

    var fixedReference = false
    private let widestPair, widestPoint: String
    private var title = "", points = "", shortTitle: String?

    init(count: Int, t: InspectorText) {
        widestPoint = String(format:t("track_report_point"),count)
        widestPair = "\(max(1,count-1)) → \(count)"
        super.init(frame:.zero)
        isUserInteractionEnabled = false
        accessibilityElementsHidden = true
        name.textColor = .pvEtch
        reference.textColor = .pvSub
        arrow.tintColor = .pvEtch
        arrow.contentMode = .center
        pill.backgroundColor = UIColor { traits in
            traits.userInterfaceStyle == .dark ? UIColor(red:1,green:0.86,blue:0.68,alpha:0.16)
                : UIColor(red:0.44,green:0.23,blue:0.07,alpha:0.115)
        }
        pill.layer.cornerRadius = 11
        addSubview(pill)
        addSubview(name)
        addSubview(arrow)
        addSubview(reference)
    }
    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func show(_ title: String, _ points: String, compact: String? = nil) {
        self.title = title
        self.points = points
        shortTitle = compact
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 32 else { return }
        // Reserve the widest pair so the title stays put while scrubbing across digit boundaries.
        let ids = fixedReference ? points : points.contains("→") ? widestPair : (points.isEmpty ? "" : widestPoint)
        let room = bounds.width - 32
        func fits(_ text: String, _ numbers: String, at size: CGFloat) -> Bool {
            let a = (text as NSString).size(withAttributes:[.font:UIFont.systemFont(ofSize:size,weight:.semibold)])
            let b = (numbers as NSString).size(withAttributes:[.font:UIFont.monospacedDigitSystemFont(ofSize:size,weight:.medium)])
            return ceil(a.width)+ceil(b.width) <= room
        }
        let textTitle = fits(title,ids,at:10.5) ? title : shortTitle ?? title
        let tight = !fits(textTitle,ids,at:10.5)
        let reserved = tight ? ids.replacingOccurrences(of:" → ",with:"→") : ids
        var size: CGFloat = 12
        while size > 9 && !fits(textTitle,reserved,at:size) { size -= 0.5 }
        // A long pair can still exceed half the card on a compact phone. Reclaim padding first.
        let packed = !fits(textTitle,reserved,at:size)
        let leading: CGFloat = packed ? 5 : 7, chevron: CGFloat = packed ? 12 : 16
        let tail: CGFloat = packed ? 2 : 3, gap: CGFloat = packed ? 3 : 6
        name.font = .systemFont(ofSize:size,weight:.semibold)
        reference.font = .monospacedDigitSystemFont(ofSize:size,weight:.medium)
        name.text = textTitle
        let numbers = tight ? points.replacingOccurrences(of:" → ",with:"→") : points
        reference.attributedText = NSAttributedString(string:numbers,attributes:[.kern:packed ? -0.4 : 0])
        let text = ceil(name.intrinsicContentSize.width), width = leading+text+chevron+tail
        pill.frame = CGRect(x:0,y:0,width:width,height:bounds.height)
        name.frame = CGRect(x:leading,y:0,width:text,height:bounds.height)
        arrow.frame = CGRect(x:text+leading,y:0,width:chevron,height:bounds.height)
        reference.frame = CGRect(x:width+gap,y:0,width:max(0,bounds.width-width-gap),height:bounds.height)
    }
}
