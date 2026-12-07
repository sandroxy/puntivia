package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

import android.os.*;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.search.core.*;
import com.baidu.mapapi.search.poi.*;
import com.baidu.mapapi.search.sug.*;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import java.util.*;

/** One revision owns its query, pages and results. Editing or leaving cancels late callbacks. */
final class InspectorPlaceSearch {
    static final int[] CATEGORIES = {pv_category_all, pv_category_food, pv_category_hotel, pv_category_shopping,
        pv_category_sight, pv_category_transport};
    static final String[] TAGS = {"", "美食", "酒店", "购物", "旅游景点", "交通设施"};
    static final class Candidate {
        final String title, address, id;
        final InspectorPlace place;
        Candidate(String title, String address, String id, InspectorPlace place) {
            this.title = title;
            this.address = address;
            this.id = id;
            this.place = place;
        }
    }
    final PuntiviaInspectorActivity host;
    String term = "", city = "", radius = "2000", error = "", technical = "";
    int scope, category;
    InspectorPlace center;
    boolean busy, searched, more;
    final List<Candidate> rows = new ArrayList<>();
    Runnable changed = () -> {};
    private PuntiviaSearch service;
    private Subscription request;
    private int revision, nextPage;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable delay;
    InspectorPlaceSearch(PuntiviaInspectorActivity host) {
        this.host = host;
        if (host.inspectedAddress() != null)
            city = InspectorPlace.clean(host.inspectedAddress().city);
    }
    boolean valid() {
        return !term.trim().isEmpty() && (scope == 1 ? !city.trim().isEmpty() : center != null && radiusValue() > 0);
    }
    private int radiusValue() {
        try {
            return Integer.parseInt(radius);
        } catch (NumberFormatException error) {
            return 0;
        }
    }
    void close() {
        revision++;
        if (delay != null)
            handler.removeCallbacks(delay);
        delay = null;
        if (request != null)
            request.close();
        request = null;
        if (service != null)
            service.close();
        service = null;
        busy = false;
    }
    void edited(boolean suggest) {
        close();
        rows.clear();
        searched = false;
        more = false;
        error = "";
        technical = "";
        nextPage = 0;
        changed.run();
        if (suggest && !term.trim().isEmpty() && !city.trim().isEmpty()) {
            delay = this::suggest;
            handler.postDelayed(delay, 350);
        }
    }
    private void failed(Exception error) {
        busy = false;
        this.error = host.ui.s(pv_query_failed);
        technical = error instanceof LocationProblem ? host.fmt.problem((LocationProblem) error)
                                                     : InspectorPlace.clean(error.getMessage());
        changed.run();
    }
    private void suggest() {
        try {
            close();
            service = new PuntiviaSearch(host, host.runtime);
            int token = revision;
            busy = true;
            changed.run();
            request = service.submit(
                MapQueries.suggestions(new SuggestionSearchOption().city(city.trim()).keyword(term.trim())), 30000,
                new PuntiviaSearch.Listener<SuggestionResult>() {
                    public void onResult(SuggestionResult result) {
                        if (token != revision)
                            return;
                        busy = false;
                        searched = true;
                        rows.clear();
                        if (result.error == SearchResult.ERRORNO.RESULT_NOT_FOUND) {
                            more = false;
                            technical = result.error.toString();
                            changed.run();
                            return;
                        }
                        if (result.error != SearchResult.ERRORNO.NO_ERROR) {
                            error = host.ui.s(pv_query_failed);
                            technical = result.error.toString();
                            changed.run();
                            return;
                        }
                        try {
                            if (result.getAllSuggestions() != null)
                                for (SuggestionResult.SuggestionInfo item : result.getAllSuggestions()) {
                                    String name = InspectorPlace.clean(item.getKey()),
                                           address = InspectorPlace.clean(item.getAddress());
                                    InspectorPlace place =
                                        item.getPt() != null && !InspectorPlace.clean(item.getUid()).isEmpty()
                                        ? new InspectorPlace(
                                              service.coordinateOf(item.getPt()), name, address, item.getUid())
                                        : null;
                                    rows.add(new Candidate(name, address, "suggest" + rows.size(), place));
                                }
                            changed.run();
                        } catch (RuntimeException failure) {
                            failed(failure);
                        }
                    }
                    public void onError(LocationProblem error) {
                        if (token == revision)
                            failed(error);
                    }
                });
        } catch (RuntimeException error) {
            failed(error);
        }
    }
    void run(boolean append) {
        if (!valid() || busy)
            return;
        try {
            close();
            int token = revision, page = append ? nextPage : 0;
            if (!append) {
                rows.clear();
                nextPage = 0;
                more = false;
            }
            busy = true;
            searched = true;
            error = "";
            technical = "";
            changed.run();
            service = new PuntiviaSearch(host, host.runtime);
            PuntiviaSearch.Query<PoiResult> query;
            if (scope == 1)
                query = MapQueries.placesInCity(new PoiCitySearchOption()
                        .city(city.trim())
                        .keyword(term.trim())
                        .cityLimit(true)
                        .tag(TAGS[category])
                        .pageCapacity(20)
                        .pageNum(page));
            else {
                GeoPoint point = center.mapPoint(host.runtime);
                query = MapQueries.nearbyPlaces(new PoiNearbySearchOption()
                        .location(new LatLng(point.latitude, point.longitude))
                        .keyword(term.trim())
                        .radius(radiusValue())
                        .radiusLimit(true)
                        .tag(TAGS[category])
                        .pageCapacity(20)
                        .pageNum(page));
            }
            request = service.submit(query, 30000, new PuntiviaSearch.Listener<PoiResult>() {
                public void onResult(PoiResult result) {
                    if (token != revision)
                        return;
                    busy = false;
                    technical = query.operation + " · " + result.error;
                    if (result.error == SearchResult.ERRORNO.RESULT_NOT_FOUND) {
                        more = false;
                        changed.run();
                        return;
                    }
                    if (result.error != SearchResult.ERRORNO.NO_ERROR) {
                        error = host.ui.s(pv_query_failed);
                        changed.run();
                        return;
                    }
                    try {
                        Set<String> seen = new HashSet<>();
                        for (Candidate old : rows) seen.add(old.id);
                        if (result.getAllPoi() != null)
                            for (PoiInfo item : result.getAllPoi()) {
                                if (item.location == null)
                                    continue;
                                InspectorPlace place = new InspectorPlace(
                                    service.coordinateOf(item.location), item.name, item.address, item.uid);
                                if (seen.add(place.id()))
                                    rows.add(new Candidate(place.title(), place.detail(), place.id(), place));
                            }
                        nextPage = page + 1;
                        more = nextPage < result.getTotalPageNum();
                        changed.run();
                    } catch (RuntimeException failure) {
                        failed(failure);
                    }
                }
                public void onError(LocationProblem error) {
                    if (token == revision)
                        failed(error);
                }
            });
        } catch (RuntimeException error) {
            failed(error);
        }
    }
    String detail(Candidate row) {
        if (scope != 0 || center == null || row.place == null)
            return row.address;
        try {
            double distance = center.mapPoint(host.runtime).distanceTo(row.place.mapPoint(host.runtime));
            return (row.address.isEmpty() ? "" : row.address + " · ")
                + host.getString(pv_places_distance, host.fmt.distance(distance));
        } catch (RuntimeException error) {
            return row.address;
        }
    }
}
