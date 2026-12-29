import SwiftUI

/// Foreground and background share a single receipt-time axis, independent of the sampling clock.
struct InspectorBackgroundStrip: View {
    typealias UI = InspectorToolComponents
    typealias Window = InspectorBackgroundTimeline.Window
    let t: InspectorText
    let timeline: InspectorBackgroundTimeline?
    let visibility: InspectorBackgroundTimeline.Visibility?
    let stopped: Double?
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var clock = Date()
    private var live: Bool { stopped == nil && visibility?.isHidden == false }

    private var dark: Bool { scheme == .dark }
    private var ink: Color { Color(uiColor: .pvSub) }
    private var accepted: Color { Self.acceptedColor(dark) }
    private static func acceptedColor(_ dark: Bool) -> Color {
        dark ? Color(red: 0.57, green: 0.93, blue: 0.95) : Color(red: 0, green: 0.4, blue: 0.46)
    }
    private var skipped: Color { Self.skippedColor(dark) }
    private static func skippedColor(_ dark: Bool) -> Color {
        dark ? Color(red: 0.88, green: 0.73, blue: 0.53) : Color(red: 0.53, green: 0.33, blue: 0.13)
    }

    struct Key: View {
        let label: String
        @Environment(\.colorScheme) private var scheme
        var body: some View {
            Canvas { context, _ in
                let dark = scheme == .dark
                let used = label == "history_accepted"
                let color =
                    used ? InspectorBackgroundStrip.acceptedColor(dark) : InspectorBackgroundStrip.skippedColor(dark)
                func stroke(_ x: CGFloat, _ y: CGFloat, _ u: CGFloat, _ v: CGFloat, _ ink: Color) {
                    var path = Path()
                    path.move(to: CGPoint(x: x, y: y))
                    path.addLine(to: CGPoint(x: u, y: v))
                    context.stroke(path, with: .color(ink), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
                }
                if label == "history_error" {
                    stroke(2, 4, 8, 10, Color(uiColor: .pvBad))
                    stroke(2, 10, 8, 4, Color(uiColor: .pvBad))
                } else {
                    let y: CGFloat = used ? 11 : 3
                    stroke(1, y, 9, y, Color(uiColor: .pvSub).opacity(0.55))
                    stroke(5, y, 5, used ? 3 : 11, color)
                    if used {
                        context.fill(
                            Path(ellipseIn: CGRect(x: 3.3, y: 1.3, width: 3.4, height: 3.4)), with: .color(color))
                    }
                }
            }.frame(width: 10, height: 14).accessibilityHidden(true)
        }
    }
    private var rim: Color { dark ? Color(red: 0.57, green: 0.79, blue: 1) : Color(red: 0.25, green: 0.44, blue: 0.65) }
    private var wash: Gradient {
        let blue = dark ? Color(red: 0.3, green: 0.58, blue: 0.91) : Color(red: 0.33, green: 0.51, blue: 0.8)
        return Gradient(colors: [blue.opacity(0.32), blue.opacity(0.14), blue.opacity(0)])
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 5) {
                Text(t("background_distribution")).font(UI.font(12, .semibold)).foregroundColor(ink)
                Spacer(minLength: 4)
                RoundedRectangle(cornerRadius: 2)
                    .fill(
                        LinearGradient(
                            colors: [rim.opacity(0.72), rim.opacity(0.16)], startPoint: .top, endPoint: .bottom)
                    )
                    .frame(width: 13, height: 10).accessibilityHidden(true)
                Text(t("background_interval")).font(UI.font(12))
                    .foregroundColor(dark ? rim : Color(red: 0.19, green: 0.37, blue: 0.56))
            }
            if let timeline, let visibility {
                let end = Int64(stopped ?? (clock.timeIntervalSince1970 * 1000))
                chart(timeline, visibility, until: end)
            } else {
                plot(nil)
            }
        }
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("puntivia.backgroundTimeline")
        // UIKit owns presentation. A SwiftUI scene phase can remain inactive in this host.
        // Advance the receipt axis even in complete silence, only while the strip is live.
        .task(id: live) {
            guard live else { return }
            while !Task.isCancelled {
                clock = Date()
                do { try await Task.sleep(nanoseconds: 250_000_000) } catch { return }
            }
        }
    }

    private func chart(
        _ data: InspectorBackgroundTimeline, _ visibility: InspectorBackgroundTimeline.Visibility,
        until: Int64
    ) -> some View {
        let clock = InspectorHistoryText(t: t)
        let start = data.startTime(visibility, until: until)
        return VStack(spacing: 0) {
            GeometryReader { proxy in
                plot(data.window(visibility, until: until, count: Int(proxy.size.width / 3)))
            }.frame(height: 96)
            HStack {
                Text(clock.readingTime(start, precise: false))
                Spacer(minLength: 4)
                Text(clock.readingTime(max(start, until), precise: false))
            }.font(Font(InspectorStyle.monospaced(11))).foregroundColor(ink).lineLimit(1).minimumScaleFactor(0.7)
        }
    }

    private func plot(_ window: Window?) -> some View {
        Canvas { c, size in
            let width = max(1, size.width - 10)
            let y: CGFloat = 59
            c.translateBy(x: 5, y: 0)
            if let window {
                for band in window.bands { drawBand(&c, band, window: window, width: width) }
            }
            for i in 0...40 {
                let x = width * CGFloat(i) / 40
                if i % 10 == 0 {
                    for row in stride(from: CGFloat(27), to: 89, by: 8) {
                        line(&c, x, row, x, row + 0.2, 1.15, ink.opacity(0.3))
                    }
                } else {
                    line(&c, x, y - 1, x, y + (i % 5 == 0 ? 5 : 2), 0.7, ink.opacity(0.38))
                }
            }
            line(&c, 0, y, width, y, 0.75, ink.opacity(0.47))
            if let window { draw(&c, window, width: width, y: y) }
        }.frame(height: 96).accessibilityHidden(true)
    }

    private func drawBand(
        _ c: inout GraphicsContext, _ band: InspectorBackgroundTimeline.Band,
        window: Window, width: CGFloat
    ) {
        let a = width * window.fraction(band.start)
        let b = width * window.fraction(band.end)
        let mid = (a + b) / 2
        var layer = c
        if !reduceMotion && stopped == nil && band.returned {
            layer.opacity = min(1, 0.48 + Double(window.end - band.end) / 1100)
        }
        layer.fill(
            Path(CGRect(x: a, y: 13, width: b - a, height: 78)),
            with: .linearGradient(wash, startPoint: CGPoint(x: a, y: 13), endPoint: CGPoint(x: a, y: 91)))
        var gap: CGFloat = 0
        if let text = band.duration {
            let label = layer.resolve(
                Text(text).font(.system(size: 10.5, weight: .medium, design: .monospaced))
                    .foregroundColor(dark ? rim : Color(red: 0.16, green: 0.32, blue: 0.5)))
            let width = label.measure(in: CGSize(width: 120, height: 18)).width
            if b - a >= width + 25 {
                gap = width / 2 + 5
                layer.draw(label, at: CGPoint(x: mid, y: 12))
            }
        }
        line(&layer, a, 13, mid - gap, 13, 1, rim.opacity(0.82))
        line(&layer, mid + gap, 13, b, 13, 1, rim.opacity(0.82))
        if band.entered { edge(&layer, a) }
        if band.returned { edge(&layer, b) }
    }

    private func edge(_ c: inout GraphicsContext, _ x: CGFloat) {
        let path = Path(CGRect(x: x - 0.4, y: 13, width: 0.8, height: 78))
        c.fill(
            path,
            with: .linearGradient(
                Gradient(colors: [rim.opacity(0.86), rim.opacity(0.06)]),
                startPoint: CGPoint(x: x, y: 13), endPoint: CGPoint(x: x, y: 91)))
        line(&c, x, 13, x, 18, 1.7, rim)
    }

    private func line(
        _ c: inout GraphicsContext, _ x: CGFloat, _ y: CGFloat, _ u: CGFloat, _ v: CGFloat,
        _ weight: CGFloat, _ color: Color
    ) {
        var path = Path()
        path.move(to: CGPoint(x: x, y: y))
        path.addLine(to: CGPoint(x: u, y: v))
        c.stroke(path, with: .color(color), style: StrokeStyle(lineWidth: weight, lineCap: .round))
    }

    private func draw(_ c: inout GraphicsContext, _ window: Window, width: CGFloat, y: CGFloat) {
        var cross: CGFloat = -10
        for (i, column) in window.columns.enumerated() {
            let x = width * CGFloat(i) / CGFloat(window.columns.count - 1)
            if column.accepted > 0 {
                let top = y - 25 - min(10, 4 * log(CGFloat(column.accepted)))
                if dark { line(&c, x, y - 2, x, top, 5, accepted.opacity(0.09)) }
                line(&c, x, y - 2, x, top, 1.65, accepted.opacity(0.94))
                c.fill(
                    Path(ellipseIn: CGRect(x: x - 1.6, y: top - 1.6, width: 3.2, height: 3.2)), with: .color(accepted))
            }
            if column.discarded > 0 {
                let bottom = y + 13 + min(7, 3 * log(CGFloat(column.discarded)))
                line(&c, x, y + 2, x, bottom, 1.6, skipped)
            }
            if column.errors > 0, x - cross >= 7 {
                line(&c, x - 2.4, y - 2.4, x + 2.4, y + 2.4, 1.7, Color(uiColor: .pvBad))
                line(&c, x - 2.4, y + 2.4, x + 2.4, y - 2.4, 1.7, Color(uiColor: .pvBad))
                cross = x
            }
        }
        guard !reduceMotion, stopped == nil, let mark = window.latest else { return }
        let strength = 1 - Double(window.end - mark.time) / 950
        guard strength > 0 else { return }
        let x = width * window.fraction(mark.time)
        let color =
            mark.category == "accepted" ? accepted : mark.category == "discarded" ? skipped : Color(uiColor: .pvBad)
        // Keep the center on the receipt. Narrow the halo toward the boundaries without moving the mark.
        let radius = min(17, min(x, width - x) + 5)
        let glow = Gradient(colors: [color.opacity(strength * 0.42), color.opacity(0)])
        c.translateBy(x: x, y: y)
        c.scaleBy(x: radius / 17, y: 1)
        c.fill(
            Path(ellipseIn: CGRect(x: -17, y: -17, width: 34, height: 34)),
            with: .radialGradient(glow, center: .zero, startRadius: 0, endRadius: 17))
    }
}
