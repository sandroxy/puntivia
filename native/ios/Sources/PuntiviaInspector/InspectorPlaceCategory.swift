import SwiftUI

/// Tags follow Baidu's POI industry table. They express search preference, not an exhaustive result filter.
struct InspectorPlaceCategory: Decodable {
    struct Item: Decodable { let tag, en: String }
    let tag, en: String
    let children: [Item]
    static let all: [InspectorPlaceCategory] = {
        do {
            guard let url = Bundle.module.url(forResource: "place-categories", withExtension: "json") else {
                preconditionFailure("Missing POI categories")
            }
            return try JSONDecoder().decode([Self].self, from: Data(contentsOf: url))
        } catch { preconditionFailure("Invalid POI categories: \(error)") }
    }()
    static func label(_ tag: String, t: InspectorText) -> String {
        for group in all {
            if group.tag == tag { return t.usesChineseLabels ? group.tag : group.en }
            if let child = group.children.first(where: { $0.tag == tag }) {
                return t.usesChineseLabels ? group.tag + " · " + child.tag : group.en + " · " + child.en
            }
        }
        return t("category_all")
    }
}

@MainActor struct InspectorPlaceCategoryField: View {
    typealias UI = InspectorToolComponents
    let t: InspectorText
    @Binding var tag: String
    @State private var presented = false
    @State private var group: Int?
    var body: some View {
        Button { group = nil; presented = true } label: {
            UI.row(t("place_category"), value: InspectorPlaceCategory.label(tag, t: t), icon: "down")
        }.buttonStyle(InspectorRowStyle()).toolPanel().accessibilityIdentifier("puntivia.placeCategory")
        .sheet(isPresented: $presented) {
            InspectorSheet(t: t, title: t("place_category"), close: { presented = false }, readingSection: group) {
              VStack(alignment: .leading, spacing: 0) {
                if let group {
                    let category = InspectorPlaceCategory.all[group]
                    Button { self.group = nil } label: {
                        Label(t("category_back"), systemImage: "chevron.left").font(UI.font(15, .medium))
                            .foregroundColor(.accentColor)
                            .frame(maxWidth: .infinity, minHeight: 52, alignment: .leading).contentShape(Rectangle())
                    }.accessibilityIdentifier("puntivia.categoryBack")
                    InspectorChoiceOptions(
                        names: [t("category_entire") + " · " + (t.usesChineseLabels ? category.tag : category.en)] + category.children.map { t.usesChineseLabels ? $0.tag : $0.en },
                        ids: ["category." + category.tag] + category.children.map { "category." + $0.tag },
                        index: ([category.tag] + category.children.map(\.tag)).firstIndex(of: tag) ?? -1
                    ) { index in tag = ([category.tag] + category.children.map(\.tag))[index]; presented = false }
                } else {
                    Text(t("category_preference_hint")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                        .frame(maxWidth: .infinity, alignment: .leading).padding(.bottom, 8)
                    InspectorChoiceOptions(
                        names: [t("category_all")] + InspectorPlaceCategory.all.map { t.usesChineseLabels ? $0.tag : $0.en },
                        ids: ["category.all"] + InspectorPlaceCategory.all.map { "category." + $0.tag },
                        index: tag.isEmpty ? 0 : -1,
                        navigationIndices: Set(1...InspectorPlaceCategory.all.count)
                    ) { index in
                        if index == 0 { tag = ""; presented = false }
                        else { group = index - 1 }
                    }
                }
              }
            }.buttonStyle(InspectorRowStyle())
        }
    }
}
