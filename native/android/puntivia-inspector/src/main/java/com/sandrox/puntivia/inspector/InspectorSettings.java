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
    private InspectorParameterEditor parameterEditor;
    private TextView apply;
    private LinearLayout comparisonArea;
    private String search = "";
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
            case SNAPSHOT: snapshots(); break;
            case CALLBACKS: callbacks(); break;
            default: break;
        }
    }
    private String label(Option key) { return new InspectorParameterText(host).label(key); }
    private String display(Option key, String raw) { return new InspectorParameterText(host).display(key, raw); }
    private String value(String raw) { return raw == null ? "—" : raw.equals("true") || raw.equals("false") ? s(raw.equals("true") ? pv_on_label : pv_off_label) : raw; }
    private String editorTitle(Option key) { return new InspectorParameterText(host).editorTitle(key); }
    private Map<Option, String> preview() { return InspectorLocationConfiguration.values(configuration.draft, host.runtime.coordinateSystem); }
    private void settings() {
        configuration.load(host.runtime); configuration.loadTiming(host.requestPolicy, host.runtime); configuration.loadLaunch(host);
        InspectorInputField field = new InspectorInputField(host.ui, s(pv_setting_search), s(pv_setting_search)).search();
        field.edit.setTag("puntivia.settingsSearch"); field.edit.setText(search);
        layout.page.addView(field);
        field.edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { search = s.toString(); renderParameters(); }
            public void afterTextChanged(Editable value) {}
        });
        layout.surface.toolbarActions.add(pv_restore_preferred, "restorePreferred", false, this::restorePreferred);
        apply = layout.submit(pv_apply, "applyProfile", this::apply);
        String maximumCount = String.valueOf(Option.values().length + 4).replaceAll("[0-9]", "8");
        apply.setMinWidth((int) Math.ceil(apply.getPaint().measureText(s(pv_apply) + " (" + maximumCount + ")"))
                + apply.getPaddingLeft() + apply.getPaddingRight());
        renderParameters();
    }
    private boolean matches(String text) { return text.toLowerCase(Locale.ROOT).contains(search.toLowerCase(Locale.ROOT).trim()); }
    private void restorePreferred() {
        InspectorLocationConfiguration before = configuration.workingCopy();
        InspectorToolSurface.ReadingPosition position = layout.surface.position();
        configuration.restorePreferred(host);
        boolean changed = !before.changedOptions(configuration.draft, host.runtime.coordinateSystem).isEmpty()
            || InspectorLocationConfiguration.millis(before.deadline) != InspectorLocationConfiguration.millis(configuration.deadline)
            || before.checksStale != configuration.checksStale
            || configuration.checksStale && InspectorLocationConfiguration.millis(before.stale) != InspectorLocationConfiguration.millis(configuration.stale)
            || before.recovery != configuration.recovery || before.coordinate != configuration.coordinate
            || !Objects.equals(before.overseas, configuration.overseas);
        boolean pending = !changedKeys().isEmpty() || !timingDifferences().isEmpty() || !launchDifferences().isEmpty();
        renderParameters(); layout.surface.scroll.post(() -> layout.surface.restore(position));
        int text = pending ? (changed ? pv_preferences_restored_pending : pv_preferences_unchanged_pending)
            : (changed ? pv_preferences_restored : pv_preferences_unchanged);
        host.notification.show(layout.surface.navigation, changed ? InspectorNotification.Kind.SUCCESS : InspectorNotification.Kind.INFO, s(text));
    }
    private List<Option> changedKeys() {
        return new ArrayList<>(configuration.changedOptions(host.runtime.settings(false), host.runtime.coordinateSystem));
    }
    private List<String[]> launchDifferences() {
        List<String[]> changes = new ArrayList<>();
        if (configuration.coordinate != null && configuration.coordinate != host.preferredSystem())
            changes.add(new String[]{s(pv_crs_label), InspectorCoordinateText.systemName(host.preferredSystem()), InspectorCoordinateText.systemName(configuration.coordinate)});
        if (configuration.overseas != null && !configuration.overseas.equals(host.preferredOverseas()))
            changes.add(new String[]{s(pv_overseas), value(String.valueOf(host.preferredOverseas())), value(configuration.overseas.toString())});
        return changes;
    }
    private void renderParameters() {
        if (tools.page != InspectorTools.Page.SETTINGS) return;
        while (layout.page.getChildCount() > 1) layout.page.removeViewAt(1);
        Map<Option, String> values = preview();
        List<Option> differences = changedKeys();
        Set<Option> changed = new HashSet<>(differences);
        List<String[]> timing = timingDifferences(), launch = launchDifferences();
        boolean shown = false;
        boolean showSystems = matches(s(pv_crs_label) + s(pv_overseas) + "coorType setCoorType allowsOverseas");
        if (showSystems) {
            shown = true; layout.section(pv_systems);
            String status = configuration.coordinate != null && configuration.coordinate != host.preferredSystem()
                ? String.format(s(pv_coordinate_draft), InspectorCoordinateText.systemName(configuration.coordinate))
                : host.preferredSystem() != host.runtime.coordinateSystem
                ? String.format(s(pv_coordinate_saved), InspectorCoordinateText.systemName(host.preferredSystem())) : s(pv_coordinate_shared);
            layout.systemPanel(InspectorCoordinateText.systemName(host.runtime.coordinateSystem), status,
                configuration.coordinate == null ? null : () -> edit(null, InspectorParameterEditor.Field.COORDINATE));
        }
        if (showSystems && configuration.overseas != null) {
            layout.gap(layout.page, 10);
            layout.toggleStatus(layout.toggle(layout.panel(), s(pv_overseas), "",
                "nextOverseas", configuration.overseas, enabled -> {
                    configuration.overseas = enabled;
                    toggleChanged("nextOverseas", launchStatus(!configuration.overseas.equals(host.preferredOverseas()),
                            !Objects.equals(host.preferredOverseas(), host.runtime.allowsOverseas)));
                }),
                launchStatus(!configuration.overseas.equals(host.preferredOverseas()), !Objects.equals(host.preferredOverseas(), host.runtime.allowsOverseas)));
        }
        comparisonArea = layout.u.column();
        boolean filtered = !search.trim().isEmpty();
        if (!filtered) layout.page.addView(comparisonArea);
        renderComparison(values, differences, timing, launch);
        pendingLaunch();
        Set<Option> visible = new LinkedHashSet<>();
        Map<Option, String> matchedFields = new EnumMap<>(Option.class);
        for (Option key : Option.values()) {
            if (key != Option.ONCE && matches(key.chinese + key.english + key.sdkName() + key.name() + editorTitle(editorGroup(key)))) {
                Option parent = editorGroup(key); visible.add(parent);
                if (!search.trim().isEmpty()) matchedFields.merge(parent, key.sdkName(), (a, b) -> a + " / " + b);
            }
        }
        for (int index = 0; index < GROUPS.length; index++) {
            if (index == 3) shown |= timingRows(timing);
            LinearLayout panel = null;
            for (Option key : visible) if (group(key) == index) {
                if (panel == null) { layout.section(GROUPS[index]); panel = layout.panel(); shown = true; }
                boolean modified = changed.contains(key);
                for (Option child : changed) if (editorGroup(child) == key) modified = true;
                String hint = matchedFields.getOrDefault(key, "");
                option(panel, key, values, hint, modified ? s(pv_parameter_modified) : "");
            }
        }
        if (filtered) layout.page.addView(comparisonArea);
        if (!shown) layout.note(s(pv_empty_results));
        if (applyProblem != null) layout.note(applyProblem).setTextColor(host.ui.bad);
        if (configuration.error != null) layout.note(configuration.error).setTextColor(host.ui.bad);
        if (!host.allowsConfigurationTests()) layout.note(s(pv_settings_locked));
    }
    private void renderComparison(Map<Option, String> values, List<Option> differences, List<String[]> timing, List<String[]> launch) {
        comparisonArea.removeAllViews();
        int count = differences.size() + timing.size() + launch.size();
        apply.setText(s(pv_apply) + (count == 0 ? "" : " (" + count + ")"));
        apply.setEnabled(host.allowsConfigurationTests() && count > 0);
        if (count > 0) {
            layout.section(comparisonArea, s(pv_current_changes), String.format(s(pv_pending_count), count));
            LinearLayout changes = layout.panel(comparisonArea); changes.setTag("puntivia.pendingChanges");
            comparison(changes, s(pv_comparison_field), s(pv_comparison_current), s(pv_comparison_draft), true);
            Map<Option, String> prior = InspectorLocationConfiguration.values(host.runtime.settings(false), host.runtime.coordinateSystem);
            for (Option key : differences) difference(changes, label(key), display(key, prior.get(key)), key.isPrivate() ? s(pv_private_value_changed) : display(key, values.get(key)));
            for (String[] item : timing) difference(changes, item[0], item[1], item[2]);
            for (String[] item : launch) difference(changes, item[0], item[1], item[2]);
        }
    }

    // Preserve the live switch, its thumb animation and its position as the comparison grows above it.
    private void toggleChanged(String id, String status) {
        Switch control = layout.page.findViewWithTag("puntivia." + id);
        int[] point = new int[2];
        control.getLocationInWindow(point);
        int center = point[1] + control.getHeight() / 2;
        layout.toggleStatus(control, status);
        renderComparison(preview(), changedKeys(), timingDifferences(), launchDifferences());
        control.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                control.getViewTreeObserver().removeOnPreDrawListener(this);
                if (!control.isAttachedToWindow()) return true;
                control.getLocationInWindow(point);
                layout.surface.scroll.scrollBy(0, point[1] + control.getHeight() / 2 - center);
                return true;
            }
        });
    }

    private String launchStatus(boolean modified, boolean pending) { return modified ? s(pv_parameter_modified) : pending ? s(pv_launch_pending_short) : ""; }
    private boolean timingRows(List<String[]> changes) {
        if (!matches(s(pv_timing_recovery) + s(pv_new_fix_deadline) + s(pv_stale_interval) + s(pv_recovery) + "firstFixTimeoutMs staleAfterMs recoveryPolicy")) return false;
        layout.section(pv_timing_recovery); LinearLayout panel = layout.panel();
        layout.row(panel, "deadlineParameter", s(pv_new_fix_deadline), "", R.drawable.pv_down,
            () -> edit(null, InspectorParameterEditor.Field.DEADLINE)).status(timingChanged(changes, pv_new_fix_deadline)).value(configuration.deadline + " s");
        layout.row(panel, "staleParameter", s(pv_stale_interval), "", R.drawable.pv_down,
            () -> edit(null, InspectorParameterEditor.Field.STALE)).status(timingChanged(changes, pv_stale_interval)).value(configuration.checksStale ? configuration.stale + " s" : s(pv_off_label));
        layout.toggleStatus(layout.toggle(panel, s(pv_recovery), "", "recoveryChoice", configuration.recovery != PuntiviaLocation.RecoveryPolicy.PASSIVE, enabled -> {
            configuration.recovery = enabled ? PuntiviaLocation.RecoveryPolicy.REQUEST_AND_RESTART : PuntiviaLocation.RecoveryPolicy.PASSIVE;
            toggleChanged("recoveryChoice", timingChanged(timingDifferences(), pv_recovery));
        }), timingChanged(changes, pv_recovery));
        return true;
    }
    private String timingChanged(List<String[]> changes, int title) {
        for (String[] change : changes) if (change[0].equals(s(title))) return s(pv_parameter_modified);
        return "";
    }
    private void pendingLaunch() {
        boolean coordinate = host.preferredSystem() != host.runtime.coordinateSystem;
        Boolean saved = host.preferredOverseas();
        boolean overseas = saved != null && saved != host.runtime.allowsOverseas;
        if (!coordinate && !overseas) return;
        layout.section(pv_launch_pending); LinearLayout panel = layout.panel(); panel.setTag("puntivia.pendingLaunch");
        comparison(panel, s(pv_comparison_field), s(pv_comparison_current), s(pv_next), true);
        if (coordinate) difference(panel, s(pv_crs_label), InspectorCoordinateText.systemName(host.runtime.coordinateSystem), InspectorCoordinateText.systemName(host.preferredSystem()));
        if (overseas) difference(panel, s(pv_overseas), value(Boolean.toString(host.runtime.allowsOverseas)), value(saved.toString()));
    }
    private void apply() {
        if (!host.allowsConfigurationTests()) return;
        if (!configuration.invalid.isEmpty() || !configuration.timingValid()) { applyProblem = s(pv_draft_invalid); renderParameters(); return; }
        String dependency = configuration.dependencyProblem(host.runtime.coordinateSystem);
        if (dependency != null) { applyProblem = s(dependency.equals("proxyPort") ? pv_proxy_port_required : pv_notification_interval_invalid); renderParameters(); return; }
        applyProblem = null;
        try {
            if (!changedKeys().isEmpty() || !timingDifferences().isEmpty()) {
                host.stopMapWatch(); tools.stopOwned();
                InspectorLocationConfiguration.apply(host.runtime, configuration.draft);
                configuration.applyTiming(host.requestPolicy, host.runtime);
            }
            configuration.applyLaunch(host); configuration.error = null;
        } catch (LocationProblem error) { applyProblem = host.fmt.problem(error); }
        renderParameters();
    }
    private void option(LinearLayout parent, Option key, Map<Option, String> values, String hint, String status) {
        if (key.domain.equals("bool") && key != Option.AUTO_NOTIFY && ("true".equals(values.get(key)) || "false".equals(values.get(key)))) {
            layout.toggleStatus(layout.toggle(parent, label(key), hint, "option." + key.name(), "true".equals(values.get(key)), enabled -> {
                configuration.edit(key, enabled ? "true" : "false");
                toggleChanged("option." + key.name(), changedKeys().contains(key) ? s(pv_parameter_modified) : "");
            }), status);
        } else layout.row(parent, "option." + key.name(), editorTitle(key), hint, R.drawable.pv_down, () -> edit(key, null)).status(status).value(display(key, values.get(key)));
    }
    private void edit(Option key, InspectorParameterEditor.Field field) {
        parameterEditor = new InspectorParameterEditor(host, layout, key, field, () -> { boolean confirmed = parameterEditor != null && parameterEditor.confirmed; parameterEditor = null; if (confirmed) renderParameters(); });
        parameterEditor.sheet.show();
    }
    void finishInput() { if (parameterEditor != null) parameterEditor.sheet.dialog.dismiss(); }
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
        comparison(parent, title, oldValue, newValue, false);
    }
    private void comparison(LinearLayout parent, String label, String before, String after, boolean header) {
        if (!header) layout.line(parent, 0);
        LinearLayout row = host.ui.row();
        layout.pad(row, 0, header ? 8 : 12);
        String[] cells = {label, before, after};
        for (int column = 0; column < cells.length; column++) {
            int ink = header || column == 1 ? host.ui.sub : host.ui.ink;
            TextView cell = layout.text(cells[column], header ? 12 : 13, ink, !header && column == 2);
            if (column != 0) {
                cell.setPadding(host.ui.dp(8), 0, 0, 0);
                cell.setGravity(android.view.Gravity.END);
                cell.setFontFeatureSettings("tnum");
            }
            row.addView(cell, new LinearLayout.LayoutParams(0, -2, column == 0 ? 44 : 28));
        }
        parent.addView(row);
    }
    private static Option editorGroup(Option key) {
        switch (key) {
            case AUTO_MIN_MS: case AUTO_MAX_MS: case AUTO_DISTANCE_M: case AUTO_SENSITIVITY: return Option.AUTO_NOTIFY;
            case PROXY_PORT: case PROXY_USER: case PROXY_PASSWORD: return Option.PROXY_HOST;
            default: return key;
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
        layout.gap(summary, 6); summary.addView(layout.text("BaiduMapSDK_Location_All 9.7.0 · " + InspectorCoordinateText.systemName(run.coordinateSystem), 12, host.ui.sub, false));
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
