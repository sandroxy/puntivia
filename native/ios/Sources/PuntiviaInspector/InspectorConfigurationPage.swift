import SwiftUI
import PuntiviaLocation

@MainActor struct InspectorConfigurationPage: View {
    typealias Option = BaiduLocationSettings.Option
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var editor: InspectorConfigurationEditor
    @State private var editing = false
    @State private var field = Option.desiredAccuracy
    @State private var query = ""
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
    private func finishEditing() {
        // Native dismissal is still updating presentation preferences during this callback.
        DispatchQueue.main.async { editor.finishInputs() }
    }
    var body: some View {
        pageContent.sheet(isPresented: $editing, onDismiss: finishEditing) {
            InspectorSheet(t: t, title: label(field), close: { editing = false }) { edit }
        }
    }
    @ViewBuilder private var pageContent: some View {
        switch screen.page {
        case .settings:
            InspectorReadingView(screen: screen) {
                settings
            } action: {
                navigationActions
            }
        case .catalog: catalog
        case .snapshot: snapshots
        case .callbacks: callbacks
        default: EmptyView()
        }
    }
    private var active: BaiduLocationSettings { editor.applied }
    private var timingChanges: [(String, String, String)] {
        let policy = owner.requestPolicy
        var changes: [(String, String, String)] = []
        if InspectorConfigurationEditor.millis(editor.deadline) != policy.firstFixTimeoutMs {
            changes.append((t("new_fix_deadline"), InspectorConfigurationEditor.seconds(policy.firstFixTimeoutMs) + " s", editor.deadline + " s"))
        }
        let next = editor.checksStale ? InspectorConfigurationEditor.millis(editor.stale) : nil
        if next != policy.staleAfterMs || editor.checksStale && next == nil {
            changes.append((t("stale_interval"), policy.staleAfterMs.map { InspectorConfigurationEditor.seconds($0) + " s" } ?? t("off_label"), editor.checksStale ? editor.stale + " s" : t("off_label")))
        }
        return changes
    }
    private var changed: Bool {
        !timingChanges.isEmpty || InspectorConfigurationEditor.options.contains { editor.changed($0, from: active) }
    }
    @ViewBuilder private var navigationActions: some View {
        if screen.page == .settings {
            InspectorNavigationActions(t: t,
                primary: .init(id: "applyProfile", title: t("apply"), enabled: owner.allowsConfigurationTests && changed && editor.invalid.isEmpty && editor.timingValid, perform: screen.applyProfile),
                secondary: [.init(id: "restorePreferred", title: t("restore_preferred"), icon: "arrow.counterclockwise", perform: editor.restorePreferred)])
        }
    }
    private var settings: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { screen.open(.systems) } label: {
                UI.row(t("systems"), value: runtime.coordinateSystem.displayName,
                    hint: t("coordinate_shared"), icon: "chevron")
            }.buttonStyle(InspectorRowStyle()).toolPanel().accessibilityIdentifier("puntivia.configSystem")
            differences
            if !editor.invalid.isEmpty || !editor.timingValid { note(t("draft_invalid")).foregroundColor(UI.color(.pvBad)) }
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
        }.onAppear { editor.loadTiming(owner.requestPolicy) }
    }
    @ViewBuilder private var differences: some View {
        let prior = InspectorConfigurationEditor.preview(active)
        let keys = InspectorConfigurationEditor.options.filter { editor.changed($0, from: active) }
        if !keys.isEmpty || !timingChanges.isEmpty {
            UI.section(String(format: t("pending_count"), keys.count + timingChanges.count))
            VStack(spacing: 0) {
                ForEach(keys, id: \.self) { key in
                    difference(label(key), old: value(key, prior[key.rawValue]),
                        new: editor.invalid.contains(key) ? t("invalid_input") : key.metadata.domain == "private" ? t("private_value_changed") : value(key, values[key.rawValue]))
                    if key != keys.last || !timingChanges.isEmpty { UI.rule }
                }
                ForEach(Array(timingChanges.enumerated()), id: \.offset) { index, change in
                    difference(change.0, old: change.1, new: change.2)
                    if index != timingChanges.count - 1 { UI.rule }
                }
            }.toolPanel().accessibilityIdentifier("puntivia.pendingChanges")
        }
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
    private func available(_ key: Option) -> Bool {
        !((key == .indoor && runtime.indoorAvailability != "available") ||
          (key == .backgroundUpdates && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location")))
    }
    private func rows(_ options: [Option]) -> some View {
        ForEach(options, id: \.self) { key in
            if key != options.first { UI.rule }
            let raw = values[key.rawValue]
            if key != .indoor && (key.metadata.domain == "bool" || key == .pausesAutomatically) && (raw == "true" || raw == "false") {
                InspectorToggleRow(title: label(key), hint: key == .continuousAddress ? t("address_shared") : key.condition(chinese: t.usesChineseLabels),
                    id: "option." + key.rawValue, isOn: Binding(get: { editor.input(key) == "true" },
                        set: { editor.edit(key, $0 ? "true" : "false") }))
                    .disabled(!available(key) && raw != "true")
            } else {
                Button {
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                    field = key; editing = true
                } label: { UI.row(label(key), value: rowValue(key), icon: "down") }
                    .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.option." + key.rawValue)
                    .accessibilityValue(rowValue(key))
            }
        }
    }
    private func rowValue(_ key: Option) -> String {
        if editor.invalid.contains(key) { return t("invalid_input") }
        if (key == .distanceFilter || key == .headingFilter) && values[key.rawValue] == "-1" { return t("no_filter") }
        return value(key, values[key.rawValue])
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
        return bounds.count == 3 && (Double(bounds[2]) ?? 0) <= 1_000_000 ? value(key, bounds[1]) + " – " + value(key, bounds[2]) : ""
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
    private var edit: some View {
        let key = field, meta = key.metadata
        let filter = key == .distanceFilter || key == .headingFilter
        let raw = editor.input(key)
        let choices = key == .pausesAutomatically ? ["true", "false"] : meta.choices
        let boolean = meta.domain == "bool" || key == .pausesAutomatically
        let available = available(key)
        return VStack(alignment: .leading, spacing: 12) {
            if filter {
                InspectorChoiceOptions(names: [t("no_filter"), t("filter_threshold")], ids: ["choice.noFilter", "choice.threshold"], index: raw == "-1" ? 0 : 1) {
                        if $0 == 0 { editor.edit(key, "-1") } else { editor.typeInput(key, "") }
                    }
            } else if boolean && (raw == "true" || raw == "false") {
                InspectorToggleRow(title: label(key), id: "settingChoice", isOn: Binding(
                    get: { editor.input(key) == "true" }, set: { editor.edit(key, $0 ? "true" : "false") }))
                    .disabled(!available && raw != "true")
            } else if !choices.isEmpty {
                InspectorChoiceOptions(names: choices.map { value(key, $0) }, ids: choices.map { "choice." + $0 },
                    index: choices.firstIndex(of: raw) ?? -1, enabled: choices.map { $0 != "true" || available }) {
                        editor.edit(key, choices[$0])
                    }
                if key == .desiredAccuracy && !choices.contains(raw) { note(t("editing_value") + ": " + value(key, raw)) }
            }
            if (choices.isEmpty || filter) && (!filter || raw != "-1") {
                let unit = meta.domain.components(separatedBy: ":").first ?? ""
                InspectorInputField(t: t, title: filter ? t("filter_threshold") : label(key),
                    placeholder: t(meta.domain == "private" ? "input_private" : "input_number"),
                    id: "settingInput", text: Binding(get: { editor.input(key) }, set: { editor.typeInput(key, $0) }),
                    kind: meta.domain == "private" ? .secret : unit == "s" ? .integer : .number,
                    unit: unit == "m" ? t("input_metres") : unit == "s" ? t("input_seconds") : unit == "°" ? "°" : "",
                    helper: meta.domain == "private" ? t("optional_value") : fieldRange(key),
                    error: editor.invalid.contains(key) ? fieldProblem(raw, key: key) : nil,
                    showsLabel: filter,
                    validation: { meta.domain == "private" && $0.isEmpty ? nil : fieldProblem($0, key: key) })
            }
            if key == .indoor {
                note(t(runtime.indoorAvailability))
                if runtime.indoorAvailability == "bluetoothNotDetermined", let ask = owner.policy?.requestIndoorAuthorization {
                    button(t("authorizeBluetooth"), id: "indoorAuthorization", command: true, action: ask)
                }
            }
            note(key == .continuousAddress ? t("address_shared") : key == .desiredAccuracy ? t("accuracy_supported") : key.condition(chinese: t.usesChineseLabels))
            note(t("sdk_field") + "：" + (key == .continuousAddress ? "locatingWithReGeocode / requestLocationWithReGeocode" : key.sdkName))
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
                Text(t("effective_configuration")).font(UI.font(23, .bold))
                Text(run.providerVersion + " · " + run.coordinateSystem.rawValue).font(UI.font(12))
            }.padding(15).frame(maxWidth: .infinity, alignment: .leading).toolPanel(.pvWash).padding(.top, 12)
            if let prior = runtime.configurations.last(where: { $0.attempt < run.attempt && $0.single == run.single }) {
                let changed = Option.allCases.filter { prior.values[$0.rawValue] != run.values[$0.rawValue] }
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
                           hint: written.map { t("submitted_value") + " · " + value(key, $0) })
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
                Text("#\(run.attempt) · " + t("effective_configuration")).font(UI.font(12)).foregroundColor(UI.color(.pvSub)).padding(.bottom, 12)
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
