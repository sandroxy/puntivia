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
    static func swatch(_ color: String) -> UIColor {
        switch color {
        case "pine": return .themed(0x35614C, 0xA2CFAF)
        case "lake": return .themed(0x286080, 0x9ACEE9)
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
        VStack(alignment: .leading, spacing: 0) {
            Text(t(prefs.embedded ? "display_host_scope" : "display_scope")).font(UI.font(13)).foregroundColor(
                UI.color(.pvSub))
            UI.section(t("display_language"))
            VStack(spacing: 0) {
                ForEach(["auto", "zh-Hans", "en"], id: \.self) { code in
                    if code != "auto" { UI.rule }
                    choice(.language, code) {
                        HStack(spacing: 10) {
                            Text(code == "auto" ? follow : code == "en" ? "English" : "简体中文").font(
                                UI.font(15, prefs.choice(.language) == code ? .semibold : .regular))
                            Spacer()
                            if code == "auto" {
                                Text(
                                    InspectorText(locale: prefs.source.language()).usesChineseLabels
                                        ? "简体中文" : "English"
                                ).font(UI.font(12)).foregroundColor(UI.color(.pvSub))
                            }
                            Image(systemName: prefs.choice(.language) == code ? "checkmark.circle.fill" : "circle")
                                .foregroundColor(prefs.choice(.language) == code ? .accentColor : UI.color(.pvMuted))
                        }.padding(.horizontal, 14)
                    }
                }
            }.toolPanel()
            UI.section(t("display_appearance"))
            HStack(spacing: 3) {
                ForEach(["auto", "light", "dark"], id: \.self) { code in
                    choice(.appearance, code) {
                        VStack(spacing: 2) {
                            Text(code == "auto" ? follow : t(code)).font(UI.font(14, .medium))
                            if code == "auto" {
                                Text(t(screen.owner.inheritedStyle == .dark ? "dark" : "light")).font(UI.font(11))
                            }
                        }.frame(maxWidth: .infinity, minHeight: 44)
                            .background(
                                prefs.choice(.appearance) == code ? UI.color(.pvSurface) : .clear,
                                in: RoundedRectangle(cornerRadius: 10))
                    }
                }
            }.padding(4).toolPanel(.pvWash)
            UI.section(t("display_color"))
            HStack(spacing: 3) {
                ForEach(prefs.embedded ? ["auto", "clay", "pine", "lake"] : ["clay", "pine", "lake"], id: \.self) {
                    code in
                    let value = code == "clay" && !prefs.embedded ? "auto" : code
                    let selected = prefs.choice(.accent) == value
                    choice(.accent, value) {
                        HStack(spacing: 4) {
                            Circle().fill(
                                Color(
                                    uiColor: code == "auto"
                                        ? prefs.source.accent() ?? .pvAccent : InspectorDisplay.swatch(code))
                            ).frame(width: 15, height: 15)
                                .overlay {
                                    if selected {
                                        Image(systemName: "checkmark").font(.system(size: 8, weight: .bold))
                                            .foregroundColor(UI.color(.pvSurface))
                                    }
                                }
                            Text(code == "auto" ? follow : t(code)).font(UI.font(13))
                        }.frame(maxWidth: .infinity, minHeight: 44).overlay(
                            RoundedRectangle(cornerRadius: 11).stroke(selected ? Color.accentColor : .clear))
                    }
                }
            }.padding(3).toolPanel()
            if prefs.changed {
                Button(t(prefs.embedded ? "reset_host" : "reset_display")) {
                    prefs.reset()
                    screen.owner.applyDisplay()
                }
                .font(UI.font(14, .semibold)).foregroundColor(.accentColor).frame(minHeight: 44)
                .accessibilityIdentifier("puntivia.display.reset")
            }
        }
    }
    private func choice<V: View>(_ field: InspectorDisplay.Field, _ value: String, @ViewBuilder label: () -> V)
        -> some View
    {
        Button {
            prefs.choose(field, value)
            screen.owner.applyDisplay()
        } label: {
            label().frame(maxWidth: .infinity, minHeight: 44).contentShape(Rectangle())
        }.accessibilityAddTraits(prefs.choice(field) == value ? .isSelected : [])
            .accessibilityIdentifier("puntivia.display." + field.rawValue + "." + value)
    }
}
