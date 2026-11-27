#import <BaiduMapAPI_Map/BMKMapComponent.h>

@interface PVMapDrawings : NSObject
- (instancetype)initWithSurface:(BMKMapView *)surface;
- (BOOL)put:(NSString *)identifier kind:(NSString *)kind coordinates:(const CLLocationCoordinate2D *)points count:(NSUInteger)count
      text:(NSString *)text fill:(UIColor *)fill stroke:(UIColor *)stroke width:(CGFloat)width radius:(double)radius order:(NSInteger)order;
- (BOOL)putProviderOverlay:(NSString *)identifier overlay:(id<BMKOverlay>)overlay order:(NSInteger)order
                  renderer:(BMKOverlayView * _Nullable (^)(id<BMKOverlay>))renderer;
- (BOOL)remove:(NSString *)identifier;
- (void)clear;
- (NSArray<NSString *> *)identifiers;
- (NSString *)identifierForItem:(id)item;
- (BMKAnnotationView *)viewForAnnotation:(id<BMKAnnotation>)annotation;
- (BMKOverlayView *)viewForOverlay:(id<BMKOverlay>)overlay;
@end
