#import <BaiduMapAPI_Map/BMKMapComponent.h>

NS_ASSUME_NONNULL_BEGIN
@interface PVMapDrawings : NSObject
- (instancetype)initWithSurface:(BMKMapView *)surface;
- (BOOL)put:(NSString *)identifier kind:(NSString *)kind coordinates:(const CLLocationCoordinate2D *)points count:(NSUInteger)count
      text:(nullable NSString *)text fill:(UIColor *)fill stroke:(UIColor *)stroke width:(CGFloat)width radius:(double)radius order:(NSInteger)order;
- (BOOL)putProviderOverlay:(NSString *)identifier overlay:(id<BMKOverlay>)overlay order:(NSInteger)order
                  renderer:(BMKOverlayView * _Nullable (^)(id<BMKOverlay>))renderer;
- (BOOL)remove:(NSString *)identifier;
- (BOOL)putAnnotations:(NSDictionary<NSString *, id<BMKAnnotation>> *)annotations
              renderer:(BMKAnnotationView * _Nullable (^)(NSString *, id<BMKAnnotation>))renderer;
- (BOOL)putOverlays:(NSDictionary<NSString *, id<BMKOverlay>> *)overlays
          renderer:(BMKOverlayView * _Nullable (^)(NSString *, id<BMKOverlay>))renderer;
- (void)removeIdentifiers:(NSArray<NSString *> *)identifiers;
- (void)clear;
- (NSArray<NSString *> *)identifiers;
- (nullable NSString *)identifierForItem:(id)item;
- (nullable BMKAnnotationView *)viewForAnnotation:(id<BMKAnnotation>)annotation;
- (nullable BMKOverlayView *)viewForOverlay:(id<BMKOverlay>)overlay;
@end
NS_ASSUME_NONNULL_END
