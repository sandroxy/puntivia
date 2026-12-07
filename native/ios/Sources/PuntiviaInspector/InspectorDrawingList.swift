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

@MainActor struct InspectorDrawingList: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    @ObservedObject var drawings: InspectorDrawing
    @State private var choosing = false
    @State private var item: InspectorDrawing.Shape?
    @State private var clears = false
    @State private var afterDismiss: (() -> Void)?
    private var t: InspectorText { screen.t }
    var body: some View {
        if state.editingDrawing {
            Button { state.beginDrawing() } label: { UI.action(t("drawing_resume"), icon: "map") }
                .accessibilityIdentifier("puntivia.resumeDrawing").padding(.bottom, 12)
        }
        Button { choosing = true } label: { UI.primary(t("new_object")) }.accessibilityIdentifier("puntivia.drawNew").disabled(state.editingDrawing)
            .sheet(isPresented: $choosing) {
                InspectorSheet(t: t, title: t("geometry_kind"), close: { choosing = false }) {
                    InspectorChoiceOptions(names: InspectorDrawing.Kind.allCases.map { t($0.label) }, ids: ["shape0", "shape1", "shape2"], index: -1) { index in
                        choosing = false
                        state.editDrawing(kind: InspectorDrawing.Kind.allCases[index])
                    }
                }
            }
        if !drawings.objects.isEmpty { UI.section(t("drawn_objects"), aside: String(drawings.objects.count)) }
        VStack(spacing: 0) {
            ForEach(drawings.objects) { shape in
                HStack(spacing: 0) {
                    Button {
                        if let saved = shape.saved { screen.owner.showStar(saved) }
                        else { screen.owner.mapScreen.showWorkspace { try shape.draw(on: $0); try $0.fit(shape.points, padding: 60) } }
                    } label: { UI.row(shape.name, hint: t(shape.kind.label), icon: "map") }
                        .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.object." + shape.id)
                    Button { item = shape } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44) }
                        .accessibilityLabel(t("drawing_options")).accessibilityIdentifier("puntivia.objectActions." + shape.id)
                }
                if shape.id != drawings.objects.last?.id { UI.rule }
            }
        }.toolPanel()
        if let removed = drawings.removed {
            Button { state.perform { if let map = state.map { try drawings.undo(on: map) } } } label: { UI.action(t("restore_object") + " · " + removed.name) }
                .padding(.top, 12).accessibilityIdentifier("puntivia.restoreObject")
        }
        Button { clears = true } label: { UI.action(t("clear_objects"), destructive: true) }
            .disabled(drawings.objects.isEmpty).padding(.top, 14).accessibilityIdentifier("puntivia.clear_objects")
            .alert(t("clear_objects"), isPresented: $clears) {
                Button(t("clear_objects"), role: .destructive) { state.perform { try state.clearObjects() } }.accessibilityIdentifier("puntivia.confirmClearObjects")
                Button(t("cancel"), role: .cancel) {}
            } message: { Text(t("drawings_clear_confirm")) }
        Color.clear.frame(height: 0).sheet(item: $item, onDismiss: { let action = afterDismiss; afterDismiss = nil; action?() }) { shape in
            InspectorSheet(t: t, title: shape.name, close: { item = nil }) {
                Button { item = nil; state.editDrawing(shape) } label: { UI.command(t(shape.kind == .point ? "star_edit_point" : "drawing_edit"), icon: "map") }
                    .accessibilityIdentifier("puntivia.editObject")
                UI.separator(inset: 0)
                Button {
                    afterDismiss = {
                        InspectorNamePrompt.show(on: screen, t: t, value: shape.name, accent: screen.owner.display.accent) { name in rename(shape, name: name) }
                    }
                    item = nil
                } label: { UI.command(t("drawing_rename")) }.accessibilityIdentifier("puntivia.renameObject")
                if shape.starID == nil {
                    UI.separator(inset: 0)
                    Button { item = nil; star(shape) } label: { UI.command(t("star"), icon: "pin") }.accessibilityIdentifier("puntivia.starGeometry")
                }
                UI.separator(inset: 0)
                Button {
                    item = nil
                    state.perform { if let map = state.map { try drawings.remove(shape.id, on: map) } }
                } label: { UI.command(t("remove_object"), icon: "stop", destructive: true) }.accessibilityIdentifier("puntivia.removeObject")
            }.buttonStyle(InspectorRowStyle())
        }
    }
    private func star(_ shape: InspectorDrawing.Shape) {
        let value = InspectorStar(id: UUID().uuidString, name: shape.name, kind: shape.kind.rawValue, points: shape.points.map { InspectorPlace($0) })
        screen.owner.stars.save(value) { okay in
            if okay {
                state.perform {
                    if let map = state.map {
                        try drawings.remove(shape.id, on: map)
                        let saved = try drawings.importStar(value, runtime: screen.owner.runtime)
                        try saved.draw(on: map)
                        drawings.removed = nil
                    }
                }
                screen.notification.show(t("star_saved"), kind: .success)
            } else { screen.notification.show(screen.owner.stars.error ?? t("star_error"), kind: .error) }
        }
    }
    private func rename(_ shape: InspectorDrawing.Shape, name: String) {
        if var saved = shape.saved {
            saved.name = name
            screen.owner.stars.save(saved) { okay in
                if okay { screen.owner.showStar(saved, focus: false) }
                else { screen.notification.show(screen.owner.stars.error ?? t("star_error"), kind: .error) }
            }
        } else {
            state.perform {
                if let map = state.map { try drawings.save(id: shape.id, name: name, unnamed: t(shape.kind.label), kind: shape.kind, points: shape.points, map: map) }
            }
        }
    }
}
