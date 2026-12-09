import SwiftUI

struct InspectorMapGuide: Decodable, Identifiable {
    let id, name, en, task, preset, url: String
    let group: Int
    static let groups = [
        "layer_group", "controls_group", "drawing_group", "search_group", "route_group", "navigation_group",
        "utilities_group",
    ]
    static let entries: [Self] = {
        guard let url = Bundle.module.url(forResource: "map-guides", withExtension: "json"),
            let data = try? Data(contentsOf: url)
        else { return [] }
        return (try? JSONDecoder().decode([Self].self, from: data)) ?? []
    }()
    func title(_ text: InspectorText) -> String { text.usesChineseLabels ? name : en }
    var destination: InspectorToolsScreen.Page? {
        if id == "I01" { return nil }
        switch task {
        case "mapfloor": return .mapSettings
        case "canvas" where preset == "normal": return .mapSettings
        case "controls" where ["gesture", "traffic"].contains(preset): return .mapSettings
        case "packs": return .offline
        case "places": return preset == "reverse" ? nil : .mapSearch
        case "search": return nil
        case "routes": return .routes
        case "navigation": return .navConditions
        case "condition": return nil
        case "advanced": return preset == "cluster" ? .sampleCluster : preset == "heat" ? .sampleHeat : ["track", "trail", "motion"].contains(preset) ? .sampleTrace : nil
        case "utilities": return preset == "measure" ? .twoPointDistance : preset == "favorite" ? .sampleFavorites : preset == "contain" ? .mapLab : nil
        default: return .mapLab
        }
    }
}

@MainActor struct InspectorMapDirectoryPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @State private var query = ""
    @State private var expanded: Set<Int> = []
    private var t: InspectorText { screen.t }
    var body: some View {
        UI.section(t("map_catalog"), aside: String(InspectorMapGuide.entries.count))
        InspectorInputField(t: t, title: t("directory_search"), placeholder: t("directory_search"),
            id: "mapDirectorySearch", text: $query, kind: .search)
        VStack(spacing: 0) {
            ForEach(InspectorMapGuide.groups.indices, id: \.self) { index in
                let items = InspectorMapGuide.entries.filter {
                    $0.group == index
                        && (query.isEmpty
                            || [$0.id, $0.name, $0.en].joined(separator: " ").localizedCaseInsensitiveContains(query))
                }
                if !items.isEmpty {
                    Button {
                        if !expanded.insert(index).inserted { expanded.remove(index) }
                    } label: {
                        UI.row(t(InspectorMapGuide.groups[index]), value: String(items.count), icon: !query.isEmpty || expanded.contains(index) ? "up" : "down")
                    }
                    .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.mapGroup." + String(index))
                    if !query.isEmpty || expanded.contains(index) {
                        ForEach(items) { item in
                            UI.rule
                            Button {
                                screen.openGuide(item)
                            } label: {
                                UI.row(item.title(t), value: item.id, icon: "chevron")
                            }
                            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.guide." + item.id)
                        }
                    }
                    UI.rule
                }
            }
        }.toolPanel().padding(.top, 14)
        if !query.isEmpty
            && !InspectorMapGuide.entries.contains(where: {
                [$0.id, $0.name, $0.en].joined(separator: " ").localizedCaseInsensitiveContains(query)
            })
        {
            Text(t("no_matches")).font(UI.font(13))
        }
    }
}

@MainActor struct InspectorGuidePage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    let item: InspectorMapGuide
    var body: some View {
        let t = screen.t
        UI.section(t(InspectorMapGuide.groups[item.group]), aside: item.id)
        UI.row(item.title(t), hint: t(item.task == "navigation" ? "nav_notice" : "component_conditions")).toolPanel()
        if item.task == "search" && item.preset != "suggest" {
            Button { screen.openQuery(item) } label: { UI.row(t("sample_query"), icon: "chevron") }
                .buttonStyle(InspectorRowStyle()).toolPanel().accessibilityIdentifier("puntivia.guide.open").padding(.top, 12)
        }
        if item.task == "condition" || (item.task == "advanced" && item.destination == nil) {
            Text(t(item.task == "condition" ? "map_rights" : "advanced_resources")).font(UI.font(13)).padding(
                .vertical, 8)
        }
        if item.id == "I01" {
            Button { screen.showMap() } label: { UI.row(t("map"), icon: "chevron") }
                .buttonStyle(InspectorRowStyle()).toolPanel().accessibilityIdentifier("puntivia.guide.open").padding(.top, 12)
        } else if let page = item.destination {
            Button {
                screen.open(page)
            } label: {
                UI.row(t(page.rawValue), icon: "chevron")
            }
            .buttonStyle(InspectorRowStyle()).toolPanel().accessibilityIdentifier("puntivia.guide.open").padding(.top, 12)
        }
        if let url = URL(string: item.url) {
            Link(destination: url) { UI.row(t("guide_entry"), icon: "chevron") }
                .buttonStyle(InspectorRowStyle()).toolPanel().padding(.top, 12).accessibilityIdentifier("puntivia.guide.provider")
        }
    }
}
