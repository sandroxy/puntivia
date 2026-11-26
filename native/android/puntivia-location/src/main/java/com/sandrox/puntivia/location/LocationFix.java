package com.sandrox.puntivia.location;

/** Provider sampling time is nullable. Reception time is always measured by Puntivia. */
public final class LocationFix {
    public final GeoPoint coordinate;
    public final Long sampledAtMs;
    public final long receivedAtMs;
    public final Double horizontalAccuracyMeters;

    LocationFix(GeoPoint coordinate, Long sampledAtMs, long receivedAtMs, Double accuracyMeters) {
        this.coordinate = coordinate;
        this.sampledAtMs = sampledAtMs;
        this.receivedAtMs = receivedAtMs;
        this.horizontalAccuracyMeters = accuracyMeters;
    }
}
