#import <UIKit/UIKit.h>
#import "PVMapSearch.h"
#import <BaiduMapAPI_Map/BMKMapComponent.h>
#import <CoreLocation/CoreLocation.h>

NS_ASSUME_NONNULL_BEGIN
@interface PVAddressRequest : NSObject
- (instancetype)initWithCoordinate:(CLLocationCoordinate2D)point
    completion:(void (^)(NSDictionary<NSString *, id> * _Nullable, NSNumber * _Nullable))completion NS_SWIFT_NAME(init(coordinate:completion:));
- (void)cancel;
@end

@interface PVMapDriver : NSObject
@property(nonatomic, weak, nullable) id<BMKMapViewDelegate> eventDelegate;
@property(nonatomic, readonly) UIView *view;
+ (void)setConsent:(BOOL)granted NS_SWIFT_NAME(setConsent(_:));
- (BOOL)acquire:(NSString *)key bd09:(BOOL)bd09 authentication:(void (^)(int))authentication;
- (BOOL)open:(NSString *)key bd09:(BOOL)bd09
         tap:(void (^)(CLLocationCoordinate2D))tap authentication:(void (^)(int))authentication;
@property(nonatomic, copy, nullable) void (^placeTap)(CLLocationCoordinate2D, NSString * _Nullable, NSString * _Nullable, NSInteger);
@property(nonatomic, copy, nullable) void (^objectTap)(NSString *);
- (BOOL)putObject:(NSString *)identifier kind:(NSString *)kind coordinates:(const CLLocationCoordinate2D *)points count:(NSUInteger)count
             text:(nullable NSString *)text fill:(UIColor *)fill stroke:(UIColor *)stroke width:(CGFloat)width radius:(double)radius order:(NSInteger)order;
- (BOOL)putProviderOverlay:(NSString *)identifier overlay:(id<BMKOverlay>)overlay order:(NSInteger)order
                  renderer:(BMKOverlayView * _Nullable (^)(id<BMKOverlay>))renderer;
@property(nonatomic, copy, nullable) void (^drawFrame)(BMKMapView *, BMKMapStatus *);
- (BOOL)removeObject:(NSString *)identifier;
- (BOOL)putAnnotations:(NSDictionary<NSString *, id<BMKAnnotation>> *)annotations
              renderer:(BMKAnnotationView * _Nullable (^)(NSString *, id<BMKAnnotation>))renderer;
- (BOOL)putOverlays:(NSDictionary<NSString *, id<BMKOverlay>> *)overlays
          renderer:(BMKOverlayView * _Nullable (^)(NSString *, id<BMKOverlay>))renderer;
- (void)removeObjects:(NSArray<NSString *> *)identifiers;
- (NSArray<NSString *> *)objectIdentifiers;
- (void)clearObjects;
- (BOOL)layer:(NSString *)layer;
- (void)setLayer:(NSString *)layer value:(BOOL)value;
- (nullable NSDictionary<NSString *, id> *)indoorFloor;
- (NSInteger)switchBuilding:(NSString *)building floor:(NSString *)floor;
- (void)show:(CLLocationCoordinate2D)coordinate center:(BOOL)center;
@property(nonatomic, copy, nullable) void (^cameraGesture)(void);
@property(nonatomic, copy, nullable) void (^cameraChanged)(void);
@property(nonatomic, copy, nullable) void (^deviceViewPositioned)(UIView *view);
- (void)showLocation:(CLLocationCoordinate2D)coordinate accuracy:(double)accuracy center:(BOOL)center;
@property(nonatomic, readonly) BOOL ready;
@property(nonatomic, copy, nullable) void (^loaded)(void);
@property(nonatomic, copy, nullable) void (^longPress)(CLLocationCoordinate2D);
- (void)move:(CLLocationCoordinate2D)coordinate zoom:(nullable NSNumber *)zoom anchor:(nullable NSValue *)anchor animated:(BOOL)animated;
- (void)initializeCamera:(CLLocationCoordinate2D)coordinate hasCenter:(BOOL)hasCenter zoom:(nullable NSNumber *)zoom;
- (BOOL)fit:(const CLLocationCoordinate2D *)points count:(NSUInteger)count padding:(UIEdgeInsets)padding;
- (CGPoint)screenPosition:(CLLocationCoordinate2D)coordinate;
- (void)setDeviceHeading:(nullable NSNumber *)heading;
- (void)positionControlsAbove:(CGFloat)bottom;
- (void)setSatellite:(BOOL)satellite;
- (void)setBasemap:(BMKMapType)basemap;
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
