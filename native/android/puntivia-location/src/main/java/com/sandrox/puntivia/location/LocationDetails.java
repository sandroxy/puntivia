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
        if (type == BDLocation.TypeGpsLocation) source = Source.GNSS;
        else if (type == BDLocation.TypeCacheLocation) source = Source.CACHE;
        else if (type == BDLocation.TypeOffLineLocation) source = Source.OFFLINE;
        else if (type != BDLocation.TypeNetWorkLocation) source = Source.UNKNOWN;
        else if ("wf".equals(network)) source = Source.WIFI;
        else if ("cl".equals(network)) source = Source.CELLULAR;
        else if ("ll".equals(network)) source = Source.GNSS;
        else source = Source.NETWORK;

        if (indoor == BDLocation.USER_INDDOR_TRUE || this.floor != null) environment = Environment.INDOOR;
        else if (indoor == BDLocation.USER_INDOOR_FALSE) environment = Environment.OUTDOOR;
        else environment = Environment.UNKNOWN;
        satellites = source == Source.GNSS && count > 0 ? count : null;
        if (source != Source.GNSS) satelliteSignal = Signal.UNKNOWN;
        else switch (quality) {
            case BDLocation.GNSS_ACCURACY_GOOD: satelliteSignal = Signal.GOOD; break;
            case BDLocation.GNSS_ACCURACY_MID: satelliteSignal = Signal.MODERATE; break;
            case BDLocation.GNSS_ACCURACY_BAD: satelliteSignal = Signal.WEAK; break;
            default: satelliteSignal = Signal.UNKNOWN;
        }
    }

    static LocationDetails from(BDLocation sample) {
        return new LocationDetails(sample.getLocType(), sample.getNetworkLocationType(), sample.getUserIndoorState(),
                sample.getFloor(), sample.getSatelliteNumber(), sample.getGnssAccuracyStatus(),
                sample.hasAltitude() ? sample.getAltitude() : null, sample.hasSpeed() ? (double) sample.getSpeed() : null,
                (double) sample.getDirection());
    }
}
