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
    boolean satellite() { return Boolean.TRUE.equals(values.get("satellite")); }
    boolean hasCenter() { return values.containsKey("latitude"); }
    boolean matchesPreferred() {
        if (zoom() != 19f || satellite() || hasCenter()) return false;
        for (MapLayers.Option option : MapLayers.Option.values()) if (enabled(option) != preferred(option)) return false;
        return true;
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
        if (point.coordinateSystem != expected) point = runtime.operations.convert(point, expected);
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
        if (!Float.isFinite(value) || value < 4 || value > 21) throw new IllegalArgumentException("zoom");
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
    void setSatellite(boolean value, PuntiviaMap map) {
        if (map != null) map.setBasemap(value ? PuntiviaMap.Basemap.SATELLITE : PuntiviaMap.Basemap.STANDARD);
        values.put("satellite", value); save();
    }
    void setLayer(MapLayers.Option option, boolean value, PuntiviaMap map) {
        if (map != null) map.layers.set(option, value);
        values.put(option.name(), value); save();
    }
    void apply(PuntiviaMap map) {
        map.setBasemap(satellite() ? PuntiviaMap.Basemap.SATELLITE : PuntiviaMap.Basemap.STANDARD);
        for (MapLayers.Option option : MapLayers.Option.values()) map.layers.set(option, enabled(option));
    }
    void restore(PuntiviaMap map) {
        if (map != null) {
            map.setBasemap(PuntiviaMap.Basemap.STANDARD);
            for (MapLayers.Option option : MapLayers.Option.values()) map.layers.set(option, preferred(option));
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
