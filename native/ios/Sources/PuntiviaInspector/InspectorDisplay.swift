import SwiftUI
import UIKit

/// Read the host's effective display values each time the inspector becomes visible.
/// Missing values follow the system appearance and the inspector's terracotta accent.
@MainActor public struct InspectorDisplayEnvironment {
    let language: () -> Locale?
    let appearance: () -> UIUserInterfaceStyle
    let accent: () -> UIColor?
    public init(
        language: @escaping () -> Locale? = { nil },
        appearance: @escaping () -> UIUserInterfaceStyle = { .unspecified },
        accent: @escaping () -> UIColor? = { nil }
    ) {
        self.language = language
        self.appearance = appearance
        self.accent = accent
    }
}

@MainActor final class InspectorDisplay {
    enum Field: String { case language, appearance, accent }
    private let store: UserDefaults?
    let source: InspectorDisplayEnvironment
    let embedded: Bool
    private var values: [String: String]
    private let key = "puntivia.inspector.display"
    init(embedded: Bool, source: InspectorDisplayEnvironment, defaults: UserDefaults = .standard) {
        self.embedded = embedded
        self.source = source
        store = embedded ? nil : defaults
        values = embedded ? [:] : defaults.dictionary(forKey: key) as? [String: String] ?? [:]
    }
    var changed: Bool { !values.isEmpty }
    func choice(_ field: Field) -> String { values[field.rawValue] ?? "auto" }
    func choose(_ field: Field, _ value: String) {
        if value == "auto" { values.removeValue(forKey: field.rawValue) } else { values[field.rawValue] = value }
        store?.set(values, forKey: key)
    }
    func reset() {
        values.removeAll()
        store?.removeObject(forKey: key)
    }
    var locale: Locale? { choice(.language) == "auto" ? source.language() : Locale(identifier: choice(.language)) }
    var appearance: UIUserInterfaceStyle {
        switch choice(.appearance) {
        case "dark": return .dark
        case "light": return .light
        default: return source.appearance()
        }
    }
    var accent: UIColor { choice(.accent) == "auto" ? source.accent() ?? .pvAccent : Self.swatch(choice(.accent)) }
    var palette: InspectorPalette { InspectorPalette(accent: accent) }
    static func swatch(_ color: String) -> UIColor {
        switch color {
        case "pine": return .themed(0x35614C, 0x35614C)
        case "lake": return .themed(0x286080, 0x286080)
        default: return .pvAccent
        }
    }
}

@MainActor struct InspectorPreferencesPage: View {
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    private var prefs: InspectorDisplay { screen.owner.display }
    private var t: InspectorText { screen.t }
    private var follow: String { t(prefs.embedded ? "follow_host" : "follow_system") }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            choice(.language, title: "display_language", values: ["auto", "zh-Hans", "en"],
                names: [follow, "简体中文", "English"],
                hints: [InspectorText(locale: prefs.source.language()).usesChineseLabels ? "简体中文" : "English", "", ""])
            choice(.appearance, title: "display_appearance", values: ["auto", "light", "dark"],
                names: [follow, t("light"), t("dark")],
                hints: [t(screen.owner.inheritedStyle == .dark ? "dark" : "light"), "", ""])
            choice(.accent, title: "display_color",
                values: prefs.embedded ? ["auto", "clay", "pine", "lake"] : ["auto", "pine", "lake"],
                names: prefs.embedded ? [follow, t("clay"), t("pine"), t("lake")] : [t("clay"), t("pine"), t("lake")],
                swatches: prefs.embedded
                    ? [prefs.source.accent() ?? .pvAccent, .pvAccent, InspectorDisplay.swatch("pine"), InspectorDisplay.swatch("lake")]
                    : [.pvAccent, InspectorDisplay.swatch("pine"), InspectorDisplay.swatch("lake")])
            if prefs.embedded {
                Text(t("display_host_scope")).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
            }
        }
    }
    private func choice(_ field: InspectorDisplay.Field, title: String, values: [String], names: [String], hints: [String] = [], swatches: [UIColor] = []) -> some View {
        InspectorChoiceField(t: t, title: t(title), id: "display." + field.rawValue,
            names: names, ids: values.map { "display." + field.rawValue + "." + $0 },
            index: values.firstIndex(of: prefs.choice(field)) ?? 0, hints: hints, swatches: swatches.map(Color.init(uiColor:))) {
                prefs.choose(field, values[$0]); screen.owner.applyDisplay()
            }
    }
}

@MainActor struct InspectorPreferencesActions: View {
    let screen: InspectorToolsScreen
    var body: some View {
        InspectorNavigationActions(t: screen.t, secondary: [.init(id: "display.reset", title: screen.t(screen.owner.display.embedded ? "reset_host" : "reset_display"), perform: {
            let changed = screen.owner.display.changed
            screen.owner.display.reset()
            screen.owner.applyDisplay()
            screen.notification.show(screen.t(changed ? "display_restored" : "display_unchanged"), kind: changed ? .success : .info)
        })])
    }
}
