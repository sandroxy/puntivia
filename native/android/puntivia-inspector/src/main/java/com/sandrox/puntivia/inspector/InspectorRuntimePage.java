package com.sandrox.puntivia.inspector;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.Map;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Refresh updates existing rows and preserves the reading position. Viewing never starts location work. */
final class InspectorRuntimePage {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final Map<String, InspectorToolLayout.Row> rows = new LinkedHashMap<>();
    private InspectorRuntimeInfo snapshot;
    private TextView readAt, error;
    InspectorRuntimePage(PuntiviaInspectorActivity host, InspectorToolLayout layout) { this.host = host; this.layout = layout; }
    void show() {
        snapshot = new InspectorRuntimeInfo(host); rows.clear();
        layout.surface.toolbarActions.add(pv_runtime_copy, "runtime.copy", false, R.drawable.pv_copy, this::copy);
        layout.surface.toolbarActions.add(pv_runtime_refresh, "runtime.refresh", false, R.drawable.pv_refresh, () -> {
            refresh();
            host.notification.show(layout.surface, snapshot.errors.isEmpty() ? InspectorNotification.Kind.SUCCESS : InspectorNotification.Kind.ERROR,
                host.ui.s(snapshot.errors.isEmpty() ? pv_runtime_refreshed : pv_runtime_partial_failure));
        });
        readAt = layout.text("", 12, host.ui.sub, false); readAt.setFontFeatureSettings("tnum");
        readAt.setTag("puntivia.runtime.readAt"); layout.page.addView(readAt);
        for (InspectorRuntimeInfo.Group group : snapshot.groups) {
            layout.section(group.title);
            LinearLayout panel = layout.panel();
            for (InspectorRuntimeInfo.Field field : group.fields)
                rows.put(field.id, layout.row(panel, field.id, host.ui.s(field.title), "", 0, null));
            if (group.title == pv_runtime_integration) { layout.gap(layout.page, 8); layout.note(host.ui.s(pv_runtime_key_hint)); }
        }
        error = layout.text("", 12, host.ui.bad, false);
        error.setPadding(0, host.ui.dp(12), 0, 0); layout.page.addView(error);
        render();
    }
    void update() {
        if (snapshot != null && snapshot.consent != host.runtime.hasConsent()) refresh();
    }
    private void refresh() { snapshot = new InspectorRuntimeInfo(host); render(); }
    private void render() {
        readAt.setText(host.ui.s(pv_runtime_read_at) + " · " + host.fmt.historyTime(snapshot.readAt));
        for (InspectorRuntimeInfo.Group group : snapshot.groups) for (InspectorRuntimeInfo.Field field : group.fields) {
            InspectorToolLayout.Row row = rows.get(field.id);
            if (field.stacked) row.hint(field.value); else row.value(field.value);
            row.value.setFontFeatureSettings("tnum");
        }
        error.setText(android.text.TextUtils.join("\n", snapshot.errors));
        error.setVisibility(snapshot.errors.isEmpty() ? View.GONE : View.VISIBLE);
    }
    private void copy() {
        ClipboardManager clipboard = host.getSystemService(ClipboardManager.class);
        if (clipboard == null) {
            host.notification.show(layout.surface, InspectorNotification.Kind.ERROR, host.ui.s(pv_runtime_copy_failed)); return;
        }
        clipboard.setPrimaryClip(ClipData.newPlainText(host.ui.s(pv_runtime_components), snapshot.copyText(host)));
        host.notification.show(layout.surface, InspectorNotification.Kind.SUCCESS, host.ui.s(pv_copied));
    }
}
