package com.sandrox.puntivia.map;

import com.sandrox.puntivia.location.CoordinateSystem;
import com.sandrox.puntivia.location.GeoPoint;
import java.util.*;

/** A world-anchored Mercator grid that keeps its membership when the camera pans. */
public final class PointClusters {
    private PointClusters() {}
    public static final class Cluster {
        public final String id;
        public final List<String> members;
        public final GeoPoint center;
        private Cluster(String id, Bucket bucket) {
            this.id = id;
            members = Collections.unmodifiableList(bucket.ids);
            double longitude = (bucket.anchor.longitude + bucket.longitudeOffset / members.size() + 540) % 360 - 180;
            center = new GeoPoint(bucket.latitude / members.size(), longitude, bucket.anchor.coordinateSystem);
        }
    }
    private static final class Projected {
        final String id;
        final GeoPoint point;
        final double x, y;
        Projected(String id, GeoPoint point) {
            if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("A point identifier is required");
            this.id = id; this.point = Objects.requireNonNull(point);
            double latitude = Math.toRadians(Math.max(-85.05112878, Math.min(85.05112878, point.latitude)));
            x = (point.longitude + 180) / 360;
            y = (1 - Math.log(Math.tan(Math.PI / 4 + latitude / 2)) / Math.PI) / 2;
        }
    }
    private static final class Bucket {
        final List<String> ids = new ArrayList<>();
        final GeoPoint anchor;
        double latitude, longitudeOffset;
        Bucket(GeoPoint first) { anchor = first; }
        void add(Projected value) {
            ids.add(value.id);
            latitude += value.point.latitude;
            longitudeOffset += (value.point.longitude - anchor.longitude + 540) % 360 - 180;
        }
    }
    /** Build once per immutable dataset, off the UI thread. Each zoom query may run independently. */
    public static final class Index {
        private final List<Projected> values;
        public Index(Map<String, GeoPoint> points) {
            values = new ArrayList<>(points.size());
            points.forEach((id, point) -> values.add(new Projected(id, point)));
            values.sort(Comparator.comparing(p -> p.id));
        }
        /** Cell size is measured in logical pixels of a 256-unit world tile. */
        public List<Cluster> group(double zoom, double cellSize) {
            if (!Double.isFinite(zoom) || zoom < 0 || zoom > 24 || !Double.isFinite(cellSize) || cellSize < 1)
                throw new IllegalArgumentException("Expected zoom in [0, 24] and cell size of at least one logical pixel");
            long count = Math.max(1L, (long)Math.ceil(Math.scalb(256d, (int)Math.floor(zoom)) / cellSize));
            EnumMap<CoordinateSystem, Map<Long, Bucket>> grids = new EnumMap<>(CoordinateSystem.class);
            for (Projected item : values) {
                long column = (long)Math.floor(item.x * count + .5) % count;
                long row = Math.max(0, Math.min(count - 1, (long)Math.floor(item.y * count)));
                long key = column << 32 | row;
                Map<Long, Bucket> grid = grids.computeIfAbsent(item.point.coordinateSystem, ignored -> new HashMap<>());
                Bucket bucket = grid.get(key);
                if (bucket == null) { bucket = new Bucket(item.point); grid.put(key, bucket); }
                bucket.add(item);
            }
            List<Cluster> clusters = new ArrayList<>();
            grids.forEach((system, cells) -> cells.forEach((packed, bucket) -> {
                String cell = system.identifier + "/" + count + "/" + (packed >>> 32) + "/" + (packed & 0xffffffffL);
                clusters.add(new Cluster(cell, bucket));
            }));
            clusters.sort(Comparator.comparing(group -> group.id));
            return Collections.unmodifiableList(clusters);
        }
    }
    public static List<Cluster> group(Map<String, GeoPoint> points, double zoom, double cellSize) {
        return new Index(points).group(zoom, cellSize);
    }
}
