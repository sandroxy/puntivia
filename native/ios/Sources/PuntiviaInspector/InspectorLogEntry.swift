import SwiftUI

private struct HistoryTimeAnchor: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil
    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) {
        value = nextValue() ?? value
    }
}

/// Each day is a separate timeline. The rule and its centre share the row's actual bounds.
@MainActor struct InspectorLogEntry: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let record: InspectorHistoryRecord
    let first, last, sameSecond: Bool
    private var timestamp: String { text.readingTime(record.receivedAtMs, precise: sameSecond) }
    private var text: InspectorHistoryText { .init(t: t) }
    private var ink: Color {
        if record.category == "error" || record.outcome == "failed" { return UI.color(.pvBad) }
        if record.category == "accepted" { return UI.color(.pvSuccess) }
        return record.isRequest ? UI.color(.pvSub) : UI.color(.themed(0x78531C,0xE4BF75))
    }
    var body: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 5) {
                Text(timestamp).font(UI.numericSerif(20)).monospacedDigit().lineLimit(1).minimumScaleFactor(0.75)
                    .inspectorTimelineTime()
                Text(text.status(record) + "  ·  " + text.summary(record))
                    .font(UI.font(13)).foregroundColor(UI.color(.pvSub)).lineLimit(2)
            }.frame(maxWidth: .infinity,alignment: .leading)
            if record.isRequest, let count = record.fields["deliveredCount"] {
                Text(String(format:t("history_fixes"),count)).font(UI.numericSerif(14)).monospacedDigit()
                    .foregroundColor(UI.color(.pvSub))
            } else if !record.isRequest, let value = text.accuracy(record) {
                Text(value).font(UI.numericSerif(17)).foregroundColor(ink).monospacedDigit()
                    .fixedSize(horizontal: true, vertical: false)
            }
            Image(systemName: "chevron.right").font(.system(size: 11,weight: .medium))
                .foregroundColor(UI.color(.pvSub)).accessibilityHidden(true)
        }.multilineTextAlignment(.leading).foregroundColor(UI.color(.pvInk)).padding(.leading,22)
         .padding(.vertical,12).frame(minHeight: 80).contentShape(Rectangle())
         .inspectorTimeline(first: first, last: last, ink: ink)
    }
}

extension View {
    func inspectorTimelineTime() -> some View {
        anchorPreference(key: HistoryTimeAnchor.self, value: .bounds) { $0 }
    }
    /// The node follows the timestamp even when minimum heights add space around a short row.
    func inspectorTimeline(first: Bool, last: Bool, ink: Color) -> some View {
        backgroundPreferenceValue(HistoryTimeAnchor.self) { time in
            GeometryReader { geometry in
                let centre = time.map { geometry[$0].midY } ?? geometry.size.height / 2
                Canvas { ctx, size in
                    var line = Path()
                    line.move(to: CGPoint(x: 4, y: first ? centre : 0))
                    line.addLine(to: CGPoint(x: 4, y: last ? centre : size.height))
                    ctx.stroke(line, with: .color(Color(uiColor: .pvLine)), lineWidth: 1)
                    ctx.fill(Path(ellipseIn: CGRect(x: 0.5, y: centre - 3.5, width: 7, height: 7)), with: .color(ink))
                }
            }.allowsHitTesting(false).accessibilityHidden(true)
        }
    }
}
