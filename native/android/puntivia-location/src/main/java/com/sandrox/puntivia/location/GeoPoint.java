package com.sandrox.puntivia.location;

import java.util.Objects;

public final class GeoPoint {
    public final double latitude;
    public final double longitude;
    public final CoordinateSystem coordinateSystem;

    /** Great-circle surface distance in metres using the IUGG mean Earth radius. */
    public double distanceTo(GeoPoint other) {
        if (coordinateSystem != other.coordinateSystem)
            throw new LocationProblem("coordinateSystemMismatch", "distance", "Use the same coordinate system for both points");
        double lat = Math.toRadians(latitude), end = Math.toRadians(other.latitude);
        double dy = Math.sin((end - lat) / 2), dx = Math.sin(Math.toRadians(other.longitude - longitude) / 2);
        double a = dy * dy + Math.cos(lat) * Math.cos(end) * dx * dx;
        return 12_742_017.6 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, a))));
    }

    public GeoPoint(double latitude, double longitude, CoordinateSystem coordinateSystem) {
        if (!Double.isFinite(latitude) || !Double.isFinite(longitude)
                || Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
            throw new IllegalArgumentException("Expected finite latitude and longitude in degrees");
        }
        this.latitude = latitude;
        this.longitude = longitude;
        this.coordinateSystem = Objects.requireNonNull(coordinateSystem);
    }
}
