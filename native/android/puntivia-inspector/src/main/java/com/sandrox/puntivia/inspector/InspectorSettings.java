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
    private Option field;
    private String selectedChoice, fieldInput;
    private Boolean fieldWrite;
    String fieldLabel() { return label(field); }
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
        configuration.draft = null;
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
            case FIELD: edit(); break;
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
        if (v == null || v.equals("—")) return "—";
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
        return configuration.draft.preview(false, host.runtime.coordinateSystem);
    }
    private String profile(ProviderConfiguration run) {
        return s(!run.overrides.isEmpty() ? pv_profile_custom : run.usesVendorDefaults ? pv_vendor_profile : pv_profile_first);
    }
    private void settings() {
        configuration.load(host.runtime);
        String coordinateHint = s(host.preferredSystem() != host.runtime.coordinateSystem ? pv_restart_pending : pv_coordinate_shared);
        layout.row(layout.panel(), "configSystem", s(pv_crs_label), coordinateHint,
                R.drawable.pv_chevron, () -> tools.open(InspectorTools.Page.SYSTEMS)).value(host.runtime.coordinateSystem.identifier);
        Map<Option,String> values = preview();
        BaiduLocationSettings active = host.runtime.settings(false);
        Map<Option,String> prior = active.preview(false, host.runtime.coordinateSystem);
        List<Option> differences = new ArrayList<>();
        for (Option key : Option.values()) if (key != Option.ONCE &&
                (!Objects.equals(values.get(key), prior.get(key)) || !configuration.draft.hasSameOverride(key, active))) differences.add(key);
        boolean sourceChanged = configuration.draft.usesVendorDefaults != active.usesVendorDefaults;
        if (!differences.isEmpty() || sourceChanged) {
            layout.section(String.format(s(pv_pending_count), differences.size() + (sourceChanged ? 1 : 0)));
            LinearLayout changes = layout.panel(); changes.setTag("puntivia.pendingChanges");
            if (sourceChanged) difference(changes, s(pv_parameter_source),
                    s(active.usesVendorDefaults ? pv_vendor_profile : pv_initial_profile),
                    s(configuration.draft.usesVendorDefaults ? pv_vendor_profile : pv_initial_profile));
            for (Option key : differences) {
                boolean same = Objects.equals(prior.get(key), values.get(key));
                boolean privateChange = same && key.isPrivate() && intent(key, active).equals(intent(key, configuration.draft));
                difference(changes, label(key), same ? intent(key, active) : differenceValue(key, active, prior.get(key)),
                        privateChange ? s(pv_private_value_changed) : same ? intent(key, configuration.draft) : differenceValue(key, configuration.draft, values.get(key)));
            }
        }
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
        layout.surface.toolbarActions.menuTitle = s(pv_reset_parameters);
        layout.secondary(pv_vendor_profile, "vendorDefaults", () -> reset(true));
        layout.secondary(pv_initial_reset, "restoreInitial", () -> reset(false));
        boolean changed = !differences.isEmpty() || sourceChanged;
        TextView apply = layout.submit(pv_apply, "applyProfile", () -> {
            if (!host.allowsConfigurationTests()) return;
            applyProblem = null;
            host.stopMapWatch();
            tools.stopOwned();
            try {
                InspectorLocationConfiguration.apply(host.runtime, configuration.draft);
                configuration.error = null;
            } catch (LocationProblem error) { applyProblem = host.fmt.problem(error); }
            tools.open(InspectorTools.Page.SETTINGS);
        });
        apply.setEnabled(host.allowsConfigurationTests() && changed);
        if (!host.allowsConfigurationTests()) layout.note(s(pv_settings_locked));
    }
    private String intent(Option key, BaiduLocationSettings settings) {
        return s(settings.followsSdk(key) ? pv_follow_sdk : settings.overrides(key) ? pv_explicit_write :
                settings.usesVendorDefaults ? pv_sdk_default : pv_initial_profile);
    }
    private String differenceValue(Option key, BaiduLocationSettings settings, String value) {
        if ((value == null || value.equals("—")) && !settings.arguments(false).containsKey(key)) return s(pv_follow_sdk);
        return display(key, value);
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
    private void reset(boolean vendor) {
        configuration.draft = vendor ? BaiduLocationSettings.vendorDefaults() : BaiduLocationSettings.initial();
        tools.open(InspectorTools.Page.SETTINGS);
    }
    private void option(LinearLayout parent, Option key, Map<Option, String> values) {
        layout.row(parent, "option." + key.name(), label(key), "", R.drawable.pv_chevron,
                      () -> {
                          field = key;
                          fieldInput = null; fieldWrite = null;
                          selectedChoice = configuration.draft.arguments(false).get(key);
                          tools.open(InspectorTools.Page.FIELD);
                      })
                .value(configuration.draft.arguments(false).containsKey(key)
                                ? display(key, values.get(key))
                                : s(pv_follow_sdk) + " · " + display(key, key.vendorDefault));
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
        for (Option key : Option.values())
            if (key != Option.ONCE && (category == 0 || group(key) == category - 1)
                    && (key.chinese + key.english + key.sdkName() + key.name())
                            .toLowerCase(Locale.ROOT)
                            .contains(query))
                option(results, key, values);
        if (results.getChildCount() == 0) layout.row(results, "noResults", s(pv_empty_results), "", 0, null);
    }
    private void edit() {
        Option key = field;
        Map<Option,String> values = preview();
        boolean[] write = {fieldWrite != null ? fieldWrite : configuration.draft.arguments(false).containsKey(key)};
        LinearLayout[] editor = new LinearLayout[1];
        layout.toggle(layout.panel(), s(pv_custom_setting), s(pv_draft_only), "settingIntent", write[0], enabled -> {
            write[0] = enabled; fieldWrite = enabled;
            editor[0].setVisibility(enabled ? View.VISIBLE : View.GONE);
        });
        layout.gap(layout.page, 8);
        LinearLayout panel = layout.panel();
        editor[0] = panel;
        panel.setVisibility(write[0] ? View.VISIBLE : View.GONE);
        Runnable commit;
        if (key.domain.equals("bool")) {
            if (selectedChoice == null) selectedChoice = "true".equals(values.get(key)) ? "true" : "false";
            layout.toggle(panel, label(key), "", "settingChoice", "true".equals(selectedChoice),
                enabled -> selectedChoice = enabled ? "true" : "false");
            commit = () -> save(selectedChoice);
        } else if (key.domain.contains("|")) {
            String[] choices = key == Option.FIRST_FIX ? new String[]{"ACCURACY_IN_FIRST_LOC", "SPEED_IN_FIRST_LOC"} : key.choices();
            String[] names = new String[choices.length], ids = new String[choices.length];
            int selected = -1;
            for (int index = 0; index < choices.length; index++) {
                names[index] = display(key, choices[index]); ids[index] = "choice." + choices[index];
                if (choices[index].equals(selectedChoice)) selected = index;
            }
            new InspectorChoiceField(layout, panel, label(key), "settingChoice", names, ids, selected,
                    "", null, index -> selectedChoice = choices[index]);
            commit = () -> { if (selectedChoice != null && !selectedChoice.equals("—")) save(selectedChoice); };
        } else {
            panel.setBackground(null); panel.setClipToOutline(false);
            InspectorInputField field = new InspectorInputField(host.ui, label(key),
                    key.isPrivate() ? s(pv_input_private) : String.format(s(pv_input_enter), label(key)));
            EditText input = field.edit;
            input.setTag("puntivia.settingInput");
            boolean number = key.domain.contains(":");
            boolean seconds = key.domain.startsWith("ms:");
            if (number) {
                String[] range = key.domain.split(":");
                field.number(seconds, false, seconds ? s(pv_input_seconds) : range[0].equals("m") ? s(pv_input_metres) : "");
                input.setHint(s(seconds ? pv_input_number : pv_input_integer));
                field.helper(display(key, range[1]) + " – " + display(key, range[2]));
                field.validation(text -> {
                    try {
                        String raw = seconds ? Integer.toString(new java.math.BigDecimal(text).movePointRight(3).intValueExact()) : text;
                        configuration.draft.with(key, raw); return null;
                    } catch (IllegalArgumentException | ArithmeticException error) {
                        return String.format(s(pv_input_range), display(key, range[1]), display(key, range[2]));
                    }
                });
            } else {
                if (key.isPrivate()) field.secret();
                field.validation(text -> text.isEmpty() ? s(pv_input_required) : null);
            }
            if (!key.isPrivate() && configuration.draft.arguments(false).get(key) != null)
                input.setText(seconds ? new java.math.BigDecimal(values.get(key))
                                                .movePointLeft(3)
                                                .stripTrailingZeros()
                                                .toPlainString()
                                      : values.get(key));
            if (fieldInput != null) input.setText(fieldInput);
            input.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence value, int start, int count, int after) {}
                public void onTextChanged(CharSequence value, int start, int before, int count) { fieldInput = value.toString(); }
                public void afterTextChanged(Editable value) {}
            });
            panel.addView(field); input.selectAll();
            commit = () -> {
                if (!field.validate()) return;
                try {
                    String text = input.getText().toString().trim();
                    save(seconds ? Integer.toString(new java.math.BigDecimal(text).movePointRight(3).intValueExact()) : text);
                } catch (IllegalArgumentException | ArithmeticException error) { input.setError(s(pv_apply_error)); }
            };
        }
        layout.note(key.condition(chinese()));
        if (key == Option.MODE) layout.note(s(pv_accuracy_authorization_hint));
        layout.section(pv_profile_defaults);
        LinearLayout facts = layout.panel();
        fact(facts, pv_applies, s(pv_new_provider)); fact(facts, pv_sdk_default, display(key, key.vendorDefault));
        fact(facts, pv_initial_value, display(key, BaiduLocationSettings.initial().preview(false, host.runtime.coordinateSystem).get(key)));
        String argument = configuration.draft.arguments(false).get(key);
        fact(facts, pv_draft_write, argument == null ? s(pv_omit_write) : display(key, argument));
        String appliedArgument = host.runtime.settings(false).arguments(false).get(key);
        fact(facts, pv_applied_value, appliedArgument == null ? s(pv_omit_write) : display(key, appliedArgument));
        ProviderConfiguration latest = null;
        for (ProviderConfiguration run : host.runtime.configurations())
            if (!run.single)
                latest = run;
        fact(facts, pv_latest_readback, latest == null ? s(pv_unknown) : display(key, latest.values.get(key)));
        layout.note(key.sdkName());
        layout.note(latest == null ? s(pv_not_yet_read_back) : "#" + latest.attempt + " · " + preciseTime(latest.configuredAtMs));
        layout.submit(pv_save, "saveSetting", () -> {
            if (write[0]) {
                commit.run();
                return;
            }
            configuration.draft = configuration.draft.with(key, null);
            if (configuration.draft.arguments(false).containsKey(key))
                configuration.draft = configuration.draft.followingSdk(key);
            tools.back();
        });
        if (configuration.draft.overrides(key)) layout.button(layout.page, pv_inherit_setting, "inherit", R.drawable.pv_back, () -> save(null), false);
    }
    private void save(String value) {
        configuration.draft = configuration.draft.with(field, value);
        tools.back();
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
        layout.gap(summary, 8); summary.addView(layout.text(profile(run), 23, host.ui.ink, true));
        layout.gap(summary, 6); summary.addView(layout.text("BaiduMapSDK_Location_All 9.7.0 · " + run.coordinateSystem.identifier, 12, host.ui.sub, false));
        ProviderConfiguration prior = null;
        for (ProviderConfiguration priorRun : history)
            if (priorRun.attempt < run.attempt && priorRun.single == run.single)
                prior = priorRun;
        if (prior != null) {
            List<Option> changed = new ArrayList<>();
            for (Option key : Option.values()) if (!Objects.equals(prior.values.get(key), run.values.get(key)) || prior.overrides.contains(key) != run.overrides.contains(key)) changed.add(key);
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
            layout.row(details, "effective." + key.name(), label(key), run.arguments.containsKey(key) ? s(run.overrides.contains(key) ? pv_profile_explicit : pv_profile_first) + " · " + display(key, run.arguments.get(key)) : s(pv_sdk_default), 0, null)
                    .value(display(key, run.values.get(key)));
    }
    private void callbacks() {
        receipt();
        LocationRequestSnapshot item = selectedRequest();
        ProviderConfiguration run = item == null ? null : item.configuration;
        if (run != null) layout.page.addView(layout.text("#" + run.attempt + " · " + profile(run), 12, host.ui.sub, false));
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
