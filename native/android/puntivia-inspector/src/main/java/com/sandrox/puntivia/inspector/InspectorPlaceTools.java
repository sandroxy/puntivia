package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.InspectorTools.Page;
import static com.sandrox.puntivia.inspector.R.string.*;

import android.text.*;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.MapUtilities;
import java.util.*;
import java.util.function.*;

/** Place selection is shared by search centres, route endpoints and straight-line measurement. */
final class InspectorPlaceTools {
    final PuntiviaInspectorActivity host;
    final InspectorTools tools;
    final InspectorToolLayout layout;
    final InspectorPlaceSearch search;
    private InspectorPlaceSearch picker;
    private static final class PickerDraft {
        final InspectorPlaceSearch search;
        int source;
        String coordinate = "", selectedID;
        CoordinateSystem system;
        boolean current;
        PickerDraft(PuntiviaInspectorActivity host, InspectorPlace place) {
            search = new InspectorPlaceSearch(host); search.scope = 1;
            system = host.runtime.coordinateSystem;
            if (place != null) {
                selectedID = place.id();
                if (!place.name.isEmpty()) search.term = place.name;
                else { source = 2; system = place.point.coordinateSystem; coordinate = InspectorCoordinateText.format(place.point); }
            }
        }
    }
    private final Map<String, PickerDraft> drafts = new HashMap<>();
    private PickerDraft draft;
    String pickerTitle = "";
    private Consumer<InspectorPlace> selection;
    private String starQuery = "";
    private InspectorPlace first, second;
    private Double metres;
    private String measureError = "";
    private LinearLayout resultView, starRows;
    private TextView action;
    private final List<InspectorStars.Item> loadedStars = new ArrayList<>();
    private int starRevision;
    private boolean starMore, starBusy;
    InspectorPlaceTools(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
        search = new InspectorPlaceSearch(host);
        search.resolveCenter = () -> resolved("searchCenter", search.center);

    }
    private String s(int key) {
        return layout.u.s(key);
    }
    void pick(String id, String title, InspectorPlace place, Consumer<InspectorPlace> callback) {
        pickerTitle = title;
        selection = callback;
        draft = drafts.computeIfAbsent(id, key -> new PickerDraft(host, place));
        picker = draft.search;
        tools.open(Page.PLACE_PICKER);
    }
    void markCurrent(String id, InspectorPlace value) { drafts.computeIfAbsent(id, key -> new PickerDraft(host, value)).current = true; }
    void setPlace(String id, InspectorPlace value, boolean current) {
        PickerDraft valueDraft = new PickerDraft(host, value); valueDraft.current = current; drafts.put(id, valueDraft);
    }
    void searchNear(InspectorPlace place) {
        if (search.center == null || !search.center.id().equals(place.id())) {
            search.edited(false); search.center = place;
            setPlace("searchCenter", place, false);
        }
        search.scope = 0;
    }
    void swapDrafts(String first, String second) {
        PickerDraft value = drafts.remove(first), other = drafts.remove(second);
        if (other != null) drafts.put(first, other);
        if (value != null) drafts.put(second, value);
    }
    InspectorPlace resolved(String id, InspectorPlace value) {
        PickerDraft saved = drafts.get(id);
        if (saved == null || !saved.current) return value;
        InspectorPlace current = host.currentPlace();
        if (current == null) throw new LocationProblem("missingCoordinate", "currentPlace", "Current location is unavailable");
        return current;
    }
    private void choose(InspectorPlace place) { choose(place, false); }
    private void choose(InspectorPlace place, boolean current) {
        if (place == null) { notice(new LocationProblem("missingCoordinate", "currentPlace", s(pv_place_unavailable))); return; }
        draft.selectedID = place.id(); draft.current = current;
        Consumer<InspectorPlace> selected = selection;
        selection = null;
        if (selected != null)
            selected.accept(place);
        tools.back();
    }
    void placeRow(int title, String id, InspectorPlace place, Consumer<InspectorPlace> callback) {
        placeRow(layout.panel(), title, title, id, () -> place, callback);
    }

