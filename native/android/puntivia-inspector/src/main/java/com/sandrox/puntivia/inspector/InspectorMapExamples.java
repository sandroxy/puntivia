package com.sandrox.puntivia.inspector;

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
    private boolean clustering, active = true;
    private int gridZoom = -1, generation;
    String activeOperation, message = "";
    InspectorMapExamples(PuntiviaInspectorActivity host, InspectorMapLab page, InspectorToolLayout layout, PuntiviaMap map) {
        this.host = host; this.page = page; this.layout = layout; this.map = map;
    }
    private void seed() {
        points.clear();
        for (int i = 0; i < 12; i++) points.put("p" + i, page.example((i / 4) * .00065 + (i % 4) * .000003, (i / 4) * .0013 + (i % 4) * .000005));
    }
    private void status(String value) { message = value; page.exampleStatus(value); }
    void run(String operation) {
        if(operation.equals("end")){clear();status("");return;}
        seed();clear();
        switch(operation){
            case "cluster": clustering=true;focus();updateGrid();break;
            case "heat":showHeat();focus();status(host.ui.s(pv_map_data_points)+" · "+points.size());break;
            case "trace":showTrace();break;
            default:throw new IllegalArgumentException("Unknown rendering sample");
        }
        activeOperation=operation;
    }
    private void focus() { host.stageWorkspace(points.get("p5"), 16f); }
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
        status(host.ui.s(pv_map_data_points) + " · " + points.size() + "\n" + host.ui.s(pv_map_groups_count) + " · " + clusters.size());
    }
    private void showHeat() { map.rendering.heatmap(new HeatMap.Builder().data(coordinates()).build()); }
    void reviewing(boolean active) {
        if ("heat".equals(activeOperation)) {
            if (active) map.rendering.heatmap(null); else showHeat();
        } else if ("trace".equals(activeOperation)) {
            if (active) { generation++; map.rendering.removeTrace("reference"); }
            else drawTrace(false);
        }
    }
    private void showTrace() {
        drawTrace(true);
        focus(); status(host.ui.s(pv_map_trace) + " · " + points.size());
    }
    private void drawTrace(boolean animate) {
        int attempt = generation;
        map.rendering.trace("reference", new TraceOptions().points(coordinates()).color(host.ui.accent).width(host.ui.dp(4))
                .animate(animate).animationTime(2200), new TraceAnimationListener() {
            public void onTraceAnimationUpdate(float progress) {}
            public void onTraceUpdatePosition(LatLng point) {}
            public void onTraceAnimationFinish() {
                host.runOnUiThread(() -> { if (active && generation == attempt) status(host.ui.s(pv_map_finish_trace)); });
            }
        });
    }
    void clear() {
        generation++; clustering = false; gridZoom = -1; activeOperation=null;
        for (String id : clusterIds) map.objects.remove(id);
        clusterIds.clear(); map.rendering.removeTrace("reference"); map.rendering.heatmap(null);
    }
    void close() {
        active = false; generation++;
        // The map releases its owned drawings, trace and heatmap when the page closes.
    }
}
