#import "PVMapDriver.h"
#import <BaiduMapAPI_Search/BMKGeocodeSearch.h>

@interface PVAddressRequest () <BMKGeoCodeSearchDelegate>
@property(nonatomic, strong) BMKGeoCodeSearch *search;
@property(nonatomic, copy) void (^reply)(NSDictionary *, NSNumber *);
@end

@implementation PVAddressRequest
- (instancetype)initWithCoordinate:(CLLocationCoordinate2D)point completion:(void (^)(NSDictionary *, NSNumber *))completion {
    if ((self = [super init])) {
        self.reply = completion;
        self.search = [BMKGeoCodeSearch new];
        self.search.delegate = self;
        BMKReverseGeoCodeSearchOption *options = [BMKReverseGeoCodeSearchOption new];
        options.location = point;
        BOOL sent = [self.search reverseGeoCode:options];
        __weak PVAddressRequest *weakSelf = self;
        dispatch_after(dispatch_time(DISPATCH_TIME_NOW, sent ? 15 * NSEC_PER_SEC : 0), dispatch_get_main_queue(), ^{
            [weakSelf finish:nil code:nil];
        });
    }
    return self;
}

- (void)onGetReverseGeoCodeResult:(BMKGeoCodeSearch *)searcher result:(BMKReverseGeoCodeSearchResult *)result errorCode:(BMKSearchErrorCode)code {
    NSDictionary *address = nil;
    if (code == BMK_SEARCH_NO_ERROR && result.address.length) {
        NSMutableDictionary *fields = [NSMutableDictionary dictionary];
        fields[@"formatted"] = result.address;
        fields[@"description"] = result.sematicDescription;
        BMKAddressComponent *parts = result.addressDetail;
        fields[@"country"] = parts.country;
        fields[@"province"] = parts.province;
        fields[@"city"] = parts.city;
        fields[@"district"] = parts.district;
        fields[@"street"] = parts.streetName;
        fields[@"streetNumber"] = parts.streetNumber;
        NSMutableArray *places = [NSMutableArray array];
        for (BMKPoiInfo *poi in result.poiList) {
            if (!poi.name.length) continue;
            NSMutableDictionary *place = [NSMutableDictionary dictionaryWithObject:poi.name forKey:@"name"];
            place[@"id"] = poi.UID;
            place[@"address"] = poi.address;
            [places addObject:place];
        }
        fields[@"nearby"] = places;
        address = fields;
    }
    dispatch_async(dispatch_get_main_queue(), ^{ [self finish:address code:@(code)]; });
}

- (void)finish:(NSDictionary *)address code:(NSNumber *)code {
    void (^reply)(NSDictionary *, NSNumber *) = self.reply;
    [self cancel];
    if (reply) reply(address, code);
}

- (void)cancel {
    self.reply = nil;
    self.search.delegate = nil;
    self.search = nil;
}
@end
