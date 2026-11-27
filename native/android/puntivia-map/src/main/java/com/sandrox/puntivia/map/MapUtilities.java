package com.sandrox.puntivia.map;

import android.content.Context;
import com.baidu.mapapi.favorite.FavoriteManager;
import com.baidu.mapapi.favorite.FavoritePoiInfo;
import com.baidu.mapapi.model.LatLng;
import com.baidu.mapapi.navi.BaiduMapNavigation;
import com.baidu.mapapi.navi.NaviParaOption;
import com.baidu.mapapi.utils.AreaUtil;
import com.baidu.mapapi.utils.DistanceUtil;
import com.baidu.mapapi.utils.SpatialRelationUtil;
import com.baidu.mapapi.utils.poi.BaiduMapPoiSearch;
import com.baidu.mapapi.utils.poi.PoiParaOption;
import com.baidu.mapapi.utils.route.BaiduMapRoutePlan;
import com.baidu.mapapi.utils.route.RouteParaOption;
import com.sandrox.puntivia.location.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Baidu spatial calculations, local favorites and explicit handoffs to the Baidu Maps application. */
public final class MapUtilities implements Subscription {
    public enum Route { WALKING, TRANSIT, DRIVING, ELECTRIC_CAR, TRUCK }
    public enum Guidance { WALKING, CYCLING, DRIVING, WALKING_AR }
    private final PuntiviaLocation runtime;
    private static int favoriteUsers;
    private FavoriteManager favorites;
    private boolean closed;

    public MapUtilities(Context context, PuntiviaLocation runtime) {
        this.runtime = runtime;
        MapEngine.prepare(context, runtime);
        MapEngine.users.add(this);
    }
    private void active() {
        PuntiviaLocation.requireMain(); runtime.requireConsent();
        if (closed) throw new LocationProblem("closed", "mapUtilities", "Map utilities are closed");
    }
    private LatLng coordinate(GeoPoint point) {
        runtime.requireSupportedPoint(point);
        return new LatLng(point.latitude, point.longitude);
    }
    private List<LatLng> path(List<GeoPoint> points, int minimum, CoordinateSystem system) {
        active();
        if (points == null || points.size() < minimum) throw new IllegalArgumentException("Insufficient vertices");
        List<LatLng> vertices = new ArrayList<>(points.size());
        for (GeoPoint point : points) {
            if (point.coordinateSystem != system) throw new LocationProblem("coordinateSystemMismatch", "geometry", "Geometry requires a common coordinate system");
            vertices.add(coordinate(point));
        }
        return vertices;
    }
    public double distanceMeters(GeoPoint first, GeoPoint second) {
        List<LatLng> pair = path(java.util.Arrays.asList(first, second), 2, first.coordinateSystem);
        return DistanceUtil.getDistance(pair.get(0), pair.get(1));
    }
    public double areaSquareMeters(List<GeoPoint> points) {
        if (points == null || points.isEmpty()) throw new IllegalArgumentException("A polygon is required");
        return AreaUtil.calculateArea(path(points, 3, points.get(0).coordinateSystem));
    }
    public boolean contains(List<GeoPoint> polygon, GeoPoint point) {
        return SpatialRelationUtil.isPolygonContainsPoint(path(polygon, 3, point.coordinateSystem), coordinate(point));
    }
    public GeoPoint nearest(List<GeoPoint> line, GeoPoint point) {
        LatLng value = SpatialRelationUtil.getNearestPointFromLine(path(line, 2, point.coordinateSystem), coordinate(point));
        return value == null ? null : new GeoPoint(value.latitude, value.longitude, point.coordinateSystem);
    }
    private FavoriteManager store() {
        active();
        if (favorites == null) {
            FavoriteManager manager = FavoriteManager.getInstance();
            if (favoriteUsers == 0) manager.init();
            favoriteUsers++; favorites = manager;
        }
        return favorites;
    }
    public List<FavoritePoiInfo> favorites() {
        List<FavoritePoiInfo> entries = store().getAllFavPois();
        return entries == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(entries));
    }
    public int addFavorite(FavoritePoiInfo favorite) { return store().add(favorite); }
    public FavoritePoiInfo favorite(String id) { return store().getFavPoi(id); }
    public boolean updateFavorite(String id, FavoritePoiInfo value) { return store().updateFavPoi(id, value); }
    public boolean removeFavorite(String id) { return store().deleteFavPoi(id); }

    /** The native return value describes the handoff only. The external app owns further activity. */
    public boolean openPlace(Context host, PoiParaOption options, boolean nearby) {
        active();
        return nearby ? BaiduMapPoiSearch.openBaiduMapPoiNearbySearch(options, host) : BaiduMapPoiSearch.openBaiduMapPoiDetialsPage(options, host);
    }
    public boolean openRoute(Context host, Route kind, RouteParaOption options) {
        active();
        switch (kind) {
            case WALKING: return BaiduMapRoutePlan.openBaiduMapWalkingRoute(options, host);
            case TRANSIT: return BaiduMapRoutePlan.openBaiduMapTransitRoute(options, host);
            case ELECTRIC_CAR: return BaiduMapRoutePlan.openBaiduMapNewEnergyRoute(options, host);
            case TRUCK: return BaiduMapRoutePlan.openBaiduMapTruckRoute(options, host);
            default: return BaiduMapRoutePlan.openBaiduMapDrivingRoute(options, host);
        }
    }
    public boolean openGuidance(Context host, Guidance kind, NaviParaOption options) {
        active();
        switch (kind) {
            case WALKING: return BaiduMapNavigation.openBaiduMapWalkNavi(options, host);
            case WALKING_AR: return BaiduMapNavigation.openBaiduMapWalkNaviAR(options, host);
            case CYCLING: return BaiduMapNavigation.openBaiduMapBikeNavi(options, host);
            default: return BaiduMapNavigation.openBaiduMapNavi(options, host);
        }
    }
    @Override public void close() {
        PuntiviaLocation.requireMain();
        if (closed) return;
        closed = true;
        if (favorites != null && --favoriteUsers == 0) favorites.destroy();
        favorites = null;
        MapEngine.users.remove(this);
    }
}
