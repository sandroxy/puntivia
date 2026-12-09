package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.MapUtilities;
import java.util.Locale;

/** Cache one selected geometry, not location observations or containment decisions. */
final class InspectorRegionGeometry {
    private static String signature;
    private static double cachedArea;
    private static String lengthSignature;
    private static double cachedLength;
    static double length(InspectorDrawing.Shape shape) {
        String key = signature(shape);
        if (!key.equals(lengthSignature)) {
            double total = 0;
            for (int i = 1; i < shape.points.size(); i++) total += shape.points.get(i - 1).distanceTo(shape.points.get(i));
            lengthSignature = key; cachedLength = total;
        }
        return cachedLength;
    }
    static String signature(InspectorDrawing.Shape shape) {
        StringBuilder key = new StringBuilder(shape.type + ":" + shape.radiusMeters);
        for (GeoPoint point : shape.points)
            key.append(';')
                .append(point.coordinateSystem)
                .append(':')
                .append(point.longitude)
                .append(',')
                .append(point.latitude);
        return key.toString();
    }
    static String area(PuntiviaInspectorActivity host, InspectorDrawing.Shape shape) {
        String key = signature(shape);
        if (!key.equals(signature)) {
            if (shape.type == 3)
                cachedArea = Math.PI * shape.radiusMeters * shape.radiusMeters;
            else
                try (MapUtilities tools = new MapUtilities(host, host.runtime)) {
                    cachedArea = tools.areaSquareMeters(shape.points);
                }
            signature = key;
        }
        return String.format(Locale.getDefault(), "%.1f m²", cachedArea);
    }
    static boolean contains(
        PuntiviaInspectorActivity host, InspectorDrawing.Shape shape, InspectorPlace place) {
        GeoPoint point = CoordinateTransforms.convert(place.point, shape.points.get(0).coordinateSystem,
            host.runtime.operations.covers(place.point) ? CoordinateTransforms.Region.DOMESTIC
                                                        : CoordinateTransforms.Region.OVERSEAS);
        host.runtime.requireSupportedPoint(point);
        host.runtime.requireSupportedPoint(shape.points.get(0));
        try (MapUtilities tools = new MapUtilities(host, host.runtime)) {
            // The native Android circle helper accepts integral metres. Keep fractional radii exact locally.
            if (shape.type == 3)
                return shape.points.get(0).distanceTo(point) <= shape.radiusMeters;
            return tools.contains(shape.points, point);
        }
    }
}
