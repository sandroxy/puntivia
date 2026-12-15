package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;

/** Observations reported for this fix. Satellite fields are available only for a GNSS sample. */
public final class LocationDetails {
    public enum Source { GNSS, WIFI, CELLULAR, NETWORK, SYSTEM, OFFLINE, CACHE, UNKNOWN }
    public enum Environment { INDOOR, OUTDOOR, UNKNOWN }
    public enum Signal { GOOD, MODERATE, WEAK, UNKNOWN }

    public final Source source;
    public final Environment environment;
    public final Integer satellites;
    public final Signal satelliteSignal;
    public final String floor;

    public final Double altitudeMeters;
    public final Double speedMetersPerSecond;
    public final Double courseDegrees;

    LocationDetails(int type, String network, int indoor, String floor, int count, int quality) {
        this(type, network, indoor, floor, count, quality, null, null, null);
    }

    LocationDetails(int type, String network, int indoor, String floor, int count, int quality,
                    Double altitude, Double speedKmh, Double course) {
        altitudeMeters = altitude != null && Double.isFinite(altitude) ? altitude : null;
        speedMetersPerSecond = speedKmh != null && Double.isFinite(speedKmh) && speedKmh >= 0 ? speedKmh / 3.6 : null;
        courseDegrees = type == BDLocation.TypeGpsLocation && course != null && course >= 0 && course < 360 ? course : null;
        this.floor = floor == null || floor.trim().isEmpty() ? null : floor.trim();
        source = sourceOf(type, network);

        if (indoor == BDLocation.USER_INDDOR_TRUE || this.floor != null) environment = Environment.INDOOR;
        else if (indoor == BDLocation.USER_INDOOR_FALSE) environment = Environment.OUTDOOR;
        else environment = Environment.UNKNOWN;
        // The SDK uses -1 for unavailable. Reading the count itself changes hasSateNumber().
        satellites = source == Source.GNSS && count >= 0 ? count : null;
        if (source != Source.GNSS) satelliteSignal = Signal.UNKNOWN;
        else switch (quality) {
            case BDLocation.GNSS_ACCURACY_GOOD: satelliteSignal = Signal.GOOD; break;
            case BDLocation.GNSS_ACCURACY_MID: satelliteSignal = Signal.MODERATE; break;
            case BDLocation.GNSS_ACCURACY_BAD: satelliteSignal = Signal.WEAK; break;
            default: satelliteSignal = Signal.UNKNOWN;
        }
    }

    static Source sourceOf(int type, String network) {
        if (type == BDLocation.TypeGpsLocation) return Source.GNSS;
        if (type == BDLocation.TypeCacheLocation) return Source.CACHE;
        if (type == BDLocation.TypeOffLineLocation) return Source.OFFLINE;
        if (type != BDLocation.TypeNetWorkLocation && type != BDLocation.TypeCoarseLocation) return Source.UNKNOWN;
        if ("wf".equals(network)) return Source.WIFI;
        if ("cl".equals(network)) return Source.CELLULAR;
        if ("ll".equals(network)) return Source.GNSS;
        return type == BDLocation.TypeNetWorkLocation ? Source.NETWORK : Source.UNKNOWN;
    }

    public String buildingId() { return buildingId; }
    public String buildingName() { return buildingName; }
    private String buildingId, buildingName;
    public String address() { return address; }
    public String description() { return description; }
    public String poiRegion() { return poiRegion; }
    public java.util.List<String> nearbyPlaces() { return nearbyPlaces; }
    private String address, description, poiRegion;
    private java.util.List<String> nearbyPlaces = java.util.Collections.emptyList();

    private LocationSupplement supplement;
    public LocationSupplement supplement() { return supplement; }

    static LocationDetails from(BDLocation sample) {
        LocationDetails details = new LocationDetails(sample.getLocType(), sample.getNetworkLocationType(), sample.getUserIndoorState(),
                sample.getFloor(), sample.getSatelliteNumber(), sample.getGnssAccuracyStatus(),
                sample.hasAltitude() ? sample.getAltitude() : null, sample.hasSpeed() ? (double) sample.getSpeed() : null,
                (double) sample.getDirection());
        details.supplement = new LocationSupplement(sample);
        details.buildingId = sample.getBuildingID();
        details.buildingName = sample.getBuildingName();
        details.address = sample.getAddrStr();
        details.description = sample.getLocationDescribe();
        if (sample.getPoiRegion() != null) details.poiRegion = sample.getPoiRegion().getName();
        if (sample.getPoiList() != null) {
            java.util.List<String> names = new java.util.ArrayList<>();
            for (com.baidu.location.Poi place : sample.getPoiList())
                if (place != null && place.getName() != null) names.add(place.getName());
            details.nearbyPlaces = java.util.Collections.unmodifiableList(names);
        }
        return details;
    }
}
