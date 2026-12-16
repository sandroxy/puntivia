import SwiftUI
import PuntiviaLocation

@MainActor struct InspectorConfigurationPage: View {
    typealias Option = BaiduLocationSettings.Option
    typealias UI = InspectorToolComponents
    unowned let screen: InspectorToolsScreen
    @ObservedObject var editor: InspectorConfigurationEditor
    @State private var editing: InspectorParameterSheet.Field?
    @State private var query = ""
    @State private var fieldOrigin = FieldOrigin()
    @State private var expandedObservations: Set<String> = []
    private var owner: PuntiviaInspectorController { screen.owner }
    private var runtime: PuntiviaLocation { owner.runtime }
    private var t: InspectorText { screen.t }
    private var copy: InspectorParameterText { .init(t: t) }
    private func label(_ key: Option) -> String { copy.label(key) }
    private func value(_ key: Option, _ raw: String?) -> String { copy.value(key, raw) }
    private func textValue(_ raw: String) -> String { copy.textValue(raw) }
    private func button(_ title: String, id: String, value: String = "", hint: String? = nil, command: Bool = false,
                        action: @escaping () -> Void) -> some View {
        Button(action: action) {
            if command { UI.command(title, hint: hint) }
            else { UI.row(title, value: value, hint: hint, icon: "chevron") }
        }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + id)
    }
    private func note(_ text: String) -> some View {
        Text(text).font(UI.font(12)).foregroundColor(UI.color(.pvMuted)).padding(.vertical, 8)
    }
    private var values: [String: String] { InspectorConfigurationEditor.preview(editor.draft) }
    private var active: BaiduLocationSettings { editor.applied }
    var body: some View {
        Group {
            switch screen.page {
            case .settings:
                InspectorReadingView(screen: screen) { settings } action: { navigationActions }
            case .snapshot: snapshots
            case .callbacks: callbacks
            default: EmptyView()
            }
        }.sheet(item: $editing) { field in
            InspectorParameterSheet(screen: screen, parent: editor, field: field) { editing = nil }
        }
    }
    private var timingChanges: [(String, String, String)] {
        let policy = owner.requestPolicy
        var changes: [(String, String, String)] = []
        if InspectorConfigurationEditor.millis(editor.deadline) != policy.firstFixTimeoutMs {
            changes.append((t("new_fix_deadline"), InspectorConfigurationEditor.seconds(policy.firstFixTimeoutMs) + " s", editor.deadline + " s"))
        }
        if (editor.checksStale ? InspectorConfigurationEditor.millis(editor.stale) : nil) != policy.staleAfterMs {
            changes.append((t("stale_interval"), policy.staleAfterMs.map { InspectorConfigurationEditor.seconds($0) + " s" } ?? t("off_label"), editor.checksStale ? editor.stale + " s" : t("off_label")))
        }
        return changes
    }
    private var launchChanges: [(String, String, String)] {
        guard let policy = owner.policy else { return [] }
        var changes: [(String, String, String)] = []
        if let coordinate = editor.coordinate, coordinate != policy.preferredSystem() {
            changes.append((t("crs_label"), policy.preferredSystem().displayName, coordinate.displayName))
        }
        if let overseas = editor.overseas, let saved = policy.preferredOverseas?(), overseas != saved {
            changes.append((t("overseas"), t(saved ? "on_label" : "off_label"), t(overseas ? "on_label" : "off_label")))
        }
        return changes
    }
    private var changedKeys: [Option] { editor.changedOptions(from: active) }
    private var changeCount: Int { changedKeys.count + timingChanges.count + launchChanges.count }
    private var navigationActions: some View {
        InspectorNavigationActions(t: t,
            primary: .init(id: "applyProfile", title: t("apply") + (changeCount == 0 ? "" : " (\(changeCount))"),
                enabled: owner.allowsConfigurationTests && changeCount > 0,
                widthReference: t("apply") + " (" + String(repeating: "8", count: String(Option.allCases.count + 4).count) + ")",
                perform: screen.applyProfile),
            secondary: [.init(id: "restorePreferred", title: t("restore_preferred"), perform: restorePreferred)])
    }
    private func restorePreferred() {
        let before = editor.workingCopy()
        editor.restorePreferred(owner.policy)
        let changed = !before.changedOptions(from: editor.draft).isEmpty
            || InspectorConfigurationEditor.millis(before.deadline) != InspectorConfigurationEditor.millis(editor.deadline)
            || before.checksStale != editor.checksStale
            || (editor.checksStale && InspectorConfigurationEditor.millis(before.stale) != InspectorConfigurationEditor.millis(editor.stale))
            || before.coordinate != editor.coordinate || before.overseas != editor.overseas
        let key = changeCount > 0
            ? (changed ? "preferences_restored_pending" : "preferences_unchanged_pending")
            : (changed ? "preferences_restored" : "preferences_unchanged")
        screen.notification.show(t(key), kind: changed ? .success : .info)
    }
    private func matches(_ text: String) -> Bool { query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || text.localizedCaseInsensitiveContains(query.trimmingCharacters(in: .whitespacesAndNewlines)) }
    private func sdk(_ key: Option) -> String { key == .continuousAddress ? "locatingWithReGeocode / requestLocationWithReGeocode" : key.sdkName }
    private func matches(_ key: Option) -> Bool {
        matches(label(key) + sdk(key) + key.metadata.english + key.metadata.chinese + key.rawValue +
            (key == .continuousAddress ? Option.singleAddress.rawValue + Option.singleAddress.metadata.chinese + Option.singleAddress.metadata.english : ""))
    }
    private var settings: some View {
        VStack(alignment: .leading, spacing: 0) {
            InspectorInputField(t: t, title: t("setting_search"), placeholder: t("setting_search"), id: "settingsSearch", text: $query, kind: .search)
            let showSystems = matches(t("crs_label") + t("overseas") + "coordinateType allowsOverseas")
            if showSystems {
                UI.section(t("systems"))
                coordinateCard
            }
            if showSystems, let overseas = editor.overseas {
                InspectorToggleRow(title: t("overseas"),
                    status: launchStatus(overseas != owner.policy?.preferredOverseas?(),
                                         pending: owner.policy?.preferredOverseas?() != runtime.allowsOverseas),
                    id: "nextOverseas", isOn: Binding(get: { editor.overseas ?? false }, set: { editor.overseas = $0 }))
                    .toolPanel().padding(.top, 10)
            }
            let filtered = !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            if !filtered { differences }
            pendingLaunch
            FieldMarker(origin: fieldOrigin).frame(height: 0).accessibilityHidden(true)
            ForEach(1...3, id: \.self) { group in parameterGroup(group) }
            if matches(t("timing_recovery") + t("new_fix_deadline") + t("stale_interval") + "firstFixTimeoutMs staleAfterMs") {
                UI.section(t("timing_recovery"))
                VStack(spacing: 0) {
                    parameterRow(t("new_fix_deadline"), id: "deadlineParameter", value: editor.deadline + " s",
                        status: timingChanges.contains { $0.0 == t("new_fix_deadline") } ? t("parameter_modified") : nil, field: .deadline)
                    UI.rule
                    parameterRow(t("stale_interval"), id: "staleParameter", value: editor.checksStale ? editor.stale + " s" : t("off_label"),
                        status: timingChanges.contains { $0.0 == t("stale_interval") } ? t("parameter_modified") : nil, field: .stale)
                }.toolPanel()
            }
            parameterGroup(4)
            if filtered { differences }
            if !query.isEmpty && !InspectorConfigurationEditor.options.contains(where: matches)
                && !matches(t("crs_label") + t("overseas") + "coordinateType allowsOverseas")
                && !matches(t("timing_recovery") + t("new_fix_deadline") + t("stale_interval") + "firstFixTimeoutMs staleAfterMs") { note(t("empty_results")) }
            if editor.sharing { note(t("sharedProvider")) }
            if let error = editor.error { Text(error).font(UI.font(13)).foregroundColor(UI.color(.pvBad)).padding(.vertical, 10) }
            if !owner.allowsConfigurationTests { note(t("settings_locked")) }
        }.onAppear { editor.loadTiming(owner.requestPolicy); editor.loadLaunch(owner.policy) }
    }
    private var coordinateCard: some View {
        let face = InspectorCoordinateFace(t: t, system: runtime.coordinateSystem.displayName,
                                           status: coordinateStatus, editable: editor.coordinate != nil)
        return Group {
            if editor.coordinate != nil {
                Button { begin(.coordinate) } label: { face }.buttonStyle(.plain)
            } else {
                face.accessibilityElement(children: .combine)
            }
        }.accessibilityIdentifier("puntivia.configSystem")
            .accessibilityValue(runtime.coordinateSystem.displayName + " · " + coordinateStatus)
    }
    private var coordinateStatus: String {
        if let coordinate = editor.coordinate, coordinate != owner.policy?.preferredSystem() {
            return String(format: t("coordinate_draft"), coordinate.displayName)
        }
        if let saved = owner.policy?.preferredSystem(), saved != runtime.coordinateSystem {
            return String(format: t("coordinate_saved"), saved.displayName)
        }
        return t("coordinate_shared")
    }
    private func launchStatus(_ modified: Bool, pending: Bool) -> String? {
        modified ? t("parameter_modified") : pending ? t("launch_pending_short") : nil
    }
    private func parameterRow(_ title: String, id: String, value: String, status: String?, field: InspectorParameterSheet.Field) -> some View {
        Button { begin(field) } label: { UI.row(title, value: value, status: status, icon: "down") }
            .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + id).accessibilityValue(value)
    }
    private func begin(_ field: InspectorParameterSheet.Field) {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
        editing = field
    }
    @ViewBuilder private func parameterGroup(_ group: Int) -> some View {
        let options = InspectorConfigurationEditor.options.filter { category($0) == group && matches($0) }
        if !options.isEmpty {
            UI.section(t(["acquisition", "delivery", "extras", "advanced"][group - 1]))
            VStack(spacing: 0) { rows(options) }.toolPanel()
        }
    }
    @ViewBuilder private var differences: some View {
        let prior = InspectorConfigurationEditor.preview(active)
        let values = self.values
        let keys = changedKeys
        let other = timingChanges + launchChanges
        if changeCount > 0 {
            UI.section(t("current_changes"), aside: String(format: t("pending_count"), changeCount))
            VStack(spacing: 0) {
                comparisonHeading(t("comparison_draft"))
                ForEach(keys, id: \.self) { key in
                    difference(label(key), old: value(key, prior[key.rawValue]), new: key.metadata.domain == "private" ? t("private_value_changed") : value(key, values[key.rawValue]))
                    if key != keys.last || !other.isEmpty { UI.rule }
                }
                ForEach(Array(other.enumerated()), id: \.offset) { index, change in
                    difference(change.0, old: change.1, new: change.2)
                    if index != other.count - 1 { UI.rule }
                }
            }.toolPanel().accessibilityIdentifier("puntivia.pendingChanges")
        }
    }
    @ViewBuilder private var pendingLaunch: some View {
        if let policy = owner.policy {
            let coordinate = policy.preferredSystem()
            let overseas = policy.preferredOverseas?()
            if coordinate != runtime.coordinateSystem || overseas != nil && overseas != runtime.allowsOverseas {
                UI.section(t("launch_pending"))
                VStack(spacing: 0) {
                    comparisonHeading(t("next"))
                    if coordinate != runtime.coordinateSystem { difference(t("crs_label"), old: runtime.coordinateSystem.displayName, new: coordinate.displayName) }
                    if let overseas, overseas != runtime.allowsOverseas {
                        if coordinate != runtime.coordinateSystem { UI.rule }
                        difference(t("overseas"), old: t(runtime.allowsOverseas ? "on_label" : "off_label"), new: t(overseas ? "on_label" : "off_label"))
                    }
                }.toolPanel().accessibilityIdentifier("puntivia.pendingLaunch")
            }
        }
    }
    private func comparisonHeading(_ target: String) -> some View {
        VStack(spacing: 0) {
            difference(t("comparison_field"), old: t("comparison_current"), new: target, heading: true)
            UI.rule
        }
    }
    private func difference(_ title: String, old: String, new: String, heading: Bool = false) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title).foregroundColor(UI.color(heading ? .pvSub : .pvInk))
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(old).foregroundColor(UI.color(.pvSub))
                .frame(maxWidth: .infinity, alignment: .trailing)
            Text(new).foregroundColor(UI.color(heading ? .pvSub : .pvInk))
                .font(UI.font(heading ? 12 : 13, heading ? .regular : .semibold))
                .frame(maxWidth: .infinity, alignment: .trailing)
        }.font(UI.font(heading ? 12 : 13)).monospacedDigit()
            .fixedSize(horizontal: false, vertical: true).padding(.vertical, heading ? 8 : 12)
            .accessibilityElement(children: .combine)
    }
    private func rows(_ options: [Option]) -> some View {
        let values = self.values
        let changed = Set(changedKeys)
        return ForEach(options, id: \.self) { key in
            if key != options.first { UI.rule }
            let raw = values[key.rawValue]
            let status = changed.contains(key) ? t("parameter_modified") : nil
            let hint = query.isEmpty ? nil : sdk(key)
            if key != .indoor && (key.metadata.domain == "bool" || key == .pausesAutomatically) && (raw == "true" || raw == "false") {
                InspectorToggleRow(title: label(key), hint: hint, status: status, id: "option." + key.rawValue,
                    isOn: Binding(get: { editor.input(key) == "true" }, set: { value in
                        fieldOrigin.keepPosition { editor.edit(key, value ? "true" : "false") }
                    }))
                    .disabled(key == .backgroundUpdates && raw != "true" && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location"))
            } else {
                Button { begin(.option(key)) } label: { UI.row(label(key), value: rowValue(key, raw: raw), hint: hint, status: status, icon: "down") }
                    .buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia.option." + key.rawValue).accessibilityValue(rowValue(key, raw: raw))
            }
        }
    }
    private func rowValue(_ key: Option, raw: String?) -> String {
        if (key == .distanceFilter || key == .headingFilter) && raw == "-1" { return t("no_filter") }
        return value(key, raw)
    }
    private func category(_ key: Option) -> Int {
        switch key {
        case .desiredAccuracy, .activityType, .indoor: return 1
        case .distanceFilter, .headingFilter, .headingCalibration, .pausesAutomatically, .backgroundUpdates, .backgroundIndicator, .locationTimeout, .reGeocodeTimeout: return 2
        case .continuousAddress, .newReGeocode, .singleAddress, .singleNetwork: return 3
        default: return 4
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
                Text(run.providerVersion + " · " + run.coordinateSystem.displayName).font(UI.font(12))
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
                            .font(UI.numericSerif(21)).accessibilityLabel(t("accuracy") + " " + (point.accuracyMeters.map { "\($0) m" } ?? t("unknown")))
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

/// The change summary can grow or shrink above an active switch. Measure the
/// start of the editor once per edit, without tracking every scroll event.
@MainActor private final class FieldOrigin {
    weak var marker: UIView?

    func keepPosition(_ edit: () -> Void) {
        var parent = marker?.superview
        while let view = parent, !(view is UIScrollView) { parent = view.superview }
        guard let scroll = parent as? UIScrollView, let marker else { edit(); return }
        let before = marker.convert(.zero, to: scroll).y
        edit()
        DispatchQueue.main.async { [weak scroll, weak marker] in
            guard let scroll, let marker, marker.isDescendant(of: scroll), !scroll.isDragging else { return }
            scroll.layoutIfNeeded()
            let delta = marker.convert(.zero, to: scroll).y - before
            guard abs(delta) > 0.5 else { return }
            let minY = -scroll.adjustedContentInset.top
            let maxY = scroll.contentSize.height - scroll.bounds.height + scroll.adjustedContentInset.bottom
            scroll.contentOffset.y = max(minY, min(maxY, scroll.contentOffset.y + delta))
        }
    }
}

private struct FieldMarker: UIViewRepresentable {
    let origin: FieldOrigin
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        origin.marker = view
        return view
    }
    func updateUIView(_ uiView: UIView, context: Context) {}
}
