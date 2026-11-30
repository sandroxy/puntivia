package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;

/** Interpret the vendor outcome before exposing it to a host. */
final class BaiduLocationResult {
    static boolean temporarilyUnavailable(Integer raw) {
        return raw != null && (raw == BDLocation.TypeCriteriaException
                || raw == BDLocation.TypeNetWorkException
                || raw == BDLocation.TypeServerError
                || raw == BDLocation.TypeOffLineLocationFail);
    }

    static void requireSuccess(Integer raw) {
        if (raw != null && (raw == BDLocation.TypeGpsLocation || raw == BDLocation.TypeNetWorkLocation || raw == BDLocation.TypeCoarseLocation
                || raw == BDLocation.TypeOffLineLocation || raw == BDLocation.TypeCacheLocation)) return;
        if (raw != null) {
            if (raw == BDLocation.TYPE_NO_PERMISSION_LOCATION_FAIL || raw == BDLocation.TYPE_NO_PERMISSION_AND_CLOSE_SWITCH_FAIL)
                throw new LocationProblem("permissionDenied", "permission", raw, "Baidu reported missing location permission");
            if (raw == BDLocation.TYPE_CLOSE_LOCATION_SERVICE_SWITCH_FAIL)
                throw new LocationProblem("servicesDisabled", "permission", raw, "Baidu reported disabled location services");
        }
        String code = raw != null && raw == BDLocation.TypeServerCheckKeyError ? "authenticationFailed" : "providerFailed";
        throw new LocationProblem(code, "location", raw, "Baidu location request failed");
    }

    static LocationFix decode(CoordinateSystem requested, int raw, int region, String reported, double latitude,
                              double longitude, boolean hasRadius, double radius, long sampledAt, long receivedAt, LocationDetails details) {
        boolean knownDomestic = region == BDLocation.LOCATION_WHERE_IN_CN;
        boolean overseas = requested == CoordinateSystem.WGS84;
        if ((overseas ? knownDomestic : region == BDLocation.LOCATION_WHERE_OUT_CN) ||
                !(requested.identifier.equalsIgnoreCase(reported) || (reported == null && knownDomestic))) {
            throw new LocationProblem("coordinateSystemUnavailable", "location", raw,
                    "Requested " + requested.identifier + ", provider reported " + (reported == null ? "unknown" : reported));
        }
        final GeoPoint point;
        try {
            point = new GeoPoint(latitude, longitude, requested);
        } catch (IllegalArgumentException invalid) {
            throw new LocationProblem("invalidFix", "location", raw, invalid.getMessage());
        }
        Double accuracy = hasRadius && Double.isFinite(radius) && radius >= 0 ? radius : null;
        return new LocationFix(point, sampledAt > 0 ? sampledAt : null, receivedAt, accuracy, details, raw);
    }

    private BaiduLocationResult() {}
}
