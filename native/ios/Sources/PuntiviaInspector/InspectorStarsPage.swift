import SwiftUI

@MainActor struct InspectorStarsPage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var stars: InspectorStars
    @ObservedObject private var drawings: InspectorDrawing
    init(screen: InspectorToolsScreen, stars: InspectorStars) {
        self.screen = screen
        self.stars = stars
        self.drawings = screen.owner.drawings
    }
    @State private var query = ""
    private var t: InspectorText { screen.t }
    var body: some View {
      VStack(spacing: 0) {
        InspectorInputField(t: t, title: t("search_action"), placeholder: t("star_search_hint"), id: "starsSearch", text: $query, kind: .search)
        InspectorLayerControls(screen: screen, drawings: drawings).toolPanel().padding(.top, 12)
        if let error = stars.error { Text(error).foregroundColor(UI.color(.pvBad)).padding(.top, 14) }
        if stars.entries.isEmpty && !stars.busy { Text(t("stars_empty")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.top, 16) }
        LazyVStack(spacing: 0) {
            ForEach(Array(stars.entries.enumerated()), id: \.element.id) { index, item in
                if index > 0 { UI.rule }
                let layer = InspectorDrawing.Layer(kind: item.kind, starred: true)
                let information = item.kind == 0 ? item.listDetail : t(item.kind == 1 ? "line_shape" : item.kind == 3 ? "circle_shape" : "polygon_shape")
                let state = screen.owner.mapTools(for: .mapLab)
                InspectorObjectRow(kind: InspectorDrawing.Kind(rawValue: item.kind), title: item.listTitle,
                    detail: item.presentation.hint(information, hiddenLayer: !drawings.visible(layer), rangesVisible: drawings.visible(.ranges), t: t),
                    id: "star\(index)", open: { screen.owner.showStar(item) }) {
                    InspectorObjectActions(t: t, title: item.title, id: "star." + item.id, star: item, display: item.presentation, hiddenLayer: !drawings.visible(layer),
                        state: state, starIndex: index, rename: { rename(item) },
                        toggleStar: { state.unstarDrawing(item) }, delete: { state.confirmDeleteStar(item) })
                }.disabled(drawings.changing.contains("star." + item.id))
            }
        }.toolPanel().padding(.top, 14)
        if stars.more { Button(t("places_more")) { stars.load(query, append: true) }.padding(.top, 14) }
      }.onAppear { stars.load(query) }.onChange(of: query) { stars.load($0) }
    }

    private func rename(_ item: InspectorStar) {
        screen.owner.mapTools(for: .mapLab).renameStar(item, on: screen)
    }

}
