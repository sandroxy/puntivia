import SwiftUI
import PuntiviaLocation

@MainActor struct InspectorConfigurationPage: View {
    typealias Option = BaiduLocationSettings.Option
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var editor: InspectorConfigurationEditor
    @State private var query = ""
    @State private var input = ""
    @State private var choice: String?
    private enum WriteMode { case omitted, disabled, value }
    @State private var mode: WriteMode = .omitted
    @State private var invalid = false
    @State private var initializedField = false
    @State private var group = 0
    @State private var expandedObservations: Set<String> = []
    private var owner: PuntiviaInspectorController { screen.owner }
    private var runtime: PuntiviaLocation { owner.runtime }
    private var t: InspectorText { screen.t }
    private func label(_ key: Option) -> String { key == .continuousAddress ? t("include_address") : t.usesChineseLabels ? key.metadata.chinese : key.metadata.english }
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
    private func button(_ title: String, id: String, value: String = "", hint: String? = nil, command: Bool = false,
                        action: @escaping () -> Void) -> some View {
        Button(action: action) {
            if command { UI.command(title, hint: hint) }
            else { UI.row(title, value: value, hint: hint, icon: "chevron") }
        }
            .buttonStyle(InspectorRowStyle())
            .accessibilityIdentifier("puntivia." + id)
    }
    private func note(_ text: String) -> some View {
        Text(text).font(UI.font(12)).foregroundColor(UI.color(.pvMuted)).padding(.vertical, 8)
    }
    private var values: [String: String] { InspectorConfigurationEditor.preview(editor.draft) }
    @ViewBuilder var body: some View {
        switch screen.page {
        case .settings, .field:
            InspectorReadingView(screen: screen) {
                if screen.page == .settings { settings } else { edit }
            } action: {
                navigationActions
            }
        case .catalog: catalog
        case .snapshot: snapshots
        case .callbacks: callbacks
        default: EmptyView()
        }
    }
    private func profile(_ run: ProviderConfiguration) -> String {
        t(!run.overrides.isEmpty ? "profile_custom" : run.usesVendorDefaults ? "vendor_profile" : "profile_first")
    }
    private var active: BaiduLocationSettings { runtime.watchSettings }
    private var changed: Bool {
        active.usesVendorDefaults != editor.draft.usesVendorDefaults
            || InspectorConfigurationEditor.options.contains { !active.hasSameOverride($0, as: editor.draft) }
    }
    @ViewBuilder private var navigationActions: some View {
        if screen.page == .field {
            InspectorNavigationActions(t: t, primary: .init(id: "saveSetting", title: t("save"), perform: commitField))
        } else if screen.page == .settings {
            InspectorNavigationActions(t: t, menuTitle: t("reset_parameters"),
                primary: .init(id: "applyProfile", title: t("apply"), enabled: owner.allowsConfigurationTests && changed, perform: screen.applyProfile),
                secondary: [
                    .init(id: "vendorDefaults", title: t("vendor_profile"), perform: { editor.draft = .vendorDefaults }),
                    .init(id: "restoreInitial", title: t("initial_reset"), perform: { editor.draft = .initial })
                ])
        }
    }
    private func commitField() {
        switch mode {
        case .omitted:
            if let base = try? editor.draft.with(editor.field, nil) {
                editor.draft = InspectorConfigurationEditor.arguments(base)[editor.field.rawValue] == nil
                    ? base : base.followingSDK(editor.field)
                screen.back()
            }
        case .disabled: save("-1")
        case .value:
            guard let value = editor.field.metadata.choices.isEmpty || !input.isEmpty ? input : choice,
                  !value.isEmpty else { invalid = true; return }
            save(value)
        }
    }
    private var settings: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { screen.open(.systems) } label: {
                UI.row(t("crs_label"), value: runtime.coordinateSystem.displayName,
                    hint: t(owner.policy.map { $0.preferredSystem() != runtime.coordinateSystem } == true
                        ? "restart_pending" : "coordinate_shared"), icon: "chevron")
            }.buttonStyle(InspectorRowStyle()).toolPanel().accessibilityIdentifier("puntivia.configSystem")
            differences
            if editor.sharing { note(t("sharedProvider")) }
            if let error = editor.error { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.vertical, 10) }
            Button { screen.open(.catalog) } label: {
                HStack {
                    Text(t("common_settings")); Spacer(); Text(t("catalog")); UI.icon("chevron", 13)
                }.font(UI.font(12, .semibold)).foregroundColor(UI.color(.pvSub)).padding(.top, 19).padding(.bottom, 8).contentShape(Rectangle())
            }.accessibilityIdentifier("puntivia.allParameters")
            VStack(spacing: 0) {
                rows([.desiredAccuracy, .distanceFilter, .activityType, .locationTimeout])
            }.toolPanel()
            button(t("timing_recovery"), id: "timing") { screen.open(.timing) }
                .toolPanel().padding(.top, 16)
            if !owner.allowsConfigurationTests { note(t("settings_locked")) }
        }
    }
    @ViewBuilder private var differences: some View {
        let prior = InspectorConfigurationEditor.preview(active)
        let keys = InspectorConfigurationEditor.options.filter {
            prior[$0.rawValue] != values[$0.rawValue] || !active.hasSameOverride($0, as: editor.draft)
        }
        let sourceChanged = active.usesVendorDefaults != editor.draft.usesVendorDefaults
        if !keys.isEmpty || sourceChanged {
            UI.section(String(format: t("pending_count"), keys.count + (sourceChanged ? 1 : 0)))
            VStack(spacing: 0) {
                if sourceChanged {
                    difference(t("parameter_source"), old: t(active.usesVendorDefaults ? "vendor_profile" : "initial_profile"),
                        new: t(editor.draft.usesVendorDefaults ? "vendor_profile" : "initial_profile"))
                    if !keys.isEmpty { UI.rule }
                }
                ForEach(keys, id: \.self) { key in
                    let sameValue = prior[key.rawValue] == values[key.rawValue]
                    let privateChange = sameValue && key.metadata.domain == "private" && intent(key, in: active) == intent(key, in: editor.draft)
                    difference(label(key),
                        old: sameValue ? intent(key, in: active) : value(key, prior[key.rawValue]),
                        new: privateChange ? t("private_value_changed") : sameValue ? intent(key, in: editor.draft) : value(key, values[key.rawValue]))
                    if key != keys.last { UI.rule }
                }
            }.toolPanel().accessibilityIdentifier("puntivia.pendingChanges")
        }
    }
    private func intent(_ key: Option, in settings: BaiduLocationSettings) -> String {
        t(settings.followsSDK(key) ? "follow_sdk" : settings.overrides(key) ? "explicit_write" :
            settings.usesVendorDefaults ? "sdk_default" : "initial_profile")
    }
    private func difference(_ title: String, old: String, new: String) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            Text(title).font(UI.font(14, .semibold)).foregroundColor(UI.color(.pvInk))
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Text(old).font(UI.font(13)).foregroundColor(UI.color(.pvMuted))
                Text("→").font(UI.font(13)).foregroundColor(UI.color(.pvMuted))
                Text(new).font(UI.font(15, .semibold)).foregroundColor(.accentColor)
            }.fixedSize(horizontal: false, vertical: true)
        }.frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 14).padding(.vertical, 13)
    }
    private func rows(_ options: [Option]) -> some View {
        ForEach(options, id: \.self) { key in
            if key != options.first { UI.rule }
            button(label(key), id: "option." + key.rawValue, value: rowValue(key)) {
                editor.field = key; screen.open(.field)
            }
        }
    }
    private func rowValue(_ key: Option) -> String {
        if let v = InspectorConfigurationEditor.arguments(editor.draft)[key.rawValue] { return value(key, v) }
        if key == .singleNetwork { return value(key, values[key.rawValue]) }
        return t("follow_sdk") + " · "
            + (key == .distanceFilter ? t("no_filter") : value(key, values[key.rawValue]))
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
        let options = InspectorConfigurationEditor.options.filter { key in
            (group == 0 || category(key) == group) &&
            (query.isEmpty || (label(key) + key.sdkName + key.metadata.english + key.metadata.chinese + key.rawValue +
                (key == .continuousAddress ? Option.singleAddress.rawValue + Option.singleAddress.sdkName + Option.singleAddress.metadata.chinese + Option.singleAddress.metadata.english : "")).localizedCaseInsensitiveContains(query))
        }
        return InspectorReadingView(screen: screen) {
            VStack(alignment: .leading, spacing: 6) {
                InspectorInputField(t: t, title: t("setting_search"), placeholder: t("setting_search"),
                    id: "settingsSearch", text: $query, kind: .search)
                InspectorChoiceField(t: t, title: t("filter_group"), id: "filterGroup",
                    names: groups.map { t($0) }, ids: groups.map { "group." + $0 }, index: group) { group = $0 }
            }.padding(.bottom, 8)
            if options.isEmpty { note(t("empty_results")) }
            else { VStack(spacing: 0) { rows(options) }.toolPanel() }
        } action: { EmptyView() }
    }
    private func fieldRange(_ key: Option) -> String {
        let bounds = key.metadata.domain.components(separatedBy: ":")
        return bounds.count == 3 ? value(key, bounds[1]) + " – " + value(key, bounds[2]) : ""
    }
    private func fieldProblem(_ input: String, key: Option) -> String? {
        if input.isEmpty && !key.metadata.choices.isEmpty { return nil }
        if input.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return t("input_required") }
        do { _ = try editor.draft.with(key, input); return nil }
        catch {
            let bounds = key.metadata.domain.components(separatedBy: ":")
            return bounds.count == 3 ? String(format: t("input_range"), value(key, bounds[1]), value(key, bounds[2])) : t("invalid_input")
        }
    }
    private func save(_ value: String?) {
        do { editor.draft = try editor.draft.with(editor.field, value); screen.back() }
        catch { invalid = true }
    }
    private var edit: some View {
        let key = editor.field, meta = key.metadata
        let filter = key == .distanceFilter || key == .headingFilter
        let applicable = InspectorConfigurationEditor.options.contains(key)
        return VStack(alignment: .leading, spacing: 0) {
            if applicable {
                let modes: [WriteMode] = filter ? [.omitted, .disabled, .value] : [.omitted, .value]
                if filter {
                InspectorChoiceField(t: t, title: t("setting_intent"), id: "settingIntent", names:
                    modes.map {
                        t($0 == .omitted ? "omit_write" : $0 == .disabled ? "disable_filter" : "explicit_write")
                    },
                    ids: modes.map { $0 == .omitted ? "intentOmit" : $0 == .disabled ? "intentOff" : "intentWrite" },
                    index: modes.firstIndex(of: mode) ?? 0, hint: t("draft_only")
                ) { index in
                    mode = modes[index]; invalid = false
                }.padding(.bottom, 8)
                } else {
                    InspectorToggleRow(title: t("custom_setting"), hint: t("draft_only"), id: "settingIntent",
                        isOn: Binding(get: { mode == .value }, set: { enabled in
                            mode = enabled ? .value : .omitted
                            if enabled && meta.domain == "bool" {
                                if choice != "true" && choice != "false" { choice = "false" }
                                input = ""
                            } else if enabled && choice == nil { choice = values[key.rawValue] }
                        })).toolPanel().padding(.bottom, 10)
                }
            }
            if applicable && mode == .value && meta.domain == "bool" {
                let available = !((key == .indoor && runtime.indoorAvailability != "available") ||
                    (key == .backgroundUpdates && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location")))
                InspectorToggleRow(title: label(key), id: "settingChoice", isOn: Binding(
                    get: { choice == "true" }, set: { choice = $0 ? "true" : "false"; input = "" }))
                    .disabled(!available && choice != "true").toolPanel()
            } else if applicable && mode == .value && !meta.choices.isEmpty {
                InspectorChoiceField(t: t, title: label(key), id: "settingChoice",
                    names: meta.choices.map { value(key, $0) }, ids: meta.choices.map { "choice." + $0 },
                    index: meta.choices.firstIndex(of: choice ?? "") ?? -1, hint: t("draft_only"),
                    enabled: meta.choices.map { value in
                        value != "true" || !((key == .indoor && runtime.indoorAvailability != "available") ||
                            (key == .backgroundUpdates && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location")))
                    }) {
                        choice = meta.choices[$0]; input = ""
                    }
            }
            if applicable && mode == .value && (meta.choices.isEmpty || key == .desiredAccuracy) {
                let unit = meta.domain.components(separatedBy: ":").first ?? ""
                let suffix = unit == "m" ? t("input_metres") : unit == "s" ? t("input_seconds") : unit == "°" ? "°" : ""
                InspectorInputField(t: t, title: label(key),
                    placeholder: t(meta.domain == "private" ? "input_private" : key == .desiredAccuracy ? "custom_value" : "input_number"),
                    id: "settingInput", text: $input, kind: meta.domain == "private" ? .secret : unit == "s" ? .integer : .number,
                    unit: suffix, helper: fieldRange(key), error: invalid ? fieldProblem(input, key: key) : nil,
                    validation: { fieldProblem($0, key: key) }).padding(.top, 10)
                    .onChange(of: input) { _ in invalid = false }
            }
            if key == .indoor {
                note(t(runtime.indoorAvailability))
                if runtime.indoorAvailability == "bluetoothNotDetermined", let ask = owner.policy?.requestIndoorAuthorization {
                    button(t("authorizeBluetooth"), id: "indoorAuthorization", command: true, action: ask)
                }
            }
            note(key == .continuousAddress ? t("address_shared") : key.condition(chinese: t.usesChineseLabels))
            if key == .desiredAccuracy { note(t("accuracy_authorization_hint")) }
            UI.section(t("profile_defaults"))
            VStack(spacing: 0) {
                UI.fact(t("applies"), value: t("new_provider")); UI.rule
                UI.fact(t("sdk_default"), value: value(key, meta.vendorDefault)); UI.rule
                UI.fact(t("initial_value"), value: value(key, InspectorConfigurationEditor.preview(.initial)[key.rawValue]))
                UI.rule
                UI.fact(
                    t("draft_write"),
                    value: InspectorConfigurationEditor.arguments(editor.draft)[key.rawValue].map { value(key, $0) }
                        ?? t("omit_write"))
                UI.rule
                UI.fact(t("applied_value"), value: InspectorConfigurationEditor.arguments(active)[key.rawValue].map { value(key, $0) } ?? t("omit_write"))
                UI.rule
                let last = runtime.configurations.last(where: { $0.single == InspectorConfigurationEditor.isSingleOnly(key) })
                UI.fact(t("latest_readback"), value: last?.values[key.rawValue].map { value(key, $0) } ?? t("unknown"),
                       hint: last.map { "#\($0.attempt) · " + t.preciseClock($0.configuredAt) } ?? t("not_yet_read_back"))
            }.toolPanel()
            note(key == .continuousAddress ? "locatingWithReGeocode / requestLocationWithReGeocode" : key.sdkName)
            if editor.draft.overrides(key) { button(t("inherit_setting"), id: "inherit", command: true) { save(nil) } }
        }.onAppear {
            guard !initializedField else { return }
            initializedField = true
            let argument = InspectorConfigurationEditor.arguments(editor.draft)[key.rawValue]
            mode = argument == nil ? .omitted : filter && argument == "-1" ? .disabled : .value
            choice = argument ?? (meta.domain == "bool" ? values[key.rawValue] : nil)
            input =
                key == .userID || (key == .desiredAccuracy && meta.choices.contains(argument ?? "")) || argument == "-1"
                ? "" : argument ?? ""
        }
    }
    private var selectedRequest: LocationRequestSnapshot? {
        runtime.requestHistory.first { $0.id == screen.selectedRequestID }
    }
    private func requestLabel(_ item: LocationRequestSnapshot) -> String {
        "#\(item.id) · " + t(item.origin == .map ? "orig_map" : "orig_caller") + " · " + t(item.single ? "profile_once" : "profile_watch")
    }
    @ViewBuilder private var requestReceipt: some View {
        let history = runtime.requestHistory
        InspectorChoiceField(t: t, title: t("select_request"), id: "runPicker",
            names: history.map(requestLabel), ids: history.map { "requestChoice.\($0.id)" },
            index: history.firstIndex { $0.id == screen.selectedRequestID } ?? -1) {
                screen.selectedRequestID = history[$0].id; screen.refreshValues()
            }
        if let item = selectedRequest {
            VStack(alignment: .leading, spacing: 6) {
                timeRow("request_state", t(String(describing: item.state) + "_state"))
                timeRow("request_origin", t(item.origin == .map ? "orig_map" : "orig_caller"))
                timeRow("request_started", t.preciseClock(item.startedAt))
                timeRow("new_fix_deadline", "\(item.firstFixTimeoutMs) ms")
                if let end = item.endedAt { timeRow("request_ended", t.preciseClock(end)) }
                timeRow("provider_attempt", item.attempt == 0 ? t("unknown") : "#\(item.attempt)")
                timeRow("request_count", "\(item.callbackCount) / \(item.deliveredCount)")
                if let config = item.configuration {
                    timeRow("process", String(config.processID));
                    timeRow("config_time", t.preciseClock(config.configuredAt))
                }
                if let error = item.error { Text(t.problem(error)).font(UI.font(12)).foregroundColor(UI.color(.pvBad)) }
            }.padding(13).toolPanel().padding(.vertical, 9).accessibilityIdentifier("puntivia.requestReceipt")
            if screen.page == .snapshot {
                button(t("related_callbacks"), id: "receiptCallbacks") { screen.open(.callbacks) }.toolPanel()
            }
        } else {
            note(t(screen.selectedRequestID == nil ? "no_request" : "record_expired"))
        }
    }
    @ViewBuilder private var snapshots: some View {
        requestReceipt
        if let run = selectedRequest?.configuration {
            VStack(alignment: .leading, spacing: 7) {
                Text(t(run.single ? "profile_once" : "profile_watch") + "   ·   #\(run.attempt)").font(UI.font(12))
                Text(profile(run)).font(UI.font(23, .bold))
                Text(run.providerVersion + " · " + run.coordinateSystem.rawValue).font(UI.font(12))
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
                    if let coordinate = point.coordinate { timeRow("request_coords", t.point(coordinate)) }
                    timeRow("sampled", point.sampledAt.map(t.preciseClock) ?? t("unknown"))
                    timeRow("received", t.preciseClock(point.receivedAt))
                    UI.separator(inset: 0)
                    HStack {
                        Text(point.outcome == "fixAccepted" ? t("profile_accepted") : t.eventName(point.outcome)).font(UI.font(12, .semibold))
                        Spacer(); Image(systemName: expandedObservations.contains(key) ? "chevron.up" : "chevron.down").font(UI.font(10))
                    }.foregroundColor(UI.color(point.outcome == "fixAccepted" ? .pvSuccess : .pvAccent))
                    if expandedObservations.contains(key) {
                        let building = [point.buildingID, point.buildingName, point.floor].compactMap { $0 }.joined(separator: " · ")
                        timeRow("outcome", point.outcome + (point.nativeCode.map { " · \($0)" } ?? ""))
                        timeRow(
                            "access",
                            t(
                                point.permission == .precise
                                    ? "precise" : point.permission == .approximate ? "approx" : "denied"))
                        timeRow(
                            "software_input",
                            point.simulatedBySoftware.map { t($0 ? "on_label" : "off_label") } ?? t("unknown"))
                        timeRow(
                            "accessory_input",
                            point.producedByAccessory.map { t($0 ? "on_label" : "off_label") } ?? t("unknown"))
                        timeRow("sdk_delay", t("unknown"))
                        timeRow("building", building.isEmpty ? t("building_unknown") : building)
                    }
                } else { Text(t("recent_none")).font(UI.font(13)).foregroundColor(UI.color(.pvMuted)) }
            }.padding(14).frame(maxWidth: .infinity, alignment: .leading).toolPanel()
        }.accessibilityIdentifier("puntivia." + (key == "last_raw" ? "recentRaw" : "recentAccepted")).padding(.top, 10)
    }
    private var callbacks: some View {
        VStack(alignment: .leading, spacing: 0) {
            requestReceipt
            let item = selectedRequest
            let latest = item?.lastCallback
            if let run = item?.configuration {
                Text("#\(run.attempt) · " + profile(run)).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 12)
            }
            UI.row(
                t(
                    latest == nil
                        ? "profile_silent"
                        : latest?.outcome == "fixAccepted"
                            ? "profile_new" : item?.lastDelivered == nil ? "profile_no_fix" : "profile_retained"),
                hint: t("sample_counts") + "   \(item?.callbackCount ?? 0) / \(item?.deliveredCount ?? 0)"
            ).toolPanel(.pvWash)
                .accessibilityElement(children: .combine).accessibilityIdentifier("puntivia.callbackDetails")
            observation("last_raw", latest)
            observation("last_adopted", item?.lastDelivered)
            VStack(spacing: 0) {
                button(t("snapshot"), id: "snapshot", hint: item.map(requestLabel)) { screen.open(.snapshot) }
                UI.rule
                button(t("health"), id: "health") { screen.open(.health) }
            }.toolPanel().padding(.top, 12)
            UI.section(t("indoor_mode"))
            UI.row(t("indoor_condition"), value: runtime.indoorRequested ? t("indoorRequested") : t(runtime.indoorAvailability)).toolPanel()
        }
    }
}
