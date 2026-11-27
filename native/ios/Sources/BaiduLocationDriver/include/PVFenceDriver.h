#import <CoreLocation/CoreLocation.h>
NS_ASSUME_NONNULL_BEGIN

@interface PVFenceDriver : NSObject
- (instancetype)initWithEvents:(void (^)(NSString *stage, NSString * _Nullable request, NSString * _Nullable fence, NSNumber * _Nullable state, NSError * _Nullable error, NSDate *received))events;
- (void)circle:(CLLocationCoordinate2D)center radius:(double)radius system:(NSString *)system request:(NSString *)request;
- (void)polygon:(const CLLocationCoordinate2D *)points count:(NSInteger)count system:(NSString *)system request:(NSString *)request;
- (NSArray<NSDictionary<NSString *, id> *> *)regions;
- (BOOL)remove:(NSString *)identifier;
- (void)setActions:(NSUInteger)actions;
- (void)setBackground:(BOOL)value;
- (void)close;
@end
NS_ASSUME_NONNULL_END
