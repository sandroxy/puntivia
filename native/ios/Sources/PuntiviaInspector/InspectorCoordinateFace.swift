import SwiftUI

/// The large value always describes the effective process setting, even with a pending draft.
@MainActor struct InspectorCoordinateFace: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let system: String
    let status: String
    let editable: Bool
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 6) {
                VStack(alignment: .leading, spacing: 10) {
                    Text(t("current_coordinate")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                    Text(system).font(Font(InspectorStyle.monospaced(26, .semibold))).tracking(-1)
                        .lineLimit(1).minimumScaleFactor(0.68).accessibilityIdentifier("puntivia.processCoordinate")
                    Text(status).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
                InspectorEngraving(kind: .globe).frame(width: 88,height: 92)
            }
            if editable {
                UI.separator(inset: 0)
                HStack {
                    Text(t("fieldwork_edit_system")).font(UI.font(14, .semibold))
                    Spacer()
                    Image(systemName: "arrow.up.right").font(.system(size: 12)).foregroundColor(UI.color(.pvSub)).accessibilityHidden(true)
                }.frame(minHeight: 32)
            }
        }.padding(.horizontal,18).padding(.vertical,14).foregroundColor(UI.color(.pvInk))
            .frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            .background(InspectorMaterial(kind: .face, radius: 18))
    }
}
