package com.sandrox.puntivia.location;

import java.util.Objects;

public final class GeoPoint {
    public final double latitude;
    public final double longitude;
    public final CoordinateSystem coordinateSystem;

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
