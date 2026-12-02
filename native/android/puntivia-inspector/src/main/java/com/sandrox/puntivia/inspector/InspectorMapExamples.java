package com.sandrox.puntivia.inspector;

import android.widget.LinearLayout;
import com.baidu.mapapi.favorite.FavoritePoiInfo;
import com.baidu.mapapi.map.HeatMap;
import com.baidu.mapapi.map.track.*;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.map.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorMapExamples {
    private final PuntiviaInspectorActivity host;
    private final InspectorMapLab page;
    private final InspectorToolLayout layout;
    private final PuntiviaMap map;
    private final Map<String, GeoPoint> points = new LinkedHashMap<>();
    private final Set<String> clusterIds = new HashSet<>();
    private MapUtilities utilities;
    private boolean clustering, active = true;
    private int gridZoom = -1, generation;
    private String favoriteId;
    InspectorMapExamples(PuntiviaInspectorActivity host, InspectorMapLab page, InspectorToolLayout layout, PuntiviaMap map) {
        this.host = host; this.page = page; this.layout = layout; this.map = map;
    }
    private void seed() {
        points.clear();
        for (int i = 0; i < 12; i++) points.put("p" + i, page.example((i / 4) * .00065 + (i % 4) * .000003, (i / 4) * .0013 + (i % 4) * .000005));
    }
    void menu() {
        layout.section(pv_map_assets);
        LinearLayout render = layout.panel();
        page.drawingAction(render, pv_map_check_grid, () -> { seed(); clear(); clustering = true; focus(); updateGrid(); });
        page.drawingAction(render, pv_map_heat_toggle, () -> {
            seed(); clear();
            map.rendering.heatmap(new HeatMap.Builder().data(coordinates()).build());
            focus(); page.exampleStatus(host.ui.s(pv_map_heat) + " · " + points.size());
        });
        page.drawingAction(render, pv_map_run_trace, this::showTrace);
        page.drawingAction(render, pv_map_hide_render, () -> { clear(); page.exampleStatus(host.ui.s(pv_map_hide_render)); });
        layout.section(pv_map_utilities);
        LinearLayout tools = layout.panel();
        page.action(tools, pv_map_measure, this::measure);
        page.action(tools, pv_map_favorites, () -> page.exampleStatus(host.ui.s(pv_map_favorites) + " · " + utilities().favorites().size()));
        page.action(tools, pv_map_store_point, this::save);
        page.action(tools, pv_map_delete_saved, () -> {
            boolean removed = favoriteId != null && utilities().removeFavorite(favoriteId);
            if (removed) favoriteId = null;
            page.exampleStatus(host.ui.s(pv_map_delete_saved) + " · " + removed);
        });
    }
    private MapUtilities utilities() {
        if (utilities == null) utilities = new MapUtilities(host, host.runtime);
        return utilities;
    }
    private void focus() { map.moveCamera(points.get("p5"), 16f, null, false); host.stageWorkspace(points.get("p5"), 16f); }
    private List<LatLng> coordinates() {
        List<LatLng> out = new ArrayList<>();
        for (GeoPoint point : points.values()) out.add(new LatLng(point.latitude, point.longitude));
        return out;
    }
    void cameraChanged() {
        if (active && clustering && map.isReady() && gridZoom != (int)Math.floor(map.zoomLevel())) updateGrid();
    }
    private void updateGrid() {
        gridZoom = (int)Math.floor(map.zoomLevel());
        for (String id : clusterIds) map.objects.remove(id);
        clusterIds.clear();
        List<PointClusters.Cluster> clusters = PointClusters.group(points, gridZoom, 52);
        for (PointClusters.Cluster group : clusters) {
            String id = "group-" + group.id;
            map.objects.text(id, group.center, String.valueOf(group.members.size()), host.ui.accent, 18, 6);
            clusterIds.add(id);
        }
        page.exampleStatus(host.ui.s(pv_map_data_points) + " · " + points.size() + "\n" + host.ui.s(pv_map_groups_count) + " · " + clusters.size());
    }
    private void showTrace() {
        seed(); clear(); int attempt = generation;
        map.rendering.trace("reference", new TraceOptions().points(coordinates()).color(host.ui.accent).width(host.ui.dp(4))
                .animate(true).animationTime(2200), new TraceAnimationListener() {
            public void onTraceAnimationUpdate(float progress) {}
            public void onTraceUpdatePosition(LatLng point) {}
            public void onTraceAnimationFinish() {
                host.runOnUiThread(() -> { if (active && generation == attempt) page.exampleStatus(host.ui.s(pv_map_finish_trace)); });
            }
        });
        focus(); page.exampleStatus(host.ui.s(pv_map_trace) + " · " + points.size());
    }
    void clear() {
        generation++; clustering = false; gridZoom = -1;
        for (String id : clusterIds) map.objects.remove(id);
        clusterIds.clear(); map.rendering.removeTrace("reference"); map.rendering.heatmap(null);
    }
    private void measure() {
        MapUtilities tools = utilities();
        GeoPoint a = page.example(0, 0), b = page.example(.01, 0), c = page.example(0, .01);
        List<GeoPoint> triangle = Arrays.asList(a, b, c);
        page.exampleStatus(host.ui.s(pv_distance_m) + " · " + Math.round(tools.distanceMeters(a,b))
                + "\n" + host.ui.s(pv_map_area_m2) + " · " + Math.round(tools.areaSquareMeters(triangle))
                + "\n" + host.ui.s(pv_map_contains) + " · " + tools.contains(triangle, page.example(.002,.002)));
    }
    private void save() {
        seed();
        if (favoriteId != null && utilities().favorite(favoriteId) != null) { page.exampleStatus(favoriteId); return; }
        String name = "Puntivia " + UUID.randomUUID().toString().substring(0, 8);
        GeoPoint p = points.get("p0");
        int result = utilities().addFavorite(new FavoritePoiInfo().poiName(name).pt(new LatLng(p.latitude, p.longitude)));
        for (FavoritePoiInfo item : utilities().favorites()) if (name.equals(item.getPoiName())) favoriteId = item.getID();
        page.exampleStatus(host.ui.s(pv_map_store_point) + " · " + result + (favoriteId == null ? "" : " · " + favoriteId));
    }
    void close() {
        active = false; generation++;
        if (utilities != null) utilities.close();
        // The map releases its owned drawings, trace and heatmap when the page closes.
    }
}
