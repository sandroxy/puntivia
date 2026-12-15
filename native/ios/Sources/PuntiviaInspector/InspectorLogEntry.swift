import SwiftUI

/// Each day is a separate timeline. The rule and its centre share the row's actual bounds.
@MainActor struct InspectorLogEntry: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let record: InspectorHistoryRecord
    let first, last: Bool
    private var text: InspectorHistoryText { .init(t: t) }
    private var ink: Color {
        if record.category == "error" || record.outcome == "failed" { return UI.color(.pvBad) }
        if record.category == "accepted" { return UI.color(.pvSuccess) }
        return record.isRequest ? UI.color(.pvSub) : UI.color(.themed(0x78531C,0xE4BF75))
    }
    var body: some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading,spacing: 8) {
                Text(text.title(record)).font(Font(InspectorStyle.monospaced(12, .medium)))
                Text(text.status(record)).font(record.isRequest ? UI.font(17,.medium) :
                    Font(InspectorStyle.display(20,chinese: t.usesChineseLabels)))
                Text(text.subtitle(record)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).lineLimit(2)
            }.frame(maxWidth: .infinity,alignment: .leading)
            if !record.isRequest, let value = text.accuracy(record) {
                Text(value).font(UI.numericSerif(17)).foregroundColor(ink).monospacedDigit()
                    .fixedSize(horizontal: true, vertical: false)
            }
            Image(systemName: "chevron.right").font(.system(size: 11,weight: .medium))
                .foregroundColor(UI.color(.pvSub)).accessibilityHidden(true)
        }.multilineTextAlignment(.leading).foregroundColor(UI.color(.pvInk)).padding(.leading,22)
         .padding(.vertical,16).frame(minHeight: 104).contentShape(Rectangle())
         .inspectorTimeline(first: first, last: last, ink: ink,
                            centre: 16 + InspectorStyle.monospaced(12, .medium).lineHeight / 2)
    }
}

extension View {
    /// Adjacent rows share their bounds, so multiline details and pagination need no offset correction.
    func inspectorTimeline(first: Bool, last: Bool, ink: Color, centre: CGFloat? = nil) -> some View {
        background(alignment: .leading) {
            Canvas { ctx, size in
                let centre = centre ?? size.height / 2
                var line = Path()
                line.move(to: CGPoint(x: 4, y: first ? centre : 0))
                line.addLine(to: CGPoint(x: 4, y: last ? centre : size.height))
                ctx.stroke(line, with: .color(Color(uiColor: .pvLine)), lineWidth: 1)
                ctx.fill(Path(ellipseIn: CGRect(x: 0.5, y: centre - 3.5, width: 7, height: 7)), with: .color(ink))
            }.frame(width: 8).accessibilityHidden(true)
        }
    }
}
