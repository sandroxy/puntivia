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
        case "places": return preset == "reverse" ? .geocoding : .mapSearch
        case "search": return nil
        case "routes": return .routes
        case "navigation": return .navConditions
        case "condition": return nil
        case "advanced": return ["cluster", "heat", "track", "trail", "motion"].contains(preset) ? .mapLab : nil
        case "utilities": return preset == "convert" ? .coordinateConversion : .mapLab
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
    private func row(_ key: String, _ page: InspectorToolsScreen.Page) -> some View {
        Button {
            screen.open(page)
        } label: {
            UI.row(
                t(key), hint: page == .mapSearch ? t("hint_places") : page == .routes ? t("hint_routes") : nil,
                icon: "chevron")
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + page.rawValue)
    }
    var body: some View {
        UI.section(t("common_operations"))
        VStack(spacing: 0) {
            row("map_lab", .mapLab)
            UI.rule
            row("map_search", .mapSearch)
            UI.rule
            row("routes_planning", .routes)
        }.toolPanel()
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
        }.toolPanel()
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
        if item.task == "search" {
            InspectorGuideSearchPage(screen: screen, preset: item.preset)
        }
        if item.task == "condition" || (item.task == "advanced" && item.destination == nil) {
            Text(t(item.task == "condition" ? "map_rights" : "advanced_resources")).font(UI.font(13)).padding(
                .vertical, 8)
        }
        if item.id == "I01" {
            Button { screen.showMap() } label: { UI.action(t("use_native"), icon: "chevron") }
                .accessibilityIdentifier("puntivia.guide.open").padding(.top, 12)
        } else if let page = item.destination {
            Button {
                screen.open(page)
            } label: {
                UI.action(t(item.preset == "reverse" ? "geocoding" : "use_native"), icon: "chevron")
            }
            .accessibilityIdentifier("puntivia.guide.open").padding(.top, 12)
        }
        if item.preset == "reverse" {
            Button { screen.open(.reverseGeocoding) } label: { UI.action(t("reverse_geocoding"), icon: "chevron") }
                .accessibilityIdentifier("puntivia.guide.reverse").padding(.top, 12)
        }
        if let url = URL(string: item.url) {
            Link(t("guide_entry"), destination: url).font(UI.font(14, .semibold)).frame(minHeight: 44).foregroundColor(
                .accentColor)
        }
    }
}
