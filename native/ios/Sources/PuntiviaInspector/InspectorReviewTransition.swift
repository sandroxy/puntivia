import UIKit

/// Only one observation moves between the receipt and playback clocks. The scales never interpolate.
@MainActor final class InspectorReviewTransition {
    private let summary: [UIView]
    private let face, player: UIView
    private let ruler: InspectorTrackRuler
    private let stem = UIView()
    private let tip = UIView()
    private var done = false

    init(_ summary: [UIView], face: UIView, player: UIView, ruler: InspectorTrackRuler) {
        self.summary = summary.filter { $0 !== face }
        self.face = face
        self.player = player
        self.ruler = ruler
    }

    func begin(in canvas: UIView, scale: InspectorReceiptScale, received: Int64, destination: UIView) {
        guard !UIAccessibility.isReduceMotionEnabled, let origin = scale.position(of:received),
              let panel = scale.superview, !ruler.isHidden, ruler.bounds.width > 0 else { finish(); return }
        let start = scale.convert(origin,to:canvas)
        let target = ruler.convert(ruler.needleEnd,to:canvas)
        let frame = panel.convert(panel.bounds,to:canvas)
        guard frame.contains(start), frame.contains(CGPoint(x:start.x,y:start.y-19)) else { finish(); return }
        let end = destination.convert(destination.bounds,to:canvas)
        let ink = UIColor.themed(0x006878,0x9aeaf3)
        stem.frame = CGRect(x:start.x-1,y:start.y-19,width:2,height:19)
        stem.layer.cornerRadius = 1
        stem.layer.shadowColor = ink.resolvedColor(with:canvas.traitCollection).cgColor
        stem.layer.shadowRadius = 6
        stem.layer.shadowOffset = .zero
        stem.layer.shadowOpacity = 0.85
        stem.alpha = 0
        stem.isUserInteractionEnabled = false
        stem.backgroundColor = ink
        tip.backgroundColor = ink
        tip.frame = CGRect(x:-1.5,y:-2.5,width:5,height:5)
        tip.layer.cornerRadius = 2.5
        stem.addSubview(tip)
        canvas.addSubview(stem)
        player.alpha = 0
        ruler.alpha = 0
        // Leave one solid face behind both sets of readings. The new clock only appears
        // once the old labels have cleared and the receiving needle waits for the stem.
        UIView.animateKeyframes(withDuration:0.46,delay:0,options:[.calculationModeLinear]) {
            UIView.addKeyframe(withRelativeStartTime:0,relativeDuration:0.14) { self.stem.alpha = 1 }
            UIView.addKeyframe(withRelativeStartTime:0.10,relativeDuration:0.34) {
                self.summary.forEach { $0.alpha = 0 }
            }
            UIView.addKeyframe(withRelativeStartTime:0.22,relativeDuration:0.46) { self.face.frame = end }
            UIView.addKeyframe(withRelativeStartTime:0.12,relativeDuration:0.62) {
                self.stem.frame = CGRect(x:target.x-1,y:target.y-38,width:2,height:38)
                self.stem.backgroundColor = .pvEtch
                self.tip.backgroundColor = .pvEtch
                self.tip.transform = CGAffineTransform(scaleX:0.4,y:0.4)
            }
            UIView.addKeyframe(withRelativeStartTime:0.44,relativeDuration:0.48) { self.player.alpha = 1 }
            UIView.addKeyframe(withRelativeStartTime:0.72,relativeDuration:0.26) { self.ruler.alpha = 1 }
            UIView.addKeyframe(withRelativeStartTime:0.78,relativeDuration:0.22) { self.stem.alpha = 0 }
        } completion: { [weak self] _ in MainActor.assumeIsolated { self?.finish() } }
    }

    func finish() {
        guard !done else { return }
        done = true
        stem.removeFromSuperview()
        face.layer.removeAllAnimations()
        face.alpha = 0
        ruler.layer.removeAnimation(forKey:"opacity")
        ruler.alpha = 1
        summary.forEach { $0.layer.removeAnimation(forKey:"opacity"); $0.alpha = 0 }
        player.layer.removeAnimation(forKey:"opacity")
        player.alpha = 1
    }
}
