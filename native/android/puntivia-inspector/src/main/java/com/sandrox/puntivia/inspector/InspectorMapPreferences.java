package com.sandrox.puntivia.inspector;

import android.content.SharedPreferences;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import java.util.HashMap;
import java.util.Map;

/** Standalone choices persist. Embedded panels keep preferences local to their own lifecycle. */
final class InspectorMapPreferences {
    static final String STORAGE = "puntivia.inspector.map";
    private final SharedPreferences storage;
    private final Map<String, Object> values = new HashMap<>();
    InspectorMapPreferences(SharedPreferences storage) {
        this.storage = storage;
        if (storage != null) values.putAll(storage.getAll());
    }
    float zoom() { return values.containsKey("zoom") ? ((Number) values.get("zoom")).floatValue() : 19f; }
    PuntiviaMap.Basemap basemap() {
        Object saved = values.get("basemap");
        if (saved != null) return PuntiviaMap.Basemap.valueOf((String) saved);
        // Read the previous two-choice storage until the user next confirms a basemap.
        return Boolean.TRUE.equals(values.get("satellite")) ? PuntiviaMap.Basemap.SATELLITE : PuntiviaMap.Basemap.STANDARD;
    }
    enum Detail {
        TAP_ZOOM("tapZoom", true), TWO_TOUCH_ZOOM("twoTouchZoom", true), HOLD_ZOOM("holdZoom", false), URBAN_HEAT("urbanHeat", false);
        final String id; final boolean preferred;
        Detail(String id, boolean preferred) { this.id = id; this.preferred = preferred; }
        void apply(PuntiviaMap map, boolean enabled) {
            if (this == URBAN_HEAT) map.layers.urbanHeatmap(enabled);
            else map.layers.gestures(g -> {
                switch (this) {
                    case TAP_ZOOM: g.setDoubleClickZoomEnabled(enabled); break;
                    case TWO_TOUCH_ZOOM: g.setTwoTouchClickZoomEnabled(enabled); break;
                    case HOLD_ZOOM: g.setDoubleClickMoveZoomEnable(enabled); break;
                    default: throw new AssertionError(this);
                }
            });
        }
    }
    boolean enabled(Detail detail) { return values.containsKey(detail.id) ? (Boolean) values.get(detail.id) : detail.preferred; }
    void setDetail(Detail detail, boolean enabled, PuntiviaMap map) {
        if (map != null) detail.apply(map, enabled);
        values.put(detail.id, enabled); save();
    }
    static final String[] TRAFFIC_COLORS = {"#50D27D", "#FFD046", "#E72110", "#B4170A"};
    boolean customTraffic() { return Boolean.TRUE.equals(values.get("customTraffic")); }
    String[] trafficColors() {
        String[] colors = TRAFFIC_COLORS.clone();
        for (int i = 0; i < colors.length; i++) if (values.containsKey("trafficColor" + i)) colors[i] = (String) values.get("trafficColor" + i);
        return colors;
    }
    static boolean validColor(String value) { return value.matches("#[0-9a-fA-F]{6}"); }
    private static void applyTraffic(PuntiviaMap map, boolean enabled, String[] colors) {
        if (enabled) map.layers.trafficColors(android.graphics.Color.parseColor(colors[0]), android.graphics.Color.parseColor(colors[1]),
            android.graphics.Color.parseColor(colors[2]), android.graphics.Color.parseColor(colors[3]));
        map.layers.customTrafficColors(enabled);
    }
    void setTraffic(boolean enabled, String[] colors, PuntiviaMap map) {
        if (colors.length != 4) throw new IllegalArgumentException("trafficColors");
        if (enabled) for (String color : colors) if (!validColor(color)) throw new IllegalArgumentException("trafficColor");
        if (map != null) applyTraffic(map, enabled, colors);
        values.put("customTraffic", enabled);
        if (enabled) for (int i = 0; i < colors.length; i++) values.put("trafficColor" + i, colors[i].toUpperCase(java.util.Locale.ROOT));
        save();
    }
    boolean[] poiCategories() {
        com.baidu.mapapi.map.PoiTagType[] types = com.baidu.mapapi.map.PoiTagType.values();
        boolean[] result = new boolean[types.length];
        for (int i = 0; i < types.length; i++) result[i] = !Boolean.FALSE.equals(values.get("poi." + types[i].name()));
        return result;
    }
    private static void applyPoi(PuntiviaMap map, boolean[] categories) {
        com.baidu.mapapi.map.PoiTagType[] types = com.baidu.mapapi.map.PoiTagType.values();
        map.layers.poiCategory(types[0], categories[0]);
        if (categories[0]) for (int i = 1; i < types.length; i++) map.layers.poiCategory(types[i], categories[i]);
    }
    void setPoi(boolean[] categories, PuntiviaMap map) {
        com.baidu.mapapi.map.PoiTagType[] types = com.baidu.mapapi.map.PoiTagType.values();
        if (categories.length != types.length) throw new IllegalArgumentException("poiCategories");
        if (map != null) applyPoi(map, categories);
        for (int i = 0; i < types.length; i++) values.put("poi." + types[i].name(), categories[i]);
        save();
    }
    boolean hasCenter() { return values.containsKey("latitude"); }
    boolean matchesPreferred() {
        if (zoom() != 19f || basemap() != PuntiviaMap.Basemap.STANDARD || hasCenter() || customTraffic()) return false;
        for (MapLayers.Option option : MapLayers.Option.values()) if (enabled(option) != preferred(option)) return false;
        for (Detail detail : Detail.values()) if (enabled(detail) != detail.preferred) return false;
        for (boolean category : poiCategories()) if (!category) return false;
        return java.util.Arrays.equals(trafficColors(), TRAFFIC_COLORS);
    }
    GeoPoint center() {
        if (!hasCenter()) return null;
        try {
            return new GeoPoint(Double.parseDouble((String) values.get("latitude")),
                Double.parseDouble((String) values.get("longitude")), CoordinateSystem.valueOf((String) values.get("system")));
        } catch (RuntimeException error) {
            throw new LocationProblem("invalidCoordinate", "initialCamera", error.getMessage());
        }
    }
    GeoPoint startupCenter(PuntiviaLocation runtime) {
        GeoPoint point = center();
        if (point == null) return null;
        CoordinateSystem expected = runtime.mapPoint(point.latitude, point.longitude).coordinateSystem;
        if (point.coordinateSystem != expected) point = CoordinateTransforms.convert(point, expected, runtime.operations.covers(point) ? CoordinateTransforms.Region.DOMESTIC : CoordinateTransforms.Region.OVERSEAS);
        runtime.requireSupportedPoint(point);
        return point;
    }
    static boolean preferred(MapLayers.Option option) {
        return option != MapLayers.Option.TRAFFIC && option != MapLayers.Option.INDOOR;
    }
    boolean enabled(MapLayers.Option option) {
        Object stored = values.get(option.name());
        return stored == null ? preferred(option) : (Boolean) stored;
    }
    void setZoom(float value) {
        if (!Float.isFinite(value) || value < 4 || value > 22) throw new IllegalArgumentException("zoom");
        values.put("zoom", value); save();
    }
    void setCenter(GeoPoint value) {
        if (value == null) { values.remove("latitude"); values.remove("longitude"); values.remove("system"); }
        else {
            values.put("latitude", Double.toString(value.latitude)); values.put("longitude", Double.toString(value.longitude));
            values.put("system", value.coordinateSystem.name());
        }
        save();
    }
    void setBasemap(PuntiviaMap.Basemap value, PuntiviaMap map) {
        if (map != null) map.setBasemap(value);
        values.put("basemap", value.name()); values.remove("satellite"); save();
    }
    void setLayer(MapLayers.Option option, boolean value, PuntiviaMap map) {
        if (map != null) map.layers.set(option, value);
        values.put(option.name(), value); save();
    }
    void apply(PuntiviaMap map) {
        map.setBasemap(basemap());
        for (MapLayers.Option option : MapLayers.Option.values()) map.layers.set(option, enabled(option));
        for (Detail detail : Detail.values()) detail.apply(map, enabled(detail));
        applyTraffic(map, customTraffic(), trafficColors()); applyPoi(map, poiCategories());
    }
    void restore(PuntiviaMap map) {
        if (map != null) {
            map.setBasemap(PuntiviaMap.Basemap.STANDARD);
            for (MapLayers.Option option : MapLayers.Option.values()) map.layers.set(option, preferred(option));
            for (Detail detail : Detail.values()) detail.apply(map, detail.preferred);
            applyTraffic(map, false, TRAFFIC_COLORS); applyPoi(map, new boolean[]{true, true, true, true});
        }
        clear();
    }
    void clear() { values.clear(); if (storage != null) storage.edit().clear().apply(); }
    private void save() {
        if (storage == null) return;
        SharedPreferences.Editor edit = storage.edit().clear();
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            Object value = entry.getValue();
            if (value instanceof Boolean) edit.putBoolean(entry.getKey(), (Boolean) value);
            else if (value instanceof Float) edit.putFloat(entry.getKey(), (Float) value);
            else edit.putString(entry.getKey(), (String) value);
        }
        edit.apply();
    }
}
