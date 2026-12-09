package com.sandrox.puntivia.inspector;

import android.widget.*;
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
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private PuntiviaSearch service;
    private Subscription request;
    private TextView outcome, submitButton;
    private InspectorToolLayout.Row operationRow, codeRow;
    private boolean pending;
    private EditText city, term, coordinate, building;
    InspectorGuideSearch(PuntiviaInspectorActivity host, InspectorToolLayout layout) {
        this.host = host;
        this.layout = layout;
    }
    void clear() {
        if(pending && outcome!=null)outcome.setText(pv_query_cancelled);
        pending=false;
        if(submitButton!=null)submitButton.setEnabled(true);
        if (request != null)
            request.close();
        if (service != null)
            service.close();
        service = null;
        request = null;
    }
    void show(String preset) {
        layout.section(pv_guide_input);
        LinearLayout box = layout.panel();
        layout.pad(box, 14, 10);
        term = city = coordinate = building = null;
        switch (preset) {
            case "aoi":
            case "pickup":
            case "building":
                GeoPoint point = host.displayedFix() == null ? null : host.displayedFix().coordinate;
                coordinate = field(box, pv_coord_input, point == null ? "" : InspectorCoordinateText.format(point));
                layout.note(InspectorCoordinateText.systemName(host.runtime.coordinateSystem));
                break;
            case "weather":
                term = field(box, pv_district_code, "");
                break;
            case "bus":
                term = field(box, pv_line_uid, "");
                break;
            case "indoorPoi":
                building = field(box, pv_building_uid, "");
                term = field(box, pv_search_term, "");
                break;
            default:
                city = field(box, pv_search_region, "");
                term = field(box, pv_search_term, "");
        }
        layout.gap(layout.page, 16);
        submitButton = layout.primary(layout.page, pv_submit_query, "guide.query", () -> {
            if (!host.runtime.hasConsent()) {
                host.accessAction();
                return;
            }
            boolean valid = true;
            for (EditText input : new EditText[]{city, term, coordinate, building}) {
                if (input == null) continue;
                if (input.getText().toString().trim().isEmpty()) { input.setError(layout.u.s(pv_input_required)); valid = false; }
                else valid &= InspectorInputField.validate(input);
            }
            if (!valid) return;
            try {
                if (service == null)
                    service = new PuntiviaSearch(host, host.runtime);
                run(preset);
            } catch (LocationProblem e) {
                pending=false;submitButton.setEnabled(true);outcome.setText(host.fmt.problem(e));
            } catch (IllegalArgumentException e) {
                pending=false;submitButton.setEnabled(true);outcome.setText(pv_apply_error);
            }
        });
        layout.section(pv_query_result);
        outcome = layout.receipt(layout.u.s(pv_recent_none), "guide.receipt");
        LinearLayout facts=layout.panel();
        codeRow=layout.row(facts,"guide.code",layout.u.s(pv_query_provider_code),"",0,null);
        operationRow=layout.row(facts,"guide.operation",layout.u.s(pv_query_operation),"",0,null);
    }
    private EditText field(LinearLayout group, int label, String initial) {
        if (group.getChildCount() > 0) layout.gap(group, 12);
        group.setBackground(null); group.setClipToOutline(false); group.setPadding(0, 0, 0, 0);
        InspectorInputField field = InspectorInputField.named(layout.u, label);
        EditText input = field.edit; input.setText(initial);
        String fieldName = input.getResources().getResourceEntryName(label).substring("pv_".length());
        input.setTag("puntivia.guide." + fieldName);
        group.addView(field);
        return input;
    }
    private static String value(EditText input) {
        String text = input.getText().toString().trim();
        if (text.isEmpty())
            throw new IllegalArgumentException();
        return text;
    }
    private void run(String preset) {
        LatLng point = null;
        if (coordinate != null) {
            GeoPoint p = InspectorLocationServices.parse(value(coordinate), host.runtime.coordinateSystem);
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
        return rows == null ? "—" : layout.u.s(pv_native_result_count) + " · " + rows.size();
    }
    private <T extends SearchResult> void submit(PuntiviaSearch.Query<T> query, Function<T, String> describe) {
        if (request != null)
            request.close();
        pending=true;submitButton.setEnabled(false);outcome.setText(pv_query_loading);operationRow.value(query.operation);codeRow.value(layout.u.s(pv_field_absent));
        request = service.submit(query, 30000, new PuntiviaSearch.Listener<T>() {
            public void onResult(T result) {
                pending=false;submitButton.setEnabled(true);String text = describe.apply(result);codeRow.value(String.valueOf(result.error));
                outcome.setText(text == null || text.isEmpty() ? layout.u.s(pv_field_absent) : text);
            }
            public void onError(LocationProblem error) {
                pending=false;submitButton.setEnabled(true);outcome.setText(host.fmt.problem(error));
            }
        });
    }
}
