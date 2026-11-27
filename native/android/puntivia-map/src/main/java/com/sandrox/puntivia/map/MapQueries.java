package com.sandrox.puntivia.map;

import com.baidu.mapapi.search.core.SearchResult;
import com.baidu.mapapi.search.poi.*;
import com.baidu.mapapi.search.geocode.*;
import com.baidu.mapapi.search.sug.*;
import com.baidu.mapapi.search.aoi.*;
import com.baidu.mapapi.search.building.*;
import com.baidu.mapapi.search.busline.*;
import com.baidu.mapapi.search.district.*;
import com.baidu.mapapi.search.weather.*;
import com.baidu.mapapi.search.recommendstop.*;
import com.baidu.mapapi.search.route.*;
import com.baidu.mapapi.search.share.*;
import java.util.function.Consumer;

/** Typed requests keep every platform-specific input, result field and service error exposed by the linked SDK. */
public final class MapQueries {
    private MapQueries() {}
    private static OnGetPoiSearchResultListener poiListener(Consumer<SearchResult> result) {
        return new OnGetPoiSearchResultListener() {
            @Override public void onGetPoiResult(PoiResult value) { result.accept(value); }
            @Override public void onGetPoiDetailResult(PoiDetailResult value) { result.accept(value); }
            @Override public void onGetPoiDetailResult(PoiDetailSearchResult value) { result.accept(value); }
            @Override public void onGetPoiIndoorResult(PoiIndoorResult value) { result.accept(value); }
        };
    }
    public static PuntiviaSearch.Query<PoiResult> placesInCity(PoiCitySearchOption options) {
        return new PuntiviaSearch.Query<>("placesInCity", PoiResult.class, sink -> {
            PoiSearch client = PoiSearch.newInstance();
            client.setOnGetPoiSearchResultListener(poiListener(sink));
            return new PuntiviaSearch.Call(() -> client.searchInCity(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<PoiResult> nearbyPlaces(PoiNearbySearchOption options) {
        return new PuntiviaSearch.Query<>("nearbyPlaces", PoiResult.class, sink -> {
            PoiSearch client = PoiSearch.newInstance();
            client.setOnGetPoiSearchResultListener(poiListener(sink));
            return new PuntiviaSearch.Call(() -> client.searchNearby(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<PoiResult> placesInBounds(PoiBoundSearchOption options) {
        return new PuntiviaSearch.Query<>("placesInBounds", PoiResult.class, sink -> {
            PoiSearch client = PoiSearch.newInstance();
            client.setOnGetPoiSearchResultListener(poiListener(sink));
            return new PuntiviaSearch.Call(() -> client.searchInBound(options), client::destroy);
        });
    }
    /** Uses the provider's batch response even when the caller supplies only one UID. */
    public static PuntiviaSearch.Query<PoiDetailSearchResult> placeDetails(PoiDetailSearchOption options) {
        if (!options.isSearchByUids()) {
            PoiDetailSearchOption batch = new PoiDetailSearchOption().poiUids(options.getUid())
                    .setShowPhoto(options.isShowPhoto()).extendAdcode(options.isExtendAdcode());
            batch.mLanguageType = options.mLanguageType;
            batch.mServerType = options.mServerType;
            return detailBatch(batch);
        }
        return detailBatch(options);
    }
    private static PuntiviaSearch.Query<PoiDetailSearchResult> detailBatch(PoiDetailSearchOption options) {
        return new PuntiviaSearch.Query<>("placeDetails", PoiDetailSearchResult.class, sink -> {
            PoiSearch client = PoiSearch.newInstance();
            client.setOnGetPoiSearchResultListener(poiListener(sink));
            return new PuntiviaSearch.Call(() -> client.searchPoiDetail(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<PoiIndoorResult> indoorPlaces(PoiIndoorOption options) {
        return new PuntiviaSearch.Query<>("indoorPlaces", PoiIndoorResult.class, sink -> {
            PoiSearch client = PoiSearch.newInstance();
            client.setOnGetPoiSearchResultListener(poiListener(sink));
            return new PuntiviaSearch.Call(() -> client.searchPoiIndoor(options), client::destroy);
        });
    }
    private static OnGetGeoCoderResultListener geocodeListener(Consumer<SearchResult> result) {
        return new OnGetGeoCoderResultListener() {
            @Override public void onGetGeoCodeResult(GeoCodeResult value) { result.accept(value); }
            @Override public void onGetReverseGeoCodeResult(ReverseGeoCodeResult value) { result.accept(value); }
        };
    }
    public static PuntiviaSearch.Query<GeoCodeResult> address(GeoCodeOption options) {
        return new PuntiviaSearch.Query<>("address", GeoCodeResult.class, sink -> {
            GeoCoder client = GeoCoder.newInstance();
            client.setOnGetGeoCodeResultListener(geocodeListener(sink));
            return new PuntiviaSearch.Call(() -> client.geocode(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<ReverseGeoCodeResult> reverseAddress(ReverseGeoCodeOption options) {
        return new PuntiviaSearch.Query<>("reverseAddress", ReverseGeoCodeResult.class, sink -> {
            GeoCoder client = GeoCoder.newInstance();
            client.setOnGetGeoCodeResultListener(geocodeListener(sink));
            return new PuntiviaSearch.Call(() -> client.reverseGeoCode(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<SuggestionResult> suggestions(SuggestionSearchOption options) {
        return new PuntiviaSearch.Query<>("suggestions", SuggestionResult.class, sink -> {
            SuggestionSearch client = SuggestionSearch.newInstance();
            client.setOnGetSuggestionResultListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.requestSuggestion(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<AoiResult> areaOfInterest(AoiSearchOption options) {
        return new PuntiviaSearch.Query<>("areaOfInterest", AoiResult.class, sink -> {
            AoiSearch client = AoiSearch.newInstance();
            client.setOnGetAoiSearchResultListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.requestAoi(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<BuildingResult> building(BuildingSearchOption options) {
        return new PuntiviaSearch.Query<>("building", BuildingResult.class, sink -> {
            BuildingSearch client = BuildingSearch.newInstance();
            client.setOnGetBuildingSearchResultListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.requestBuilding(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<BusLineResult> busLine(BusLineSearchOption options) {
        return new PuntiviaSearch.Query<>("busLine", BusLineResult.class, sink -> {
            BusLineSearch client = BusLineSearch.newInstance();
            client.setOnGetBusLineSearchResultListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.searchBusLine(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<DistrictResult> district(DistrictSearchOption options) {
        return new PuntiviaSearch.Query<>("district", DistrictResult.class, sink -> {
            DistrictSearch client = DistrictSearch.newInstance();
            client.setOnDistrictSearchListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.searchDistrict(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<WeatherResult> weather(WeatherSearchOption options) {
        return new PuntiviaSearch.Query<>("weather", WeatherResult.class, sink -> {
            WeatherSearch client = WeatherSearch.newInstance();
            client.setWeatherSearchResultListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.request(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<RecommendStopResult> pickupPoints(RecommendStopSearchOption options) {
        return new PuntiviaSearch.Query<>("pickupPoints", RecommendStopResult.class, sink -> {
            RecommendStopSearch client = RecommendStopSearch.newInstance();
            client.setOnGetRecommendStopResultListener(sink::accept);
            return new PuntiviaSearch.Call(() -> client.requestRecommendStop(options), client::destroy);
        });
    }
    private static OnGetRoutePlanResultListener routeListener(Consumer<SearchResult> result) {
        return new OnGetRoutePlanResultListener() {
            @Override public void onGetWalkingRouteResult(WalkingRouteResult value) { result.accept(value); }
            @Override public void onGetTransitRouteResult(TransitRouteResult value) { result.accept(value); }
            @Override public void onGetMassTransitRouteResult(MassTransitRouteResult value) { result.accept(value); }
            @Override public void onGetDrivingRouteResult(DrivingRouteResult value) { result.accept(value); }
            @Override public void onGetIndoorRouteResult(IndoorRouteResult value) { result.accept(value); }
            @Override public void onGetBikingRouteResult(BikingRouteResult value) { result.accept(value); }
            @Override public void onGetIntegralRouteResult(IntegralRouteResult value) { result.accept(value); }
        };
    }
    public static PuntiviaSearch.Query<WalkingRouteResult> walking(WalkingRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("walking", WalkingRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.walkingSearch(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<BikingRouteResult> cycling(BikingRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("cycling", BikingRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.bikingSearch(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<DrivingRouteResult> driving(DrivingRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("driving", DrivingRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.drivingSearch(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<TransitRouteResult> transit(TransitRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("transit", TransitRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.transitSearch(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<MassTransitRouteResult> intercity(MassTransitRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("intercity", MassTransitRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.masstransitSearch(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<IndoorRouteResult> indoorRoute(IndoorRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("indoorRoute", IndoorRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.walkingIndoorSearch(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<IntegralRouteResult> integralWalking(WalkingRoutePlanOption options) {
        return new PuntiviaSearch.Query<>("integralWalking", IntegralRouteResult.class, sink -> {
            RoutePlanSearch client = RoutePlanSearch.newInstance();
            client.setOnGetRoutePlanResultListener(routeListener(sink));
            return new PuntiviaSearch.Call(() -> client.walkingIntegralSearch(options), client::destroy);
        });
    }
    private static OnGetShareUrlResultListener shareListener(Consumer<SearchResult> result) {
        return new OnGetShareUrlResultListener() {
            @Override public void onGetPoiDetailShareUrlResult(ShareUrlResult value) { result.accept(value); }
            @Override public void onGetLocationShareUrlResult(ShareUrlResult value) { result.accept(value); }
            @Override public void onGetRouteShareUrlResult(ShareUrlResult value) { result.accept(value); }
        };
    }
    public static PuntiviaSearch.Query<ShareUrlResult> sharePlace(PoiDetailShareURLOption options) {
        return new PuntiviaSearch.Query<>("sharePlace", ShareUrlResult.class, sink -> {
            ShareUrlSearch client = ShareUrlSearch.newInstance();
            client.setOnGetShareUrlResultListener(shareListener(sink));
            return new PuntiviaSearch.Call(() -> client.requestPoiDetailShareUrl(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<ShareUrlResult> shareLocation(LocationShareURLOption options) {
        return new PuntiviaSearch.Query<>("shareLocation", ShareUrlResult.class, sink -> {
            ShareUrlSearch client = ShareUrlSearch.newInstance();
            client.setOnGetShareUrlResultListener(shareListener(sink));
            return new PuntiviaSearch.Call(() -> client.requestLocationShareUrl(options), client::destroy);
        });
    }
    public static PuntiviaSearch.Query<ShareUrlResult> shareRoute(RouteShareURLOption options) {
        return new PuntiviaSearch.Query<>("shareRoute", ShareUrlResult.class, sink -> {
            ShareUrlSearch client = ShareUrlSearch.newInstance();
            client.setOnGetShareUrlResultListener(shareListener(sink));
            return new PuntiviaSearch.Call(() -> client.requestRouteShareUrl(options), client::destroy);
        });
    }
}
