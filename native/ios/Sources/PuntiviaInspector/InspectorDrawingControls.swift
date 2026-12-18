import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorDrawingControls: View {
    typealias UI = InspectorToolComponents
    let owner: PuntiviaInspectorController
    @ObservedObject var state: InspectorMapLab
    @State private var vertices = false
    private var t: InspectorText { owner.copy }
    private func insertionRow(_ slot: Int) -> some View {
        Button { state.beginInsertion(slot); vertices = false } label: {
            HStack(spacing: 7) {
                Image(systemName: "plus")
                Text(state.slotTitle(slot))
            }.font(UI.font(13, .semibold)).foregroundColor(Color(uiColor: owner.display.accent))
                .frame(maxWidth: .infinity, minHeight: 44)
                .background(UI.color(.pvLine).opacity(0.36), in: RoundedRectangle(cornerRadius: 10))
        }.accessibilityIdentifier("puntivia.insertVertex\(slot)")
    }
    var body: some View {
        Button { if state.kind == .circle { state.editCircleRadius() } else { vertices = true } } label: {
            HStack {
                Text(state.kind == .circle ? t("circle_radius") + (state.circleRadius.map { " · " + String(format: "%g", $0) } ?? "") : t("drawing_adjust_vertex") + " · " + String(state.vertices.count)).font(UI.font(13, .semibold))
                Spacer()
                Image(systemName: "chevron.down").font(UI.font(12))
            }.frame(maxWidth: .infinity, minHeight: 48).contentShape(Rectangle())
        }.disabled(state.insertion != nil || state.savingDrawing || (state.kind != .circle && state.vertices.isEmpty)).buttonStyle(InspectorRowStyle())
            .foregroundColor(Color(uiColor: owner.display.accent)).accessibilityIdentifier("puntivia.drawingVertices")
        .sheet(isPresented: $vertices) {
            InspectorSheet(t: t, title: t("drawing_adjust_vertex"), close: { vertices = false }) {
                if state.kind == .line && !state.vertices.isEmpty { insertionRow(0) }
                ForEach(state.vertices.indices, id: \.self) { index in
                    Button { state.selectVertex(index); vertices = false } label: {
                        UI.row(String(format: t("drawing_vertex"), index + 1), hint: InspectorCoordinateText.format(state.vertices[index]))
                            .padding(.trailing, 44)
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.vertex\(index)")
                        .overlay(alignment: .trailing) {
                            Button { state.removeVertex(index); if state.vertices.isEmpty { vertices = false } } label: {
                                UI.icon("trash", 20).frame(width: 48).frame(minHeight: 48, maxHeight: .infinity)
                                    .contentShape(Rectangle()).foregroundColor(UI.color(.pvDestructive))
                            }.buttonStyle(InspectorRowStyle(fillsSheet: false))
                                .accessibilityLabel(t("remove_object")).accessibilityIdentifier("puntivia.removeVertex\(index)")
                                .padding(.trailing, -20)
                        }

                    if index + 1 < state.vertices.count || (state.kind == .polygon && state.vertices.count >= 3) { insertionRow(index + 1) }
                }
            }.buttonStyle(InspectorRowStyle())
        }
    }
}
