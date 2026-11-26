#import "PVMapDriver.h"
#import <BaiduMapAPI_Search/BMKGeocodeSearch.h>

@interface PVAddressRequest () <BMKGeoCodeSearchDelegate>
@property(nonatomic, strong) BMKGeoCodeSearch *search;
@property(nonatomic, copy) void (^reply)(NSString *, NSNumber *);
@end

@implementation PVAddressRequest
- (instancetype)initWithCoordinate:(CLLocationCoordinate2D)point completion:(void (^)(NSString *, NSNumber *))completion {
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
    NSString *address = code == BMK_SEARCH_NO_ERROR ? result.address : nil;
    dispatch_async(dispatch_get_main_queue(), ^{ [self finish:address code:@(code)]; });
}

- (void)finish:(NSString *)address code:(NSNumber *)code {
    void (^reply)(NSString *, NSNumber *) = self.reply;
    [self cancel];
    if (reply) reply(address.length ? address : nil, code);
}

- (void)cancel {
    self.reply = nil;
    self.search.delegate = nil;
    self.search = nil;
}
@end
