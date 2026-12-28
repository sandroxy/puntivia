import UIKit

/// The two clocks share a fixed width so a changing section or fix count cannot move them.
@MainActor final class InspectorTrackReadout: UIView {
    private let duration: Int64
    let durationText: String
    private let t: InspectorText
    let elapsed = UILabel(), section = UILabel(), total = UILabel()
    private var full = "", compact = "", minimum = ""
    private var lastUnit: Int64?

    init(duration: Int64, t: InspectorText) {
        self.duration = duration
        durationText = InspectorTrackRuler.elapsed(duration, duration: duration)
        self.t = t
        super.init(frame: .zero)
        for label in [elapsed, section, total] {
            label.font = InspectorStyle.text(12, label === section ? .semibold : .medium)
            label.textColor = label === section ? .pvEtch : .pvSub
            label.minimumScaleFactor = 0.65
            label.adjustsFontSizeToFitWidth = true
            addSubview(label)
        }
        elapsed.accessibilityIdentifier = "puntivia.trackElapsed"
        section.accessibilityIdentifier = "puntivia.trackSection"
        total.accessibilityIdentifier = "puntivia.trackTotal"
        elapsed.textAlignment = .left
        section.textAlignment = .center
        total.textAlignment = .right
        total.text = durationText
    }

    @available(*, unavailable) required init?(coder: NSCoder) { fatalError() }

    func display(_ progress: Int64) {
        let unit = duration < 1000 ? progress : progress / 1000
        guard lastUnit != unit else { return }
        lastUnit = unit
        elapsed.text = InspectorTrackRuler.elapsed(progress, duration: duration)
    }

    func showSection(_ ordinal: Int, of count: Int, repeated: Int?) {
        let ratio = "\(ordinal)/\(count)"
        minimum = ratio
        if let repeated {
            let detail = count == 1 ? String(format: t("track_count"), repeated) : ratio
            full = t("track_same") + " · " + detail
            compact = t("track_same_short") + (count == 1 ? " ×\(repeated)" : " · " + ratio)
        } else {
            full = String(format: t("track_section"), ordinal, count)
            compact = ratio
        }
        section.accessibilityLabel = full
        setNeedsLayout()
    }

    func showResume(_ ordinal: Int, of count: Int, reason: String, pause: String?) {
        let ratio = "\(ordinal)/\(count)"
        let suffix = pause.map { " "+$0 } ?? ""
        minimum = ratio
        compact = ratio+" · "+reason
        full = compact+suffix
        section.accessibilityLabel = full
        setNeedsLayout()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        let side = min(ceil(total.intrinsicContentSize.width) + 1, bounds.width * 0.28)
        let middle = max(0, bounds.width - 2 * (side + 6))
        elapsed.frame = CGRect(x: 0, y: 0, width: side, height: bounds.height)
        total.frame = CGRect(x: bounds.width - side, y: 0, width: side, height: bounds.height)
        section.frame = CGRect(x: side + 6, y: 0, width: middle, height: bounds.height)
        func width(_ text: String) -> CGFloat {
            ceil((text as NSString).size(withAttributes:[.font:section.font as Any]).width)
        }
        if width(full) <= middle { section.text = full }
        else if width(compact)*section.minimumScaleFactor <= middle { section.text = compact }
        else { section.text = minimum }
    }
}
