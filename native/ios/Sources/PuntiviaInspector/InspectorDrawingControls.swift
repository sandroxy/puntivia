import PuntiviaLocation
import SwiftUI

@MainActor struct InspectorDrawingControls: View {
    typealias UI = InspectorToolComponents
    let owner: PuntiviaInspectorController
    @ObservedObject var state: InspectorMapLab
    @State private var vertices = false
    private var t: InspectorText { owner.copy }
    var body: some View {
        HStack(spacing: 10) {
            Button {
                InspectorNamePrompt.show(on: owner.mapScreen, t: t, value: state.objectName, accent: owner.display.accent) {
                    state.objectName = $0; owner.mapScreen.refreshWorkspace()
                }
            } label: { Text(t("drawing_rename")).font(UI.font(13, .semibold)).frame(maxWidth: .infinity, minHeight: 44) }
                .accessibilityIdentifier("puntivia.drawingRename")
            Button { vertices = true } label: { Text(t("drawing_adjust_vertex")).font(UI.font(13, .semibold)).frame(maxWidth: .infinity, minHeight: 44) }
                .disabled(state.vertices.isEmpty).accessibilityIdentifier("puntivia.drawingVertices")
        }.disabled(state.savingDrawing).buttonStyle(InspectorPressStyle()).foregroundColor(Color(uiColor: owner.display.accent))
        .sheet(isPresented: $vertices) {
            InspectorSheet(t: t, title: t("drawing_adjust_vertex"), close: { vertices = false }) {
                ForEach(state.vertices.indices, id: \.self) { index in
                    HStack {
                        Button { state.selectVertex(index); vertices = false } label: {
                            UI.row(String(format: t("drawing_vertex"), index + 1), hint: InspectorCoordinateText.format(state.vertices[index]), icon: "map")
                        }.accessibilityIdentifier("puntivia.vertex\(index)")
                        Button { state.removeVertex(index) } label: { Image(systemName: "trash").frame(width: 44, height: 44).foregroundColor(UI.color(.pvBad)) }
                            .accessibilityLabel(t("remove_object")).accessibilityIdentifier("puntivia.removeVertex\(index)")
                    }
                    UI.separator(inset: 0)
                }
            }.buttonStyle(InspectorRowStyle())
        }
    }
}
