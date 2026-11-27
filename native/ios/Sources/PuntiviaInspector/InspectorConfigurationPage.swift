import SwiftUI
import PuntiviaLocation

@MainActor final class InspectorConfigurationEditor: ObservableObject {
    typealias Option = BaiduLocationSettings.Option
    @Published var single = false
    @Published var draft = BaiduLocationSettings.initial
    @Published var field = Option.desiredAccuracy
    @Published var selected: ProviderConfiguration?
    @Published var sharing = false
    private var singleDraft: BaiduLocationSettings?, watchDraft: BaiduLocationSettings?
    private var loaded = false
    func select(_ once: Bool, runtime: PuntiviaLocation) {
        if loaded { if single { singleDraft = draft } else { watchDraft = draft } }
        single = once
        draft = once ? singleDraft ?? runtime.singleSettings : watchDraft ?? runtime.watchSettings
        sharing = false
        loaded = true
    }
    func reset() { draft = .initial; singleDraft = nil; watchDraft = nil; loaded = false; selected = nil; sharing = false }
}

@MainActor struct InspectorConfigurationPage: View {
    typealias Option = BaiduLocationSettings.Option
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var editor: InspectorConfigurationEditor
    @State private var query = ""
    @State private var input = ""
    @State private var choice: String?
    @State private var invalid = false
    @State private var group = 0
    @State private var expandedObservations: Set<String> = []
    private var owner: PuntiviaInspectorController { screen.owner }
    private var runtime: PuntiviaLocation { owner.runtime }
    private var t: InspectorText { screen.t }
    private func label(_ key: Option) -> String { t.usesChineseLabels ? key.metadata.chinese : key.metadata.english }
    private func textValue(_ value: String) -> String {
        switch value {
        case "true": return t("on_label")
        case "false": return t("off_label")
        case "undocumented": return t("not_published")
        case "argument": return t("arg_required")
        case "system": return t("system_source")
        case "other": return t.usesChineseLabels ? "其他" : "Other"
        case "automotive": return t.usesChineseLabels ? "驾车" : "Automotive"
        case "fitness": return t.usesChineseLabels ? "健身" : "Fitness"
        case "otherNavigation": return t.usesChineseLabels ? "其他导航" : "Other navigation"
        case "airborne": return t.usesChineseLabels ? "航空" : "Airborne"
        case "navigation": return t.usesChineseLabels ? "导航级" : "Best for navigation"
        case "best": return t.usesChineseLabels ? "最高" : "Best"
        case "reduced": return t.usesChineseLabels ? "近似" : "Reduced"
        default: return value
        }
    }
    private func value(_ key: Option, _ raw: String?) -> String {
        guard let raw else { return "—" }
        if key == .desiredAccuracy, Double(raw) != nil { return raw + " m" }
        let parts = key.metadata.domain.split(separator: ":")
        return parts.count == 3 && Double(raw) != nil ? raw + " " + parts[0] : textValue(raw)
    }
    private func button(_ title: String, id: String, value: String = "", hint: String? = nil,
                        action: @escaping () -> Void) -> some View {
        Button(action: action) { UI.row(title, value: value, hint: hint, icon: "chevron") }
            .accessibilityIdentifier("puntivia." + id)
    }
    private func note(_ text: String) -> some View {
        Text(text).font(UI.font(12)).foregroundColor(UI.color(.pvMuted)).padding(.vertical, 8)
    }
    private var values: [String: String] { editor.draft.preview(single: editor.single) }
    @ViewBuilder var body: some View {
        switch screen.page {
        case .settings: settings
        case .catalog: catalog
        case .field: edit
        case .snapshot: snapshots
        case .callbacks: callbacks
        default: EmptyView()
        }
    }
    private func profile(_ run: ProviderConfiguration) -> String {
        t(!run.overrides.isEmpty ? "profile_custom" : run.usesVendorDefaults ? "vendor_profile" : "profile_first")
    }
    private func primary(_ name: String) -> some View {
        Text(t(name)).font(UI.font(14, .semibold)).frame(maxWidth: .infinity, minHeight: 48)
            .foregroundColor(Color(white: 0.96)).toolPanel(.pvHero, line: .pvHeroLine, radius: 13)
    }
    private var lastRun: some View {
        let run = runtime.lastConfiguration
        return Button { screen.open(.snapshot) } label: {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Text(t("profile_recent")); Spacer()
                    Text(run.map { "#\($0.attempt)" } ?? "—").monospacedDigit()
                }.font(UI.font(12, .semibold))
                Text(run.map(profile) ?? t("no_request")).font(UI.font(23, .bold))
                Rectangle().fill(Color.white.opacity(0.22)).frame(height: 1).padding(.top, 2)
                HStack { Text(t("profile_view")).font(UI.font(12, .semibold)); Spacer(); UI.icon("chevron", 15) }
            }.padding(.horizontal, 17).padding(.vertical, 15).foregroundColor(Color(white: 0.94)).toolPanel(.pvHero, line: .pvHeroLine)
        }.accessibilityIdentifier("puntivia.snapshot")
    }
    private var settings: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("iOS · BMKLocationKit 2.1.4").font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 16)
            lastRun
            differences
            if editor.sharing { note(t("sharedProvider")) }
            UI.section(t("test_kind"))
            UI.segments([t("profile_once"), t("profile_watch")], index: editor.single ? 0 : 1, ids: ["configOnce", "configWatch"]) { index in
                editor.select(index == 0, runtime: runtime)
            }
            Button { screen.open(.catalog) } label: {
                HStack {
                    Text(t("common_settings")); Spacer(); Text(t("catalog")); UI.icon("chevron", 13)
                }.font(UI.font(12, .semibold)).foregroundColor(UI.color(.pvSub)).padding(.top, 19).padding(.bottom, 8).contentShape(Rectangle())
            }.accessibilityIdentifier("puntivia.allParameters")
            VStack(spacing: 0) {
                rows([.desiredAccuracy, .distanceFilter, .activityType, .locationTimeout])
            }.toolPanel()
            UI.section(t("profile_base"))
            VStack(spacing: 0) {
                button(t("vendor_profile"), id: "vendorDefaults") { editor.draft = .vendorDefaults }
                UI.rule
                button(t("initial_reset"), id: "restoreInitial") { editor.draft = .initial }
            }.toolPanel()
            note(t(editor.draft.usesVendorDefaults ? "vendor_profile" : "initial_profile") + " · " + t("pending_profile"))
            if owner.allowsConfigurationTests {
                Button(action: screen.applyProfile) { UI.action(t("start_profile"), icon: "pulse") }
                    .accessibilityIdentifier("puntivia.applyProfile")
            } else { note(t("settings_locked")) }
            UI.section(t("coords_option"))
            button(runtime.coordinateSystem.rawValue, id: "configSystem", hint: t("coord_process")) { screen.open(.systems) }.toolPanel()
        }
    }
    @ViewBuilder private var differences: some View {
        let active = editor.single ? runtime.singleSettings : runtime.watchSettings
        let prior = active.preview(single: editor.single)
        let keys = Option.allCases.filter { prior[$0.rawValue] != values[$0.rawValue] || !active.hasSameOverride($0, as: editor.draft) }
        if !keys.isEmpty || active.usesVendorDefaults != editor.draft.usesVendorDefaults {
            UI.section(t("pending_settings"))
            VStack(alignment: .leading, spacing: 3) {
                ForEach(keys, id: \.self) { key in
                    note(label(key) + " · " + value(key, prior[key.rawValue]) + " → " + value(key, values[key.rawValue]))
                }
                if keys.isEmpty { note(t(editor.draft.usesVendorDefaults ? "vendor_profile" : "initial_profile")) }
            }
        }
    }
    private func rows(_ options: [Option]) -> some View {
        ForEach(options, id: \.self) { key in
            if key != options.first { UI.rule }
            button(label(key), id: "option." + key.rawValue, value: value(key, values[key.rawValue])) {
                editor.field = key; screen.open(.field)
            }
        }
    }
    private func category(_ key: Option) -> Int {
        switch key {
        case .desiredAccuracy, .activityType, .indoor: return 1
        case .distanceFilter, .headingFilter, .headingCalibration, .pausesAutomatically, .backgroundUpdates, .backgroundIndicator, .locationTimeout, .reGeocodeTimeout: return 2
        case .continuousAddress, .newReGeocode, .singleAddress, .singleNetwork: return 3
        default: return 4
        }
    }
    private var catalog: some View {
        let groups = ["all_groups", "acquisition", "delivery", "extras", "advanced"]
        let options = Option.allCases.filter { key in
            (group == 0 || category(key) == group) &&
            (query.isEmpty || (label(key) + key.sdkName + key.metadata.english + key.metadata.chinese + key.rawValue).localizedCaseInsensitiveContains(query))
        }
        return VStack(alignment: .leading, spacing: 10) {
            TextField(t("setting_search"), text: $query).textFieldStyle(.roundedBorder).accessibilityIdentifier("puntivia.settingsSearch")
            Picker(t("filter_group"), selection: $group) { ForEach(groups.indices, id: \.self) { Text(t(groups[$0])).tag($0) } }
            if options.isEmpty { note(t("empty_results")) } else { VStack(spacing: 0) { rows(options) }.toolPanel() }
        }
    }
    private func save(_ value: String?) {
        do { editor.draft = try editor.draft.with(editor.field, value); screen.back() }
        catch { invalid = true }
    }
    private var edit: some View {
        let key = editor.field, meta = key.metadata
        return VStack(alignment: .leading, spacing: 0) {
            Text(key.sdkName).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 16)
            if !meta.choices.isEmpty {
                VStack(spacing: 0) {
                    ForEach(meta.choices, id: \.self) { choice in
                        if choice != meta.choices.first { UI.rule }
                        Button {
                            self.choice = choice
                            input = ""
                        } label: {
                            HStack(spacing: 12) {
                                Image(systemName: self.choice == choice ? "circle.inset.filled" : "circle")
                                    .foregroundColor(UI.color(self.choice == choice ? .pvAccent : .pvMuted))
                                Text(value(key, choice)).font(UI.font(14, .medium)); Spacer()
                            }.padding(.horizontal, 15).frame(minHeight: 48).contentShape(Rectangle())
                        }.accessibilityIdentifier("puntivia.choice." + choice)
                            .accessibilityAddTraits(self.choice == choice ? .isSelected : [])
                            .disabled(choice == "true" && ((key == .indoor && runtime.indoorAvailability != "available") ||
                                (key == .backgroundUpdates && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location"))))
                    }
                }.toolPanel()
            }
            if meta.choices.isEmpty || key == .desiredAccuracy {
                Group {
                    if meta.domain == "private" { SecureField(label(key), text: $input) }
                    else { TextField(key == .desiredAccuracy ? t("custom_value") : label(key), text: $input).keyboardType(.numbersAndPunctuation) }
                }.textFieldStyle(.roundedBorder).accessibilityIdentifier("puntivia.settingInput")
                    .onAppear { input = key == .userID || key == .desiredAccuracy ? "" : values[key.rawValue] ?? "" }
                if invalid { note(t("apply_error") + " · " + meta.domain) }
            }
            if key == .indoor {
                note(t(runtime.indoorAvailability))
                if runtime.indoorAvailability == "bluetoothNotDetermined", let ask = owner.policy?.requestIndoorAuthorization {
                    button(t("authorizeBluetooth"), id: "indoorAuthorization", action: ask)
                }
            }
            note(key.condition(chinese: t.usesChineseLabels))
            UI.section(t("profile_defaults"))
            VStack(spacing: 0) {
                UI.row(t("applies"), value: t("new_provider")); UI.rule
                UI.row(t("sdk_default"), value: value(key, meta.vendorDefault)); UI.rule
                UI.row(t("initial_value"), value: value(key, BaiduLocationSettings.initial.preview(single: editor.single)[key.rawValue]))
            }.toolPanel()
            Button { save(meta.choices.isEmpty || !input.isEmpty ? input : choice) } label: { primary("save_setting") }
                .padding(.top, 12).accessibilityIdentifier("puntivia.saveSetting")
            button(t("sdk_default"), id: "followSdk") { editor.draft = editor.draft.followingSDK(key); screen.back() }
            if editor.draft.overrides(key) { button(t("inherit_setting"), id: "inherit") { save(nil) } }
        }.disabled(!key.applies(single: editor.single)).onAppear { choice = values[key.rawValue] }
    }
    @ViewBuilder private var snapshots: some View {
        if let run = editor.selected {
            HStack {
                Text(t("session_history")).font(UI.font(12, .semibold)); Spacer()
                Menu {
                    ForEach(runtime.configurations.reversed(), id: \.attempt) { item in
                        Button("#\(item.attempt) · " + profile(item)) { editor.selected = item }
                    }
                } label: {
                    HStack { Text("#\(run.attempt) · " + profile(run)); Image(systemName: "chevron.down") }
                        .font(UI.font(13, .semibold)).padding(10).toolPanel(radius: 9)
                }.accessibilityIdentifier("puntivia.runPicker")
            }
            VStack(alignment: .leading, spacing: 7) {
                Text(t(run.single ? "profile_once" : "profile_watch") + "   ·   #\(run.attempt)").font(UI.font(12))
                Text(profile(run)).font(UI.font(23, .bold))
                Text("BMKLocationKit 2.1.4 · " + run.coordinateSystem.rawValue).font(UI.font(12))
            }.padding(15).frame(maxWidth: .infinity, alignment: .leading).toolPanel(.pvWash).padding(.top, 12)
            if let prior = runtime.configurations.last(where: { $0.attempt < run.attempt && $0.single == run.single }) {
                let changed = Option.allCases.filter { prior.values[$0.rawValue] != run.values[$0.rawValue] || prior.overrides.contains($0) != run.overrides.contains($0) }
                if !changed.isEmpty {
                    UI.section(t("profile_diff"), aside: String(changed.count))
                    VStack(spacing: 0) {
                        ForEach(changed, id: \.self) { key in
                            if key != changed.first { UI.rule }
                            UI.row(label(key), value: value(key, prior.values[key.rawValue]) + " → " + value(key, run.values[key.rawValue]))
                        }
                    }.toolPanel()
                }
            }
            UI.section(t("profile_value"))
            VStack(spacing: 0) {
                ForEach(Option.allCases, id: \.self) { key in
                    if key != Option.allCases.first { UI.rule }
                    let written = run.arguments[key.rawValue]
                    UI.row(label(key), value: key.applies(single: run.single) ? value(key, run.values[key.rawValue]) : "—",
                           hint: written.map { t(run.overrides.contains(key) ? "profile_explicit" : "profile_first") + " · " + value(key, $0) } ?? t("sdk_default"))
                        .accessibilityElement(children: .ignore).accessibilityLabel(label(key))
                        .accessibilityValue(key.applies(single: run.single) ? value(key, run.values[key.rawValue]) : "—")
                        .accessibilityIdentifier("puntivia.effective." + key.rawValue)
                }
            }.toolPanel()
        } else { note(t("no_request")) }
    }
    private func timeRow(_ label: String, _ value: String) -> some View {
        HStack { Text(t(label)).foregroundColor(UI.color(.pvMuted)); Spacer(); Text(value).monospacedDigit() }.font(UI.font(12))
    }
    private func observation(_ key: String, _ point: ProviderObservation?) -> some View {
        Button {
            if !expandedObservations.insert(key).inserted { expandedObservations.remove(key) }
        } label: {
            VStack(alignment: .leading, spacing: 6) {
                HStack {
                    Text(t(key)).font(UI.font(14, .semibold)); Spacer()
                    Text(point.map { "#\($0.attempt) · C\($0.sequence)" } ?? "—").font(UI.font(11))
                }
                if let point {
                    HStack {
                        Text(t(point.source == .system ? "system_source" : "unknown")).font(UI.font(17, .semibold))
                        Spacer()
                        Text(point.accuracyMeters.map { "≈ " + $0.formatted(.number.precision(.fractionLength(0...1))) + " m" } ?? "—")
                            .font(UI.serif(21)).accessibilityLabel(t("accuracy") + " " + (point.accuracyMeters.map { "\($0) m" } ?? t("unknown")))
                    }
                    timeRow("sampled", point.sampledAt.map(t.preciseClock) ?? t("unknown"))
                    timeRow("received", t.preciseClock(point.receivedAt))
                    UI.rule
                    HStack {
                        Text(point.outcome == "fixAccepted" ? t("profile_accepted") : t.eventName(point.outcome)).font(UI.font(12, .semibold))
                        Spacer(); Image(systemName: expandedObservations.contains(key) ? "chevron.up" : "chevron.down").font(UI.font(10))
                    }.foregroundColor(UI.color(point.outcome == "fixAccepted" ? .pvSuccess : .pvAccent))
                    if expandedObservations.contains(key) {
                        let building = [point.buildingID, point.buildingName, point.floor].compactMap { $0 }.joined(separator: " · ")
                        timeRow("outcome", point.outcome + (point.nativeCode.map { " · \($0)" } ?? ""))
                        timeRow("sdk_delay", t("unknown"))
                        timeRow("building", building.isEmpty ? t("building_unknown") : building)
                    }
                } else { Text(t("recent_none")).font(UI.font(13)).foregroundColor(UI.color(.pvMuted)) }
            }.padding(14).frame(maxWidth: .infinity, alignment: .leading).toolPanel()
        }.accessibilityIdentifier("puntivia." + (key == "last_raw" ? "recentRaw" : "recentAccepted")).padding(.top, 10)
    }
    private var callbacks: some View {
        VStack(alignment: .leading, spacing: 0) {
            let latest = runtime.lastCallback
            if let run = runtime.lastConfiguration {
                Text("#\(run.attempt) · " + profile(run)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 12)
            }
            UI.row(t(latest == nil ? "profile_silent" : latest?.outcome == "fixAccepted" ? "profile_new" : runtime.lastAccepted == nil ? "profile_no_fix" : "profile_retained"),
                   hint: t("sample_counts") + "   \(runtime.callbacksInAttempt) / \(runtime.fixesInAttempt)").toolPanel(.pvWash)
                .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.callbackDetails")
            observation("last_raw", runtime.lastCallback)
            observation("last_adopted", runtime.lastAccepted)
            VStack(spacing: 0) {
                button(t("snapshot"), id: "snapshot", hint: runtime.lastConfiguration.map { "#\($0.attempt)" }) { screen.open(.snapshot) }
                UI.rule
                button(t("health"), id: "health") { screen.open(.health) }
            }.toolPanel().padding(.top, 12)
            UI.section(t("indoor_mode"))
            UI.row(t("indoor_condition"), value: runtime.indoorRequested ? t("indoorRequested") : t(runtime.indoorAvailability)).toolPanel()
        }
    }
}
