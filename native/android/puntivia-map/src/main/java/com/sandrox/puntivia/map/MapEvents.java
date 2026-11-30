package com.sandrox.puntivia.map;

import android.view.MotionEvent;
import com.baidu.mapapi.map.*;
import com.baidu.mapapi.map.bmsdk.ui.BaseUI;
import com.baidu.mapapi.model.LatLng;

/** Additional native events. The SDK determines callback threads; MotionEvent is valid only during the callback. */
public final class MapEvents {
    public enum Phase { START, CHANGE, FINISH }
    public interface Listener {
        default void onDoubleTap(LatLng point) {}
        default void onTouch(MotionEvent event) {}
        default void onCamera(Phase phase, MapStatus status, Integer reason) {}
        default void onRenderFinished() {}
        default void onIndoor(boolean inside, MapBaseIndoorMapInfo info) {}
        default void onMarkerDrag(String id, Marker marker, Phase phase) {}
        default boolean onMultiPoint(String id, MultiPoint layer, MultiPointItem item) { return false; }
        default void onRichView(String id, Marker marker, BaseUI child) {}
        default void onBuildingAnimationFinished(String id, Building building) {}
        default void onHeatmapFrame(int frame) {}
        default boolean onLocationClick() { return false; }
        default void onLocationMode(MyLocationConfiguration.LocationMode mode) {}
    }

    private static final Listener EMPTY = new Listener() {};
    private final PuntiviaMap owner;
    private final BaiduMap map;
    private volatile Listener listener = EMPTY;
    private volatile boolean closed;

    MapEvents(PuntiviaMap owner, BaiduMap map) {
        this.owner = owner;
        this.map = map;
        map.setOnMapDoubleClickListener(point -> { if (!closed) listener.onDoubleTap(point); });
        map.setOnMapTouchListener(event -> { if (!closed) listener.onTouch(event); });
        map.setOnMapRenderCallbadk(() -> { if (!closed) listener.onRenderFinished(); });
        map.setOnBaseIndoorMapListener((inside, info) -> { if (!closed) listener.onIndoor(inside, info); });
        map.setOnMarkerDragListener(new BaiduMap.OnMarkerDragListener() {
            public void onMarkerDragStart(Marker marker) { drag(marker, Phase.START); }
            public void onMarkerDrag(Marker marker) { drag(marker, Phase.CHANGE); }
            public void onMarkerDragEnd(Marker marker) { drag(marker, Phase.FINISH); }
        });
        map.setOnMultiPointClickListener((layer, item) -> !closed && listener.onMultiPoint(owner.objects.id(layer), layer, item));
        map.setOnMarkerWithBaseUIClickListener(new BaiduMap.OnMarkerWithBaseUIClickListener() {
            public void onMarkerClick(Marker marker) { onMarkerClick(marker, null); }
            public void onMarkerClick(Marker marker, BaseUI child) {
                if (!closed) listener.onRichView(owner.objects.id(marker), marker, child);
            }
        });
        map.setOn3DBuildingListener(building -> { if (!closed) listener.onBuildingAnimationFinished(owner.objects.id(building), building); });
        map.setOnHeatMapDrawFrameCallBack(frame -> { if (!closed) listener.onHeatmapFrame(frame); });
        map.setOnMyLocationClickListener(() -> !closed && listener.onLocationClick());
        map.setOnLocationModeChangeListener(mode -> { if (!closed) listener.onLocationMode(mode); });
    }

    public void setListener(Listener listener) {
        owner.requireOpen();
        this.listener = listener == null ? EMPTY : listener;
    }

    void camera(Phase phase, MapStatus status, Integer reason) {
        if (!closed) listener.onCamera(phase, status, reason);
    }

    private void drag(Marker marker, Phase phase) {
        if (!closed) listener.onMarkerDrag(owner.objects.id(marker), marker, phase);
    }

    void close() {
        closed = true;
        listener = EMPTY;
        map.setOnMapDoubleClickListener(null);
        map.setOnMapTouchListener(null);
        map.setOnMapRenderCallbadk(null);
        map.setOnBaseIndoorMapListener(null);
        map.setOnMarkerDragListener(null);
        map.setOnMultiPointClickListener(null);
        map.setOnMarkerWithBaseUIClickListener(null);
        map.setOn3DBuildingListener(null);
        map.setOnHeatMapDrawFrameCallBack(null);
        map.setOnMyLocationClickListener(null);
        map.setOnLocationModeChangeListener(null);
    }
}
