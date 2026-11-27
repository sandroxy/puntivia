#import <UIKit/UIKit.h>
#import <CoreLocation/CoreLocation.h>

NS_ASSUME_NONNULL_BEGIN
@interface PVAddressRequest : NSObject
- (instancetype)initWithCoordinate:(CLLocationCoordinate2D)point
    completion:(void (^)(NSDictionary<NSString *, id> * _Nullable, NSNumber * _Nullable))completion NS_SWIFT_NAME(init(coordinate:completion:));
- (void)cancel;
@end

@interface PVMapDriver : NSObject
@property(nonatomic, readonly) UIView *view;
+ (void)setConsent:(BOOL)granted NS_SWIFT_NAME(setConsent(_:));
- (BOOL)acquire:(NSString *)key bd09:(BOOL)bd09 authentication:(void (^)(int))authentication;
- (BOOL)open:(NSString *)key bd09:(BOOL)bd09
         tap:(void (^)(CLLocationCoordinate2D))tap authentication:(void (^)(int))authentication;
- (void)show:(CLLocationCoordinate2D)coordinate center:(BOOL)center;
@property(nonatomic, copy, nullable) void (^cameraGesture)(void);
@property(nonatomic, copy, nullable) void (^cameraChanged)(void);
- (void)showLocation:(CLLocationCoordinate2D)coordinate accuracy:(double)accuracy center:(BOOL)center;
@property(nonatomic, readonly) BOOL ready;
@property(nonatomic, copy, nullable) void (^loaded)(void);
@property(nonatomic, copy, nullable) void (^longPress)(CLLocationCoordinate2D);
- (void)move:(CLLocationCoordinate2D)coordinate zoom:(nullable NSNumber *)zoom anchor:(nullable NSValue *)anchor animated:(BOOL)animated;
- (CGPoint)screenPosition:(CLLocationCoordinate2D)coordinate;
- (void)setDeviceHeading:(nullable NSNumber *)heading;
- (void)positionControlsAbove:(CGFloat)bottom;
- (void)setSatellite:(BOOL)satellite;
- (void)targetArea:(CLLocationCoordinate2D)coordinate radius:(double)radius;
- (void)clearTargetArea;
- (void)setDarkAppearance:(BOOL)dark;
- (void)setEnglishLabels:(BOOL)english;
- (void)clearPoint;
- (void)resetNorth;
- (double)northAngle;
- (CLLocationCoordinate2D)centerCoordinate;
- (void)clearLocation;
- (void)appear;
- (void)disappear;
- (void)close;
@end
NS_ASSUME_NONNULL_END
