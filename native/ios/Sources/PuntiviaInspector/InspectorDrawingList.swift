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
    let kind: InspectorDrawing.Kind?
    let title: String
    let detail: String
    let id: String
    let open: () -> Void
    @ViewBuilder let actions: () -> Actions
    private var mark: InspectorEngraving.Kind? {
        switch kind {
        case .point: return .point
        case .line: return .line
        case .polygon: return .polygon
        case .circle: return .circle
        case nil: return nil
        }
    }
    var body: some View {
        HStack(spacing: 0) {
            Button(action: open) {
                HStack(spacing: 9) {
                    if let mark { InspectorEngraving(kind: mark).frame(width: 24, height: 32) }
                    InspectorToolComponents.row(title, hint: detail)
                }.frame(maxWidth: .infinity, alignment: .leading).contentShape(Rectangle())
            }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + id)
            HStack(spacing: 0, content: actions).fixedSize(horizontal: true, vertical: false)
        }.fixedSize(horizontal: false, vertical: true)
    }
    static func action(_ symbol: String, title: String, id: String, destructive: Bool = false, subdued: Bool = false, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Group {
                if ["eye", "eye.slash", "ellipsis"].contains(symbol) {
                    Image(systemName: symbol).font(.system(size: 19, weight: .medium))
                } else { InspectorToolComponents.icon(symbol, 20) }
            }
                .foregroundColor(destructive ? InspectorToolComponents.color(.pvDestructive) : subdued ? InspectorToolComponents.color(.pvSub) : .accentColor)
                .frame(width: 48).frame(minHeight: 48, maxHeight: .infinity).contentShape(Rectangle())
        }.buttonStyle(InspectorRowStyle(fillsSheet: false)).accessibilityLabel(title).accessibilityIdentifier("puntivia." + id)
    }
}

@MainActor struct InspectorDrawingList: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var state: InspectorMapLab
    @ObservedObject var drawings: InspectorDrawing
    @ObservedObject var stars: InspectorStars
    @State private var choosing = false
    @State private var clears = false
    @State private var loadError: String?
    private var t: InspectorText { screen.t }
    private var objects: [InspectorDrawingCatalog.Entry] { drawings.catalog.entries(drawings: drawings.objects, stars: stars.catalog ?? []) }
    var body: some View {
      let objects = self.objects
      let hidden = objects.filter { entry in
          let display = entry.star?.presentation ?? entry.drawing?.display
          return display?.hidden == true || !drawings.visible(.init(kind: entry.kind?.rawValue ?? 0, starred: entry.star != nil))
      }.count
      let summary = hidden == 0 ? String(objects.count) : String(format: t("objects_hidden_count"), objects.count, hidden)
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
        InspectorLayerControls(screen: screen, drawings: drawings).toolPanel().padding(.top, 12)
        UI.section(t("drawn_objects"), aside: stars.catalog == nil ? "" : summary)
        if let loadError { Text(loadError).font(UI.font(13)).foregroundColor(UI.color(.pvDestructive)) }
        if stars.catalog == nil && loadError == nil { Text(t("history_loading")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)) }
        LazyVStack(spacing: 0) {
            ForEach(objects) { entry in
                let display = entry.star?.presentation ?? entry.drawing?.display ?? InspectorObjectDisplay()
                let layer = InspectorDrawing.Layer(kind: entry.kind?.rawValue ?? 0, starred: entry.star != nil)
                InspectorObjectRow(kind: entry.kind, title: entry.title,
                    detail: display.hint(t(entry.kindLabel), hiddenLayer: !drawings.visible(layer), rangesVisible: drawings.visible(.ranges), t: t), id: "object." + entry.key,
                    open: { if let star = entry.star { screen.owner.showStar(star) } else if let shape = entry.drawing { screen.owner.mapScreen.showDrawing(shape) } }) {
                    InspectorObjectActions(t: t, title: entry.title, id: entry.key, star: entry.star, display: display, hiddenLayer: !drawings.visible(layer), state: state) {
                        if let star = entry.star { state.renameStar(star, on: screen) }
                        else if let shape = entry.drawing { InspectorNamePrompt.show(on: screen, t: t, value: shape.name, accent: screen.owner.display.accent) { rename(shape, name: $0) } }
                    } toggleStar: {
                        if let star = entry.star { state.unstarDrawing(star) } else if let shape = entry.drawing { state.starDrawing(shape) }
                    } delete: {
                        if let star = entry.star { state.confirmDeleteStar(star) } else if let shape = entry.drawing { state.deleteDrawing(shape) }
                    }
                }.disabled(drawings.changing.contains(entry.key))
                if entry.id != objects.last?.id { UI.rule }
            }
        }.toolPanel()
        if let removed = drawings.removed {
            Button { state.perform { if let map = state.map { try drawings.undo(on: map); screen.owner.mapScreen.refreshObjects() } } } label: { UI.action(t("restore_object") + " · " + removed.name) }
                .padding(.top, 12).accessibilityIdentifier("puntivia.restoreObject")
        }
        Button { clears = true } label: { UI.action(t("clear_objects"), icon: "trash", destructive: true) }
            .disabled(drawings.unsavedObjects.isEmpty).padding(.top, 14).accessibilityIdentifier("puntivia.clear_objects")
            .alert(t("clear_objects"), isPresented: $clears) {
                Button(t("clear_objects"), role: .destructive) { state.perform { try state.clearObjects() } }.accessibilityIdentifier("puntivia.confirmClearObjects")
                Button(t("cancel"), role: .cancel) {}
            } message: { Text(t("drawings_clear_confirm")) }
      }.onAppear {
          stars.snapshot { result in
              if case .failure(let error) = result { loadError = error.localizedDescription } else { loadError = nil }
          }
      }
    }
    private func rename(_ shape: InspectorDrawing.Shape, name: String) {
        state.perform {
            if let map = state.map { try drawings.save(id: shape.id, name: name, unnamed: t(shape.kind.label), kind: shape.kind, points: shape.points, map: map); screen.owner.mapScreen.refreshObjects() }
        }
    }
}
