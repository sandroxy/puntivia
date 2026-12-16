package com.sandrox.puntivia.inspector;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.geocode.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import java.util.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Address/coordinate queries preserve the process profile; map selection uses the map's existing lifecycle. */
final class InspectorCoordinateTools {
    private static final CoordinateSystem[] SYSTEMS = {CoordinateSystem.WGS84, CoordinateSystem.GCJ02, CoordinateSystem.BD09LL};
    private static final String[] NAMES = Arrays.stream(SYSTEMS).map(InspectorCoordinateText::systemName).toArray(String[]::new);
    private static final class Draft {
        String city = "", address = "", coordinate = "", resultAddress, quality, error, technical;
        CoordinateSystem system;
        GeoPoint geocodedPoint;
        final Map<CoordinateSystem, GeoPoint> points = new EnumMap<>(CoordinateSystem.class);
        final Map<CoordinateSystem, String> problems = new EnumMap<>(CoordinateSystem.class);
        boolean busy;
        Draft(CoordinateSystem system) { this.system = system; }
        void clear() { points.clear(); problems.clear(); resultAddress = quality = error = technical = null; geocodedPoint = null; }
    }
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final EnumMap<Page, Draft> drafts = new EnumMap<>(Page.class);
    private Draft draft;
    private Page mode;
    private PuntiviaSearch service;
    private Subscription request;
    private int revision;
    private LinearLayout results;
    private InspectorActionButton run;
    private ProgressBar progress;
    InspectorCoordinateTools(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    static boolean handles(Page page) { return page == Page.GEOCODING || page == Page.REVERSE_GEOCODING || page == Page.COORDINATE_CONVERSION; }
    static int title(Page page) { return page == Page.GEOCODING ? pv_geocoding : page == Page.REVERSE_GEOCODING ? pv_reverse_geocoding : pv_coordinate_conversion; }
    void close() {
        revision++;
        if (request != null) request.close();
        if (service != null) service.close();
        request = null; service = null;
        if (draft != null) draft.busy = false;
        if (run != null && progress != null && draft != null) updateControls();
    }
    void show() {
        mode = tools.page;
        draft = drafts.computeIfAbsent(mode, p -> new Draft(host.runtime.coordinateSystem));
        InspectorViews ui = layout.u;
        LinearLayout face = layout.panel();
        layout.readingFace(face);
        face.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(18));
        LinearLayout header = ui.row(), source = ui.column();
        header.setGravity(Gravity.CENTER_VERTICAL);
        layout.flexible(header, source);
        boolean forward = mode == Page.GEOCODING;
        View illustration = InspectorOptics.mark(ui, forward ? InspectorOptics.Mark.BLOCKS : InspectorOptics.Mark.GLOBE);
        int width = ui.context.getResources().getConfiguration().screenWidthDp;
        int size = width < 360 || ui.context.getResources().getConfiguration().fontScale > 1.2 ? 74 : 94;
        LinearLayout.LayoutParams art = new LinearLayout.LayoutParams(ui.dp(size), ui.dp(size));
        art.leftMargin = ui.dp(12);
        header.addView(illustration, art);
        face.addView(header);
        layout.gap(face, 14);
        if (forward) {
            InspectorInputField city = field(source, pv_search_region, pv_geocode_city_placeholder, "geocodeCity", draft.city, value -> draft.city = value);
            InspectorInputField address = field(face, pv_address, pv_geocode_address_placeholder, "geocodeAddress", draft.address, value -> draft.address = value);
            city.edit.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
            city.edit.setOnEditorActionListener((view, action, event) ->
                    action == android.view.inputmethod.EditorInfo.IME_ACTION_NEXT && address.edit.requestFocus());
        } else {
            systemChoice(source);
            field(face, pv_coord_input, pv_input_coordinate, "coordinateInput", draft.coordinate, value -> draft.coordinate = value);
        }
        layout.gap(layout.page, 14);
        FrameLayout action = new FrameLayout(host);
        run = new InspectorActionButton(layout.u);
        run.setText(mode == Page.GEOCODING ? pv_query_coordinates : mode == Page.REVERSE_GEOCODING ? pv_query_address : pv_convert_query);
        run.setTag("puntivia.coordinateRun"); run.setOnClickListener(v -> execute());
        action.addView(run, new FrameLayout.LayoutParams(-1, layout.u.dp(48)));
        progress = new ProgressBar(host); progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(InspectorPalette.foreground(layout.u.accent)));
        FrameLayout.LayoutParams spinner = new FrameLayout.LayoutParams(layout.u.dp(20), layout.u.dp(20), Gravity.START | Gravity.CENTER_VERTICAL);
        spinner.leftMargin = layout.u.dp(16); action.addView(progress, spinner);
        layout.page.addView(action, new LinearLayout.LayoutParams(-1, -2));
        results = layout.u.column(); layout.page.addView(results, new LinearLayout.LayoutParams(-1, -2));
        renderResults();
    }
    private void systemChoice(LinearLayout source) {
        InspectorViews ui = layout.u;
        TextView label = ui.text(13, ui.sub, true);
        label.setText(pv_coordinate_source_system);
        source.addView(label);
        layout.gap(source, 9);
        InspectorActionButton button = new InspectorActionButton(ui);
        InspectorActionButton.style(button, ui, false, false, 12, InspectorActionButton.Elevation.ON_FACE);
        button.setTag("puntivia.coordinateSource");
        button.setTypeface(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD);
        button.setTextSize(20);
        button.setLetterSpacing(-.045f);
        button.setPadding(ui.dp(13), ui.dp(6), ui.dp(11), ui.dp(6));
        button.setCompoundDrawablePadding(ui.dp(8));
        button.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.pv_down, 0);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            button.setAutoSizeTextTypeUniformWithConfiguration(14, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        button.setSingleLine();
        button.setHorizontallyScrolling(false);
        button.setText(InspectorCoordinateText.systemName(draft.system));
        button.setOnClickListener(view -> {
            layout.page.clearFocus();
            InspectorSheet sheet = new InspectorSheet(ui, ui.s(pv_coordinate_source_system));
            sheet.content.addView(new InspectorChoiceOptions(layout, NAMES,
                    new String[]{"coordinateSource.wgs84", "coordinateSource.gcj02", "coordinateSource.bd09ll"},
                    null, Arrays.asList(SYSTEMS).indexOf(draft.system), index -> {
                        sheet.dialog.dismiss();
                        if (draft.system == SYSTEMS[index]) return;
                        draft.system = SYSTEMS[index];
                        button.setText(NAMES[index]);
                        edited();
                    }));
            sheet.show();
        });
        source.addView(button, new LinearLayout.LayoutParams(-2, -2));
    }
    private InspectorInputField field(LinearLayout parent, int name, int placeholder, String id, String initial, Consumer<String> changed) {
        InspectorInputField field = InspectorInputField.named(layout.u, name).embedded();
        field.edit.setHint(placeholder); field.edit.setTag("puntivia." + id); field.edit.setText(initial);
        field.edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            public void afterTextChanged(Editable text) { changed.accept(text.toString()); edited(); }
        });
        parent.addView(field, new LinearLayout.LayoutParams(-1, -2));
        return field;
    }
    private void edited() { close(); draft.clear(); if (results != null) renderResults(); }
    private boolean valid() {
        if (mode == Page.GEOCODING) return !draft.city.trim().isEmpty() && !draft.address.trim().isEmpty();
        try { InspectorCoordinateText.parse(draft.coordinate, draft.system); return true; } catch (IllegalArgumentException e) { return false; }
    }
    private void execute() {
        layout.page.clearFocus();
        ((InputMethodManager)host.getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(layout.page.getWindowToken(), 0);
        close(); draft.clear();
        if (!host.runtime.hasConsent()) { host.accessAction(); return; }
        try {
            if (mode == Page.COORDINATE_CONVERSION) {
                coordinates(InspectorCoordinateText.parse(draft.coordinate, draft.system)); renderResults(); return;
            }
            service = new PuntiviaSearch(host, host.runtime);
            draft.busy = true; renderResults();
            if (mode == Page.GEOCODING) {
                submit(MapQueries.address(new GeoCodeOption().city(draft.city.trim()).address(draft.address.trim())), value -> {
                    LatLng coordinate = value.getLocation();
                    if (coordinate == null) throw new LocationProblem("missingCoordinate", "address", "No coordinate returned");
                    GeoPoint point = host.runtime.mapPoint(coordinate.latitude, coordinate.longitude);
                    coordinates(point); draft.geocodedPoint = point;
                    if (value.getPrecise() != 1) draft.quality = layout.u.s(pv_geocode_approximate_match);
                });
            } else {
                GeoPoint input = InspectorCoordinateText.parse(draft.coordinate, draft.system);
                boolean covered = host.runtime.operations.covers(input);
                GeoPoint point = CoordinateTransforms.convert(input, covered ? host.runtime.coordinateSystem : CoordinateSystem.WGS84,
                        covered ? CoordinateTransforms.Region.DOMESTIC : CoordinateTransforms.Region.OVERSEAS);
                host.runtime.requireSupportedPoint(point);
                submit(MapQueries.reverseAddress(new ReverseGeoCodeOption().location(new LatLng(point.latitude, point.longitude))), value -> {
                    String address = value.getAddress();
                    if (address == null || address.trim().isEmpty()) throw new LocationProblem("addressUnavailable", "reverseAddress", "No address returned");
                    draft.resultAddress = address;
                });
            }
        } catch (LocationProblem error) { close(); failure(error); renderResults(); }
        catch (IllegalArgumentException error) { close(); draft.error = layout.u.s(pv_input_coordinate_error); renderResults(); }
    }
    private <T extends SearchResult> void submit(PuntiviaSearch.Query<T> query, Consumer<T> result) {
        int generation = revision;
        request = service.submit(query, 30000, new PuntiviaSearch.Listener<T>() {
            public void onResult(T value) {
                if (generation != revision) return;
                draft.busy = false;
                try {
                    if (value.error != SearchResult.ERRORNO.NO_ERROR) throw new LocationProblem("providerFailed", query.operation, value.error.name());
                    result.accept(value);
                } catch (LocationProblem error) { failure(error); }
                finally { close(); }
                renderResults();
            }
            public void onError(LocationProblem error) {
                if (generation != revision) return;
                close(); failure(error); renderResults();
            }
        });
    }
    private void failure(LocationProblem error) {
        int label = error.code.equals("timeout") ? pv_coordinate_query_timeout : error.code.equals("addressUnavailable") || error.code.equals("missingCoordinate") ? pv_coordinate_no_result : error.code.equals("coordinateSystemUnavailable") ? pv_coordinate_region_unavailable : pv_coordinate_query_failed;
        draft.error = layout.u.s(label); draft.technical = host.fmt.problem(error) + (error.getMessage() == null ? "" : " · " + error.getMessage());
    }
    private void coordinates(GeoPoint point) {
        CoordinateTransforms.Region region = host.runtime.operations.covers(point) ? CoordinateTransforms.Region.DOMESTIC : CoordinateTransforms.Region.OVERSEAS;
        for (CoordinateSystem system : SYSTEMS) {
            try { draft.points.put(system, CoordinateTransforms.convert(point, system, region)); }
            catch (LocationProblem error) { draft.problems.put(system, layout.u.s(error.code.equals("coordinateSystemUnavailable") ? pv_coordinate_region_unavailable : pv_coordinate_conversion_failed)); }
        }
    }
    private void updateControls() {
        run.setEnabled(valid() && !draft.busy); progress.setVisibility(draft.busy ? View.VISIBLE : View.GONE);
    }
    private void showOnMap() {
        GeoPoint original = draft.geocodedPoint;
        if (original == null) return;
        try {
            boolean covered = host.runtime.operations.covers(original);
            // Every row uses the same unrounded query point and the active process coordinate profile.
            GeoPoint point = CoordinateTransforms.convert(original, covered ? host.runtime.coordinateSystem : CoordinateSystem.WGS84,
                    covered ? CoordinateTransforms.Region.DOMESTIC : CoordinateTransforms.Region.OVERSEAS);
            host.runtime.requireSupportedPoint(point);
            draft.error = draft.technical = null; renderResults();
            host.showWorkspacePoint(point, null, null, null);
        } catch (LocationProblem error) {
            draft.error = layout.u.s(pv_coordinate_map_failed); draft.technical = host.fmt.problem(error);
            renderResults();
        }
    }
    private void renderResults() {
        updateControls();
        results.removeAllViews();
        if (draft.error != null) {
            TextView error = layout.u.text(13, layout.u.bad, false); error.setText(draft.error); error.setTag("puntivia.coordinateError");
            layout.gap(results, 16); results.addView(error);
        }
        if (draft.technical != null) { TextView detail = layout.u.text(11, layout.u.muted, false); detail.setText(draft.technical); layout.gap(results, 5); results.addView(detail); }
        if (draft.points.isEmpty() && draft.problems.isEmpty() && draft.resultAddress == null) return;
        layout.gap(results, 22);
        LinearLayout heading = layout.u.row(); heading.setGravity(Gravity.CENTER_VERTICAL); results.addView(heading);
        TextView title = InspectorOptics.title(layout.u, layout.u.s(pv_coordinate_result), 22); layout.flexible(heading, title);
        if (mode == Page.GEOCODING && draft.geocodedPoint != null) {
            TextView hint = layout.u.text(10, layout.u.sub, false); hint.setText(pv_coordinate_map_hint); heading.addView(hint);
        }
        layout.gap(results, 10);
        if (draft.quality != null) { TextView quality = layout.u.text(13, layout.u.sub, false); quality.setText(draft.quality); results.addView(quality); layout.gap(results, 10); }
        LinearLayout panel = layout.u.column();
        results.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        if (draft.resultAddress != null) resultRow(panel, "", draft.resultAddress, draft.resultAddress, "address");
        else for (int i = 0; i < SYSTEMS.length; i++) {
            GeoPoint point = draft.points.get(SYSTEMS[i]);
            resultRow(panel, NAMES[i], point == null ? draft.problems.get(SYSTEMS[i]) : InspectorCoordinateText.format(point),
                    point == null ? null : InspectorCoordinateText.format(point), SYSTEMS[i].identifier);
        }
    }
    static void styleCoordinate(TextView text) {
        text.setTypeface(android.graphics.Typeface.MONOSPACE);
        text.setLetterSpacing(-.035f);
        // Give the layout a break between axes without changing the raw value used by copy and map actions.
        text.setTransformationMethod(new android.text.method.TransformationMethod() {
            public CharSequence getTransformation(CharSequence value, View view) {
                return value.toString().replace(",", ", ");
            }
            public void onFocusChanged(View view, CharSequence value, boolean focused, int direction,
                                       android.graphics.Rect previous) {}
        });
    }
    private void resultRow(LinearLayout panel, String label, String value, String copied, String id) {
        if (panel.getChildCount() > 0) layout.line(panel, 0);
        LinearLayout row = layout.u.row(), words = layout.u.column(); row.setGravity(id.equals("address") ? Gravity.TOP : Gravity.CENTER_VERTICAL); row.setPadding(0, layout.u.dp(14), 0, layout.u.dp(14));
        if (!label.isEmpty()) {
            boolean input = mode == Page.COORDINATE_CONVERSION && draft.system.identifier.equals(id);
            TextView name = layout.u.text(13, input ? InspectorOptics.etch(layout.u) : layout.u.sub, true);
            name.setText(input ? label + "  ·  " + layout.u.s(pv_coordinate_original) : label);
            words.addView(name);
            layout.gap(words, 7);
        }
        TextView text = layout.u.text(id.equals("address") ? 17 : 15, copied == null ? layout.u.bad : layout.u.ink, id.equals("address"));
        if (!id.equals("address") && copied != null) styleCoordinate(text);
        text.setText(value);
        text.setTag(id.equals("address") ? "puntivia.addressResult" : "puntivia.coordinateResult." + id); words.addView(text);
        if (mode == Page.GEOCODING && draft.geocodedPoint != null && copied != null) {
            text.setTextColor(layout.u.accent);
            row.setContentDescription(label + ", " + value + ", " + layout.u.s(pv_show_on_map));
            layout.tap(row, "coordinateMap." + id, this::showOnMap);
        }
        row.addView(words, new LinearLayout.LayoutParams(0, -2, 1));
        if (copied != null) {
            ImageButton copy = new ImageButton(host); copy.setImageResource(R.drawable.pv_copy); copy.setContentDescription(layout.u.s(pv_copy));
            copy.setTag("puntivia.coordinateCopy." + id); copy.setPadding(layout.u.dp(12), layout.u.dp(12), layout.u.dp(12), layout.u.dp(12));
            InspectorActionButton.style(copy, layout.u, false, false, 10, InspectorActionButton.Elevation.EMBEDDED);
            copy.setOnClickListener(v -> {
                host.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(label, copied));
                host.notification.show(layout.surface.navigation, InspectorNotification.Kind.SUCCESS, layout.u.s(pv_copied));
            });
            LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(layout.u.dp(48), layout.u.dp(48)); size.leftMargin = layout.u.dp(10); row.addView(copy, size);
        }
        panel.addView(row, new LinearLayout.LayoutParams(-1, -2));
    }
}
