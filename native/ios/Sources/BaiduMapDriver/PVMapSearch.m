#import "PVMapSearch.h"
#import <BaiduMapAPI_Search/BMKSearchComponent.h>
#import <BaiduMapAPI_Search/BMKDrivingRouteSearch.h>

@interface PVMapSearch () <BMKPoiSearchDelegate, BMKGeoCodeSearchDelegate, BMKSuggestionSearchDelegate, BMKAOISearchDelegate, BMKBuildingSearchDelegate, BMKBusLineSearchDelegate, BMKDistrictSearchDelegate, BMKRecommendStopSearchDelegate, BMKWeatherSearchDelegate, BMKRouteSearchDelegate, BMKDrivingRouteSearchDelegate, BMKShareURLSearchDelegate>
@property(nonatomic, strong) id client;
@property(nonatomic, copy) void (^reply)(NSObject *, NSInteger);
@end
@implementation PVMapSearch
- (BOOL)start:(NSString *)kind options:(NSObject *)options reply:(void (^)(NSObject *, NSInteger))reply {
    self.reply = reply;
    if ([kind isEqual:@"placesInCity"] && [options isKindOfClass:BMKPOICitySearchOption.class]) {
        BMKPoiSearch *search = [BMKPoiSearch new];
        self.client = search;
        search.delegate = self;
        return [search poiSearchInCity:(BMKPOICitySearchOption *)options];
    }
    if ([kind isEqual:@"nearbyPlaces"] && [options isKindOfClass:BMKPOINearbySearchOption.class]) {
        BMKPoiSearch *search = [BMKPoiSearch new];
        self.client = search;
        search.delegate = self;
        return [search poiSearchNearBy:(BMKPOINearbySearchOption *)options];
    }
    if ([kind isEqual:@"placesInBounds"] && [options isKindOfClass:BMKPOIBoundSearchOption.class]) {
        BMKPoiSearch *search = [BMKPoiSearch new];
        self.client = search;
        search.delegate = self;
        return [search poiSearchInbounds:(BMKPOIBoundSearchOption *)options];
    }
    if ([kind isEqual:@"placeDetails"] && [options isKindOfClass:BMKPOIDetailSearchOption.class]) {
        BMKPoiSearch *search = [BMKPoiSearch new];
        self.client = search;
        search.delegate = self;
        return [search poiDetailSearch:(BMKPOIDetailSearchOption *)options];
    }
    if ([kind isEqual:@"indoorPlaces"] && [options isKindOfClass:BMKPOIIndoorSearchOption.class]) {
        BMKPoiSearch *search = [BMKPoiSearch new];
        self.client = search;
        search.delegate = self;
        return [search poiIndoorSearch:(BMKPOIIndoorSearchOption *)options];
    }
    if ([kind isEqual:@"address"] && [options isKindOfClass:BMKGeoCodeSearchOption.class]) {
        BMKGeoCodeSearch *search = [BMKGeoCodeSearch new];
        self.client = search;
        search.delegate = self;
        return [search geoCode:(BMKGeoCodeSearchOption *)options];
    }
    if ([kind isEqual:@"reverseAddress"] && [options isKindOfClass:BMKReverseGeoCodeSearchOption.class]) {
        BMKGeoCodeSearch *search = [BMKGeoCodeSearch new];
        self.client = search;
        search.delegate = self;
        return [search reverseGeoCode:(BMKReverseGeoCodeSearchOption *)options];
    }
    if ([kind isEqual:@"suggestions"] && [options isKindOfClass:BMKSuggestionSearchOption.class]) {
        BMKSuggestionSearch *search = [BMKSuggestionSearch new];
        self.client = search;
        search.delegate = self;
        return [search suggestionSearch:(BMKSuggestionSearchOption *)options];
    }
    if ([kind isEqual:@"areaOfInterest"] && [options isKindOfClass:BMKAOISearchOption.class]) {
        BMKAOISearch *search = [BMKAOISearch new];
        self.client = search;
        search.delegate = self;
        return [search aoiSearch:(BMKAOISearchOption *)options];
    }
    if ([kind isEqual:@"building"] && [options isKindOfClass:BMKBuildingSearchOption.class]) {
        BMKBuildingSearch *search = [BMKBuildingSearch new];
        self.client = search;
        search.delegate = self;
        return [search buildingSearch:(BMKBuildingSearchOption *)options];
    }
    if ([kind isEqual:@"busLine"] && [options isKindOfClass:BMKBusLineSearchOption.class]) {
        BMKBusLineSearch *search = [BMKBusLineSearch new];
        self.client = search;
        search.delegate = self;
        return [search busLineSearch:(BMKBusLineSearchOption *)options];
    }
    if ([kind isEqual:@"district"] && [options isKindOfClass:BMKDistrictSearchOption.class]) {
        BMKDistrictSearch *search = [BMKDistrictSearch new];
        self.client = search;
        search.delegate = self;
        return [search districtSearch:(BMKDistrictSearchOption *)options];
    }
    if ([kind isEqual:@"pickupPoints"] && [options isKindOfClass:BMKRecommendStopSearchOption.class]) {
        BMKRecommendStopSearch *search = [BMKRecommendStopSearch new];
        self.client = search;
        search.delegate = self;
        return [search recommendStopSearch:(BMKRecommendStopSearchOption *)options];
    }
    if ([kind isEqual:@"weather"] && [options isKindOfClass:BMKWeatherSearchOption.class]) {
        BMKWeatherSearch *search = [BMKWeatherSearch new];
        self.client = search;
        search.delegate = self;
        return [search weatherSearch:(BMKWeatherSearchOption *)options];
    }
    if ([kind isEqual:@"walking"] && [options isKindOfClass:BMKWalkingRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search walkingSearch:(BMKWalkingRoutePlanOption *)options];
    }
    if ([kind isEqual:@"cycling"] && [options isKindOfClass:BMKRidingRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search ridingSearch:(BMKRidingRoutePlanOption *)options];
    }
    if ([kind isEqual:@"transit"] && [options isKindOfClass:BMKTransitRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search transitSearch:(BMKTransitRoutePlanOption *)options];
    }
    if ([kind isEqual:@"intercity"] && [options isKindOfClass:BMKMassTransitRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search massTransitSearch:(BMKMassTransitRoutePlanOption *)options];
    }
    if ([kind isEqual:@"indoorRoute"] && [options isKindOfClass:BMKIndoorRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search indoorRoutePlanSearch:(BMKIndoorRoutePlanOption *)options];
    }
    if ([kind isEqual:@"integralWalking"] && [options isKindOfClass:BMKIntegralRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search integralRoutePlanSearch:(BMKIntegralRoutePlanOption *)options];
    }
    if ([kind isEqual:@"busRoute"] && [options isKindOfClass:BMKBusRoutePlanOption.class]) {
        BMKRouteSearch *search = [BMKRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search busRoutePlanSearch:(BMKBusRoutePlanOption *)options];
    }
    if ([kind isEqual:@"driving"] && [options isKindOfClass:BMKDrivingRouteSearchOption.class]) {
        BMKDrivingRouteSearch *search = [BMKDrivingRouteSearch new];
        self.client = search;
        search.delegate = self;
        return [search drivingRouteSearch:(BMKDrivingRouteSearchOption *)options];
    }
    if ([kind isEqual:@"sharePlace"] && [options isKindOfClass:BMKPoiDetailShareURLOption.class]) {
        BMKShareURLSearch *search = [BMKShareURLSearch new];
        self.client = search;
        search.delegate = self;
        return [search requestPoiDetailShareURL:(BMKPoiDetailShareURLOption *)options];
    }
    if ([kind isEqual:@"shareLocation"] && [options isKindOfClass:BMKLocationShareURLOption.class]) {
        BMKShareURLSearch *search = [BMKShareURLSearch new];
        self.client = search;
        search.delegate = self;
        return [search requestLocationShareURL:(BMKLocationShareURLOption *)options];
    }
    if ([kind isEqual:@"shareRoute"] && [options isKindOfClass:BMKRoutePlanShareURLOption.class]) {
        BMKShareURLSearch *search = [BMKShareURLSearch new];
        self.client = search;
        search.delegate = self;
        return [search requestRoutePlanShareURL:(BMKRoutePlanShareURLOption *)options];
    }
    return NO;
}
- (void)finish:(NSObject *)value code:(BMKSearchErrorCode)code {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (!self.reply) return;
        void (^reply)(NSObject *, NSInteger) = self.reply;
        [self cancel];
        reply(value, code);
    });
}
- (void)cancel { self.reply = nil; [self.client setDelegate:nil]; self.client = nil; }
- (void)onGetPoiResult:(BMKPoiSearch *)client result:(BMKPOISearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetPoiDetailResult:(BMKPoiSearch *)client result:(BMKPOIDetailSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetPoiIndoorResult:(BMKPoiSearch *)client result:(BMKPOIIndoorSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetGeoCodeResult:(BMKGeoCodeSearch *)client result:(BMKGeoCodeSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetReverseGeoCodeResult:(BMKGeoCodeSearch *)client result:(BMKReverseGeoCodeSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetSuggestionResult:(BMKSuggestionSearch *)client result:(BMKSuggestionSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetAOIResult:(BMKAOISearch *)client result:(BMKAOISearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetBuildingResult:(BMKBuildingSearch *)client result:(BMKBuildingSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetBusDetailResult:(BMKBusLineSearch *)client result:(BMKBusLineResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetDistrictResult:(BMKDistrictSearch *)client result:(BMKDistrictResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetRecommendStopResult:(BMKRecommendStopSearch *)client result:(BMKRecommendStopSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetWeatherResult:(BMKWeatherSearch *)client result:(BMKWeatherSearchResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetWalkingRouteResult:(BMKRouteSearch *)client result:(BMKWalkingRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetRidingRouteResult:(BMKRouteSearch *)client result:(BMKRidingRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetTransitRouteResult:(BMKRouteSearch *)client result:(BMKTransitRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetMassTransitRouteResult:(BMKRouteSearch *)client result:(BMKMassTransitRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetIndoorRouteResult:(BMKRouteSearch *)client result:(BMKIndoorRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetIntegralRouteResult:(BMKRouteSearch *)client result:(BMKIntegralRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetBusRouteResult:(BMKRouteSearch *)client result:(BMKBusRouteResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetDrivingRouteResult:(id)client result:(id)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetPoiDetailShareURLResult:(BMKShareURLSearch *)client result:(BMKShareURLResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetLocationShareURLResult:(BMKShareURLSearch *)client result:(BMKShareURLResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
- (void)onGetRoutePlanShareURLResult:(BMKShareURLSearch *)client result:(BMKShareURLResult *)value errorCode:(BMKSearchErrorCode)code {
    [self finish:value code:code];
}
@end
