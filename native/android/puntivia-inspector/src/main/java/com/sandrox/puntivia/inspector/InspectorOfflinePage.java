package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.text.*;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.map.OfflineMaps;
import java.util.*;

final class InspectorOfflinePage {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorOfflineMaps state;
    private LinearLayout local, cities;
    private TextView error, retry;
    private final Map<Integer, InspectorToolLayout.Row> rows = new LinkedHashMap<>();
    private final Map<Integer, ProgressBar> progress = new HashMap<>();
    private final Map<Integer, ImageView> actions = new HashMap<>();
    private final List<CityRow> catalogRows = new ArrayList<>(), regionRows = new ArrayList<>();
    private String citySignature = "";
    private InspectorSheet packageSheet, regionSheet;
    private InspectorOfflineMaps.City managed;
    private TextView menuPrimary;
    private static final class CityRow {
        final InspectorOfflineMaps.City city;
        final InspectorToolLayout.Row row;
        final ImageView download;
        CityRow(InspectorOfflineMaps.City city, InspectorToolLayout.Row row, ImageView download) {
            this.city = city;
            this.row = row;
            this.download = download;
        }
    }
    InspectorOfflinePage(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        state = host.offlineMaps();
    }
    private String s(int key) {
        return layout.u.s(key);
    }
    void show() {
        if (!host.runtime.hasConsent()) {
            layout.mapAccess("offlineGrant", host::accessAction);
            return;
        }
        layout.note(s(pv_offline_scope));
        error = layout.note("");
        error.setTextColor(layout.u.bad);
        retry = layout.u.button(pv_offline_refresh, "offlineRefresh", state::open);
        layout.page.addView(retry);
        layout.section(pv_offline_local);
        local = layout.panel();
        rows.clear();
        progress.clear();
        actions.clear();
        catalogRows.clear();
        layout.section(pv_offline_cities);
        InspectorInputField input =
            new InspectorInputField(layout.u, s(pv_offline_search), s(pv_offline_search)).search();
        input.edit.setTag("puntivia.offlineSearch");
        input.edit.setText(state.query);
        layout.page.addView(input);
        input.edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                state.search(s.toString());
            }
            public void afterTextChanged(Editable text) {}
        });
        cities = layout.u.column();
        layout.page.addView(cities);
        citySignature = "";
        state.open();
        update();
    }
    void update() {
        if (tools.page != InspectorTools.Page.OFFLINE_MAPS || local == null || !host.isInspectorForeground()
            || !layout.surface.isShown())
            return;
        error.setText(state.error);
        error.setVisibility(state.error == null ? View.GONE : View.VISIBLE);
        retry.setVisibility(state.error == null ? View.GONE : View.VISIBLE);
        List<Integer> ids = new ArrayList<>();
        for (InspectorOfflineMaps.Package value : state.packages)
            ids.add(value.city.id);
        if (!ids.equals(new ArrayList<>(rows.keySet())) || local.getChildCount() == 0) {
            local.removeAllViews();
            rows.clear();
            progress.clear();
            actions.clear();
            if (state.packages.isEmpty())
                layout.row(local, "offlineEmpty", s(pv_offline_empty), s(pv_offline_empty_hint), 0, null);
            for (InspectorOfflineMaps.Package value : state.packages) {
                InspectorToolLayout.Row row = layout.row(local, "offlinePackage." + value.city.id,
                    state.name(value.city), "", R.drawable.pv_down, () -> menu(value.city));
                rows.put(value.city.id, row);
                ProgressBar bar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
                bar.setMax(100);
                bar.setProgressTintList(ColorStateList.valueOf(InspectorOptics.etch(layout.u)));
                bar.setProgressBackgroundTintList(ColorStateList.valueOf(layout.u.outline));
                row.name.setTextSize(17);
                row.hint.setFontFeatureSettings("tnum");
                LinearLayout words = (LinearLayout) row.name.getParent();
                LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, layout.u.dp(4));
                bounds.topMargin = layout.u.dp(10);
                words.addView(bar, bounds);
                progress.put(value.city.id, bar);
                layout.rowAction(row, R.drawable.pv_download_circle, pv_download_package,
                    "offlineAction." + value.city.id, false, () -> {
                        InspectorOfflineMaps.Package current = state.find(value.city.id);
                        if (current != null) {
                            if (current.primary() != null)
                                apply(current.primary(), value.city);
                            else
                                confirmRemoval(value.city);
                        }
                    });
                actions.put(value.city.id, (ImageView) row.view.getChildAt(row.view.getChildCount() - 1));
            }
        }
        for (InspectorOfflineMaps.Package value : state.packages) {
            InspectorToolLayout.Row row = rows.get(value.city.id);
            row.value(s(value.statusLabel()));
            row.hint(detail(value));
            ProgressBar bar = progress.get(value.city.id);
            bar.setProgress(value.progress);
            bar.setVisibility(
                value.status == 1 || value.status == 2 || value.status == 3 || value.status == 10
                    ? View.VISIBLE
                    : View.GONE);
            ImageView action = actions.get(value.city.id);
            action.setVisibility(View.VISIBLE);
            row.icon.setVisibility(value.primary() == null ? View.GONE : View.VISIBLE);
            row.view.setClickable(value.primary() != null);
            row.view.setFocusable(value.primary() != null);
            action.setImageResource(value.primary() == null        ? R.drawable.pv_trash
                    : value.primary() == OfflineMaps.Action.PAUSE  ? R.drawable.pv_pause_circle
                    : value.primary() == OfflineMaps.Action.UPDATE ? R.drawable.pv_refresh
                                                                   : R.drawable.pv_download_circle);
            action.setImageTintList(
                ColorStateList.valueOf(value.primary() == null ? 0xffa6382c : layout.u.accent));
            action.setContentDescription(
                s(value.primary() == null ? pv_remove_package : value.actionLabel()));
            action.setTag("puntivia." + (value.primary() == null ? "offlineRemove." : "offlineAction.")
                + value.city.id);
        }
        updateMenu();
        // Package changes update both visible catalogs in place, preserving their reading positions.
        String signature = state.query;
        for (InspectorOfflineMaps.City value : state.results)
            signature += "r" + value.id;
        signature += "|" + state.catalog.size() + "|" + state.popular.size();
        if (!signature.equals(citySignature)) {
            citySignature = signature;
            cities.removeAllViews();
            catalogRows.clear();
            if (!state.query.trim().isEmpty()) {
                layout.gap(cities, 12);
                if (state.results.isEmpty())
                    layout.row(cities, "offlineNoCities", s(pv_offline_no_cities), "", 0, null);
                else
                    cityRows(layout.panel(cities), state.results, catalogRows, null);
            } else {
                if (!state.popular.isEmpty()) {
                    heading(cities, pv_offline_popular);
                    cityRows(layout.panel(cities), state.popular, catalogRows, null);
                }
                heading(cities, pv_offline_catalog);
                if (state.catalog.isEmpty()) {
                    layout.row(cities, "offlineCatalogEmpty", s(pv_offline_catalog_empty), "", 0, null);
                    layout.button(cities, pv_offline_refresh, "offlineCatalogRefresh", R.drawable.pv_refresh,
                        state::open, false);
                } else
                    cityRows(layout.panel(cities), state.catalog, catalogRows, null);
            }
        }
        updateCityRows(catalogRows);
        updateCityRows(regionRows);
    }
    private void heading(LinearLayout parent, int key) {
        TextView title = layout.text(s(key), 13, layout.u.sub, true);
        title.setPadding(0, layout.u.dp(22), 0, layout.u.dp(8));
        parent.addView(title);
    }
    private void cityRows(LinearLayout parent, List<InspectorOfflineMaps.City> values, List<CityRow> bindings,
        InspectorSheet sheet) {
        for (InspectorOfflineMaps.City city : values) {
            InspectorToolLayout.Row row = layout.row(parent, "offlineCity." + city.id, state.name(city), "",
                city.children.isEmpty() ? 0 : R.drawable.pv_down,
                city.children.isEmpty() ? null : () -> openRegion(city));
            if (!city.children.isEmpty())
                row.value(Integer.toString(city.children.size()));
            else {
                layout.rowAction(row, R.drawable.pv_download_circle, pv_download_package,
                    "offlineDownload." + city.id, false, () -> {
                        if (state.find(city.id) == null)
                            apply(OfflineMaps.Action.DOWNLOAD, city, sheet);
                    });
                bindings.add(
                    new CityRow(city, row, (ImageView) row.view.getChildAt(row.view.getChildCount() - 1)));
            }
        }
        updateCityRows(bindings);
    }
    private void openRegion(InspectorOfflineMaps.City city) {
        if (regionSheet != null)
            regionSheet.dialog.dismiss();
        regionRows.clear();
        InspectorSheet sheet = new InspectorSheet(layout.u, state.name(city));
        regionSheet = sheet;
        cityRows(sheet.content, city.children, regionRows, sheet);
        sheet.onDismiss(() -> {
            if (regionSheet == sheet) {
                regionRows.clear();
                regionSheet = null;
            }
        });
        sheet.show();
    }
    private void updateCityRows(List<CityRow> bindings) {
        for (CityRow item : bindings) {
            InspectorOfflineMaps.Package pkg = state.find(item.city.id);
            item.row.hint(pkg == null
                    ? (item.city.bytes > 0 ? size(item.city.bytes) : s(pv_offline_size_unknown))
                    : s(pkg.statusLabel()));
            item.download.setVisibility(pkg == null ? View.VISIBLE : View.GONE);
        }
    }
    private void menu(InspectorOfflineMaps.City city) {
        InspectorOfflineMaps.Package pkg = state.find(city.id);
        if (pkg == null)
            return;
        InspectorSheet sheet = new InspectorSheet(layout.u, state.name(city));
        packageSheet = sheet;
        managed = city;
        menuPrimary = layout.u.button(pkg.actionLabel(), "offlinePrimary", () -> {
            sheet.dialog.dismiss();
            InspectorOfflineMaps.Package current = state.find(city.id);
            if (current != null && current.primary() != null)
                apply(current.primary(), city);
        });
        sheet.content.addView(menuPrimary);
        layout.gap(sheet.content, 12);
        TextView remove = layout.u.button(pv_remove_package, "remove_package", () -> {
            sheet.dialog.dismiss();
            confirmRemoval(city);
        });
        InspectorActionButton.style(
            remove, layout.u, false, true, 10, InspectorActionButton.Elevation.NAVIGATION);
        sheet.content.addView(remove);
        sheet.show();
    }
    private void updateMenu() {
        if (packageSheet == null || !packageSheet.dialog.isShowing() || managed == null)
            return;
        InspectorOfflineMaps.Package value = state.find(managed.id);
        if (value == null) {
            packageSheet.dialog.dismiss();
            return;
        }
        menuPrimary.setVisibility(value.primary() == null ? View.GONE : View.VISIBLE);
        menuPrimary.setText(s(value.actionLabel()));
    }
    private void confirmRemoval(InspectorOfflineMaps.City city) {
        InspectorDialog dialog = new InspectorDialog(layout.u);
        dialog.setTitle(pv_remove_package);
        dialog.setMessage(state.name(city) + "\n\n" + s(pv_remove_package_confirm));
        dialog.setButton(DialogInterface.BUTTON_NEGATIVE, s(android.R.string.cancel), false, null);
        dialog.setButton(DialogInterface.BUTTON_POSITIVE, s(pv_remove_package), true,
            (d, which) -> apply(OfflineMaps.Action.REMOVE, city));
        dialog.show();
    }
    private String size(long bytes) {
        return bytes == 0 ? "0 B"
            : bytes > 0   ? android.text.format.Formatter.formatFileSize(host, bytes)
                          : s(pv_offline_size_unknown);
    }
    private String detail(InspectorOfflineMaps.Package value) {
        if (value.status == 4)
            return size(value.bytes)
                + (value.update ? " · " + s(pv_offline_update_size) + " " + size(value.updateBytes) : "");
        return value.progress + "% · " + size(value.bytes)
            + (value.city.bytes > 0 ? " / " + size(value.city.bytes) : "");
    }
    private void apply(OfflineMaps.Action action, InspectorOfflineMaps.City city) {
        apply(action, city, null);
    }
    private void apply(OfflineMaps.Action action, InspectorOfflineMaps.City city, InspectorSheet sheet) {
        InspectorOfflineMaps.Package previous = state.find(city.id);
        boolean resuming = previous != null && previous.status == 3;
        boolean accepted = state.apply(action, city);
        InspectorNotification.Kind kind =
            accepted ? InspectorNotification.Kind.SUCCESS : InspectorNotification.Kind.ERROR;
        String message = accepted ? s(feedback(action, state.find(city.id), resuming)) : state.error;
        if (sheet != null && sheet.dialog.isShowing())
            sheet.notify(kind, message);
        else
            host.notification.show(host.ui.toolbar, kind, message);
    }
    private int feedback(OfflineMaps.Action action, InspectorOfflineMaps.Package current, boolean resuming) {
        int status = current == null ? -1 : current.status;
        switch (action) {
            case DOWNLOAD:
                if (status == 1)
                    return resuming ? pv_offline_download_resumed : pv_offline_download_started;
                if (status == 2)
                    return pv_offline_download_queued;
                if (status == 4)
                    return pv_offline_package_ready;
                return resuming ? pv_offline_download_resuming : pv_offline_download_preparing;
            case UPDATE:
                if (status == 1)
                    return pv_offline_update_downloading;
                if (status == 2)
                    return pv_offline_download_queued;
                if (status == 4 && !current.update)
                    return pv_offline_package_updated;
                return pv_offline_update_preparing;
            case PAUSE:
                return status == 3 ? pv_offline_download_paused : pv_offline_download_pausing;
            case REMOVE:
                return current == null ? pv_offline_removed : pv_offline_removing;
            default:
                throw new IllegalArgumentException("Unsupported offline action: " + action);
        }
    }
}
