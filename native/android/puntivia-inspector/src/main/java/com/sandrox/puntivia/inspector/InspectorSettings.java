package com.sandrox.puntivia.inspector;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorSettings {
    private static final int[] GROUPS = {pv_acquisition, pv_delivery, pv_extras, pv_advanced};
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private boolean chinese() {
        return host.ui.context.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
    }
    private final InspectorLocationConfiguration configuration;
    private String applyProblem;
    private InspectorSheet editingSheet;
    private int category;
    private String search = "";
    private LinearLayout results;
    private InspectorToolLayout.Row counts, indoor, diagnostic;
    private ObservationCard rawCard, acceptedCard;
    private Long selectedId;
    private TextView receiptText;

    InspectorSettings(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        this.configuration = host.configuration;
    }
    private String s(int id) {
        return host.ui.s(id);
    }
    void enter(InspectorTools.Page destination) {
        configuration.load(host.runtime);
        selectRequest();
        tools.open(destination);
    }
    void clear() {
        configuration.clear();
        selectedId = null;
        applyProblem = null;
    }
    int profileTitle() { return pv_location_parameters; }
    void openParameters() { configuration.load(host.runtime); tools.open(InspectorTools.Page.SETTINGS); }
    void snapshot() {
        selectRequest();
        tools.open(InspectorTools.Page.SNAPSHOT);
    }
    void show() {
        counts = null;
        receiptText = null;
        switch (tools.page) {
            case SETTINGS: settings(); break;
            case CATALOG: catalog(); break;
            case SNAPSHOT: snapshots(); break;
            case CALLBACKS: callbacks(); break;
            default: break;
        }
    }
    private String label(Option key) {
        return chinese() ? key.chinese : key.english;
    }
    private String value(String v) {
        if (v == null) return "—";
        if (v.equals("true") || v.equals("false")) return s(v.equals("true") ? pv_on_label : pv_off_label);
        return v;
    }
    private String display(Option key, String v) {
        if (v == null || v.equals("—") || key == Option.PROXY_PORT && v.equals("-1")) return s(pv_not_set);
        if (key == Option.AUTO_SENSITIVITY) return s(v.equals("0.5") ? pv_sensitivity_high : v.equals("0.3") ? pv_sensitivity_medium : pv_sensitivity_low);
        switch (v) {
            case "SignIn":
                return chinese() ? "签到" : "Check-in";
            case "Sport":
                return chinese() ? "运动" : "Sport";
            case "Transport":
                return chinese() ? "交通出行" : "Transport";
            case "Hight_Accuracy":
                return chinese() ? "高精度" : "High accuracy";
            case "Battery_Saving":
                return chinese() ? "低功耗" : "Battery saving";
            case "Device_Sensors":
                return chinese() ? "仅设备传感器" : "Device sensors";
            case "Fuzzy_Locating":
                return chinese() ? "模糊定位" : "Approximate";
            case "SPEED_IN_FIRST_LOC":
                return chinese() ? "速度优先" : "Speed first";
            case "ACCURACY_IN_FIRST_LOC":
                return chinese() ? "准确性优先" : "Accuracy first";
        }
        if (key.domain.startsWith("ms:")) return new java.text.DecimalFormat("0.###").format(Long.parseLong(v) / 1000.0) + " s";
        if (key.domain.startsWith("m:")) return v + " m";
        return value(v);
    }
    private Map<Option,String> preview() {
        configuration.load(host.runtime);
        return InspectorLocationConfiguration.values(configuration.draft, host.runtime.coordinateSystem);
    }
    private void settings() {
        configuration.load(host.runtime);
        configuration.loadTiming(host.requestPolicy, host.runtime);
        String coordinateHint = s(pv_coordinate_shared);
        layout.row(layout.panel(), "configSystem", s(pv_systems), coordinateHint,
                R.drawable.pv_chevron, () -> tools.open(InspectorTools.Page.SYSTEMS)).value(host.runtime.coordinateSystem.identifier);
        Map<Option,String> values = preview();
        BaiduLocationSettings active = host.runtime.settings(false);
        Map<Option,String> prior = InspectorLocationConfiguration.values(active, host.runtime.coordinateSystem);
        List<Option> differences = new ArrayList<>();
        for (Option key : Option.values()) if (key != Option.ONCE && configuration.changed(key, active, host.runtime.coordinateSystem)) differences.add(key);
        List<String[]> timing = timingDifferences();
        if (!differences.isEmpty() || !timing.isEmpty()) {
            layout.section(String.format(s(pv_pending_count), differences.size() + timing.size()));
            LinearLayout changes = layout.panel(); changes.setTag("puntivia.pendingChanges");
            for (Option key : differences)
                difference(changes, label(key), display(key, prior.get(key)), configuration.invalid.contains(key) ? s(pv_invalid_input) : key.isPrivate() ? s(pv_private_value_changed) : display(key, values.get(key)));
            for (String[] change : timing) difference(changes, change[0], change[1], change[2]);
        }
        if (!configuration.invalid.isEmpty() || !configuration.timingValid()) layout.note(s(pv_draft_invalid)).setTextColor(host.ui.bad);
        String dependency = configuration.dependencyProblem(host.runtime.coordinateSystem);
        if (dependency != null) layout.note(s(dependency.equals("proxyPort") ? pv_proxy_port_required : pv_notification_interval_invalid)).setTextColor(host.ui.bad);
        if (applyProblem != null) layout.note(applyProblem).setTextColor(host.ui.bad);
        if (configuration.error != null) layout.note(configuration.error).setTextColor(host.ui.bad);
        layout.gap(layout.page, 19);
        LinearLayout heading = host.ui.row();
        layout.flexible(heading, layout.text(s(pv_common_settings), 12, host.ui.sub, true));
        heading.addView(layout.text(s(pv_catalog) + "  ›", 12, host.ui.sub, true));
        layout.tap(heading, "allParameters", () -> tools.open(InspectorTools.Page.CATALOG));
        layout.page.addView(heading);
        layout.gap(layout.page, 8);
        LinearLayout rows = layout.panel();
        for (Option key : new Option[]{Option.MODE, Option.FIRST_FIX, Option.SCAN_MS, Option.GNSS_NOTIFY, Option.WIFI_CACHE_MS})
            option(rows, key, values);
        layout.gap(layout.page, 16);
        layout.row(layout.panel(), "timing", s(pv_timing_recovery), "", R.drawable.pv_chevron,
                () -> tools.open(InspectorTools.Page.TIMING));
        layout.surface.toolbarActions.add(pv_restore_preferred, "restorePreferred", false, R.drawable.pv_back, () -> {
            configuration.restorePreferred(); tools.replace(InspectorTools.Page.SETTINGS);
        });
        boolean changed = !differences.isEmpty() || !timing.isEmpty();
        TextView apply = layout.submit(pv_apply, "applyProfile", () -> {
            if (!host.allowsConfigurationTests() || !configuration.invalid.isEmpty() || !configuration.timingValid() || dependency != null) return;
            applyProblem = null;
            host.stopMapWatch();
            tools.stopOwned();
            try {
                InspectorLocationConfiguration.apply(host.runtime, configuration.draft);
                configuration.applyTiming(host.requestPolicy, host.runtime);
                configuration.error = null;
            } catch (LocationProblem error) { applyProblem = host.fmt.problem(error); }
            tools.replace(InspectorTools.Page.SETTINGS);
        });
        apply.setEnabled(host.allowsConfigurationTests() && changed && configuration.invalid.isEmpty() && configuration.timingValid() && dependency == null);
        if (!host.allowsConfigurationTests()) layout.note(s(pv_settings_locked));
    }
    private List<String[]> timingDifferences() {
        List<String[]> changes = new ArrayList<>();
        Long first = null, age = null;
        try { first = InspectorLocationConfiguration.millis(configuration.deadline); } catch (IllegalArgumentException | ArithmeticException ignored) { /* Invalid drafts remain visible below. */ }
        try { if (configuration.checksStale) age = InspectorLocationConfiguration.millis(configuration.stale); } catch (IllegalArgumentException | ArithmeticException ignored) { /* Invalid drafts remain visible below. */ }
        if (!Objects.equals(first, host.requestPolicy.firstFixTimeoutMs)) changes.add(new String[]{s(pv_new_fix_deadline), InspectorLocationConfiguration.seconds(host.requestPolicy.firstFixTimeoutMs) + " s", configuration.deadline + " s"});
        if (!Objects.equals(age, host.requestPolicy.staleAfterMs) || configuration.checksStale && age == null)
            changes.add(new String[]{s(pv_stale_interval), host.requestPolicy.staleAfterMs == null ? s(pv_off_label) : InspectorLocationConfiguration.seconds(host.requestPolicy.staleAfterMs) + " s", configuration.checksStale ? configuration.stale + " s" : s(pv_off_label)});
        if (configuration.recovery != host.runtime.recoveryPolicy()) changes.add(new String[]{s(pv_recovery), s(host.runtime.recoveryPolicy() == PuntiviaLocation.RecoveryPolicy.PASSIVE ? pv_passive : pv_legacy_recovery), s(configuration.recovery == PuntiviaLocation.RecoveryPolicy.PASSIVE ? pv_passive : pv_legacy_recovery)});
        return changes;
    }
    private void difference(LinearLayout parent, String title, String oldValue, String newValue) {
        if (parent.getChildCount() > 0) layout.line(parent, 14);
        LinearLayout cell = host.ui.column(); layout.pad(cell, 14, 13);
        cell.addView(layout.text(title, 14, host.ui.ink, true));
        layout.gap(cell, 7);
        TextView values = layout.text("", 15, host.ui.accent, false);
        android.text.SpannableString text = new android.text.SpannableString(oldValue + "  →  " + newValue);
        int end = oldValue.length() + 5;
        text.setSpan(new android.text.style.ForegroundColorSpan(host.ui.muted), 0, end, 0);
        text.setSpan(new android.text.style.RelativeSizeSpan(13f / 15f), 0, end, 0);
        text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), end, text.length(), 0);
        values.setText(text); cell.addView(values); parent.addView(cell);
    }
    private static Option editorGroup(Option key) {
        switch (key) {
            case AUTO_MIN_MS: case AUTO_MAX_MS: case AUTO_DISTANCE_M: case AUTO_SENSITIVITY: return Option.AUTO_NOTIFY;
            case PROXY_PORT: case PROXY_USER: case PROXY_PASSWORD: return Option.PROXY_HOST;
            default: return key;
        }
    }
    private String editorTitle(Option key) { return key == Option.PROXY_HOST ? s(pv_network_proxy) : label(key); }
    private void refreshRows() {
        if (tools.page == InspectorTools.Page.CATALOG) renderResults();
        else if (tools.page == InspectorTools.Page.SETTINGS) tools.refresh();
    }
    private void option(LinearLayout parent, Option key, Map<Option, String> values) {
        if (key.domain.equals("bool") && key != Option.AUTO_NOTIFY && ("true".equals(values.get(key)) || "false".equals(values.get(key)))) {
            layout.toggle(parent, label(key), key.condition(chinese()), "option." + key.name(), "true".equals(values.get(key)), enabled -> {
                configuration.edit(key, enabled ? "true" : "false"); refreshRows();
            });
        } else {
            layout.row(parent, "option." + key.name(), editorTitle(key), "", R.drawable.pv_down, () -> edit(key))
                .value(display(key, values.get(key)));
        }
    }
    private static int group(Option key) {
        switch (key) {
            case PURPOSE: case MODE: case FIRST_FIX: case GNSS: case BEIDOU_MODE: case ONLY_BEIDOU: case PRIORITY: case INDOOR: return 0;
            case ONCE: case SCAN_MS: case GNSS_NOTIFY: case TIMEOUT_MS: case WIFI_CACHE_MS: case AUTO_NOTIFY: case AUTO_MIN_MS: case AUTO_DISTANCE_M: case AUTO_SENSITIVITY: case AUTO_MAX_MS: return 1;
            case ADDRESS: case DESCRIPTION: case POIS: case REGION: case REGULAR: case NEW_RGC: case DIRECTION: case ALTITUDE: return 2;
            default: return 3;
        }
    }
    private void catalog() {
        InspectorInputField field = new InspectorInputField(host.ui, s(pv_setting_search), s(pv_setting_search)).search();
        EditText input = field.edit; input.setText(search);
        input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
                return false;
            host.getSystemService(android.view.inputmethod.InputMethodManager.class)
                    .hideSoftInputFromWindow(view.getWindowToken(), 0);
            view.clearFocus();
            return true;
        });
        input.setTag("puntivia.settingsSearch");
        layout.gap(layout.surface.pinned, 12);
        layout.surface.pinned.addView(field);
        layout.gap(layout.surface.pinned, 8);
        List<String> titles = new ArrayList<>(); titles.add(s(pv_all_groups));
        for (int id : GROUPS) titles.add(s(id));
        String[] groupIDs = new String[titles.size()];
        for (int index = 0; index < groupIDs.length; index++) groupIDs[index] = "group." + index;
        new InspectorChoiceField(layout, layout.surface.pinned, s(pv_filter_group), "filterGroup",
                titles.toArray(new String[0]), groupIDs, category, "", null, position -> { category = position; renderResults(); });
        results = layout.panel();
        renderResults();
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { search = s.toString(); renderResults(); }
            public void afterTextChanged(Editable value) {}
        });
    }
    private void renderResults() {
        if (tools.page != InspectorTools.Page.CATALOG) return;
        results.removeAllViews();
        Map<Option,String> values = preview();
        String query = search.toLowerCase(Locale.ROOT).trim();
        Set<Option> visible = new LinkedHashSet<>();
        for (Option key : Option.values())
            if (key != Option.ONCE && (category == 0 || group(key) == category - 1)
                    && (key.chinese + key.english + key.sdkName() + key.name() + editorTitle(editorGroup(key)))
                            .toLowerCase(Locale.ROOT).contains(query)) visible.add(editorGroup(key));
        for (Option key : visible) option(results, key, values);
        if (results.getChildCount() == 0) layout.row(results, "noResults", s(pv_empty_results), "", 0, null);
    }
    private void edit(Option key) {
        editingSheet = new InspectorSheet(host.ui, editorTitle(key));
        InspectorSheet sheet = editingSheet;
        renderEditor(sheet.content, key);
        sheet.onDismiss(() -> {
            configuration.finishInputs(); editingSheet = null; refreshRows();
        });
        sheet.show();
    }
    private void editorNote(LinearLayout content, String text) {
        if (text.isEmpty()) return;
        TextView note = layout.text(text, 12, host.ui.sub, false);
        note.setPadding(0, host.ui.dp(8), 0, host.ui.dp(8)); content.addView(note);
    }
    private void renderEditor(LinearLayout content, Option key) {
        content.removeAllViews();
        if (key == Option.AUTO_NOTIFY) {
            boolean enabled = "true".equals(preview().get(key));
            layout.toggle(content, s(pv_enable_auto_notify), "", "settingChoice", enabled, checked -> {
                configuration.finishInputs(); configuration.edit(key, checked ? "true" : "false"); renderEditor(content, key);
            });
            if (enabled) for (Option child : new Option[]{Option.AUTO_MIN_MS, Option.AUTO_MAX_MS, Option.AUTO_DISTANCE_M, Option.AUTO_SENSITIVITY})
                field(content, child, true);
            else editorNote(content, s(pv_enable_notification_first));
        } else if (key == Option.PROXY_HOST) {
            for (Option child : new Option[]{Option.PROXY_HOST, Option.PROXY_PORT, Option.PROXY_USER, Option.PROXY_PASSWORD}) field(content, child, true);
            editorNote(content, s(pv_proxy_port_required));
        } else field(content, key, false);
    }
    private String fieldTitle(Option key, boolean grouped) {
        if (!grouped) return label(key);
        switch (key) {
            case AUTO_MIN_MS: return s(pv_minimum_interval);
            case AUTO_MAX_MS: return s(pv_maximum_interval);
            case AUTO_DISTANCE_M: return s(pv_minimum_distance);
            case AUTO_SENSITIVITY: return s(pv_notification_sensitivity);
            default: return label(key);
        }
    }
    private void field(LinearLayout content, Option key, boolean grouped) {
        Map<Option, String> values = preview();
        String title = fieldTitle(key, grouped);
        if (grouped) layout.gap(content, 12);
        if (key.domain.contains("|")) {
            if (grouped) content.addView(layout.text(title, 13, host.ui.sub, true));
            String[] choices = key == Option.FIRST_FIX ? new String[]{"ACCURACY_IN_FIRST_LOC", "SPEED_IN_FIRST_LOC"} : key.choices();
            String[] names = new String[choices.length], ids = new String[choices.length];
            int selected = -1;
            for (int index = 0; index < choices.length; index++) {
                names[index] = display(key, choices[index]); ids[index] = "choice." + choices[index];
                if (choices[index].equals(values.get(key))) selected = index;
            }
            content.addView(new InspectorChoiceOptions(layout, names, ids, null, selected,
                index -> configuration.edit(key, choices[index])));
            if (key == Option.PURPOSE) editorNote(content, s(pv_purpose_help));
        } else if (key.domain.equals("bool")) {
            // An unreadable SDK value must not be represented as an off switch.
            content.addView(new InspectorChoiceOptions(layout, new String[]{s(pv_on_label), s(pv_off_label)},
                new String[]{"choice.true", "choice.false"}, null, -1, index -> configuration.edit(key, index == 0 ? "true" : "false")));
        } else {
            InspectorInputField inputField = new InspectorInputField(host.ui, title, key.isPrivate() ? s(pv_input_private) : String.format(s(pv_input_enter), title));
            if (!grouped) inputField.withoutLabel();
            EditText input = inputField.edit; input.setTag("puntivia.settingInput" + (grouped ? "." + key.name() : ""));
            boolean number = key.domain.contains(":"), seconds = key.domain.startsWith("ms:");
            if (number) {
                String[] range = key.domain.split(":");
                inputField.number(seconds, false, seconds ? s(pv_input_seconds) : range[0].equals("m") ? s(pv_input_metres) : "");
                input.setHint(s(seconds ? pv_input_number : pv_input_integer));
                if (Long.parseLong(range[2]) <= 1_000_000) inputField.helper(display(key, range[1]) + " – " + display(key, range[2]));
            } else {
                if (key.isPrivate()) inputField.secret();
                inputField.helper(s(pv_optional_value));
            }
            inputField.validation(text -> {
                if (text.isEmpty() && (key.isPrivate() || key.domain.equals("text") || key == Option.PROXY_PORT)) return null;
                try {
                    String value = seconds ? Integer.toString(new java.math.BigDecimal(text).movePointRight(3).intValueExact()) : text;
                    configuration.draft.with(key, value); return null;
                } catch (IllegalArgumentException | ArithmeticException problem) { return s(pv_invalid_input); }
            });
            input.setText(configuration.input(key, host.runtime.coordinateSystem));
            input.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                public void onTextChanged(CharSequence value, int start, int before, int count) { configuration.typeInput(key, value.toString()); }
                public void afterTextChanged(Editable value) {}
            });
            content.addView(inputField);
            if (configuration.invalid.contains(key)) inputField.validate();
        }
        editorNote(content, key == Option.SCAN_MS ? s(pv_scan_interval_help) : key.condition(chinese()));
        if (key == Option.MODE) editorNote(content, s(pv_accuracy_authorization_hint));
        editorNote(content, s(pv_sdk_field) + ": " + key.sdkName());
    }
    void finishInput() {
        if (editingSheet != null) editingSheet.dialog.dismiss();
        else if (configuration.draft != null) configuration.finishInputs();
    }
    private void fact(LinearLayout box, int name, String value) {
        InspectorToolLayout.Row row = layout.row(box, "fact." + name, s(name), "", 0, null);
        row.name.setTextSize(12); row.name.setTextColor(host.ui.sub);
        row.value.setTextSize(14); row.value.setTextColor(host.ui.ink);
        row.view.setMinimumHeight(host.ui.dp(40)); layout.pad(row.view, 16, 11); row.value(value);
    }
    private void selectRequest() {
        if ((tools.page == InspectorTools.Page.CALLBACKS || tools.page == InspectorTools.Page.SNAPSHOT)
                && selectedId != null)
            return;
        List<LocationRequestSnapshot> all = host.runtime.requestHistory();
        selectedId = tools.page == InspectorTools.Page.REQUESTS && tools.lastTestId != null ? tools.lastTestId
                : all.isEmpty()                                                             ? null
                                : Long.valueOf(all.get(0).id);
    }
    private LocationRequestSnapshot selectedRequest() {
        if (selectedId != null)
            for (LocationRequestSnapshot item : host.runtime.requestHistory())
                if (item.id == selectedId)
                    return item;
        return null;
    }
    private String requestLabel(LocationRequestSnapshot item) {
        return "#" + item.id + " · " + s(item.origin == LocationRequestSnapshot.Origin.MAP ? pv_orig_map : pv_orig_caller)
                + " · " + s(item.single ? pv_profile_once : pv_profile_watch);
    }
    private void receipt() {
        LocationRequestSnapshot selected = selectedRequest();
        List<LocationRequestSnapshot> all = host.runtime.requestHistory();
        String[] names = new String[all.size()], ids = new String[all.size()];
        int current = -1;
        for (int i = 0; i < all.size(); i++) {
            names[i] = requestLabel(all.get(i)); ids[i] = "requestChoice." + all.get(i).id;
            if (selected != null && selected.id == all.get(i).id) current = i;
        }
        layout.choice(pv_select_request, "runPicker", names, ids, current, index -> {
            selectedId = all.get(index).id; tools.open(tools.page);
        });
        layout.gap(layout.page, 9);
        receiptText = layout.text("", 13, host.ui.sub, false);
        receiptText.setTag("puntivia.requestReceipt");
        layout.pad(receiptText, 13, 12);
        layout.panel().addView(receiptText);
        updateReceipt(selected);
    }
    private void updateReceipt(LocationRequestSnapshot item) {
        if (receiptText == null)
            return;
        if (item == null) {
            receiptText.setText(s(selectedId == null ? pv_no_request : pv_record_expired));
            return;
        }
        int state;
        switch (item.state) {
            case WAITING:
                state = pv_waiting_state;
                break;
            case ACTIVE:
                state = pv_active_state;
                break;
            case COMPLETED:
                state = pv_completed_state;
                break;
            case CANCELLED:
                state = pv_cancelled_state;
                break;
            default:
                state = pv_failed_state;
        }
        List<String> lines = new ArrayList<>();
        lines.add(requestLabel(item) + " · " + s(state));
        lines.add(s(pv_request_started) + "   " + preciseTime(item.startedAtMs));
        lines.add(s(pv_new_fix_deadline) + "   " + item.firstFixTimeoutMs + " ms");
        if (item.endedAtMs != null)
            lines.add(s(pv_request_ended) + "   " + preciseTime(item.endedAtMs));
        lines.add(s(pv_provider_attempt) + "   " + (item.attempt == 0 ? s(pv_unknown) : "#" + item.attempt));
        lines.add(s(pv_request_count) + "   " + item.callbackCount + " / " + item.deliveredCount);
        if (item.configuration != null) {
            lines.add(s(pv_process) + "   " + item.configuration.processId);
            lines.add(s(pv_config_time) + "   " + preciseTime(item.configuration.configuredAtMs));
        }
        if (item.errorCode != null)
            lines.add(item.errorStage + " · " + item.errorCode
                    + (item.nativeCode == null ? "" : " · " + item.nativeCode));
        receiptText.setText(android.text.TextUtils.join("\n", lines));
    }
    private void snapshots() {
        List<ProviderConfiguration> history = host.runtime.configurations();
        receipt();
        LocationRequestSnapshot item = selectedRequest();
        if (item == null || item.configuration == null)
            return;
        layout.row(layout.panel(), "receiptCallbacks", s(pv_related_callbacks), "", R.drawable.pv_chevron,
                () -> tools.open(InspectorTools.Page.CALLBACKS));
        ProviderConfiguration run = item.configuration;
        layout.gap(layout.page, 12);
        LinearLayout summary = layout.panel();
        summary.setBackground(host.ui.shape(host.ui.wash, 15, true)); layout.pad(summary, 15, 12);
        summary.addView(layout.text(s(run.single ? pv_profile_once : pv_profile_watch) + "   ·   #" + run.attempt, 12, host.ui.sub, false));
        layout.gap(summary, 8); summary.addView(layout.text(s(pv_effective_configuration), 23, host.ui.ink, true));
        layout.gap(summary, 6); summary.addView(layout.text("BaiduMapSDK_Location_All 9.7.0 · " + run.coordinateSystem.identifier, 12, host.ui.sub, false));
        ProviderConfiguration prior = null;
        for (ProviderConfiguration priorRun : history)
            if (priorRun.attempt < run.attempt && priorRun.single == run.single)
                prior = priorRun;
        if (prior != null) {
            List<Option> changed = new ArrayList<>();
            for (Option key : Option.values()) if (!Objects.equals(prior.values.get(key), run.values.get(key))) changed.add(key);
            if (!changed.isEmpty()) {
                layout.section(pv_profile_diff);
                LinearLayout rows = layout.panel();
                for (Option key : changed) layout.row(rows, "diff." + key.name(), label(key), "", 0, null)
                        .value(display(key, prior.values.get(key)) + " → " + display(key, run.values.get(key)));
            }
        }
        layout.section(pv_profile_value);
        LinearLayout details = layout.panel();
        for (Option key : Option.values())
            layout.row(details, "effective." + key.name(), label(key), run.arguments.containsKey(key) ? s(pv_submitted_value) + " · " + display(key, run.arguments.get(key)) : "", 0, null)
                    .value(display(key, run.values.get(key)));
    }
    private void callbacks() {
        receipt();
        LocationRequestSnapshot item = selectedRequest();
        ProviderConfiguration run = item == null ? null : item.configuration;
        if (run != null) layout.page.addView(layout.text("#" + run.attempt + " · " + s(pv_effective_configuration), 12, host.ui.sub, false));
        layout.gap(layout.page, 12);
        LinearLayout status = layout.panel();
        status.setBackground(host.ui.shape(host.ui.wash, 14, true));
        counts = layout.row(status, "callbackDetails", s(pv_sample_counts), "", 0, null);
        rawCard = new ObservationCard(pv_last_raw);
        acceptedCard = new ObservationCard(pv_last_adopted);
        layout.gap(layout.page, 12);
        LinearLayout links = layout.panel();
        layout.row(links, "snapshot", s(pv_snapshot), run == null ? "" : "#" + run.attempt, R.drawable.pv_chevron, this::snapshot);
        layout.row(links, "health", s(pv_health), "", R.drawable.pv_chevron, () -> tools.open(InspectorTools.Page.HEALTH));
        layout.section(pv_indoor_mode);
        indoor = layout.row(layout.panel(), "indoorState", s(pv_indoor_mode), "Android · Location_All 9.7.0", 0, null);
        layout.section(pv_sdk_diag);
        diagnostic = layout.row(layout.panel(), "sdkDiagnostic", s(pv_sdk_diag), "", 0, null);
        layout.section(pv_recovery);
        fact(layout.panel(), pv_recovery, s(host.runtime.recoveryPolicy() == PuntiviaLocation.RecoveryPolicy.PASSIVE ? pv_passive : pv_legacy_recovery));
        update();
    }
    private String preciseTime(long ms) {
        return new java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(new Date(ms));
    }
    private final class ObservationCard {
        final TextView context, source, estimate, sampled, received, outcome, extra;
        final LinearLayout group, lower;
        ObservationCard(int title) {
            layout.gap(layout.page, 10);
            group = layout.panel(); layout.pad(group, 14, 12);
            LinearLayout heading = host.ui.row(); layout.flexible(heading, layout.text(s(title), 14, host.ui.ink, true));
            context = layout.text("", 11, host.ui.sub, false); heading.addView(context); group.addView(heading);
            layout.gap(group, 9);
            LinearLayout result = host.ui.row(); source = layout.text("", 17, host.ui.ink, true);
            layout.flexible(result, source); estimate = layout.text("", 18, host.ui.ink, false); result.addView(estimate); group.addView(result);
            layout.gap(group, 8);
            sampled = timeRow(pv_sampled); received = timeRow(pv_received);
            layout.gap(group, 7); layout.line(group, 0); layout.gap(group, 6);
            lower = host.ui.column();
            outcome = layout.text("", 12, host.ui.sub, true); lower.addView(outcome);
            extra = layout.text("", 12, host.ui.muted, false); extra.setVisibility(View.GONE); lower.addView(extra);
            group.addView(lower);
            layout.tap(group, title == pv_last_raw ? "recentRaw" : "recentAccepted", () ->
                    extra.setVisibility(extra.getVisibility() == View.GONE ? View.VISIBLE : View.GONE));
        }
        private TextView timeRow(int label) {
            LinearLayout row = host.ui.row(); layout.flexible(row, layout.text(s(label), 11, host.ui.muted, false));
            TextView time = layout.text("", 12, host.ui.ink, false); row.addView(time); group.addView(row); return time;
        }
        void show(ProviderObservation sample) {
            String unknown = s(pv_unknown);
            context.setText(sample == null ? "—" : "#" + sample.attempt + " · C" + sample.sequence);
            source.setText(sample == null ? s(pv_recent_none) : host.fmt.source(sample.source));
            estimate.setText(sample == null || sample.accuracyMeters == null ? "—" : "≈ " + new java.text.DecimalFormat("0.#").format(sample.accuracyMeters) + " m");
            estimate.setContentDescription(s(pv_accuracy) + " " + estimate.getText());
            sampled.setText(sample == null || sample.sampledAtMs == null ? unknown : preciseTime(sample.sampledAtMs));
            received.setText(sample == null ? "—" : preciseTime(sample.receivedAtMs));
            if (sample == null) { outcome.setText(s(pv_profile_silent)); extra.setText(""); return; }
            String delay = sample.sdkDelaySeconds == null ? unknown : sample.sdkDelaySeconds + " s";
            outcome.setText(("fixAccepted".equals(sample.outcome) ? s(pv_profile_accepted) : host.fmt.eventName(sample.outcome)) + "  ·  " + s(pv_sdk_delay) + " " + delay + "   ⌄");
            outcome.setTextColor("fixAccepted".equals(sample.outcome) ? host.ui.sub : host.ui.accent);
            List<String> evidence = new ArrayList<>();
            for (String part : new String[]{sample.buildingName, sample.buildingId, sample.floor})
                if (part != null && !part.trim().isEmpty()) evidence.add(part);
            String permission = s(sample.permission == LocationAccess.Permission.PRECISE ? pv_precise :
                    sample.permission == LocationAccess.Permission.APPROXIMATE ? pv_approx : pv_denied);
            extra.setText((sample.coordinate == null ? "" : host.fmt.point(sample.coordinate) + "\n") + sample.outcome
                    + (sample.nativeCode == null ? "" : " · " + sample.nativeCode) + "\n" + s(pv_access) + " · "
                    + permission + "\n" + s(pv_building) + " · "
                    + (evidence.isEmpty() ? s(pv_building_unknown) : android.text.TextUtils.join(" · ", evidence))
                    + "\n" + s(pv_building_coverage) + " · "
                    + (sample.coveredBuildingId == null || sample.coveredBuildingId.isEmpty()
                                    ? unknown
                                    : sample.coveredBuildingId));
        }
    }
    void update() {
        if (receiptText == null)
            return;
        LocationRequestSnapshot item = selectedRequest();
        updateReceipt(item);
        if (counts == null || tools.page != InspectorTools.Page.CALLBACKS) return;
        PuntiviaLocation runtime = host.runtime;
        ProviderObservation latest = item == null ? null : item.lastCallback;
        counts.name.setText(s(latest == null                     ? pv_profile_silent
                        : "fixAccepted".equals(latest.outcome) ? pv_profile_new
                        : item.lastDelivered == null             ? pv_profile_no_fix
                                                                 : pv_profile_retained));
        counts.hint(s(pv_sample_counts) + "  " + (item == null ? 0 : item.callbackCount) + " / "
                + (item == null ? 0 : item.deliveredCount));
        rawCard.show(latest);
        acceptedCard.show(item == null ? null : item.lastDelivered);
        String state;
        switch (runtime.indoorState()) {
            case AWAITING_BUILDING:
                state = chinese() ? "等待建筑回包" : "Awaiting a covered building";
                break;
            case REQUESTED:
                state = chinese() ? "已请求" : "Requested";
                break;
            case DECLINED:
                state = chinese() ? "SDK 未接受" : "Declined by SDK";
                break;
            default: state = s(pv_off_label);
        }
        indoor.value(state);
        DiagnosticEvent event = runtime.lastSdkDiagnostic();
        diagnostic.value(event == null ? s(pv_none) : "#" + event.attempt + " · " + preciseTime(event.recordedAtMs));
        diagnostic.hint(event == null ? "" : event.nativeCode + " / " + event.diagnosticType + " · " + Objects.toString(event.diagnosticMessage, ""));
    }
}
