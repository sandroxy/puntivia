import SwiftUI

@MainActor struct InspectorStarsPage: View {
    typealias UI = InspectorToolComponents
    let screen: InspectorToolsScreen
    @ObservedObject var stars: InspectorStars
    @State private var query = ""
    private var t: InspectorText { screen.t }
    var body: some View {
      VStack(spacing: 0) {
        InspectorInputField(t: t, title: t("search_action"), placeholder: t("star_search_hint"), id: "starsSearch", text: $query, kind: .search)
        if let error = stars.error { Text(error).foregroundColor(UI.color(.pvBad)).padding(.top, 14) }
        if stars.entries.isEmpty && !stars.busy { Text(t("stars_empty")).font(UI.font(13)).foregroundColor(UI.color(.pvSub)).padding(.top, 16) }
        LazyVStack(spacing: 0) {
            ForEach(Array(stars.entries.enumerated()), id: \.element.id) { index, item in
                if index > 0 { UI.rule }
                InspectorObjectRow(kind: InspectorDrawing.Kind(rawValue: item.kind), title: item.listTitle, detail: item.kind == 0 ? item.listDetail : t(item.kind == 1 ? "line_shape" : item.kind == 3 ? "circle_shape" : "polygon_shape"),
                    id: "star\(index)", open: { screen.owner.showStar(item) }) {
                    InspectorObjectRow<EmptyView>.action("edit", title: t("drawing_rename"), id: "starRename\(index)") { rename(item) }
                    InspectorObjectRow<EmptyView>.action("star.fill", title: t("unstar"), id: "starUnsave\(index)") { screen.owner.mapTools(for: .mapLab).unstarDrawing(item) }
                    InspectorObjectRow<EmptyView>.action("trash", title: t("remove_object"), id: "starDelete\(index)", destructive: true) { screen.owner.mapTools(for: .mapLab).confirmDeleteStar(item) }
                }

            }
        }.toolPanel().padding(.top, 14)
        if stars.more { Button(t("places_more")) { stars.load(query, append: true) }.padding(.top, 14) }
      }.onAppear { stars.load(query) }.onChange(of: query) { stars.load($0) }
    }

    private func rename(_ item: InspectorStar) {
        screen.owner.mapTools(for: .mapLab).renameStar(item, on: screen)
    }

}
