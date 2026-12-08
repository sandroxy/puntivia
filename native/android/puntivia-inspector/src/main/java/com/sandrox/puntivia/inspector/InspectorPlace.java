package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import org.json.*;

/** Keep the original tagged coordinate with its readable identity; conversion only changes map display. */
final class InspectorPlace {
    final GeoPoint point;
    final String name, address, uid;
    InspectorPlace(GeoPoint point, String name, String address, String uid) {
        this.point = point;
        this.name = clean(name);
        this.address = clean(address);
        this.uid = clean(uid);
    }
    InspectorPlace(GeoPoint point) {
        this(point, "", "", "");
    }
    static String clean(String value) {
        return value == null ? "" : value;
    }
    String title() {
        return !name.isEmpty() ? name : !address.isEmpty() ? address : InspectorCoordinateText.format(point);
    }
    String detail() {
        return !name.isEmpty() && !address.equals(name) ? address : "";
    }
    String id() {
        return uid.isEmpty() ? point.coordinateSystem.identifier + ":" + point.longitude + ":" + point.latitude : uid;
    }
    GeoPoint mapPoint(PuntiviaLocation runtime) {
        return mapConversion(runtime).convert();
    }
    static final class MapConversion {
        final GeoPoint source;
        final CoordinateSystem target;
        final CoordinateTransforms.Region region;
        MapConversion(GeoPoint source,CoordinateSystem target,CoordinateTransforms.Region region){this.source=source;this.target=target;this.region=region;}
        GeoPoint convert(){return CoordinateTransforms.convert(source,target,region);}
    }
    /** Prepare SDK coverage on the runtime thread; conversion itself is pure mathematics. */
    MapConversion mapConversion(PuntiviaLocation runtime) {
        boolean covered = runtime.operations.covers(point);
        return new MapConversion(point, covered ? runtime.coordinateSystem : CoordinateSystem.WGS84,
            covered ? CoordinateTransforms.Region.DOMESTIC : CoordinateTransforms.Region.OVERSEAS);
    }
    JSONObject json() throws JSONException {
        return new JSONObject()
            .put("latitude", point.latitude)
            .put("longitude", point.longitude)
            .put("system", point.coordinateSystem.identifier)
            .put("name", name)
            .put("address", address)
            .put("uid", uid);
    }
    static InspectorPlace read(JSONObject value) throws JSONException {
        CoordinateSystem system = null;
        for (CoordinateSystem candidate : CoordinateSystem.values())
            if (candidate.identifier.equals(value.getString("system")))
                system = candidate;
        if (system == null)
            throw new JSONException("Unknown saved coordinate system");
        return new InspectorPlace(new GeoPoint(value.getDouble("latitude"), value.getDouble("longitude"), system),
            value.getString("name"), value.getString("address"), value.optString("uid", ""));
    }
}
