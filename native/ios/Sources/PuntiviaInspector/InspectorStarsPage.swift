import SwiftUI

@MainActor struct InspectorStarsPage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var stars: InspectorStars
    @State private var query = ""
    @State private var selected: InspectorStar?
    @State private var removing: InspectorStar?
    @State private var confirms = false
    @State private var afterDismiss: (() -> Void)?
    private var t: InspectorText { screen.t }
    var body: some View {
        InspectorInputField(t: t, title: t("stars"), placeholder: t("star_search_hint"), id: "starsSearch", text: $query, kind: .search)
        if let error = stars.error { Text(error).foregroundColor(UI.color(.pvBad)).padding(.top, 14) }
        if stars.entries.isEmpty && !stars.busy { Text(t("stars_empty")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.top, 16) }
        LazyVStack(spacing: 0) {
            ForEach(Array(stars.entries.enumerated()), id: \.element.id) { index, item in
                if index > 0 { UI.rule }
                HStack(spacing: 0) {
                    Button { screen.owner.showStar(item) } label: {
                        UI.row(item.title, hint: item.kind == 0 ? item.detail : t(item.kind == 1 ? "line_shape" : "polygon_shape"), icon: "map")
                    }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.star\(index)")
                    Button { selected = item } label: { Image(systemName: "ellipsis").frame(width: 44, height: 44) }
                        .accessibilityLabel(t("drawing_options")).accessibilityIdentifier("puntivia.starActions\(index)")
                }
            }
        }.toolPanel().padding(.top, 14)
        if stars.more { Button(t("places_more")) { stars.load(query, append: true) }.padding(.top, 14) }
        Color.clear.frame(height: 1).onAppear { stars.load(query) }.onChange(of: query) { stars.load($0) }
            .sheet(item: $selected, onDismiss: { let action = afterDismiss; afterDismiss = nil; action?() }) { item in
                InspectorSheet(t: t, title: item.title, close: { selected = nil }) {
                    Button {
                        afterDismiss = {
                            InspectorNamePrompt.show(on: screen, t: t, value: item.name, accent: screen.owner.display.accent) { name in
                                var value = item; value.name = name
                                stars.save(value) { okay in
                                    if okay {
                                        if screen.owner.drawings.objects.contains(where: { $0.starID == value.id }) { screen.owner.showStar(value, focus: false) }
                                        screen.notification.show(t("star_renamed"), kind: .success)
                                    } else { screen.notification.show(stars.error ?? t("star_error"), kind: .error) }
                                }
                            }
                        }; selected = nil
                    } label: { UI.command(t("drawing_rename")) }.accessibilityIdentifier("puntivia.starRename")
                    UI.separator(inset: 0)
                    Button {
                        afterDismiss = {
                            let state = screen.owner.mapTools(for: .mapLab)
                            state.perform { state.editDrawing(try screen.owner.drawings.importStar(item, runtime: screen.owner.runtime)) }
                        }; selected = nil
                    } label: { UI.command(t(item.kind == 0 ? "star_edit_point" : "drawing_edit"), icon: "map") }.accessibilityIdentifier("puntivia.starEdit")
                    UI.separator(inset: 0)
                    Button { afterDismiss = { removing = item; confirms = true }; selected = nil } label: { UI.command(t("unstar"), icon: "stop", destructive: true) }.accessibilityIdentifier("puntivia.starRemove")
                }.buttonStyle(InspectorRowStyle())
            }
            .alert(t("unstar"), isPresented: $confirms, presenting: removing) { item in
                Button(t("unstar"), role: .destructive) {
                    stars.remove(item) { okay in
                        if okay { screen.owner.drawings.detachStar(item.id); screen.owner.mapScreen.detachStar(item.id); screen.notification.show(t("star_removed"), kind: .success) }
                        else { screen.notification.show(stars.error ?? t("star_error"), kind: .error) }
                    }
                }.accessibilityIdentifier("puntivia.confirmStarRemove")
                Button(t("cancel"), role: .cancel) {}
            } message: { _ in Text(t("star_delete_confirm")) }
    }
}
