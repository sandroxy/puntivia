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
    final InspectorPlaceSearch search, picker;
    String pickerTitle = "";
    private Consumer<InspectorPlace> selection;
    private int source;
    private CoordinateSystem system;
    private String coordinate = "", starQuery = "";
    private InspectorPlace first, second;
    private Double metres;
    private String measureError = "";
    private InspectorStars.Item detail;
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
        picker = new InspectorPlaceSearch(host);
        system = host.runtime.coordinateSystem;
    }
    private String s(int key) {
        return layout.u.s(key);
    }
    void pick(String title, Consumer<InspectorPlace> callback) {
        pickerTitle = title;
        selection = callback;
        source = 0;
        coordinate = "";
        system = host.runtime.coordinateSystem;
        picker.term = "";
        picker.scope = 1;
        picker.edited(false);
        tools.open(Page.PLACE_PICKER);
    }
    private void choose(InspectorPlace place) {
        Consumer<InspectorPlace> selected = selection;
        selection = null;
        if (selected != null)
            selected.accept(place);
        tools.back();
    }
    void placeRow(int title, String id, InspectorPlace place, Consumer<InspectorPlace> callback) {
        layout.row(layout.panel(), id, s(title), place == null ? s(pv_place_choose) : place.title() + (place.detail().isEmpty() ? "" : "\n" + place.detail()),
            R.drawable.pv_chevron, () -> pick(s(title), callback));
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
        if (search.center == null)
            search.center = host.currentPlace();
        input(pv_search_term, pv_place_keyword_placeholder, "search_term", search.term, value -> {
            search.term = value;
            search.edited(false);
        });
        gap();
        layout.choice(pv_places_scope, "searchScope", new String[] {s(pv_scope_nearby), s(pv_scope_city)},
            new String[] {"scope.nearby", "scope.city"}, search.scope, index -> {
                search.scope = index;
                search.edited(false);
                tools.replace(Page.MAP_SEARCH);
            });
        gap();
        if (search.scope == 1)
            input(pv_search_region, pv_place_city_hint, "search_region", search.city, value -> {
                search.city = value;
                search.edited(false);
            });
        else {
            placeRow(pv_search_center, "searchCenter", search.center, place -> {
                search.center = place;
                search.edited(false);
            });
            gap();
            input(pv_search_radius, pv_search_radius, "searchRadius", search.radius, value -> {
                search.radius = value;
                search.edited(false);
            }).number(false, false, "m");
        }
        gap();
        String[] names = new String[InspectorPlaceSearch.CATEGORIES.length], ids = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = s(InspectorPlaceSearch.CATEGORIES[i]);
            ids[i] = "placeCategory" + i;
        }
        layout.choice(pv_place_category, "placeCategory", names, ids, search.category, index -> {
            search.category = index;
            search.edited(false);
        });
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
        layout.choice(pv_place_source, "placeSource",
            new String[] {s(pv_place_by_name), s(pv_stars), s(pv_place_by_coordinate)},
            new String[] {"placeSource.search", "placeSource.stars", "placeSource.coordinate"}, source, index -> {
                source = index;
                picker.close();
                tools.replace(Page.PLACE_PICKER);
            });
        gap();
        if (source == 0) {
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
            LinearLayout quick = layout.panel();
            InspectorPlace current = host.currentPlace(), picked = host.selectedPlace();
            if (current != null)
                layout.row(quick, "pickerCurrent", s(pv_place_pick_current), current.detail(), R.drawable.pv_locate,
                    () -> choose(current));
            if (picked != null)
                layout.row(quick, "pickerSelected", s(pv_place_pick_selected), picked.title(), R.drawable.pv_pin,
                    () -> choose(picked));
            gap();
            resultView = layout.u.column();
            layout.page.addView(resultView);
            action = layout.submit(pv_search_action, "pickerSearch", () -> picker.run(false));
            picker.changed = () -> {
                if (tools.page == Page.PLACE_PICKER && source == 0)
                    renderResults(picker, this::choose);
            };
            picker.changed.run();
        } else if (source == 1) {
            starQuery = "";
            starRows = layout.u.column();
            layout.page.addView(starRows);
            loadStars(false, true);
        } else {
            CoordinateSystem[] systems = {CoordinateSystem.WGS84, CoordinateSystem.GCJ02, CoordinateSystem.BD09LL};
            String[] names = Arrays.stream(systems).map(InspectorCoordinateText::systemName).toArray(String[] ::new);
            layout.choice(pv_coordinate_source_system, "pickerSystem", names,
                new String[] {"pickerSystem.wgs84", "pickerSystem.gcj02", "pickerSystem.bd09ll"},
                Arrays.asList(systems).indexOf(system), index -> {
                    system = systems[index];
                    updateCoordinate();
                });
            gap();
            input(pv_coord_input, pv_input_coordinate, "pickerCoordinate", coordinate, value -> {
                coordinate = value;
                updateCoordinate();
            });
            action = layout.submit(pv_confirm, "pickerConfirm", () -> {
                try {
                    choose(new InspectorPlace(InspectorCoordinateText.parse(coordinate, system)));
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
            InspectorCoordinateText.parse(coordinate, system);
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
            TextView count = layout.text(host.getString(pv_places_loaded, state.rows.size()), 12, layout.u.sub, true);
            count.setPadding(0, 0, 0, layout.u.dp(8));
            resultView.addView(count);
            LinearLayout group = layout.u.column();
            group.setBackground(layout.u.shape(layout.u.surface, 16, false));
            group.setClipToOutline(true);
            resultView.addView(group);
            for (int i = 0; i < state.rows.size(); i++) {
                InspectorPlaceSearch.Candidate row = state.rows.get(i);
                layout.row(group, "place" + i, row.title, state.detail(row), R.drawable.pv_pin, () -> {
                    if (row.place != null)
                        choose.accept(row.place);
                    else {
                        state.term = row.title;
                        state.scope = 1;
                        state.edited(false);
                        state.run(false);
                    }
                });
            }
            if (state.more) {
                layout.gap(resultView, 12);
                layout.button(resultView, pv_places_more, "placesMore", 0, () -> state.run(true), false)
                    .setEnabled(!state.busy);
            }
        } else if (state.searched && !state.busy && state.error.isEmpty())
            resultView.addView(layout.text(s(pv_place_results_empty), 13, layout.u.sub, false));
        if (!state.technical.isEmpty()) {
            TextView raw = layout.text(state.technical, 11, layout.u.muted, false);
            raw.setTag("puntivia.queryTechnical");
            layout.gap(resultView, 10);
            resultView.addView(raw);
        }
    }
    void distancePage() {
        placeRow(pv_point_a, "distanceFirst", first, place -> {
            first = place;
            metres = null;
            measureError = "";
        });
        gap();
        layout.button(layout.page, pv_swap_endpoints, "distanceSwap", 0, () -> {
            InspectorPlace saved = first;
            first = second;
            second = saved;
            metres = null;
            measureError = "";
            tools.replace(Page.TWO_POINT_DISTANCE);
        }, false);
        gap();
        placeRow(pv_point_b, "distanceSecond", second, place -> {
            second = place;
            metres = null;
            measureError = "";
        });
        layout
            .submit(pv_measure_distance, "measureDistance",
                () -> {
                    try (MapUtilities utility = new MapUtilities(host, host.runtime)) {
                        metres = utility.distanceMeters(first.mapPoint(host.runtime), second.mapPoint(host.runtime));
                        measureError = "";
                    } catch (RuntimeException error) {
                        metres = null;
                        measureError = error.getMessage();
                    }
                    tools.replace(Page.TWO_POINT_DISTANCE);
                })
            .setEnabled(first != null && second != null);
        if (metres != null) {
            layout.section(pv_straight_distance);
            TextView value = layout.text(host.fmt.distance(metres), 30, layout.u.ink, true);
            value.setFontFeatureSettings("tnum");
            value.setTag("puntivia.distanceResult");
            layout.page.addView(value);
            layout.note(s(pv_distance_explanation));
        }
        if (!measureError.isEmpty())
            layout.note(measureError);
    }
    void starsPage() {
        input(pv_stars, pv_star_search_hint, "starsSearch", starQuery, value -> {
            starQuery = value;
            loadStars(false, false);
        });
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
        if (loadedStars.isEmpty())
            starRows.addView(layout.text(s(pv_stars_empty), 13, layout.u.sub, false));
        for (int i = 0; i < loadedStars.size(); i++) {
            InspectorStars.Item item = loadedStars.get(i);
            layout.row(starRows, "star" + i, item.title(),
                item.kind == 0 ? item.detail()
                               : s(item.kind == 1 ? pv_line_shape : pv_polygon_shape) + " · "
                        + host.getString(pv_geometry_point_count, item.points.size()),
                R.drawable.pv_chevron, () -> {
                    if (pointsOnly) {
                        InspectorPlace point = item.points.get(0);
                        choose(new InspectorPlace(point.point, item.title(), point.address, point.uid));
                    } else {
                        detail = item;
                        tools.open(Page.STAR_DETAIL);
                    }
                });
        }
        if (starMore) {
            layout.gap(starRows, 12);
            layout.button(starRows, pv_places_more, "starsMore", 0, () -> loadStars(true, pointsOnly), false);
        }
    }
    void updatedStar(InspectorStars.Item item) {
        if (detail != null && detail.id.equals(item.id))
            detail = item;
    }
    void starDetail() {
        if (detail == null)
            return;
        layout.row(layout.panel(), "starIdentity", detail.title(), detail.detail(), 0, null);
        gap();
        layout.primary(layout.page, pv_star_show, "starShow", () -> host.showStar(detail, true));
        gap();
        layout.button(layout.page, pv_star_edit, "starEdit", 0, () -> tools.maps.editStar(detail), false);
        gap();
        layout.button(layout.page, pv_unstar, "starRemove", 0, () -> {
            InspectorDialog confirm = new InspectorDialog(layout.u);
            confirm.setTitle(pv_unstar);
            confirm.setMessage(s(pv_star_delete_confirm));
            confirm.setButton(android.content.DialogInterface.BUTTON_NEGATIVE, s(pv_cancel), false, null);
            confirm.setButton(android.content.DialogInterface.BUTTON_POSITIVE, s(pv_unstar), true,
                (dialog, which) -> host.stars().remove(detail, error -> {
                    if (error != null)
                        notice(error);
                    else {
                        tools.maps.detachStar(detail.id);
                        tools.back();
                    }
                }));
            confirm.show();
        }, false, true);
    }
    void leave() {
        search.close();
        picker.close();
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
