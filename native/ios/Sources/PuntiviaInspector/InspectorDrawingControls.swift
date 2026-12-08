import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorDrawingControls: View {
    typealias UI = InspectorToolComponents
    let owner: PuntiviaInspectorController
    @ObservedObject var state: InspectorMapLab
    @State private var vertices = false
    private var t: InspectorText { owner.copy }
    var body: some View {
        Button { vertices = true } label: {
            HStack {
                Text(t("drawing_adjust_vertex") + " · " + String(state.vertices.count)).font(UI.font(13, .semibold))
                Spacer()
                Image(systemName: "chevron.down").font(UI.font(12))
            }.frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
        }.disabled(state.savingDrawing || state.vertices.isEmpty).buttonStyle(InspectorRowStyle())
            .foregroundColor(Color(uiColor: owner.display.accent)).accessibilityIdentifier("puntivia.drawingVertices")
        .sheet(isPresented: $vertices) {
            InspectorSheet(t: t, title: t("drawing_adjust_vertex"), close: { vertices = false }) {
                ForEach(state.vertices.indices, id: \.self) { index in
                    HStack {
                        Button { state.selectVertex(index); vertices = false } label: {
                            UI.row(String(format: t("drawing_vertex"), index + 1), hint: InspectorCoordinateText.format(state.vertices[index]), icon: "map")
                        }.accessibilityIdentifier("puntivia.vertex\(index)")
                        Button { state.removeVertex(index); if state.vertices.isEmpty { vertices = false } } label: { Image(systemName: "trash").frame(width: 44, height: 44).contentShape(Rectangle()).foregroundColor(UI.color(.pvBad)) }
                            .accessibilityLabel(t("remove_object")).accessibilityIdentifier("puntivia.removeVertex\(index)")
                    }
                    UI.separator(inset: 0)
                }
            }.buttonStyle(InspectorRowStyle())
        }
    }
}
