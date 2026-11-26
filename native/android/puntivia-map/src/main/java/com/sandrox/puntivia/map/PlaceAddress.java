package com.sandrox.puntivia.map;

import com.baidu.mapapi.search.core.PoiInfo;
import com.baidu.mapapi.search.geocode.ReverseGeoCodeResult;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class PlaceAddress {
    public final String formatted, country, province, city, district, street, streetNumber, description;
    public final List<Place> nearby;

    public static final class Place {
        public final String id, name, address;
        Place(PoiInfo poi) { id = text(poi.uid); name = text(poi.name); address = text(poi.address); }
    }

    PlaceAddress(ReverseGeoCodeResult result) {
        formatted = text(result.getAddress());
        description = text(result.getSematicDescription());
        ReverseGeoCodeResult.AddressComponent parts = result.getAddressDetail();
        country = parts == null ? null : text(parts.countryName);
        province = parts == null ? null : text(parts.province);
        city = parts == null ? null : text(parts.city);
        district = parts == null ? null : text(parts.district);
        street = parts == null ? null : text(parts.street);
        streetNumber = parts == null ? null : text(parts.streetNumber);
        List<Place> places = new ArrayList<>();
        if (result.getPoiList() != null) for (PoiInfo poi : result.getPoiList())
            if (poi != null && text(poi.name) != null) places.add(new Place(poi));
        nearby = Collections.unmodifiableList(places);
    }

    private static String text(String value) { return value == null || value.trim().isEmpty() ? null : value.trim(); }
}
