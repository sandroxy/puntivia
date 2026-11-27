package com.sandrox.puntivia.map;

import com.baidu.mapapi.map.*;
import com.baidu.mapapi.map.track.TraceAnimationListener;
import com.baidu.mapapi.map.track.TraceOptions;
import com.baidu.mapapi.map.track.TraceOverlay;
import com.sandrox.puntivia.location.LocationProblem;
import java.util.LinkedHashMap;
import java.util.Objects;

/** Native renderers belong to one surface. Closing the surface releases its handles and draw callback. */
public final class MapRendering {
    private final PuntiviaMap owner;
    private final MapView view;
    private final LinkedHashMap<String, TraceOverlay> traces = new LinkedHashMap<>();
    private HeatMap heat;
    private HexagonMap hexagons;
    private TileOverlay tiles;

    MapRendering(PuntiviaMap owner, MapView view) { this.owner = owner; this.view = view; }
    /** Passing null restores the default loading grid. The host owns this descriptor. */
    public void loadingGrid(BitmapDescriptor image) { owner.requireOpen(); view.getMap().setMapBackgroundImage(image); }
    public void showInfoWindow(InfoWindow window, boolean replaceExisting) {
        owner.requireOpen(); view.getMap().showInfoWindow(Objects.requireNonNull(window), replaceExisting);
    }
    public void hideInfoWindow(InfoWindow window) {
        owner.requireOpen(); view.getMap().hideInfoWindow(Objects.requireNonNull(window));
    }
    public void overlaysBelowPlaces(boolean enabled) { owner.requireOpen(); view.getMap().setOverlayUnderPoi(enabled); }
    public void exchangeLayers(MapLayer first, MapLayer second) {
        owner.requireOpen(); view.getMap().switchLayerOrder(Objects.requireNonNull(first), Objects.requireNonNull(second));
    }
    public void heatmap(HeatMap value) {
        owner.requireOpen();
        if (heat == value) return;
        if (heat != null) heat.removeHeatMap();
        heat = value;
        if (value != null) view.getMap().addHeatMap(value);
    }
    public void animateHeatmap(boolean play) {
        owner.requireOpen();
        if (heat == null) throw new LocationProblem("missingLayer", "heatmap", "No heatmap is attached");
        if (play) view.getMap().startHeatMapFrameAnimation(); else view.getMap().stopHeatMapFrameAnimation();
    }
    public void heatmapFrame(int index) {
        owner.requireOpen();
        if (heat == null || index < 0) throw new IllegalArgumentException("An attached heatmap and a nonnegative frame index are required");
        view.getMap().setHeatMapFrameAnimationIndex(index);
    }
    public void hexagons(HexagonMap value) {
        owner.requireOpen();
        if (hexagons == value) return;
        if (hexagons != null) hexagons.remove();
        hexagons = value;
        if (value != null) view.getMap().addHexagonMap(value);
    }
    public void tiles(TileOverlayOptions options) {
        owner.requireOpen();
        if (tiles != null) { tiles.removeTileOverlay(); tiles = null; }
        if (options != null) {
            tiles = view.getMap().addTileLayer(options);
            if (tiles == null) throw new LocationProblem("providerFailed", "tiles", "Tile layer was declined");
        }
    }
    public TraceOverlay trace(String id, TraceOptions options, TraceAnimationListener listener) {
        owner.requireOpen();
        if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("A trace identifier is required");
        TraceOverlay next = view.getMap().addTraceOverlay(Objects.requireNonNull(options), listener);
        if (next == null) throw new LocationProblem("providerFailed", "trace", "Trace was declined");
        TraceOverlay old = traces.put(id, next);
        if (old != null) old.remove();
        return next;
    }
    public boolean removeTrace(String id) {
        owner.requireOpen();
        TraceOverlay old = traces.remove(id);
        if (old != null) old.remove();
        return old != null;
    }
    public boolean particle(ParticleEffectType type, boolean enabled) {
        owner.requireOpen();
        if (enabled) return view.getMap().showParticleEffectByType(type);
        view.getMap().closeParticleEffectByType(type);
        return true;
    }
    public void customStyle(MapCustomStyleOptions options, CustomMapStyleCallBack listener) {
        owner.requireOpen(); view.setMapCustomStyle(Objects.requireNonNull(options), listener);
    }
    public void enableCustomStyle(boolean value) { owner.requireOpen(); view.setMapCustomStyleEnable(value); }
    /** The SDK invokes this callback on its render thread. */
    public void drawFrame(BaiduMap.OnMapDrawFrameCallback callback) {
        owner.requireOpen(); view.getMap().setOnMapDrawFrameCallback(callback);
    }
    void dispose() {
        view.getMap().setOnMapDrawFrameCallback(null);
        if (tiles != null) tiles.removeTileOverlay();
        if (heat != null) heat.removeHeatMap();
        if (hexagons != null) hexagons.remove();
        for (TraceOverlay trace : traces.values()) trace.remove();
        traces.clear(); heat = null; hexagons = null; tiles = null;
    }
}
