#import "PVFenceDriver.h"
#import <BMKLocationKit/BMKLocationComponent.h>
#import <objc/runtime.h>

static char PVFenceCoordinatesKey;
static char PVFencePendingCoordinatesKey;

@interface PVFenceDriver () <BMKGeoFenceManagerDelegate>
@property(nonatomic) BMKGeoFenceManager *manager;
@property(nonatomic, copy) void (^events)(NSString *, NSString *, NSString *, NSNumber *, NSError *, NSDate *, BMKGeoFenceRegion *);
@property(nonatomic) NSMutableSet<NSString *> *requests;
@property(nonatomic) NSMutableDictionary<NSString *, NSMutableData *> *pendingCoordinates;
@end

@implementation PVFenceDriver
+ (BMKGeoFenceRegion *)snapshotOfRegion:(BMKGeoFenceRegion *)region {
    BMKGeoFenceRegion *snapshot;
    if ([region isKindOfClass:BMKGeoFenceCircleRegion.class]) {
        BMKGeoFenceCircleRegion *circle = (BMKGeoFenceCircleRegion *)region;
        snapshot = [[BMKGeoFenceCircleRegion alloc] initWithCustomID:circle.customID identityID:circle.identifier
            center:circle.center radius:circle.radius coor:circle.coordinateType];
    } else if ([region isKindOfClass:BMKGeoFencePolygonRegion.class]) {
        BMKGeoFencePolygonRegion *polygon = (BMKGeoFencePolygonRegion *)region;
        NSMutableData *coordinates = [NSMutableData dataWithBytes:polygon.coordinates length:polygon.count * sizeof(CLLocationCoordinate2D)];
        snapshot = [[BMKGeoFencePolygonRegion alloc] initWithCustomID:polygon.customID identityID:polygon.identifier
            coor:coordinates.mutableBytes count:polygon.count coor:polygon.coordinateType];
        objc_setAssociatedObject(snapshot, &PVFenceCoordinatesKey, coordinates, OBJC_ASSOCIATION_RETAIN_NONATOMIC);
    } else {
        snapshot = [region copy];
    }
    snapshot.fenceStatus = region.fenceStatus;
    snapshot.lastEventTime = region.lastEventTime;
    return snapshot;
}
- (instancetype)initWithEvents:(void (^)(NSString *, NSString *, NSString *, NSNumber *, NSError *, NSDate *, BMKGeoFenceRegion *))events {
    if ((self = [super init])) {
        _events = [events copy];
        _requests = [NSMutableSet set];
        _pendingCoordinates = [NSMutableDictionary dictionary];
    }
    return self;
}
- (BOOL)open {
    if (!self.events) return NO;
    if (self.manager) return YES;
    BMKGeoFenceManager *manager = [[BMKGeoFenceManager alloc] init];
    // BMK 2.1.4 can return nil even though its initializer is declared nonnull.
    if (!manager) return NO;
    self.manager = manager;
    // Pending SDK work can outlive the driver. Keep its input with the manager until registration completes.
    objc_setAssociatedObject(manager, &PVFencePendingCoordinatesKey, self.pendingCoordinates, OBJC_ASSOCIATION_RETAIN_NONATOMIC);
    manager.delegate = self;
    return YES;
}
static BMKLocationCoordinateType coordinateType(NSString *system) {
    if ([system isEqual:@"bd09ll"]) return BMKLocationCoordinateTypeBMK09LL;
    if ([system isEqual:@"wgs84"]) return BMKLocationCoordinateTypeWGS84;
    return BMKLocationCoordinateTypeGCJ02;
}
- (void)circle:(CLLocationCoordinate2D)center radius:(double)radius system:(NSString *)system request:(NSString *)request {
    [self.requests addObject:request];
    [self.manager addCircleRegionForMonitoringWithCenter:center radius:radius coorType:coordinateType(system) customID:request];
}
- (void)polygon:(const CLLocationCoordinate2D *)points count:(NSInteger)count system:(NSString *)system request:(NSString *)request {
    [self.requests addObject:request];
    // BMK 2.1.4 stores this pointer despite its header promising a copy.
    NSMutableData *coordinates = [NSMutableData dataWithBytes:points length:count * sizeof(CLLocationCoordinate2D)];
    @synchronized (self.pendingCoordinates) { self.pendingCoordinates[request] = coordinates; }
    [self.manager addPolygonRegionForMonitoringWithCoordinates:coordinates.mutableBytes count:count coorType:coordinateType(system) customID:request];
    for (BMKGeoFenceRegion *region in [self.manager geoFenceRegionsWithCustomID:request]) [self retainCoordinatesForRegion:region];
}
- (void)retainCoordinatesForRegion:(BMKGeoFenceRegion *)region {
    if (![region isKindOfClass:BMKGeoFencePolygonRegion.class] || !region.customID) return;
    @synchronized (self.pendingCoordinates) {
        NSMutableData *coordinates = self.pendingCoordinates[region.customID];
        if (!coordinates) return;
        // Tie ownership to the actual region, including any queued callbacks after removal.
        objc_setAssociatedObject(region, &PVFenceCoordinatesKey, coordinates, OBJC_ASSOCIATION_RETAIN_NONATOMIC);
        [self.pendingCoordinates removeObjectForKey:region.customID];
    }
}
- (NSArray *)regions {
    NSMutableArray *result = [NSMutableArray array];
    for (BMKGeoFenceRegion *region in [self.manager geoFenceRegionsWithCustomID:nil]) {
        if (!region.identifier || !region.customID) continue;
        [result addObject:@{@"nativeRegion": [PVFenceDriver snapshotOfRegion:region], @"id":region.identifier, @"request":region.customID, @"status":@(region.fenceStatus),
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
- (void)removeRequest:(NSString *)request {
    [self.requests removeObject:request];
    [self.manager removeGeoFenceRegionsWithCustomID:request];
}
- (void)clear {
    [self.requests removeAllObjects];
    [self.manager removeAllGeoFenceRegions];
}
- (void)setBackground:(BOOL)value { self.manager.allowsBackgroundLocationUpdates = value; }
- (void)emit:(NSString *)stage region:(BMKGeoFenceRegion *)region request:(NSString *)request error:(NSError *)error {
    NSDate *received = [NSDate date];
    NSString *identifier = region.identifier;
    NSNumber *state = region ? @(region.fenceStatus) : nil;
    BMKGeoFenceRegion *snapshot = region ? [PVFenceDriver snapshotOfRegion:region] : nil;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (request && ![self.requests containsObject:request]) {
            if ([stage isEqualToString:@"created"]) [self.manager removeTheGeoFenceRegion:region];
            return;
        }
        if (self.events) self.events(stage, request, identifier, state, error, received, snapshot);
    });
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager didAddRegionForMonitoringFinished:(NSArray<BMKGeoFenceRegion *> *)regions customID:(NSString *)customID error:(NSError *)error {
    if (error) {
        if (customID) @synchronized (self.pendingCoordinates) { [self.pendingCoordinates removeObjectForKey:customID]; }
        [self emit:@"failed" region:nil request:customID error:error];
    } else for (BMKGeoFenceRegion *region in regions) {
        [self retainCoordinatesForRegion:region];
        [self emit:@"created" region:region request:customID error:nil];
    }
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager didGeoFencesStatusChangedForRegion:(BMKGeoFenceRegion *)region customID:(NSString *)customID error:(NSError *)error {
    [self retainCoordinatesForRegion:region];
    [self emit:error ? @"failed" : @"state" region:region request:customID error:error];
}
- (void)BMKGeoFenceManager:(BMKGeoFenceManager *)manager didUpdateLocation:(BMKLocation *)location orError:(NSError *)error {
    CLLocation *sample = [location.location copy];
    NSDate *received = [NSDate date];
    dispatch_async(dispatch_get_main_queue(), ^{
        if (self.locationEvents) self.locationEvents(sample, error, received);
    });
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
    self.locationEvents = nil;
    self.manager.delegate = nil;
    [self clear];
    self.manager = nil;
}
@end
