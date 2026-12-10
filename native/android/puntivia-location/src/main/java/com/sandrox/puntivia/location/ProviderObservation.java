package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;

/** One processed provider callback. Optional details belong to this callback, including rejected samples. */
public final class ProviderObservation {
    public final long attempt, receivedAtMs;
    public final int sequence;
    public final Long sampledAtMs, sdkDelaySeconds;
    public final Double accuracyMeters;
    public final GeoPoint coordinate;
    public final LocationDetails details;
    /** Logical requests actually observing this callback; independent of later request state. */
    public final java.util.List<Long> requestIDs;
    public final LocationDetails.Source source;
    public final LocationAccess.Permission permission;
    public final String outcome, buildingId, buildingName, floor, coveredBuildingId;
    public final Integer nativeCode;
    ProviderObservation(long attempt, int sequence, BDLocation raw, long received, String outcome, LocationAccess.Permission permission, GeoPoint coordinate) {
        this(attempt,sequence,raw,received,outcome,permission,coordinate,java.util.Collections.emptyList());
    }
    ProviderObservation(long attempt,int sequence,BDLocation raw,long received,String outcome,LocationAccess.Permission permission,GeoPoint coordinate,java.util.List<Long> requestIDs) {
        this.requestIDs = java.util.Collections.unmodifiableList(new java.util.ArrayList<>(requestIDs));
        this.coordinate = coordinate;
        details = raw == null ? null : LocationDetails.from(raw);
        this.attempt = attempt;
        this.sequence = sequence;
        receivedAtMs = received;
        this.outcome = outcome;
        this.permission = permission;
        nativeCode = raw == null ? null : raw.getLocType();
        sampledAtMs = raw == null || raw.getTimeStamp() <= 0 ? null : raw.getTimeStamp();
        sdkDelaySeconds = raw == null || raw.getDelayTime() < 0 ? null : raw.getDelayTime();
        accuracyMeters = raw == null || !raw.hasRadius() || !Float.isFinite(raw.getRadius()) || raw.getRadius() < 0 ? null : (double) raw.getRadius();
        source = raw == null ? LocationDetails.Source.UNKNOWN : LocationDetails.sourceOf(raw.getLocType(), raw.getNetworkLocationType());
        floor = raw == null ? null : raw.getFloor();
        buildingId = raw == null ? null : raw.getBuildingID();
        buildingName = raw == null ? null : raw.getBuildingName();
        coveredBuildingId = raw == null ? null : raw.getIndoorLocationSurpportBuidlingID();
    }
}
