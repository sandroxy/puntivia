import UIKit

/// Both controls describe the same rolling minute. Reproject real observations across
/// the two widths, keeping the SDK view and all type outside the animation.
@MainActor final class InspectorRecordingTransition {
    private let source: CGRect
    private let axis: CGRect
    private let originalSize: CGSize
    private let face = InspectorOpticalSurface(.face,radius:23)
    private let moving: InspectorReceiptScale
    private let scale: InspectorReceiptScale
    private let controls: [UIView]
    private let panel: UIView
    private var display: CADisplayLink?
    private var started: CFTimeInterval = 0
    private var completion: (() -> Void)?
    private var destination = CGRect.zero
    private var ruler = CGRect.zero
    var closing: Bool { completion != nil }

    init?(source control: InspectorRecordingReturn, in root: UIView, model: InspectorRecording,
          panel: UIView, scale: InspectorReceiptScale, controls: [UIView]) {
        guard !control.scale.isHidden, !control.isHidden, control.bounds.width > 0 else { return nil }
        source = control.convert(control.bounds,to:root)
        axis = control.scale.convert(control.scale.bounds,to:root)
        originalSize = root.bounds.size
        moving = InspectorReceiptScale(model,control.t)
        moving.isAccessibilityElement = false
        moving.isUserInteractionEnabled = false
        self.controls = controls
        self.panel = panel
        self.scale = scale
    }

    func start(in canvas: UIView, close: (() -> Void)? = nil) {
        finish()
        canvas.layoutIfNeeded()
        destination = panel.convert(panel.bounds,to:canvas)
        ruler = scale.convert(scale.bounds,to:canvas)
        guard !UIAccessibility.isReduceMotionEnabled, canvas.bounds.size == originalSize,
              destination.insetBy(dx:-1,dy:-1).contains(ruler), !axis.isEmpty,
              source.contains(axis), canvas.bounds.contains(source) else { close?(); return }
        completion = close
        face.isUserInteractionEnabled = false
        canvas.insertSubview(face, belowSubview:panel)
        moving.frame = canvas.bounds
        canvas.addSubview(moving)
        scale.alpha = 0
        started = CACurrentMediaTime()
        update(close == nil ? 0 : 1)
        let link = CADisplayLink(target:self,selector:#selector(step))
        display = link
        link.add(to:.main,forMode:.common)
    }

    @objc private func step(_ link: CADisplayLink) {
        guard moving.superview?.bounds.size == originalSize else { finish(); return }
        // Use presentation time. A slow map frame must not keep the controls faded
        // for several extra frames while the UI catches up.
        let elapsed = max(0,link.targetTimestamp-started)
        let t = CGFloat(min(1,elapsed/(closing ? 0.33 : 0.48)))
        update(closing ? 1-t : t)
        if t >= 1 { finish() }
    }

    private func update(_ phase: CGFloat) {
        func ease(_ time: CGFloat) -> CGFloat {
            let t = max(0,min(1,time))
            return t*t*(3-2*t)
        }
        // The ruler can grow with the surface. Reveal the full-size controls
        // only when the material has reached their edges.
        let amount = ease(phase/0.73)
        func interpolate(_ a: CGFloat,_ b: CGFloat) -> CGFloat { a + (b-a)*amount }
        face.frame = CGRect(x:interpolate(source.minX,destination.minX),y:interpolate(source.minY,destination.minY),
                            width:interpolate(source.width,destination.width),height:interpolate(source.height,destination.height))
        let start = CGPoint(x:interpolate(axis.minX+4,ruler.minX+23),y:interpolate(axis.midY,ruler.minY+30))
        moving.placeAxis(at:start,width:interpolate(axis.width-8,ruler.width-46),expansion:amount)
        let opacity = ease((phase-0.73)/0.27)
        controls.forEach { $0.alpha = opacity }
    }

    func finish() {
        guard let display else { return }
        display.invalidate()
        self.display = nil
        face.removeFromSuperview()
        moving.removeFromSuperview()
        scale.alpha = 1
        controls.forEach { $0.alpha = 1 }
        let close = completion
        completion = nil
        close?()
    }
}
