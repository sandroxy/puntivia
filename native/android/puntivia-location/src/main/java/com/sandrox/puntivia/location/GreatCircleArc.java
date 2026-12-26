package com.sandrox.puntivia.location;

/** A minor arc in the local frame (start, forward, normal). All distances use GeoPoint's sphere. */
final class GreatCircleArc {
    static final double RADIUS = 6_371_008.8;
    private static final double ANGULAR_EPSILON = 1e-14;
    private final GeoPoint from, to;
    private final Vector start, forward;
    final double length;

    static final class Vector {
        final double x, y, z;
        Vector(double x, double y, double z) { this.x = x; this.y = y; this.z = z; }
        static Vector of(GeoPoint point) {
            double lat = Math.toRadians(point.latitude), lon = Math.toRadians(point.longitude);
            return new Vector(Math.cos(lat) * Math.cos(lon), Math.cos(lat) * Math.sin(lon), Math.sin(lat));
        }
        double dot(Vector b) { return x * b.x + y * b.y + z * b.z; }
        Vector cross(Vector b) { return new Vector(y*b.z - z*b.y, z*b.x - x*b.z, x*b.y - y*b.x); }
    }

    GreatCircleArc(GeoPoint from, GeoPoint to) {
        this.from = from;
        this.to = to;
        start = Vector.of(from);
        Vector end = Vector.of(to), normal = start.cross(end);
        double sine = Math.sqrt(normal.dot(normal)), cosine = start.dot(end);
        if (sine <= ANGULAR_EPSILON) {
            if (cosine < 0) throw new LocationProblem("ambiguousArc", "geometry", "Antipodes need an intermediate point");
            length = 0;
            forward = null;
        } else {
            length = RADIUS * Math.atan2(sine, cosine);
            forward = new Vector(normal.x / sine, normal.y / sine, normal.z / sine).cross(start);
        }
    }

    GeoPoint point(double metres) {
        if (metres <= 0) return from;
        if (metres >= length) return to;
        double a = Math.cos(metres / RADIUS), b = Math.sin(metres / RADIUS);
        double x = a*start.x + b*forward.x, y = a*start.y + b*forward.y, z = a*start.z + b*forward.z;
        return new GeoPoint(Math.toDegrees(Math.atan2(z, Math.hypot(x, y))),
                Math.toDegrees(Math.atan2(y, x)), from.coordinateSystem);
    }

    // Squared chord length orders distances on a sphere without converting the foot
    // of each perpendicular back to latitude and longitude.
    double squaredChord(Vector sample, double metres, Vector end) {
        double x,y,z;
        if (metres<=0) {
            x=start.x; y=start.y; z=start.z;
        } else if (metres>=length) {
            x=end.x; y=end.y; z=end.z;
        } else {
            double a=Math.cos(metres/RADIUS), b=Math.sin(metres/RADIUS);
            x=a*start.x+b*forward.x;
            y=a*start.y+b*forward.y;
            z=a*start.z+b*forward.z;
        }
        x-=sample.x; y-=sample.y; z-=sample.z;
        return x*x+y*y+z*z;
    }

    // At the pole of this great circle every station is equally close.
    double along(Vector target) {
        if (length == 0) return 0;
        double a = start.dot(target), b = forward.dot(target);
        if (Math.hypot(a, b) <= ANGULAR_EPSILON) return Double.NaN;
        double metres = RADIUS * Math.atan2(b, a);
        if (Math.abs(metres) <= RADIUS * ANGULAR_EPSILON) return 0;
        if (Math.abs(metres - length) <= RADIUS * ANGULAR_EPSILON) return length;
        if (metres < 0) return metres + Math.PI * RADIUS < length / 2 ? length : 0;
        return Math.min(metres, length);
    }

    double offset(GeoPoint target, Vector vector) {
        double along = along(vector);
        return Double.isNaN(along) ? Math.PI * RADIUS / 2 : target.distanceTo(point(along));
    }
}
