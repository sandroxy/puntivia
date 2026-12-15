#import <CoreLocation/CoreLocation.h>
#import <BMKLocationKit/BMKLocationComponent.h>
NS_ASSUME_NONNULL_BEGIN

@interface PVFenceDriver : NSObject
/// Independent SDK location observations; the SDK does not bind these callbacks to a fence transition or declare their CRS.
@property(nonatomic, copy, nullable) void (^locationEvents)(CLLocation * _Nullable location, NSError * _Nullable error, NSDate *received);
/// Copies native geometry and event state; the SDK's NSCopying implementation loses geometry.
+ (BMKGeoFenceRegion *)snapshotOfRegion:(BMKGeoFenceRegion *)region NS_SWIFT_NAME(snapshot(_:));
- (instancetype)initWithEvents:(void (^)(NSString *stage, NSString * _Nullable request, NSString * _Nullable fence, NSNumber * _Nullable state, NSError * _Nullable error, NSDate *received, BMKGeoFenceRegion * _Nullable region))events;
/// Called after consent and authentication. A declined SDK manager must never become a ready monitor.
- (BOOL)open;
- (void)circle:(CLLocationCoordinate2D)center radius:(double)radius system:(NSString *)system request:(NSString *)request;
- (void)polygon:(const CLLocationCoordinate2D *)points count:(NSInteger)count system:(NSString *)system request:(NSString *)request;
- (NSArray<NSDictionary<NSString *, id> *> *)regions;
- (BOOL)remove:(NSString *)identifier;
- (void)removeRequest:(NSString *)request;
- (void)clear;
- (void)setActions:(NSUInteger)actions;
- (void)setBackground:(BOOL)value;
- (void)close;
@end
NS_ASSUME_NONNULL_END
