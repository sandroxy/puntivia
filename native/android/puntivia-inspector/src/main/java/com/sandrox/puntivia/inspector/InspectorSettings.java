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
    private final boolean zh;
    private boolean single, fromCatalog;
    private BaiduLocationSettings draft, singleDraft, watchDraft;
    private String applyProblem;
    private Option field;
    private String selectedChoice;
    String fieldLabel() { return label(field); }
    private int category;
    private String search = "";
    private LinearLayout results;
    private InspectorToolLayout.Row counts, indoor, diagnostic;
    private ObservationCard rawCard, acceptedCard;
    private InspectorTools.Page origin = InspectorTools.Page.HOME;
    private ProviderConfiguration snapshot;

    InspectorSettings(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        zh = host.getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
    }
    private String s(int id) { return host.getString(id); }
    void enter(InspectorTools.Page destination) {
        origin = tools.page;
        selectKind(single);
        snapshot = host.runtime.lastConfiguration();
        tools.open(destination);
    }
    void clear() { singleDraft = watchDraft = draft = null; snapshot = null; applyProblem = null; }
    private void selectKind(boolean once) {
        if (draft != null) { if (single) singleDraft = draft; else watchDraft = draft; }
        single = once;
        draft = once ? singleDraft : watchDraft;
        if (draft == null) draft = host.runtime.settings(once);
        applyProblem = null;
    }
    void back() {
        switch (tools.page) {
            case FIELD: tools.open(fromCatalog ? InspectorTools.Page.CATALOG : InspectorTools.Page.SETTINGS); break;
            case CATALOG: tools.open(InspectorTools.Page.SETTINGS); break;
            case SNAPSHOT: tools.open(snapshotParent); break;
            default: tools.open(origin);
        }
    }
    private InspectorTools.Page snapshotParent = InspectorTools.Page.HOME;
    void snapshot() {
        snapshotParent = tools.page;
        snapshot = host.runtime.lastConfiguration();
        tools.open(InspectorTools.Page.SNAPSHOT);
    }
    void show() {
        counts = null;
        switch (tools.page) {
            case SETTINGS: settings(); break;
            case CATALOG: catalog(); break;
            case FIELD: edit(); break;
            case SNAPSHOT: snapshots(); break;
            case CALLBACKS: callbacks(); break;
            default: break;
        }
    }
    private String label(Option key) { return zh ? key.chinese : key.english; }
    private String value(String v) {
        if (v == null) return "—";
        if (v.equals("true") || v.equals("false")) return s(v.equals("true") ? pv_on_label : pv_off_label);
        return v;
    }
    private String display(Option key, String v) {
        if (v == null || v.equals("—")) return "—";
        switch (v) {
            case "SignIn": return zh ? "签到" : "Check-in";
            case "Sport": return zh ? "运动" : "Sport";
            case "Transport": return zh ? "交通出行" : "Transport";
            case "Hight_Accuracy": return zh ? "高精度" : "High accuracy";
            case "Battery_Saving": return zh ? "低功耗" : "Battery saving";
            case "Device_Sensors": return zh ? "仅设备传感器" : "Device sensors";
            case "Fuzzy_Locating": return zh ? "模糊定位" : "Approximate";
            case "SPEED_IN_FIRST_LOC": return zh ? "速度优先" : "Speed first";
            case "ACCURACY_IN_FIRST_LOC": return zh ? "准确性优先" : "Accuracy first";
        }
        if (key.domain.startsWith("ms:")) return new java.text.DecimalFormat("0.###").format(Long.parseLong(v) / 1000.0) + " s";
        if (key.domain.startsWith("m:")) return v + " m";
        return value(v);
    }
    private Map<Option,String> preview() {
        if (draft == null) selectKind(single);
        return draft.preview(single, host.runtime.coordinateSystem);
    }
    private String profile(ProviderConfiguration run) {
        return s(!run.overrides.isEmpty() ? pv_profile_custom : run.usesVendorDefaults ? pv_vendor_profile : pv_profile_first);
    }
    private void lastRun(ProviderConfiguration run) {
        LinearLayout card = host.ui.column();
        layout.pad(card, 17, 15);
        card.setBackground(host.ui.shape(host.ui.dark ? 0xff293e30 : 0xff254435, 15, false));
        LinearLayout title = host.ui.row();
        layout.flexible(title, layout.text(s(pv_profile_recent), 12, 0xffe0e8d8, true));
        title.addView(layout.text(run == null ? "—" : "#" + run.attempt, 12, 0xffe0e8d8, true));
        card.addView(title);
        layout.gap(card, 10);
        card.addView(layout.text(run == null ? s(pv_no_request) : profile(run), 23, 0xfff0f1df, true));
        layout.gap(card, 13);
        View divider = new View(host); divider.setBackgroundColor(0x55869d87); card.addView(divider, layout.lp(-1, 1));
        layout.gap(card, 10);
        LinearLayout footer = host.ui.row();
        layout.flexible(footer, layout.text(s(pv_profile_view), 12, 0xffe0e8d8, true));
        footer.addView(host.ui.icon(R.drawable.pv_chevron, 0xffe0e8d8), host.ui.square(15));
        card.addView(footer);
        layout.tap(card, "snapshot", this::snapshot);
        layout.page.addView(card);
    }
    private void primary(int title, String id, Runnable action) {
        layout.gap(layout.page, 12);
        TextView button = layout.text(s(title), 14, 0xfff0f1df, true);
        button.setGravity(android.view.Gravity.CENTER);
        button.setMinHeight(host.ui.dp(48));
        button.setBackground(host.ui.shape(host.ui.dark ? 0xff344f3f : 0xff223b30, 13, false));
        layout.tap(button, id, action);
        layout.page.addView(button);
    }
    private void settings() {
        if (draft == null) draft = host.runtime.settings(single);
        layout.page.addView(layout.text("Android · BaiduMapSDK_Location_All 9.7.0", 12, host.ui.sub, false));
        layout.gap(layout.page, 16);
        lastRun(host.runtime.lastConfiguration());
        Map<Option,String> values = preview();
        BaiduLocationSettings active = host.runtime.settings(single);
        Map<Option,String> prior = active.preview(single, host.runtime.coordinateSystem);
        List<String> differences = new ArrayList<>();
        for (Option key : Option.values()) if (!Objects.equals(values.get(key), prior.get(key)) || !draft.hasSameOverride(key, active))
            differences.add(label(key) + " · " + display(key, prior.get(key)) + " → " + display(key, values.get(key)));
        if (!differences.isEmpty() || draft.usesVendorDefaults != active.usesVendorDefaults) {
            layout.section(pv_pending_settings);
            layout.note(differences.isEmpty() ? s(draft.usesVendorDefaults ? pv_vendor_profile : pv_initial_profile) :
                android.text.TextUtils.join("\n", differences));
        }
        if (applyProblem != null) layout.note(applyProblem);
        layout.section(pv_test_kind);
        TextView[] tabs = layout.segments(new String[]{s(pv_profile_once), s(pv_profile_watch)}, new String[]{"configOnce", "configWatch"}, i -> {
            selectKind(i == 0); tools.open(InspectorTools.Page.SETTINGS);
        });
        layout.selected(tabs, single ? 0 : 1);
        layout.gap(layout.page, 19);
        LinearLayout heading = host.ui.row();
        layout.flexible(heading, layout.text(s(pv_common_settings), 12, host.ui.sub, true));
        heading.addView(layout.text(s(pv_catalog) + "  ›", 12, host.ui.sub, true));
        layout.tap(heading, "allParameters", () -> tools.open(InspectorTools.Page.CATALOG));
        layout.page.addView(heading);
        layout.gap(layout.page, 8);
        LinearLayout rows = layout.panel();
        for (Option key : new Option[]{Option.MODE, Option.FIRST_FIX, Option.SCAN_MS, Option.GNSS_NOTIFY, Option.WIFI_CACHE_MS})
            option(rows, key, values, false);
        layout.section(pv_profile_base);
        LinearLayout base = layout.panel();
        layout.row(base, "vendorDefaults", s(pv_vendor_profile), "", R.drawable.pv_chevron, () -> reset(true));
        layout.row(base, "restoreInitial", s(pv_initial_reset), "", R.drawable.pv_chevron, () -> reset(false));
        layout.note(s(draft.usesVendorDefaults ? pv_vendor_profile : pv_initial_profile) + " · " + s(pv_pending_profile));
        if (host.allowsConfigurationTests())
            layout.button(layout.page, pv_start_profile, "applyProfile", R.drawable.pv_pulse, () -> {
                if (!host.ready()) { host.accessAction(); return; }
                tools.stopOwned();
                if (host.runtime.hasActiveRequests()) {
                    applyProblem = zh ? "其他订阅仍在使用当前会话。草稿已保留。" : "Another subscriber is using this session. Your draft is retained.";
                    tools.open(InspectorTools.Page.SETTINGS); return;
                }
                host.runtime.setSettings(single, draft);
                tools.open(InspectorTools.Page.REQUESTS);
                tools.run(single);
            }, false);
        else layout.note(s(pv_settings_locked));
        layout.section(pv_coords_option);
        layout.row(layout.panel(), "configSystem", host.runtime.coordinateSystem.identifier, s(pv_coord_process),
                R.drawable.pv_chevron, () -> tools.open(InspectorTools.Page.SYSTEMS));
    }
    private void reset(boolean vendor) {
        draft = vendor ? BaiduLocationSettings.vendorDefaults() : BaiduLocationSettings.initial();
        tools.open(InspectorTools.Page.SETTINGS);
    }
    private void option(LinearLayout parent, Option key, Map<Option,String> values, boolean catalog) {
        layout.row(parent, "option." + key.name(), label(key), "", R.drawable.pv_chevron, () -> {
            field = key; fromCatalog = catalog; selectedChoice = values.get(key); tools.open(InspectorTools.Page.FIELD);
        }).value(display(key, values.get(key)));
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
        EditText input = new EditText(host);
        input.setSingleLine(true); input.setHint(pv_setting_search); input.setText(search);
        input.setTag("puntivia.settingsSearch"); layout.page.addView(input);
        Spinner filter = new Spinner(host);
        List<String> titles = new ArrayList<>(); titles.add(s(pv_all_groups));
        for (int id : GROUPS) titles.add(s(id));
        filter.setAdapter(new ArrayAdapter<>(host, android.R.layout.simple_spinner_dropdown_item, titles));
        filter.setSelection(category); filter.setContentDescription(s(pv_filter_group)); layout.page.addView(filter);
        results = layout.panel();
        renderResults();
        filter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View view, int position, long id) { category = position; renderResults(); }
            public void onNothingSelected(AdapterView<?> p) {}
        });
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
            if ((category == 0 || group(key) == category - 1) &&
                    (key.chinese + key.english + key.sdkName() + key.name()).toLowerCase(Locale.ROOT).contains(query)) option(results, key, values, true);
        if (results.getChildCount() == 0) layout.row(results, "noResults", s(pv_empty_results), "", 0, null);
    }
    private void edit() {
        Option key = field;
        Map<Option,String> values = preview();
        layout.page.addView(layout.text(key.sdkName(), 12, host.ui.sub, false));
        layout.gap(layout.page, 16);
        LinearLayout panel = layout.panel();
        Runnable commit;
        if (key.domain.equals("bool") || key.domain.contains("|")) {
            RadioGroup group = new RadioGroup(host);
            group.setOrientation(LinearLayout.VERTICAL);
            panel.addView(group);
            String[] choices = key == Option.FIRST_FIX ? new String[]{"ACCURACY_IN_FIRST_LOC", "SPEED_IN_FIRST_LOC"} : key.choices();
            for (String choice : choices) {
                if (group.getChildCount() > 0) layout.line(group);
                RadioButton radio = new RadioButton(host);
                radio.setId(View.generateViewId());
                radio.setTag("puntivia.choice." + choice);
                radio.setText(display(key, choice));
                radio.setTextSize(14); radio.setTextColor(host.ui.ink);
                radio.setButtonTintList(new android.content.res.ColorStateList(
                        new int[][]{{android.R.attr.state_checked}, {}}, new int[]{host.ui.accent, host.ui.muted}));
                radio.setMinimumHeight(host.ui.dp(48));
                LinearLayout.LayoutParams bounds = layout.lp(-1, -2); bounds.setMargins(host.ui.dp(13), 0, host.ui.dp(13), 0);
                group.addView(radio, bounds);
                radio.setChecked(choice.equals(selectedChoice));
                radio.setOnClickListener(v -> selectedChoice = choice);
            }
            commit = () -> { if (selectedChoice != null && !selectedChoice.equals("—")) save(selectedChoice); };
        } else {
            EditText input = new EditText(host);
            input.setTag("puntivia.settingInput"); input.setSingleLine(true);
            boolean number = key.domain.contains(":");
            boolean seconds = key.domain.startsWith("ms:");
            input.setInputType(number ? InputType.TYPE_CLASS_NUMBER | (seconds ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0) :
                    InputType.TYPE_CLASS_TEXT | (key.isPrivate() ? InputType.TYPE_TEXT_VARIATION_PASSWORD : 0));
            if (number) input.setHint(seconds ? "s" : key.domain.split(":")[0]);
            if (!key.isPrivate() && !"—".equals(values.get(key))) input.setText(seconds ? new java.math.BigDecimal(values.get(key)).movePointLeft(3).stripTrailingZeros().toPlainString() : values.get(key));
            panel.addView(input); input.selectAll();
            if (number) {
                String[] range = key.domain.split(":");
                TextView bounds = layout.text(display(key, range[1]) + " – " + display(key, range[2]), 12, host.ui.sub, false);
                layout.pad(bounds, 13, 3); panel.addView(bounds);
            }
            commit = () -> {
                try {
                    String text = input.getText().toString().trim();
                    save(seconds ? Integer.toString(new java.math.BigDecimal(text).movePointRight(3).intValueExact()) : text);
                } catch (IllegalArgumentException | ArithmeticException error) { input.setError(s(pv_apply_error)); }
            };
        }
        layout.note(key.condition(zh));
        layout.section(pv_profile_defaults);
        LinearLayout facts = layout.panel();
        fact(facts, pv_applies, s(pv_new_provider)); fact(facts, pv_sdk_default, display(key, key.vendorDefault));
        fact(facts, pv_initial_value, display(key, BaiduLocationSettings.initial().preview(single, host.runtime.coordinateSystem).get(key)));
        primary(pv_save_setting, "saveSetting", commit);
        layout.button(layout.page, pv_sdk_default, "followSdk", R.drawable.pv_back, () -> { draft = draft.followingSdk(key); back(); }, false);
        if (draft.overrides(key)) layout.button(layout.page, pv_inherit_setting, "inherit", R.drawable.pv_back, () -> save(null), false);
    }
    private void save(String value) { draft = draft.with(field, value); back(); }
    private void fact(LinearLayout box, int name, String value) {
        layout.row(box, "fact." + name, s(name), "", 0, null).value(value);
    }
    private void snapshots() {
        List<ProviderConfiguration> history = host.runtime.configurations();
        if (history.isEmpty() || snapshot == null) { layout.note(s(pv_no_request)); return; }
        ProviderConfiguration run = snapshot;
        LinearLayout selector = host.ui.row();
        layout.flexible(selector, layout.text(s(pv_session_history), 12, host.ui.sub, true));
        TextView selected = layout.text("#" + run.attempt + " · " + profile(run) + "  ⌄", 13, host.ui.ink, true);
        layout.pad(selected, 10, 11); selected.setBackground(host.ui.shape(host.ui.surface, 9, true));
        layout.tap(selected, "runPicker", () -> {
            PopupMenu menu = new PopupMenu(host, selected);
            for (int i = history.size() - 1; i >= 0; i--) {
                ProviderConfiguration item = history.get(i);
                menu.getMenu().add("#" + item.attempt + " · " + profile(item)).setOnMenuItemClickListener(m -> {
                    snapshot = item; tools.open(InspectorTools.Page.SNAPSHOT); return true;
                });
            }
            menu.show();
        });
        selector.addView(selected); layout.page.addView(selector);
        layout.gap(layout.page, 12);
        LinearLayout summary = layout.panel();
        summary.setBackground(host.ui.shape(host.ui.wash, 15, true)); layout.pad(summary, 15, 12);
        summary.addView(layout.text(s(run.single ? pv_profile_once : pv_profile_watch) + "   ·   #" + run.attempt, 12, host.ui.sub, false));
        layout.gap(summary, 8); summary.addView(layout.text(profile(run), 23, host.ui.ink, true));
        layout.gap(summary, 6); summary.addView(layout.text("BaiduMapSDK_Location_All 9.7.0 · " + run.coordinateSystem.identifier, 12, host.ui.sub, false));
        ProviderConfiguration prior = null;
        for (ProviderConfiguration item : history) if (item.attempt < run.attempt && item.single == run.single) prior = item;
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
        ProviderConfiguration run = host.runtime.lastConfiguration();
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
        if (host.standaloneMap()) {
            TextView[] buttons = layout.segments(new String[]{s(pv_passive), s(pv_legacy_recovery)}, new String[]{"passive","legacyRecovery"}, i -> {
                host.runtime.setRecoveryPolicy(i == 0 ? PuntiviaLocation.RecoveryPolicy.PASSIVE : PuntiviaLocation.RecoveryPolicy.REQUEST_AND_RESTART);
                tools.open(InspectorTools.Page.CALLBACKS);
            });
            layout.selected(buttons, host.runtime.recoveryPolicy() == PuntiviaLocation.RecoveryPolicy.PASSIVE ? 0 : 1);
        } else layout.note(s(host.runtime.recoveryPolicy() == PuntiviaLocation.RecoveryPolicy.PASSIVE ? pv_passive : pv_legacy_recovery));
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
            layout.gap(group, 7); layout.line(group); layout.gap(group, 6);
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
            extra.setText(sample.outcome + (sample.nativeCode == null ? "" : " · " + sample.nativeCode) + "\n" +
                    s(pv_access) + " · " + permission + "\n" + s(pv_building) + " · " +
                    (evidence.isEmpty() ? s(pv_building_unknown) : android.text.TextUtils.join(" · ", evidence)) + "\n" +
                    s(pv_building_coverage) + " · " + (sample.coveredBuildingId == null || sample.coveredBuildingId.isEmpty() ? unknown : sample.coveredBuildingId));
        }
    }
    void update() {
        if (counts == null || tools.page != InspectorTools.Page.CALLBACKS) return;
        PuntiviaLocation runtime = host.runtime;
        ProviderObservation latest = runtime.lastCallback();
        counts.name.setText(s(latest == null ? pv_profile_silent : "fixAccepted".equals(latest.outcome) ? pv_profile_new : runtime.lastAccepted() == null ? pv_profile_no_fix : pv_profile_retained));
        counts.hint(s(pv_sample_counts) + "  " + runtime.callbacksInAttempt() + " / " + runtime.fixesInAttempt());
        rawCard.show(runtime.lastCallback());
        acceptedCard.show(runtime.lastAccepted());
        String state;
        switch (runtime.indoorState()) {
            case AWAITING_BUILDING: state = zh ? "等待建筑回包" : "Awaiting a covered building"; break;
            case REQUESTED: state = zh ? "已请求" : "Requested"; break;
            case DECLINED: state = zh ? "SDK 未接受" : "Declined by SDK"; break;
            default: state = s(pv_off_label);
        }
        indoor.value(state);
        DiagnosticEvent event = runtime.lastSdkDiagnostic();
        diagnostic.value(event == null ? s(pv_none) : "#" + event.attempt + " · " + preciseTime(event.recordedAtMs));
        diagnostic.hint(event == null ? "" : event.nativeCode + " / " + event.diagnosticType + " · " + Objects.toString(event.diagnosticMessage, ""));
    }
}
