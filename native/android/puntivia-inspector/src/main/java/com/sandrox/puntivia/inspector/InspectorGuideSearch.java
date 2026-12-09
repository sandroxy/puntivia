package com.sandrox.puntivia.inspector;

import android.widget.*;
import android.view.View;
import android.text.Editable;
import android.text.TextWatcher;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.aoi.*;
import com.baidu.mapapi.search.building.*;
import com.baidu.mapapi.search.busline.*;
import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.district.*;
import com.baidu.mapapi.search.poi.*;
import com.baidu.mapapi.search.recommendstop.*;
import com.baidu.mapapi.search.weather.*;
import com.sandrox.puntivia.map.*;
import com.sandrox.puntivia.location.*;
import java.util.*;
import java.util.function.Function;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorGuideSearch {
    private static final class Draft {
        String city = "", term = "", building = "", result = "", operation = "";
        InspectorPlace place;
        boolean failed;
    }
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final Map<String, Draft> drafts = new HashMap<>();
    private PuntiviaSearch service;
    private Subscription request;
    private InspectorToolLayout.Row outcome;
    private LinearLayout resultBlock, diagnostics;
    private TextView submitButton;
    private boolean pending;
    private int generation;
    private String preset;
    private Draft draft;
    private EditText city, term, building;
    InspectorGuideSearch(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host; this.tools = tools; this.layout = layout;
    }
    void clear() {
        ++generation;
        if (pending && draft != null) draft.result = layout.u.s(pv_query_cancelled);
        pending = false;
        if (request != null) request.close();
        if (service != null) service.close();
        service = null; request = null;
        update();
    }
    private void edited() {
        clear(); draft.result = ""; draft.operation = ""; draft.failed = false; update();
    }
    private boolean needsPoint() { return Arrays.asList("aoi", "building", "pickup").contains(preset); }
    private void update() {
        if (draft == null) return;
        if (outcome != null) outcome.name.setText(draft.result);
        if (resultBlock != null) resultBlock.setVisibility(draft.result.isEmpty() ? View.GONE : View.VISIBLE);
        if (diagnostics != null) {
            diagnostics.removeAllViews();
            diagnostics.setVisibility(draft.failed && !draft.operation.isEmpty() ? View.VISIBLE : View.GONE);
            if (draft.failed && !draft.operation.isEmpty()) {
                layout.section(diagnostics, layout.u.s(pv_history_technical), "");
                layout.row(layout.panel(diagnostics), "guide.operation", layout.u.s(pv_query_operation), draft.operation, 0, null);
            }
        }
        if (submitButton != null) {
            boolean valid = needsPoint() ? draft.place != null : !draft.term.trim().isEmpty();
            if (city != null) valid &= !draft.city.trim().isEmpty();
            if (building != null) valid &= !draft.building.trim().isEmpty();
            submitButton.setEnabled(valid && !pending);
            submitButton.setText(pending ? pv_query_loading : pv_submit_query);
        }
    }
    void show(String preset) {
        this.preset = preset; draft = drafts.computeIfAbsent(preset, key -> new Draft());
        outcome = null; resultBlock = null; diagnostics = null; submitButton = null;
        term = city = building = null;
        layout.section(pv_guide_input);
        if (needsPoint()) {
            tools.places.placeRow(pv_sample_point, "guide." + preset, draft.place, place -> { draft.place = place; edited(); });
        } else {
            LinearLayout box = layout.u.column(); layout.page.addView(box);
            if (preset.equals("district")) city = field(box, pv_search_region, draft.city, value -> draft.city = value);
            if (preset.equals("indoorPoi")) building = field(box, pv_building_uid, draft.building, value -> draft.building = value);
            term = field(box, preset.equals("weather") ? pv_district_code : preset.equals("bus") ? pv_line_uid : pv_search_term,
                draft.term, value -> draft.term = value);
        }
        layout.gap(layout.page, 16);
        submitButton = layout.primary(layout.page, pv_submit_query, "guide.query", () -> {
            if (!host.runtime.hasConsent()) { host.accessAction(); return; }
            for (EditText input : new EditText[]{city, term, building}) {
                if (input != null && !InspectorInputField.validate(input)) return;
            }
            try {
                if (service == null) service = new PuntiviaSearch(host, host.runtime);
                run(preset);
            } catch (LocationProblem error) { pending = false; draft.failed = true; draft.result = host.fmt.problem(error); update(); }
            catch (IllegalArgumentException error) { pending = false; draft.failed = true; draft.result = error.getMessage() == null ? error.toString() : error.getMessage(); update(); }
        });
        resultBlock = layout.u.column(); layout.page.addView(resultBlock);
        layout.section(resultBlock, layout.u.s(pv_query_result), "");
        outcome = layout.row(layout.panel(resultBlock), "guide.receipt", "", "", 0, null);
        diagnostics = layout.u.column(); layout.page.addView(diagnostics);
        update();
    }
    private EditText field(LinearLayout group, int label, String initial, java.util.function.Consumer<String> change) {
        if (group.getChildCount() > 0) layout.gap(group, 14);
        InspectorInputField field = InspectorInputField.named(layout.u, label);
        EditText input = field.edit; input.setText(initial);
        input.setTag("puntivia.guide." + input.getResources().getResourceEntryName(label).substring(3));
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void afterTextChanged(Editable value) { change.accept(value.toString()); edited(); }
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
        });
        group.addView(field); return input;
    }
    private static String value(EditText input) { return input.getText().toString().trim(); }
    private void run(String preset) {
        LatLng point = null;
        if (draft.place != null) {
            GeoPoint p = tools.places.resolved("guide." + preset, draft.place).mapPoint(host.runtime);
            point = new LatLng(p.latitude, p.longitude);
        }
        switch (preset) {
            case "aoi":
                submit(MapQueries.areaOfInterest(
                               new AoiSearchOption().setLatLngList(new ArrayList<>(Collections.singletonList(point)))),
                        r -> count(r.getAoiList()));
                break;
            case "building":
                submit(MapQueries.building(new BuildingSearchOption().setLatLng(point)),
                        r -> count(r.getBuildingList()));
                break;
            case "pickup":
                submit(MapQueries.pickupPoints(new RecommendStopSearchOption().location(point)),
                        r -> count(r.getRecommendStopInfoList()));
                break;
            case "weather":
                submit(MapQueries.weather(new WeatherSearchOption().districtID(value(term))),
                        r -> count(r.getForecasts()));
                break;
            case "district":
                submit(MapQueries.district(new DistrictSearchOption().cityName(value(city)).districtName(value(term))),
                        r -> r.getCityName());
                break;
            case "bus":
                submit(MapQueries.busLine(new BusLineSearchOption().uid(value(term))), r -> r.getBusLineName());
                break;
            case "indoorPoi": {
                PoiIndoorOption options = new PoiIndoorOption();
                options.bid = value(building);
                options.wd = value(term);
                submit(MapQueries.indoorPlaces(options), r -> count(r.getArrayPoiInfo()));
                break;
            }
            default:
                submit(MapQueries.placesInCity(new PoiCitySearchOption().city(value(city)).keyword(value(term))),
                        r -> count(r.getAllPoi()));
        }
    }
    private String count(List<?> rows) {
        return rows == null ? layout.u.s(pv_field_absent) : layout.u.s(pv_native_result_count) + " · " + rows.size();
    }
    private <T extends SearchResult> void submit(PuntiviaSearch.Query<T> query, Function<T, String> describe) {
        if (request != null) request.close();
        final int current = ++generation;
        final Draft submitted = draft;
        pending = true; draft.failed = false; draft.operation = query.operation; draft.result = layout.u.s(pv_query_loading); update();
        request = service.submit(query, 30000, new PuntiviaSearch.Listener<T>() {
            public void onResult(T result) {
                if (current != generation) return;
                pending = false;
                String text = describe.apply(result);
                submitted.result = text == null || text.isEmpty() ? layout.u.s(pv_field_absent) : text;
                update();
            }
            public void onError(LocationProblem error) {
                if (current != generation) return;
                pending = false; submitted.failed = true; submitted.result = host.fmt.problem(error); update();
            }
        });
    }
}
