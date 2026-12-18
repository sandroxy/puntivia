package com.sandrox.puntivia.location;

import android.os.Bundle;
import com.baidu.location.Address;
import com.baidu.location.BDLocation;
import com.baidu.location.Poi;
import com.baidu.location.PoiRegion;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Optional data attached to one provider fix, independent of a geocoder or map search. */
public final class LocationSupplement {
    public final String locationId;
    private final Bundle nativeExtras;
    public final int mockStrategy;
    public final Double distanceToRealLocationMeters;
    private final BDLocation realLocation;

    /** A copy of the vendor bundle, preserving value types omitted by the text summary. */
    public Bundle nativeExtras() { return BaiduLocationSnapshot.copy(nativeExtras); }

    /** Optional vendor comparison sample. Its coordinate type and time belong to that sample. */
    public BDLocation realLocation() { return BaiduLocationSnapshot.copy(realLocation); }
    public final Map<String, String> address;
    public final List<Place> places;
    public final Map<String, String> region;
    /** Indoor status codes are raw SDK getter values, including defaults, not building survey results. */
    public final Map<String, String> providerFields;
    public final Map<String, String> extras;

    public static final class Place {
        public final String id, name, tags, address;
        public final Double rank;
        private Place(Poi source) {
            id = text(source.getId());
            name = text(source.getName());
            tags = text(source.getTags());
            address = text(source.getAddr());
            rank = Double.isFinite(source.getRank()) ? source.getRank() : null;
        }
    }

    LocationSupplement(BDLocation fix) {
        locationId = text(fix.getLocationID());
        nativeExtras = BaiduLocationSnapshot.copy(fix.getExtraInfo());
        mockStrategy = fix.getMockGnssStrategy();
        BDLocation comparison = fix.getReallLocation();
        realLocation = BaiduLocationSnapshot.copy(comparison);
        double distance = fix.getDisToRealLocation();
        distanceToRealLocationMeters = comparison != null && Double.isFinite(distance) && distance >= 0 ? distance : null;
        Map<String, String> parts = new LinkedHashMap<>();
        Address a = fix.getAddress();
        if (a != null) {
            put(parts, "formatted", a.address);
            put(parts, "country", a.country); put(parts, "countryCode", a.countryCode);
            put(parts, "province", a.province); put(parts, "city", a.city); put(parts, "cityCode", a.cityCode);
            put(parts, "district", a.district); put(parts, "districtCode", a.adcode);
            put(parts, "town", a.town); put(parts, "townCode", a.townCode);
            put(parts, "street", a.street); put(parts, "streetNumber", a.streetNumber);
        }
        address = Collections.unmodifiableMap(parts);

        List<Place> nearby = new ArrayList<>();
        if (fix.getPoiList() != null) for (Poi poi : fix.getPoiList()) if (poi != null) nearby.add(new Place(poi));
        places = Collections.unmodifiableList(nearby);
        Map<String, String> area = new LinkedHashMap<>();
        PoiRegion r = fix.getPoiRegion();
        if (r != null) {
            put(area, "name", r.getName()); put(area, "id", r.getUid()); put(area, "buildingID", r.getBid());
            put(area, "tags", r.getTags()); put(area, "direction", r.getDerectionDesc());
        }
        region = Collections.unmodifiableMap(area);
        Map<String, String> fields = new LinkedHashMap<>();
        if (fix.getLocationWhere() == BDLocation.LOCATION_WHERE_IN_CN || fix.getLocationWhere() == BDLocation.LOCATION_WHERE_OUT_CN)
            put(fields, "regionCode", Integer.toString(fix.getLocationWhere()));
        // Preserve the network clock as reported. It carries no time zone or epoch.
        if (fix.getLocType() == BDLocation.TypeNetWorkLocation) put(fields, "networkTime", fix.getTime());
        put(fields, "networkType", fix.getNetworkLocationType()); put(fields, "gnssProvider", fix.getGnssProvider());
        put(fields, "traffic", fix.getTraffic()); put(fields, "coveredBuildingID", fix.getIndoorLocationSurpportBuidlingID());
        if (fix.getDelayTime() >= 0) put(fields, "delaySeconds", Long.toString(fix.getDelayTime()));
        put(fields, "indoorMode", Boolean.toString(fix.isIndoorLocMode()));
        put(fields, "indoorNetworkState", Integer.toString(fix.getIndoorNetworkState()));
        put(fields, "indoorCoveragePolygon", fix.getIndoorSurpportPolygon());
        // 9.7.0 also initializes coverage to zero. There is no presence bit for this reading.
        put(fields, "indoorCoverage", Integer.toString(fix.getIndoorLocationSurpport()));
        put(fields, "coveredBuildingName", fix.getIndoorLocationSurpportBuidlingName());
        put(fields, "indoorSource", Integer.toString(fix.getIndoorLocationSource()));
        if (fix.isParkAvailable() > 0) put(fields, "parkingStatus", Integer.toString(fix.isParkAvailable()));
        if (fix.getLocType() == BDLocation.TypeGnssLocation && fix.getMockGnssProbability() >= 0) {
            put(fields, "mockGnssProbability", Integer.toString(fix.getMockGnssProbability()));
        }
        providerFields = Collections.unmodifiableMap(fields);
        Map<String, String> additions = new LinkedHashMap<>();
        Bundle extra = fix.getExtraInfo();
        if (extra != null) {
            try {
                for (String key : extra.keySet()) {
                    Object value = extra.get(key);
                    if (value instanceof String || value instanceof Number || value instanceof Boolean) put(additions, key, value.toString());
                }
            } catch (android.os.BadParcelableException unreadableExtras) {
                // Optional vendor extras must never invalidate an otherwise usable position.
                additions.clear();
            }
        }
        extras = Collections.unmodifiableMap(additions);
    }
    private static String text(String value) { return value == null || value.trim().isEmpty() ? null : value; }
    private static void put(Map<String, String> fields, String key, String value) {
        if (text(value) != null) fields.put(key, value);
    }
}
