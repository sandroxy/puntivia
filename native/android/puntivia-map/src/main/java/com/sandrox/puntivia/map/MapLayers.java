package com.sandrox.puntivia.map;

import com.baidu.mapapi.map.*;
import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Changes only the named option of this map view. Omitted options retain the supplier's initialization. */
public final class MapLayers {
    public enum Option { SCROLL, ZOOM, ROTATE, TILT, COMPASS, SCALE, BUILDINGS, TRAFFIC, PLACES, INDOOR }
    public static final class IndoorFloor {
        public final String buildingId, displayedFloor;
        public final List<String> availableFloors;
        IndoorFloor(MapBaseIndoorMapInfo info) {
            buildingId = info.getID(); displayedFloor = info.getCurFloor();
            availableFloors = info.getFloors() == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(info.getFloors()));
        }
    }
    private final PuntiviaMap owner;
    private final MapSurface view;
    MapLayers(PuntiviaMap owner, MapSurface view) { this.owner = owner; this.view = view; }

    public void urbanHeatmap(boolean enabled) { owner.requireOpen(); view.getMap().setBaiduHeatMapEnabled(enabled); }
    public void blankBackground(int color) { owner.requireOpen(); view.getMap().setMapBackgroundColor(color); }
    public void trafficColors(int smooth, int slow, int congested, int severe) {
        owner.requireOpen();
        view.getMap().setCustomTrafficColor(smooth, slow, congested, severe);
    }
    public void customTrafficColors(boolean enabled) { owner.requireOpen(); view.getMap().setCustomTrafficColorEnable(enabled); }
    /** Configures the SDK gesture settings without replacing any map event listener. */
    public void gestures(java.util.function.Consumer<UiSettings> configure) {
        owner.requireOpen();
        java.util.Objects.requireNonNull(configure).accept(view.getMap().getUiSettings());
    }
    public void logo(com.baidu.mapapi.map.LogoPosition position) { owner.requireOpen(); view.logo(java.util.Objects.requireNonNull(position)); }
    public void scalePosition(android.graphics.Point position) { owner.requireOpen(); view.scalePosition(java.util.Objects.requireNonNull(position)); }
    public void zoomPosition(android.graphics.Point position) { owner.requireOpen(); view.zoomPosition(java.util.Objects.requireNonNull(position)); }
    public int mapLevel() { owner.requireOpen(); return view.mapLevel(); }
    public void compass(android.graphics.Point position, android.graphics.Bitmap image) {
        owner.requireOpen();
        view.getMap().setCompassPosition(java.util.Objects.requireNonNull(position));
        if (image != null) view.getMap().setCompassIcon(image);
    }
    public void poiCategory(com.baidu.mapapi.map.PoiTagType category, boolean enabled) {
        owner.requireOpen(); view.getMap().setPoiTagEnable(java.util.Objects.requireNonNull(category), enabled);
    }
    public boolean poiCategory(com.baidu.mapapi.map.PoiTagType category) {
        owner.requireOpen(); return view.getMap().getPoiTagEnable(java.util.Objects.requireNonNull(category));
    }
    public void set(Option option, boolean value) {
        owner.requireOpen();
        BaiduMap map = view.getMap();
        UiSettings gestures = map.getUiSettings();
        switch (option) {
            case SCROLL: gestures.setScrollGesturesEnabled(value); break;
            case ZOOM: gestures.setZoomGesturesEnabled(value); break;
            case ROTATE: gestures.setRotateGesturesEnabled(value); break;
            case TILT: gestures.setOverlookingGesturesEnabled(value); break;
            case COMPASS: gestures.setCompassEnabled(value); break;
            case SCALE: view.showScaleControl(value); break;
            case BUILDINGS: map.setBuildingsEnabled(value); break;
            case TRAFFIC: map.setTrafficEnabled(value); break;
            case PLACES: map.showMapPoi(value); break;
            case INDOOR: map.setIndoorEnable(value); break;
        }
    }
    /** null means that the linked map exposes no getter for the enable switch. */
    public Boolean value(Option option) {
        owner.requireOpen();
        BaiduMap map = view.getMap();
        UiSettings g = map.getUiSettings();
        switch (option) {
            case SCROLL: return g.isScrollGesturesEnabled();
            case ZOOM: return g.isZoomGesturesEnabled();
            case ROTATE: return g.isRotateGesturesEnabled();
            case TILT: return g.isOverlookingGesturesEnabled();
            case COMPASS: return g.isCompassEnabled();
            case SCALE: return view.isShowScaleControl();
            case BUILDINGS: return map.isBuildingsEnabled();
            case TRAFFIC: return map.isTrafficEnabled();
            case PLACES: return map.isShowMapPoi();
            default: return null;
        }
    }
    public IndoorFloor indoorFloor() {
        owner.requireOpen();
        MapBaseIndoorMapInfo value = view.getMap().getFocusedBaseIndoorMapInfo();
        return value == null ? null : new IndoorFloor(value);
    }
    public String switchFloor(String buildingId, String floor) {
        owner.requireOpen();
        return view.getMap().switchBaseIndoorMapFloor(floor, buildingId).name();
    }
}
