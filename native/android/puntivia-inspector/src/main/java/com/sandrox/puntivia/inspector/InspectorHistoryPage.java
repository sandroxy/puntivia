package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.BaiduLocationSettings;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import static com.sandrox.puntivia.inspector.R.string.*;

/** History owns retained observations. Existing runtime diagnostics remain a separate, explicit drill-down. */
final class InspectorHistoryPage {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final Set<String> expanded = new HashSet<>();
    private InspectorHistoryDatabase.Record selected;
    private com.sandrox.puntivia.location.LocationProblem mapError;
    private InspectorHistoryDatabase.Page rendered;
    private LinearLayout records;
    private TextView count, summary, clear;
    private boolean renderedConsent;
    InspectorHistoryPage(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    private String s(int key) { return layout.u.s(key); }
    void show() {
        renderedConsent = host.runtime.hasConsent();
        if (tools.page == InspectorTools.Page.HISTORY_RECORD) { detail(); return; }
        InspectorHistory history = host.history;
        layout.surface.toolbarActions.add(pv_history_diagnostics, "historyDiagnostics", false, R.drawable.pv_pulse, () -> tools.open(InspectorTools.Page.HISTORY_DIAGNOSTICS));
        clear = layout.surface.toolbarActions.add(pv_history_clear, "historyClear", false, R.drawable.pv_trash, () ->
            new AlertDialog.Builder(layout.u.context).setTitle(pv_history_clear).setMessage(pv_history_clear_confirm)
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(pv_history_clear, (dialog, button) -> history.clear()).show());
        if (!host.runtime.hasConsent()) {
            layout.note(s(pv_history_consent));
            layout.button(layout.page, pv_grant, "historyGrant", 0, host::accessAction, false);
            clear.setEnabled(false); records = null; return;
        }
        LinearLayout headline = layout.u.row(); headline.setGravity(Gravity.BOTTOM); layout.page.addView(headline);
        count = layout.text("", 28, layout.u.ink, true); count.setTag("puntivia.historyCount"); headline.addView(count);
        TextView label = layout.text(s(pv_history_count), 13, layout.u.sub, false);
        label.setPadding(layout.u.dp(10), 0, 0, layout.u.dp(4)); headline.addView(label);
        summary = layout.note(""); layout.gap(layout.page, 12);
        String[] categories = {null, "accepted", "discarded", "error"};
        int index = java.util.Arrays.asList(categories).indexOf(history.category);
        layout.choice(pv_history_filter, "historyFilter", new String[]{s(pv_history_all), s(pv_history_accepted), s(pv_history_discarded), s(pv_history_error)},
                new String[]{"historyFilter.all", "historyFilter.accepted", "historyFilter.discarded", "historyFilter.error"}, index,
                choice -> history.filter(categories[choice]));
        records = layout.u.column(); layout.page.addView(records); rendered = null;
        update();
    }
    void update() {
        if ((tools.page == InspectorTools.Page.HISTORY || tools.page == InspectorTools.Page.HISTORY_RECORD)
                && renderedConsent != host.runtime.hasConsent()) { tools.replace(tools.page); return; }
        if (tools.page != InspectorTools.Page.HISTORY || records == null) return;
        InspectorHistory history = host.history;
        clear.setEnabled(history.page.total() > 0 && host.runtime.hasConsent());
        if (!host.runtime.hasConsent()) { records.removeAllViews(); return; }
        if (rendered == history.page && history.error == null) return;
        rendered = history.page;
        count.setText(Integer.toString(history.page.total()));
        summary.setText(s(pv_history_accepted) + " " + history.page.counts.getOrDefault("accepted", 0) + " · "
                + s(pv_history_discarded) + " " + history.page.counts.getOrDefault("discarded", 0) + " · "
                + s(pv_history_error) + " " + history.page.counts.getOrDefault("error", 0));
        records.removeAllViews(); layout.gap(records, 12);
        if (history.error != null) {
            records.addView(layout.text(s(pv_history_storage_failed), 14, layout.u.bad, true));
            layout.row(records, "historyStorageError", s(pv_history_technical), "", R.drawable.pv_down, () -> {
                if (expanded.contains("error")) expanded.remove("error"); else expanded.add("error"); update();
            });
            if (expanded.contains("error")) records.addView(layout.text(history.error, 12, layout.u.sub, false));
        }
        if (history.loading || history.page.records.isEmpty()) {
            layout.row(records, "historyEmpty", s(history.loading ? pv_history_loading : history.category == null ? pv_history_empty : pv_history_filtered_empty), "", 0, null);
        } else {
            LinearLayout list = layout.u.column(); list.setBackground(layout.u.shape(layout.u.surface, 15, true)); records.addView(list);
            for (InspectorHistoryDatabase.Record record : history.page.records) {
                InspectorToolLayout.Row row = layout.row(list, "historyRecord." + record.id, host.fmt.historyOutcome(record.outcome),
                        time(record.receivedAtMs, false), R.drawable.pv_chevron, () -> {
                            selected = record; mapError = null; expanded.clear(); tools.open(InspectorTools.Page.HISTORY_RECORD);
                        });
                String accuracy = record.fields.get("accuracyMeters");
                row.value(accuracy == null ? "—" : String.format(locale(), "±%.1f m", Double.parseDouble(accuracy)));
            }
            layout.gap(records, 12);
            LinearLayout paging = layout.u.row(); paging.setGravity(Gravity.CENTER);
            TextView previous = layout.u.button(pv_history_previous, "historyPrevious", () -> history.movePage(-1));
            TextView next = layout.u.button(pv_history_next, "historyNext", () -> history.movePage(1));
            for (TextView button : new TextView[]{previous, next}) {
                button.setTextColor(layout.u.ink); button.setBackground(layout.u.shape(layout.u.wash, 13, true)); button.setMinHeight(layout.u.dp(44));
            }
            previous.setEnabled(history.offset > 0); next.setEnabled(history.offset + 50 < history.filteredCount());
            previous.setAlpha(previous.isEnabled() ? 1 : .4f); next.setAlpha(next.isEnabled() ? 1 : .4f);
            paging.addView(previous);
            TextView range = layout.text((history.offset + 1) + "–" + (history.offset + history.page.records.size()) + " / " + history.filteredCount(), 12, layout.u.sub, false);
            range.setGravity(Gravity.CENTER); layout.flexible(paging, range); paging.addView(next); records.addView(paging);
        }
        layout.gap(records, 16);
        records.addView(layout.text(s(history.persistent ? pv_history_retention : pv_history_memory), 12, layout.u.sub, false));
    }
    private String time(long milliseconds, boolean precise) {
        return new SimpleDateFormat(precise ? "yyyy-MM-dd HH:mm:ss.SSS" : "MM-dd HH:mm:ss", locale()).format(new Date(milliseconds));
    }
    private Locale locale() { return layout.u.context.getResources().getConfiguration().getLocales().get(0); }
    private void fact(LinearLayout group, int name, String value) { layout.row(group, "historyFact." + name, s(name), "", 0, null).value(value); }
    private void detail() {
        if (!host.runtime.hasConsent() || selected == null) { layout.note(s(pv_history_consent)); return; }
        TextView result = layout.text(host.fmt.historyOutcome(selected.outcome), 23, layout.u.ink, true);
        result.setTag("puntivia.historyDetail"); layout.page.addView(result);
        if (mapError != null) {
            layout.note(s(pv_history_map_unavailable));
            layout.row(layout.panel(), "historyMapError", s(pv_history_technical), host.fmt.problem(mapError), 0, null);
        }
        Map<String,String> fields = selected.fields;
        layout.section(pv_history_position);
        LinearLayout position = layout.panel();
        String point = fields.containsKey("latitude") ? fields.get("latitude") + ", " + fields.get("longitude") + " · " + fields.get("coordinateSystem") : null;
        String displayPoint = point == null ? null : String.format(Locale.US, "%.6f, %.6f · %s", Double.parseDouble(fields.get("latitude")), Double.parseDouble(fields.get("longitude")), fields.get("coordinateSystem").toUpperCase(Locale.ROOT));
        layout.row(position, "historyPosition", displayPoint == null ? s(pv_history_no_coordinate) : displayPoint, "", 0, null);
        if (point != null) layout.row(position, "historyShowMap", s(pv_show_on_map), "", R.drawable.pv_map, () -> {
            try { host.showHistory(selected); mapError = null; }
            catch (com.sandrox.puntivia.location.LocationProblem error) { mapError = error; tools.replace(InspectorTools.Page.HISTORY_RECORD); }
        });
        if (point != null) layout.row(position, "historyCopy", s(pv_history_copy), "", R.drawable.pv_copy,
                () -> host.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(s(pv_history_position), point)));
        fact(position, pv_history_accuracy, fields.containsKey("accuracyMeters")
                ? String.format(locale(), "%.1f m", Double.parseDouble(fields.get("accuracyMeters"))) : s(pv_field_absent));
        String permission = fields.get("permission");
        fact(position, pv_history_permission, s("PRECISE".equals(permission) ? pv_precise : "APPROXIMATE".equals(permission) ? pv_approx : "DENIED".equals(permission) ? pv_denied : pv_field_absent));
        layout.section(pv_history_times);
        LinearLayout timing = layout.panel();
        fact(timing, pv_history_sampled, fields.containsKey("sampledAtMs") ? time(Long.parseLong(fields.get("sampledAtMs")), true) : s(pv_field_absent));
        fact(timing, pv_history_received, time(selected.receivedAtMs, true));
        layout.section(pv_history_actual);
        fact(layout.panel(), pv_configuration_scope, s("single".equals(fields.get("profile")) ? pv_profile_once : "watch".equals(fields.get("profile")) ? pv_profile_watch : pv_field_absent));
        disclosure(pv_history_actual, "actual", selected.actual, true);
        disclosure(pv_history_arguments, "arguments", selected.arguments, true);
        Map<String,String> technical = new TreeMap<>(fields); technical.put("outcome", selected.outcome); technical.put("recordID", selected.id);
        disclosure(pv_history_technical, "technical", technical, false);
    }
    private void disclosure(int title, String id, Map<String,String> fields, boolean options) {
        layout.gap(layout.page, 10); LinearLayout group = layout.panel();
        layout.row(group, "historyGroup." + id, s(title), "", expanded.contains(id) ? R.drawable.pv_up : R.drawable.pv_down, () -> {
            if (!expanded.add(id)) expanded.remove(id); tools.replace(InspectorTools.Page.HISTORY_RECORD);
        });
        if (!expanded.contains(id)) return;
        if (fields.isEmpty()) layout.row(group, "historyAbsent", s(pv_field_absent), "", 0, null);
        for (String key : new java.util.TreeSet<>(fields.keySet())) {
            String name = key;
            if (options) try {
                BaiduLocationSettings.Option option = BaiduLocationSettings.Option.valueOf(key);
                name = locale().getLanguage().equals("zh") ? option.chinese : option.english;
            } catch (IllegalArgumentException ignored) { /* Preserve unfamiliar provider keys verbatim. */ }
            layout.row(group, "historyValue." + key, name, "", 0, null).value(fields.get(key));
        }
    }
}
