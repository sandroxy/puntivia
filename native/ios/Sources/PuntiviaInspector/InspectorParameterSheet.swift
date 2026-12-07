import SwiftUI
import PuntiviaLocation

/// Confirmed sheet values join the page draft; every dismissal leaves that draft untouched.
@MainActor struct InspectorParameterSheet: View {
    typealias Option = BaiduLocationSettings.Option
    typealias UI = InspectorToolComponents
    enum Field: Hashable, Identifiable {
        case option(Option), coordinate, deadline, stale
        var id: String {
            switch self {
            case .option(let key): return key.rawValue
            case .coordinate: return "coordinate"
            case .deadline: return "deadline"
            case .stale: return "stale"
            }
        }
    }
    unowned let screen: InspectorToolsScreen
    let parent: InspectorConfigurationEditor
    let field: Field
    let close: () -> Void
    @StateObject private var editor: InspectorConfigurationEditor
    @State private var submitted = false
    private var owner: PuntiviaInspectorController { screen.owner }
    private var runtime: PuntiviaLocation { owner.runtime }
    private var t: InspectorText { screen.t }
    private var copy: InspectorParameterText { .init(t: t) }
    private func label(_ key: Option) -> String { copy.label(key) }
    private func value(_ key: Option, _ raw: String?) -> String { copy.value(key, raw) }
    init(screen: InspectorToolsScreen, parent: InspectorConfigurationEditor, field: Field, close: @escaping () -> Void) {
        self.screen = screen; self.parent = parent; self.field = field; self.close = close
        _editor = StateObject(wrappedValue: parent.workingCopy())
    }
    private var title: String {
        switch field {
        case .option(let key): return label(key)
        case .coordinate: return t("crs_label")
        case .deadline: return t("new_fix_deadline")
        case .stale: return t("stale_interval")
        }
    }
    var body: some View {
        InspectorSheet(t: t, title: title, close: close, confirm: confirm) {
            switch field {
            case .option(let key): edit(key)
            case .coordinate:
                InspectorChoiceOptions(names: [CoordinateSystem.gcj02.displayName, CoordinateSystem.bd09ll.displayName], ids: ["system", "systemBD"],
                    index: editor.coordinate == .gcj02 ? 0 : 1) { editor.coordinate = $0 == 0 ? .gcj02 : .bd09ll }
                note(t("coordinate_apply_hint"))
            case .deadline:
                seconds($editor.deadline, title: title, id: "firstDeadline")
                note(t("first_wait_help"))
            case .stale:
                InspectorToggleRow(title: title, id: "staleMode", isOn: $editor.checksStale)
                if editor.checksStale { seconds($editor.stale, title: t("stale_duration"), id: "staleSeconds") }
                note(t("stale_help"))
            }
        }
    }
    private func confirm() {
        submitted = true
        guard editor.confirmInputs(), editor.timingValid else { return }
        parent.accept(editor)
        close()
    }
    private func seconds(_ text: Binding<String>, title: String, id: String) -> some View {
        InspectorInputField(t: t, title: title, placeholder: t("input_seconds_value"), id: id, text: text,
            kind: .number, unit: t("input_seconds"),
            error: submitted && InspectorConfigurationEditor.millis(text.wrappedValue) == nil ? t("input_seconds_value") : nil,
            validation: { InspectorConfigurationEditor.millis($0) == nil ? t("input_seconds_value") : nil })
    }
    private func note(_ text: String) -> some View {
        Text(text).font(UI.font(12)).foregroundColor(UI.color(.pvMuted)).padding(.vertical, 8)
    }
    private func available(_ key: Option) -> Bool {
        !((key == .indoor && runtime.indoorAvailability != "available") ||
          (key == .backgroundUpdates && !(Bundle.main.object(forInfoDictionaryKey: "UIBackgroundModes") as? [String] ?? []).contains("location")))
    }
    private func button(_ title: String, id: String, command: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) { UI.command(title) }.buttonStyle(InspectorRowStyle()).accessibilityIdentifier("puntivia." + id)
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
    private func edit(_ key: Option) -> some View {
        let meta = key.metadata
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
                    error: submitted || editor.invalid.contains(key) ? fieldProblem(raw, key: key) : nil,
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
}
