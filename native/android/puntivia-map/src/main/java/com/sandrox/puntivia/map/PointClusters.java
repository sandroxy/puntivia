package com.sandrox.puntivia.map;

import com.sandrox.puntivia.location.GeoPoint;
import java.util.*;

/** A world-anchored Mercator grid. Panning a view keeps the same members at the same zoom. */
public final class PointClusters {
    private PointClusters() {}
    public static final class Cluster {
        public final String id;
        public final List<String> members;
        public final GeoPoint center;
        private Cluster(String id, List<String> members, Map<String, GeoPoint> values) {
            this.id = id;
            this.members = Collections.unmodifiableList(members);
            GeoPoint first = values.get(members.get(0));
            double latitude = 0, longitudeOffset = 0;
            for (String key : members) {
                GeoPoint point = values.get(key);
                latitude += point.latitude;
                longitudeOffset += (point.longitude - first.longitude + 540) % 360 - 180;
            }
            double longitude = (first.longitude + longitudeOffset / members.size() + 540) % 360 - 180;
            center = new GeoPoint(latitude / members.size(), longitude, first.coordinateSystem);
        }
    }
    /** Cell size uses logical pixels in a 256-unit world tile. The host selects its grouping threshold. */
    public static List<Cluster> group(Map<String, GeoPoint> points, double zoom, double cellSize) {
        if (!Double.isFinite(zoom) || zoom < 0 || zoom > 24 || !Double.isFinite(cellSize) || cellSize < 1)
            throw new IllegalArgumentException("Expected zoom in [0, 24] and cell size of at least one logical pixel");
        long count = Math.max(1L, (long)Math.ceil(Math.scalb(256d, (int)Math.floor(zoom)) / cellSize));
        Map<String, List<String>> buckets = new TreeMap<>();
        for (String id : new TreeSet<>(points.keySet())) {
            if (id.trim().isEmpty()) throw new IllegalArgumentException("A point identifier is required");
            GeoPoint p = Objects.requireNonNull(points.get(id));
            double latitude = Math.toRadians(Math.max(-85.05112878, Math.min(85.05112878, p.latitude)));
            long column = (long)Math.floor((p.longitude + 180) / 360 * count + .5) % count;
            double y = (1 - Math.log(Math.tan(Math.PI / 4 + latitude / 2)) / Math.PI) / 2;
            long row = Math.max(0, Math.min(count - 1, (long)Math.floor(y * count)));
            String cell = p.coordinateSystem.identifier + "/" + count + "/" + column + "/" + row;
            buckets.computeIfAbsent(cell, ignored -> new ArrayList<>()).add(id);
        }
        List<Cluster> clusters = new ArrayList<>();
        for (Map.Entry<String, List<String>> cell : buckets.entrySet())
            clusters.add(new Cluster(cell.getKey(), cell.getValue(), points));
        return Collections.unmodifiableList(clusters);
    }
}
