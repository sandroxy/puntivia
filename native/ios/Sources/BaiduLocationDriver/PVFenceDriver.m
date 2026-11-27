#import "PVFenceDriver.h"
#import <BMKLocationKit/BMKLocationComponent.h>

@interface PVFenceDriver () <BMKGeoFenceManagerDelegate>
@property(nonatomic) BMKGeoFenceManager *manager;
@property(nonatomic, copy) void (^events)(NSString *, NSString *, NSString *, NSNumber *, NSError *, NSDate *);
@end

@implementation PVFenceDriver
- (instancetype)initWithEvents:(void (^)(NSString *, NSString *, NSString *, NSNumber *, NSError *, NSDate *))events {
    if ((self = [super init])) {
        _events = [events copy];
        _manager = [[BMKGeoFenceManager alloc] init];
        _manager.delegate = self;
    }
    return self;
}
static BMKLocationCoordinateType coordinateType(NSString *system) {
    if ([system isEqual:@"bd09ll"]) return BMKLocationCoordinateTypeBMK09LL;
    if ([system isEqual:@"wgs84"]) return BMKLocationCoordinateTypeWGS84;
    return BMKLocationCoordinateTypeGCJ02;
}
- (void)circle:(CLLocationCoordinate2D)center radius:(double)radius system:(NSString *)system request:(NSString *)request {
    [self.manager addCircleRegionForMonitoringWithCenter:center radius:radius coorType:coordinateType(system) customID:request];
}
- (void)polygon:(const CLLocationCoordinate2D *)points count:(NSInteger)count system:(NSString *)system request:(NSString *)request {
    [self.manager addPolygonRegionForMonitoringWithCoordinates:(CLLocationCoordinate2D *)points count:count coorType:coordinateType(system) customID:request];
}
- (NSArray *)regions {
    NSMutableArray *result = [NSMutableArray array];
    for (BMKGeoFenceRegion *region in [self.manager geoFenceRegionsWithCustomID:nil]) {
        if (!region.identifier || !region.customID) continue;
        [result addObject:@{@"id":region.identifier, @"request":region.customID, @"status":@(region.fenceStatus),
              @"shape":[region isKindOfClass:BMKGeoFenceCircleRegion.class] ? @"circle" : @"polygon"}];
    }
    return result;
}
- (BOOL)remove:(NSString *)identifier {
    for (BMKGeoFenceRegion *region in [self.manager geoFenceRegionsWithCustomID:nil]) {
        if ([region.identifier isEqual:identifier]) {
            [self.manager removeTheGeoFenceRegion:region];
            return YES;
        }
    }
    return NO;
}
- (void)setActions:(NSUInteger)actions { self.manager.activeAction = (BMKGeoFenceActiveAction)actions; }
- (void)setBackground:(BOOL)value { self.manager.allowsBackgroundLocationUpdates = value; }
- (void)emit:(NSString *)stage region:(BMKGeoFenceRegion *)region request:(NSString *)request error:(NSError *)error {
    NSDate *received = [NSDate date];
    NSString *identifier = region.identifier;
    NSNumber *state = region ? @(region.fenceStatus) : nil;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (self.events) self.events(stage, request, identifier, state, error, received);
    });
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager didAddRegionForMonitoringFinished:(NSArray<BMKGeoFenceRegion *> *)regions customID:(NSString *)customID error:(NSError *)error {
    if (error) [self emit:@"failed" region:nil request:customID error:error];
    else for (BMKGeoFenceRegion *region in regions) [self emit:@"created" region:region request:customID error:nil];
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager didGeoFencesStatusChangedForRegion:(BMKGeoFenceRegion *)region customID:(NSString *)customID error:(NSError *)error {
    [self emit:error ? @"failed" : @"state" region:region request:customID error:error];
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager didFailWithError:(NSError *)error {
    [self emit:@"failed" region:nil request:nil error:error];
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager doRequestAlwaysAuthorization:(CLLocationManager *)locationManager {
    if (locationManager.authorizationStatus == kCLAuthorizationStatusAuthorizedAlways) return;
    NSError *error = [NSError errorWithDomain:kCLErrorDomain code:kCLErrorDenied userInfo:nil];
    [self emit:@"authorizationRequired" region:nil request:nil error:error];
}
- (void)close {
    self.events = nil;
    self.manager.delegate = nil;
    [self.manager removeAllGeoFenceRegions];
    self.manager = nil;
}
@end
