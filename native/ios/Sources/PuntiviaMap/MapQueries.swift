import BaiduMapAPI_Search
import Foundation

/// Typed queries preserve the linked provider's optional request controls and unabridged results.
public struct MapQuery<Value: NSObject> {
    public let operation: String
    let options: NSObject
    fileprivate init(_ operation: String, _ options: NSObject) { self.operation = operation; self.options = options }
}

public enum MapQueries {
    public static func placesInCity(_ options: BMKPOICitySearchOption) -> MapQuery<BMKPOISearchResult> { MapQuery("placesInCity", options) }
    public static func nearbyPlaces(_ options: BMKPOINearbySearchOption) -> MapQuery<BMKPOISearchResult> { MapQuery("nearbyPlaces", options) }
    public static func placesInBounds(_ options: BMKPOIBoundSearchOption) -> MapQuery<BMKPOISearchResult> { MapQuery("placesInBounds", options) }
    public static func placeDetails(_ options: BMKPOIDetailSearchOption) -> MapQuery<BMKPOIDetailSearchResult> { MapQuery("placeDetails", options) }
    public static func indoorPlaces(_ options: BMKPOIIndoorSearchOption) -> MapQuery<BMKPOIIndoorSearchResult> { MapQuery("indoorPlaces", options) }
    public static func address(_ options: BMKGeoCodeSearchOption) -> MapQuery<BMKGeoCodeSearchResult> { MapQuery("address", options) }
    public static func reverseAddress(_ options: BMKReverseGeoCodeSearchOption) -> MapQuery<BMKReverseGeoCodeSearchResult> { MapQuery("reverseAddress", options) }
    public static func suggestions(_ options: BMKSuggestionSearchOption) -> MapQuery<BMKSuggestionSearchResult> { MapQuery("suggestions", options) }
    public static func areaOfInterest(_ options: BMKAOISearchOption) -> MapQuery<BMKAOISearchResult> { MapQuery("areaOfInterest", options) }
    public static func building(_ options: BMKBuildingSearchOption) -> MapQuery<BMKBuildingSearchResult> { MapQuery("building", options) }
    public static func busLine(_ options: BMKBusLineSearchOption) -> MapQuery<BMKBusLineResult> { MapQuery("busLine", options) }
    public static func district(_ options: BMKDistrictSearchOption) -> MapQuery<BMKDistrictResult> { MapQuery("district", options) }
    public static func pickupPoints(_ options: BMKRecommendStopSearchOption) -> MapQuery<BMKRecommendStopSearchResult> { MapQuery("pickupPoints", options) }
    public static func weather(_ options: BMKWeatherSearchOption) -> MapQuery<BMKWeatherSearchResult> { MapQuery("weather", options) }
    public static func walking(_ options: BMKWalkingRoutePlanOption) -> MapQuery<BMKWalkingRouteResult> { MapQuery("walking", options) }
    public static func cycling(_ options: BMKRidingRoutePlanOption) -> MapQuery<BMKRidingRouteResult> { MapQuery("cycling", options) }
    public static func transit(_ options: BMKTransitRoutePlanOption) -> MapQuery<BMKTransitRouteResult> { MapQuery("transit", options) }
    public static func intercity(_ options: BMKMassTransitRoutePlanOption) -> MapQuery<BMKMassTransitRouteResult> { MapQuery("intercity", options) }
    public static func indoorRoute(_ options: BMKIndoorRoutePlanOption) -> MapQuery<BMKIndoorRouteResult> { MapQuery("indoorRoute", options) }
    public static func integralWalking(_ options: BMKIntegralRoutePlanOption) -> MapQuery<BMKIntegralRouteResult> { MapQuery("integralWalking", options) }
    public static func busRoute(_ options: BMKBusRoutePlanOption) -> MapQuery<BMKBusRouteResult> { MapQuery("busRoute", options) }
    public static func driving(_ options: BMKDrivingRouteSearchOption) -> MapQuery<BMKDrivingRouteSearchResult> { MapQuery("driving", options) }
    public static func sharePlace(_ options: BMKPoiDetailShareURLOption) -> MapQuery<BMKShareURLResult> { MapQuery("sharePlace", options) }
    public static func shareLocation(_ options: BMKLocationShareURLOption) -> MapQuery<BMKShareURLResult> { MapQuery("shareLocation", options) }
    public static func shareRoute(_ options: BMKRoutePlanShareURLOption) -> MapQuery<BMKShareURLResult> { MapQuery("shareRoute", options) }
}
