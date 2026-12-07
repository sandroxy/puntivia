package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.Locale;

/** Human-facing pairs use longitude,latitude; named storage and native arguments retain their order. */
final class InspectorCoordinateText {
    private InspectorCoordinateText() {}
    static String systemName(CoordinateSystem system) {
        switch (system) {
            case GCJ02: return "GCJ-02";
            case BD09LL: return "BD-09LL";
            case WGS84: return "WGS-84";
        }
        throw new IllegalArgumentException("Unknown coordinate system: " + system);
    }
    static String systemName(String identifier) {
        for (CoordinateSystem system : CoordinateSystem.values())
            if (system.identifier.equalsIgnoreCase(identifier)) return systemName(system);
        return identifier;
    }
    static String format(GeoPoint point) { return String.format(Locale.ROOT, "%.8f,%.8f", point.longitude, point.latitude); }
    static GeoPoint parse(String text, CoordinateSystem system) {
        String[] pair = text.replace('，', ',').split(",", -1);
        if (pair.length != 2) throw new IllegalArgumentException("Expected longitude,latitude");
        return new GeoPoint(Double.parseDouble(pair[1].trim()), Double.parseDouble(pair[0].trim()), system);
    }
}
