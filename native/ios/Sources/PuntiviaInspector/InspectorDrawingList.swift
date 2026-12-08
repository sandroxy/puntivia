import PuntiviaMap
import SwiftUI
import UIKit

@MainActor enum InspectorNamePrompt {
    static func show(on controller: UIViewController, t: InspectorText, value: String, accent: UIColor, save: @escaping (String) -> Void) {
        let alert = UIAlertController(title: t("drawing_rename"), message: nil, preferredStyle: .alert)
        alert.addTextField { field in
            field.text = value; field.placeholder = t("object_name_placeholder")
            field.accessibilityIdentifier = "puntivia.objectName"; field.clearButtonMode = .whileEditing
        }
        alert.addAction(UIAlertAction(title: t("cancel"), style: .cancel))
        alert.addAction(UIAlertAction(title: t("confirm"), style: .default) { _ in save(alert.textFields?.first?.text?.trimmingCharacters(in: .whitespacesAndNewlines) ?? "") })
        alert.view.tintColor = accent
        alert.view.maximumContentSizeCategory = InspectorStyle.nativeTextSizeLimit
        controller.present(alert, animated: true) { [weak alert] in
            guard let alert else { return }
            (alert.presentationController?.containerView ?? alert.view).addGestureRecognizer(InspectorKeyboardDismissGesture())
        }
    }
}

/// The row owns navigation; trailing actions retain separate, accessible hit targets.
@MainActor struct InspectorObjectRow<Actions: View>: View {
    let title: String
    let detail: String
    let id: String
    let open: () -> Void
    @ViewBuilder let actions: () -> Actions
    var body: some View {
        Button(action: open) {
            InspectorToolComponents.row(title, hint: detail).padding(.trailing, 132)
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + id)
            .overlay(alignment: .trailing) { HStack(spacing: 0, content: actions) }
    }
    static func action(_ symbol: String, title: String, id: String, destructive: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            InspectorToolComponents.icon(symbol, 20)
                .foregroundColor(destructive ? InspectorToolComponents.color(.pvDestructive) : .accentColor)
                .frame(width: 44).frame(minHeight: 44, maxHeight: .infinity).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle(fillsSheet: false)).accessibilityLabel(title).accessibilityIdentifier("puntivia." + id)
    }
}

@MainActor struct InspectorDrawingList: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    @ObservedObject var drawings: InspectorDrawing
    @State private var choosing = false
    @State private var clears = false
    private var t: InspectorText { screen.t }
    private var objects: [InspectorDrawing.Shape] { drawings.unsavedObjects }
    var body: some View {
      VStack(spacing: 0) {
        if state.editingDrawing {
            Button { state.beginDrawing() } label: { UI.action(t("drawing_resume"), icon: "map") }
                .accessibilityIdentifier("puntivia.resumeDrawing").padding(.bottom, 12)
        }
        Button { choosing = true } label: { UI.primary(t("new_object")) }.accessibilityIdentifier("puntivia.drawNew").disabled(state.editingDrawing)
            .sheet(isPresented: $choosing) {
                InspectorSheet(t: t, title: t("geometry_kind"), close: { choosing = false }) {
                    InspectorChoiceOptions(names: InspectorDrawing.Kind.allCases.map { t($0.label) }, ids: ["shape0", "shape1", "shape2", "shape3"], index: -1) { index in
                        choosing = false
                        state.editDrawing(kind: InspectorDrawing.Kind.allCases[index])
                    }
                }
            }
        if !objects.isEmpty { UI.section(t("drawn_objects"), aside: String(objects.count)) }
        VStack(spacing: 0) {
            ForEach(objects) { shape in
                InspectorObjectRow(title: shape.name, detail: t(shape.kind.label), id: "object." + shape.id,
                    open: { screen.owner.mapScreen.showDrawing(shape) }) {
                    InspectorObjectRow<EmptyView>.action("edit", title: t("drawing_rename"), id: "renameObject." + shape.id) {
                        InspectorNamePrompt.show(on: screen, t: t, value: shape.name, accent: screen.owner.display.accent) { rename(shape, name: $0) }
                    }
                    InspectorObjectRow<EmptyView>.action("star", title: t("star"), id: "starObject." + shape.id) { state.starDrawing(shape) }
                    InspectorObjectRow<EmptyView>.action("trash", title: t("remove_object"), id: "deleteObject." + shape.id, destructive: true) { state.deleteDrawing(shape) }
                }.disabled(drawings.changing.contains(shape.id))
                if shape.id != objects.last?.id { UI.rule }
            }
        }.toolPanel()
        if let removed = drawings.removed {
            Button { state.perform { if let map = state.map { try drawings.undo(on: map); screen.owner.mapScreen.refreshObjects() } } } label: { UI.action(t("restore_object") + " · " + removed.name) }
                .padding(.top, 12).accessibilityIdentifier("puntivia.restoreObject")
        }
        Button { clears = true } label: { UI.action(t("clear_objects"), icon: "trash", destructive: true) }
            .disabled(objects.isEmpty).padding(.top, 14).accessibilityIdentifier("puntivia.clear_objects")
            .alert(t("clear_objects"), isPresented: $clears) {
                Button(t("clear_objects"), role: .destructive) { state.perform { try state.clearObjects() } }.accessibilityIdentifier("puntivia.confirmClearObjects")
                Button(t("cancel"), role: .cancel) {}
            } message: { Text(t("drawings_clear_confirm")) }
      }
    }
    private func rename(_ shape: InspectorDrawing.Shape, name: String) {
        state.perform {
            if let map = state.map { try drawings.save(id: shape.id, name: name, unnamed: t(shape.kind.label), kind: shape.kind, points: shape.points, map: map); screen.owner.mapScreen.refreshObjects() }
        }
    }
}