    // Read the current place on every tap. Both input views survive a swap, including their focus.
    InspectorToolLayout.Row placeRow(LinearLayout group, int title, int pickerTitle, String id,
                                     Supplier<InspectorPlace> current, Consumer<InspectorPlace> callback) {
        InspectorToolLayout.Row entry = layout.row(group, id, s(title), "", R.drawable.pv_chevron,
                () -> pick(id, s(pickerTitle), current.get(), callback));
        entry.name.setTextColor(layout.u.sub);
        entry.name.setTextSize(12);
        entry.name.setTypeface(android.graphics.Typeface.DEFAULT);
        entry.hint.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        entry.view.setMinimumHeight(layout.u.dp(72));
        showPlace(entry, current.get());
        return entry;
    }

    void showPlace(InspectorToolLayout.Row entry, InspectorPlace place) {
        entry.hint.setTextSize(17);
        entry.hint.setTextColor(place == null ? layout.u.accent : layout.u.ink);
        entry.hint(place == null ? s(pv_place_choose) : place.title());
        if (place != null && place.name.isEmpty() && place.address.isEmpty()) {
            entry.hint.setTextSize(14);
            entry.hint.setText(String.format(java.util.Locale.ROOT, "%s   %.8f°\n%s   %.8f°",
                s(pv_longitude), place.point.longitude, s(pv_latitude), place.point.latitude));
        } else if (place != null && !place.detail().isEmpty()) {
            // Keep the address readable without letting a long street name compete with the place.
            android.text.SpannableString value = new android.text.SpannableString(place.title() + "\n" + place.detail());
            int start = place.title().length() + 1;
            value.setSpan(new android.text.style.RelativeSizeSpan(13f / 17f), start, value.length(), 0);
            value.setSpan(new android.text.style.ForegroundColorSpan(layout.u.sub), start, value.length(), 0);
            entry.hint.setText(value);
        }
    }
    private InspectorInputField input(int label, int hint, String id, String value, Consumer<String> changed) {
        InspectorInputField field = new InspectorInputField(layout.u, s(label), s(hint));
        field.edit.setTag("puntivia." + id);
        field.edit.setText(value);
        field.edit.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) {}
            public void onTextChanged(CharSequence text, int a, int b, int c) {
                changed.accept(text.toString());
            }
        });
        layout.page.addView(field);
        return field;
    }
    private void gap() {
        layout.gap(layout.page, 14);
    }
    void searchPage() {
        if (search.center == null) { search.center = host.currentPlace(); markCurrent("searchCenter", search.center); }
        InspectorInputField keyword = input(pv_search_term, pv_place_keyword_placeholder, "search_term", search.term, value -> {
            search.term = value;
            search.edited(false);
        }).search();
        keyword.edit.setOnEditorActionListener((view, code, event) -> {
            if (code != android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) return false;
            if (action.isEnabled()) action.performClick();
            return true;
        });
        gap();
        layout.taskChoice(pv_places_scope, "searchScope", new String[] {s(pv_scope_nearby), s(pv_scope_city)},
            new String[] {"scope.nearby", "scope.city"}, search.scope, index -> {
                search.scope = index;
                search.edited(false);
                tools.replace(Page.MAP_SEARCH);
            });
        gap();
        InspectorInputField area;
        if (search.scope == 1) {
            area = input(pv_search_region, pv_place_city_hint, "search_region", search.city, value -> {
                search.city = value;
                search.edited(false);
            });
        } else {
            placeRow(pv_search_center, "searchCenter", search.center, place -> {
                search.center = place;
                search.edited(false);
            });
            gap();
            area = input(pv_search_radius, pv_search_radius, "searchRadius", search.radius, value -> {
                search.radius = value;
                search.edited(false);
            }).number(false, false, "m").validation(value ->
                    InspectorPlaceSearch.validRadius(value) ? null : s(pv_radius_positive));
            if (!search.radius.isEmpty()) area.validate();
        }
        InspectorViews ui = layout.u;
        LinearLayout domain = ui.row();
        domain.setGravity(Gravity.CENTER_VERTICAL);
        layout.page.removeView(area);
        layout.flexible(domain, area.embedded());
        View illustration = InspectorOptics.mark(ui, search.scope == 1 ? InspectorOptics.Mark.BLOCKS : InspectorOptics.Mark.RADIUS);
        LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(ui.dp(84), ui.dp(84));
        end.leftMargin = ui.dp(14);
        domain.addView(illustration, end);
        layout.page.addView(domain);
        gap();
        new InspectorPlaceCategory(layout, search, () -> tools.replace(Page.MAP_SEARCH)).render();
        action = layout.submit(pv_search_action, "run_places", () -> search.run(false));
        gap();
        resultView = layout.u.column();
        layout.page.addView(resultView);
        search.changed = () -> {
            if (tools.page == Page.MAP_SEARCH)
                renderResults(search, place -> {
                    try {
                        host.showWorkspacePoint(place.mapPoint(host.runtime), place.name, place.uid, place.address);
                    } catch (RuntimeException error) {
                        notice(error);
                    }
                });
        };
        search.changed.run();
    }
    void pickerPage() {
        InspectorPlace current = host.currentPlace(), picked = host.selectedPlace();
        if (current != null || picked != null) {
            LinearLayout quick = layout.panel();
            if (current != null)
                layout.row(quick, "pickerCurrent", s(pv_place_pick_current), current.detail(), R.drawable.pv_locate,
                    () -> choose(host.currentPlace(), true));
            if (picked != null)
                layout.row(quick, "pickerSelected", s(pv_place_pick_selected), picked.title(), R.drawable.pv_pin,
                    () -> choose(picked));
            gap();
        }
        layout.taskChoice(pv_place_source, "placeSource",
            new String[] {s(pv_place_by_name), s(pv_stars), s(pv_place_by_coordinate)},
            new String[] {"placeSource.search", "placeSource.stars", "placeSource.coordinate"}, draft.source, index -> {
                draft.source = index;
                if (picker != null) picker.close();
                tools.replace(Page.PLACE_PICKER);
            });
        gap();
        if (draft.source == 0) {
            input(pv_search_region, pv_place_city_hint, "pickerCity", picker.city, value -> {
                picker.city = value;
                picker.edited(true);
            });
            gap();
            input(pv_place_by_name, pv_place_input_hint, "pickerQuery", picker.term, value -> {
                picker.term = value;
                picker.edited(true);
            });
            gap();
            resultView = layout.u.column();
            layout.page.addView(resultView);
            action = layout.submit(pv_search_action, "pickerSearch", () -> picker.run(false));
            picker.changed = () -> {
                if (tools.page == Page.PLACE_PICKER && draft.source == 0)
                    renderResults(picker, this::choose);
            };
            picker.changed.run();
        } else if (draft.source == 1) {
            starQuery = "";
            starRows = layout.u.column();
            layout.page.addView(starRows);
            loadStars(false, true);
        } else {
            CoordinateSystem[] systems = {CoordinateSystem.WGS84, CoordinateSystem.GCJ02, CoordinateSystem.BD09LL};
            String[] names = Arrays.stream(systems).map(InspectorCoordinateText::systemName).toArray(String[] ::new);
            layout.choice(pv_coordinate_source_system, "pickerSystem", names,
                new String[] {"pickerSystem.wgs84", "pickerSystem.gcj02", "pickerSystem.bd09ll"},
                Arrays.asList(systems).indexOf(draft.system), index -> {
                    draft.system = systems[index];
                    updateCoordinate();
                });
            gap();
            input(pv_coord_input, pv_input_coordinate, "pickerCoordinate", draft.coordinate, value -> {
                draft.coordinate = value;
                updateCoordinate();
            });
            action = layout.submit(pv_confirm, "pickerConfirm", () -> {
                try {
                    choose(new InspectorPlace(InspectorCoordinateText.parse(draft.coordinate, draft.system)));
                } catch (RuntimeException error) {
                    notice(error);
                }
            });
            updateCoordinate();
        }
    }
    private void updateCoordinate() {
        if (action == null)
            return;
        try {
            InspectorCoordinateText.parse(draft.coordinate, draft.system);
            action.setEnabled(true);
        } catch (RuntimeException error) {
            action.setEnabled(false);
        }
    }
    private void renderResults(InspectorPlaceSearch state, Consumer<InspectorPlace> choose) {
        if (resultView == null)
            return;
        resultView.removeAllViews();
        action.setEnabled(state.valid());
        layout.surface.toolbarActions.loading(state.busy);
        if (state.busy)
            resultView.addView(new ProgressBar(host), layout.lp(28, 28));
        if (!state.error.isEmpty())
            resultView.addView(layout.text(state.error, 13, layout.u.bad, false));
        if (!state.rows.isEmpty()) {
            TextView count = layout.text(host.ui.s(pv_places_loaded, state.rows.size()), 12, layout.u.sub, true);
            count.setPadding(0, 0, 0, layout.u.dp(8));
            resultView.addView(count);
            LinearLayout group = layout.u.column();
            resultView.addView(group);
            for (int i = 0; i < state.rows.size(); i++) {
                InspectorPlaceSearch.Candidate row = state.rows.get(i);
                InspectorToolLayout.Row item = layout.row(group, "place" + i, row.title, state.detail(row), state == picker && row.place != null && row.place.id().equals(draft.selectedID) ? R.drawable.pv_check : R.drawable.pv_pin, () -> {
                    if (row.place != null)
                        choose.accept(row.place);
                    else {
                        state.term = row.title;
                        state.scope = 1;
                        state.edited(false);
                        state.run(false);
                    }
                });
                TextView ordinal = layout.text(String.format(java.util.Locale.ROOT, "%02d", i + 1), 14, layout.u.sub, false);
                ordinal.setTypeface(layout.u.numericSerif);
                ordinal.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
                ordinal.setPadding(0, 0, layout.u.dp(12), 0);
                item.view.addView(ordinal, 0);
            }
            if (state.more) {
                layout.gap(resultView, 12);
                layout.button(resultView, pv_places_more, "placesMore", 0, () -> state.run(true), false)
                    .setEnabled(!state.busy);
            }
        } else if (state.searched && !state.busy && state.error.isEmpty())
            resultView.addView(layout.text(s(pv_place_results_empty), 13, layout.u.sub, false));
        if (!state.error.isEmpty() && !state.technical.isEmpty()) {
            layout.gap(resultView, 12);
            layout.technical(resultView, state.technical, "queryTechnical");
        }
    }
    void distancePage() {
        LinearLayout a = layout.panel(), b = layout.panel();
        InspectorToolLayout.Row from = placeRow(a, pv_point_a, pv_point_a, "distanceFirst", () -> first,
                place -> { first = place; clearDistance(); });
        InspectorToolLayout.Row to = placeRow(b, pv_point_b, pv_point_b, "distanceSecond", () -> second,
                place -> { second = place; clearDistance(); });
        LinearLayout output = layout.u.column();
        layout.placePair(a, b, "distanceSwap", () -> {
            swapDrafts("distanceFirst", "distanceSecond");
            InspectorPlace saved = first;
            first = second;
            second = saved;
            showPlace(from, first);
            showPlace(to, second);
            clearDistance();
            output.removeAllViews();
        });
        layout.page.addView(output);
        layout.submit(pv_measure_distance, "measureDistance", () -> {
            try (MapUtilities utility = new MapUtilities(host, host.runtime)) {
                metres = utility.distanceMeters(resolved("distanceFirst", first).mapPoint(host.runtime),
                        resolved("distanceSecond", second).mapPoint(host.runtime));
                measureError = "";
            } catch (RuntimeException error) {
                metres = null;
                measureError = Objects.toString(error.getMessage(), error.getClass().getSimpleName());
            }
            renderDistance(output);
        }).setEnabled(first != null && second != null);
        renderDistance(output);
    }

    private void clearDistance() {
        metres = null;
        measureError = "";
    }

    private void renderDistance(LinearLayout output) {
        output.removeAllViews();
        if (metres != null) {
            layout.section(output, s(pv_straight_distance), "");
            TextView value = layout.text(host.fmt.distance(metres), 30, layout.u.ink, true);
            value.setTypeface(android.graphics.Typeface.MONOSPACE);
            value.setLetterSpacing(-.04f);
            value.setTag("puntivia.distanceResult");
            LinearLayout result = layout.panel(output);
            layout.readingFace(result);
            LinearLayout measure = layout.u.row();
            layout.flexible(measure, value);
            measure.addView(InspectorOptics.mark(layout.u, InspectorOptics.Mark.PATH), layout.u.square(68));
            result.addView(measure);
            layout.note(output, s(pv_distance_explanation));
        }
        if (!measureError.isEmpty())
            layout.note(output, measureError).setTextColor(layout.u.bad);
    }
    void starsPage() {
        input(pv_search_action, pv_star_search_hint, "starsSearch", starQuery, value -> {
            starQuery = value;
            loadStars(false, false);
        }).search();
        gap();
        starRows = layout.u.column();
        layout.page.addView(starRows);
        loadStars(false, false);
    }
    private void loadStars(boolean append, boolean pointsOnly) {
        if (append && starBusy)
            return;
        int token = ++starRevision;
        starBusy = true;
        host.stars().load(starQuery, append ? loadedStars.size() : 0, pointsOnly, (items, error) -> {
            if (token != starRevision)
                return;
            starBusy = false;
            if (starRows == null)
                return;
            if (error != null) {
                notice(error);
                return;
            }
            if (!append)
                loadedStars.clear();
            starMore = items.size() > 50;
            loadedStars.addAll(items.subList(0, Math.min(50, items.size())));
            renderStars(pointsOnly);
        });
    }
    private void renderStars(boolean pointsOnly) {
        starRows.removeAllViews();
        if (!pointsOnly) tools.maps.drawings.layersRow(layout.panel(starRows));
        if (loadedStars.isEmpty())
            starRows.addView(layout.text(s(pv_stars_empty), 13, layout.u.sub, false));
        LinearLayout group = loadedStars.isEmpty() ? starRows : layout.panel(starRows);
        for (int i = 0; i < loadedStars.size(); i++) {
            InspectorStars.Item item = loadedStars.get(i);
            InspectorToolLayout.Row row = layout.row(group, "star" + i, item.listTitle(),
                item.kind == 0 ? item.listDetail() : s(item.kind == 1 ? pv_line_shape : item.kind == 3 ? pv_circle_shape : pv_polygon_shape),
                0, () -> {
                    if (pointsOnly) {
                        InspectorPlace point = item.points.get(0);
                        choose(new InspectorPlace(point.point, item.title(), point.address, point.uid));
                    } else host.showStar(item, true);
                });
            layout.objectKind(row, item.kind);
            if (!pointsOnly) {
                row.hint(tools.maps.drawings.displayHint(row.hint.getText().toString(), item.display, item.kind, true));
                tools.maps.drawings.objectActions(row, "star." + item.id, item.display, item, i,
                    () -> loadStars(false,false), () -> renameStar(item),
                    () -> tools.maps.drawings.unstar(item, () -> loadStars(false,false)),
                    () -> tools.maps.drawings.confirmDeleteStar(item, () -> loadStars(false,false)));
            }
        }
        if (starMore) {
            layout.gap(starRows, 12);
            layout.button(starRows, pv_places_more, "starsMore", 0, () -> loadStars(true, pointsOnly), false);
        }
    }
    private void renameStar(InspectorStars.Item item) {
        tools.maps.drawings.renameStar(item,()->loadStars(false,false));
    }
    void leave() {
        search.close();
        if (picker != null) picker.close();
        starRevision++;
        starBusy = false;
        resultView = null;
        starRows = null;
        action = null;
    }
    void notice(Exception error) {
        host.notification.show(
            layout.surface.navigation, InspectorNotification.Kind.ERROR, InspectorPlace.clean(error.getMessage()));
    }
}
