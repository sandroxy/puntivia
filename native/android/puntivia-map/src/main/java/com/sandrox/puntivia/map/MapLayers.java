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
    private final MapView view;
    MapLayers(PuntiviaMap owner, MapView view) { this.owner = owner; this.view = view; }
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
