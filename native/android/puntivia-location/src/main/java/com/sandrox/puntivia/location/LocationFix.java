package com.sandrox.puntivia.location;

/** Provider sampling time is nullable. Reception time is always measured by Puntivia. */
public final class LocationFix {
    public final GeoPoint coordinate;
    public final Long sampledAtMs;
    public final long receivedAtMs;
    public final Double horizontalAccuracyMeters;

    public final LocationDetails details;
    public final Integer providerCode;

    LocationFix(GeoPoint coordinate, Long sampledAtMs, long receivedAtMs, Double accuracyMeters, LocationDetails details) {
        this(coordinate, sampledAtMs, receivedAtMs, accuracyMeters, details, null);
    }
    LocationFix(GeoPoint coordinate, Long sampledAtMs, long receivedAtMs, Double accuracyMeters, LocationDetails details, Integer code) {
        providerCode = code;
        this.details = details;
        this.coordinate = coordinate;
        this.sampledAtMs = sampledAtMs;
        this.receivedAtMs = receivedAtMs;
        this.horizontalAccuracyMeters = accuracyMeters;
    }
}
