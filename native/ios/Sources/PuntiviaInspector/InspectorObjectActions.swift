import SwiftUI

extension InspectorObjectDisplay {
    @MainActor func hint(_ information: String, hiddenLayer: Bool, rangesVisible: Bool, t: InspectorText) -> String {
        let state = hidden ? t("object_hidden") : hiddenLayer ? t("object_layer_hidden") : ""
        var range = ""
        if let meters = rangeMeters {
            if !rangeEnabled { range = t("object_range_off") }
            else if !rangesVisible && state.isEmpty { range = t("object_range_hidden") }
            else { range = "\(meters) m" }
        }
        return [state, range, information].filter { !$0.isEmpty }.joined(separator: " · ")
    }
}

@MainActor struct InspectorLayerControls: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var drawings: InspectorDrawing
    @State private var open = false
    private var t: InspectorText { screen.t }
    private var summary: String {
        t(drawings.hiddenLayers.isEmpty ? "layer_status_all" : drawings.hiddenLayers.contains(.all) ? "layer_status_off" : "layer_status_some")
    }
    var body: some View {
        Button { open = true } label: { UI.row(t("object_layers"), hint: summary, icon: "down") }
            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.objectLayers")
            .sheet(isPresented: $open) {
                InspectorSheet(t: t, title: t("object_layers"), close: { open = false }) {
                    ForEach(InspectorDrawing.Layer.allCases, id: \.rawValue) { layer in
                        if layer != .all { UI.rule }
                        InspectorToggleRow(title: t("layer_" + layer.rawValue), id: "layer_" + layer.rawValue,
                            isOn: Binding(get: { !drawings.hiddenLayers.contains(layer) }, set: {
                                screen.owner.mapScreen.setLayer(layer, visible: $0)
                            })).disabled(layer != .all && drawings.hiddenLayers.contains(.all))
                    }
                    Text(t("layer_note")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.vertical, 10)
                }
            }
    }
}

@MainActor struct InspectorObjectActions: View {
    typealias Row = InspectorObjectRow<EmptyView>
    typealias UI = InspectorToolComponents
    let t: InspectorText
    let title: String
    let id: String
    let star: InspectorStar?
    let display: InspectorObjectDisplay
    let hiddenLayer: Bool
    let state: InspectorMapLab
    var starIndex: Int? = nil
    let rename: () -> Void
    let toggleStar: () -> Void
    let delete: () -> Void
    @State private var open = false
    @State private var action: Action?
    private enum Action { case rename, delete }
    private func key(_ drawing: String, _ saved: String) -> String {
        starIndex.map { saved + String($0) } ?? drawing + "." + id
    }
    var body: some View {
        let toggleTitle = hiddenLayer ? (display.hidden ? "object_follow_layer" : "object_hide_individually")
                                      : (display.hidden ? "object_show" : "object_hide")
        Row.action(display.hidden ? "eye.slash" : "eye", title: t(toggleTitle),
                   id: key("visibilityObject", "starVisibility"), subdued: hiddenLayer) {
            var value = display
            value.hidden.toggle()
            state.updateDisplay(id: id, star: star, value: value, dismiss: value.hidden)
        }
        Row.action(star == nil ? "star" : "star.fill", title: t(star == nil ? "star" : "unstar"),
                   id: key("starObject", "starUnsave"), action: toggleStar)
        Row.action("ellipsis", title: t("more_actions"), id: key("moreObject", "starMore")) { open = true }
            .sheet(isPresented: $open, onDismiss: {
                let selected = action
                action = nil
                switch selected { case .rename: rename(); case .delete: delete(); case nil: break }
            }) {
                InspectorSheet(t: t, title: title, close: { open = false }) {
                    Button { action = .rename; open = false } label: { UI.command(t("drawing_rename"), icon: "edit") }
                        .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + key("renameObject", "starRename"))
                    UI.rule
                    Button { action = .delete; open = false } label: {
                        UI.command(t("remove_object"), icon: "trash", destructive: true)
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + key("deleteObject", "starDelete"))
                }
            }
    }
}
