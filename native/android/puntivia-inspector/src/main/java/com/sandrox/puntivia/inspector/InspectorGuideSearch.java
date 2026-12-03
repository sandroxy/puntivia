package com.sandrox.puntivia.inspector;

import android.widget.*;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.aoi.*;
import com.baidu.mapapi.search.building.*;
import com.baidu.mapapi.search.busline.*;
import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.district.*;
import com.baidu.mapapi.search.geocode.*;
import com.baidu.mapapi.search.poi.*;
import com.baidu.mapapi.search.sug.*;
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
    private TextView outcome;
    private EditText city, term, coordinate, building;
    InspectorGuideSearch(PuntiviaInspectorActivity host, InspectorToolLayout layout) {
        this.host = host;
        this.layout = layout;
    }
    void clear() {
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
            case "reverse":
            case "aoi":
            case "pickup":
            case "building":
                GeoPoint point = host.displayedFix() == null ? null : host.displayedFix().coordinate;
                coordinate = field(box, pv_coord_input, point == null ? "" : point.latitude + ", " + point.longitude);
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
        layout.button(layout.page, pv_submit_query, "guide.query", R.drawable.pv_locate, () -> {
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
                outcome.setText(host.fmt.problem(e));
            } catch (IllegalArgumentException e) {
                outcome.setText(pv_apply_error);
            }
        }, false);
        layout.section(pv_provider_receipt);
        outcome = layout.receipt(layout.u.s(pv_recent_none), "guide.receipt");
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
            case "reverse":
                submit(MapQueries.reverseAddress(new ReverseGeoCodeOption().location(point)), r -> r.getAddress());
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
            case "suggest":
                submit(MapQueries.suggestions(new SuggestionSearchOption().city(value(city)).keyword(value(term))),
                        r -> {
                            List<String> names = new ArrayList<>();
                            if (r.getAllSuggestions() != null)
                                for (SuggestionResult.SuggestionInfo item : r.getAllSuggestions())
                                    if (item.getKey() != null)
                                        names.add(item.getKey());
                            return android.text.TextUtils.join("\n", names);
                        });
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
        outcome.setText(pv_request_pending);
        request = service.submit(query, 30000, new PuntiviaSearch.Listener<T>() {
            public void onResult(T result) {
                String text = describe.apply(result);
                outcome.setText(
                        query.operation + " · " + result.error + "\n" + (text == null || text.isEmpty() ? "—" : text));
            }
            public void onError(LocationProblem error) {
                outcome.setText(host.fmt.problem(error));
            }
        });
    }
}
