#import "PVMapDriver.h"
#import "PVMapDrawings.h"
#import <BaiduMapAPI_Base/BMKMapManager.h>
#import <BaiduMapAPI_Map/BMKMapComponent.h>
#import <objc/runtime.h>

// The map can move its annotation after reporting a camera change. Notify the
// owner from the actual view, including when it returns from offscreen.
@interface PVDeviceAnnotationView : BMKAnnotationView
@property(nonatomic, copy) void (^placement)(UIView *);
@end

@implementation PVDeviceAnnotationView
- (void)didMoveToWindow {
    [super didMoveToWindow];
    if (self.placement) self.placement(self);
}
- (void)setCenter:(CGPoint)center {
    CGPoint previous = self.center;
    [super setCenter:center];
    if (self.placement && self.window && !CGPointEqualToPoint(previous, self.center)) self.placement(self);
}
- (void)setFrame:(CGRect)frame {
    CGRect previous = self.frame;
    [super setFrame:frame];
    if (self.placement && self.window && !CGRectEqualToRect(previous, self.frame)) self.placement(self);
}
@end

@interface PVMapDriver () <BMKMapViewDelegate>
@property(nonatomic, strong) BMKMapView *surface;
@property(nonatomic, strong) PVMapDrawings *drawings;
@property(nonatomic, strong) BMKPointAnnotation *pin;
@property(nonatomic, strong) BMKPointAnnotation *locationPin;
@property(nonatomic, strong) BMKCircle *accuracyCircle;
@property(nonatomic) BOOL ready;
@property(nonatomic) BMKMapType basemap;
@property(nonatomic) BOOL darkAppearance;
@property(nonatomic, strong) NSNumber *bearing;
@property(nonatomic, weak) UIImageView *tip;
@property(nonatomic, strong) BMKCircle *targetCircle;
@property(nonatomic, copy) void (^tap)(CLLocationCoordinate2D);
@property(nonatomic, copy) void (^authentication)(int);
@end

// The vendor has one map engine and one authentication delegate for the entire process.
@interface PVMapEngine : NSObject <BMKGeneralDelegate>
@property(nonatomic, strong) NSHashTable<PVMapDriver *> *maps;
@property(nonatomic, strong) NSNumber *lastStatus;
@end

static PVMapEngine *engine;
@implementation PVMapEngine
- (void)onGetPermissionState:(int)status {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (engine != self) return;
        self.lastStatus = @(status);
        for (PVMapDriver *map in self.maps.allObjects) {
            if (map.authentication) map.authentication(status);
        }
    });
}
@end

@implementation PVMapDriver
- (void)setEventDelegate:(id<BMKMapViewDelegate>)delegate {
    _eventDelegate = delegate;
    // BMKMapView caches optional delegate selectors when its delegate is assigned.
    self.surface.delegate = nil;
    self.surface.delegate = self;
}
- (BOOL)respondsToSelector:(SEL)selector {
    return [super respondsToSelector:selector] || [self.eventDelegate respondsToSelector:selector];
}
- (id)forwardingTargetForSelector:(SEL)selector {
    id delegate = self.eventDelegate;
    if ([delegate respondsToSelector:selector]) return delegate;
    return [super forwardingTargetForSelector:selector];
}
- (NSMethodSignature *)methodSignatureForSelector:(SEL)selector {
    NSMethodSignature *signature = [super methodSignatureForSelector:selector];
    if (signature) return signature;
    struct objc_method_description method = protocol_getMethodDescription(@protocol(BMKMapViewDelegate), selector, NO, YES);
    return method.types ? [NSMethodSignature signatureWithObjCTypes:method.types] : nil;
}
- (void)forwardInvocation:(NSInvocation *)invocation {
    id delegate = self.eventDelegate;
    if ([delegate respondsToSelector:invocation.selector]) { [invocation invokeWithTarget:delegate]; return; }
    // The SDK may have cached an optional selector before the host released its weak delegate.
    struct objc_method_description method = protocol_getMethodDescription(@protocol(BMKMapViewDelegate), invocation.selector, NO, YES);
    if (!method.types) { [super forwardInvocation:invocation]; return; }
    NSUInteger size = invocation.methodSignature.methodReturnLength;
    if (size) {
        void *result = calloc(1, size);
        [invocation setReturnValue:result];
        free(result);
    }
}
+ (void)setConsent:(BOOL)granted { [BMKMapManager setAgreePrivacy:granted]; }

- (BOOL)open:(NSString *)key bd09:(BOOL)bd09 tap:(void (^)(CLLocationCoordinate2D))tap authentication:(void (^)(int))authentication {
    if (![self acquire:key bd09:bd09 authentication:authentication]) return NO;
    self.tap = tap;
    self.basemap = BMKMapTypeStandard;
    self.surface = [[BMKMapView alloc] initWithFrame:CGRectZero];
    self.drawings = [[PVMapDrawings alloc] initWithSurface:self.surface];
    if (!self.surface) { [self close]; return NO; }
    self.surface.delegate = self;
    return YES;
}

- (BOOL)acquire:(NSString *)key bd09:(BOOL)bd09 authentication:(void (^)(int))authentication {
    BMK_COORD_TYPE system = bd09 ? BMK_COORDTYPE_BD09LL : BMK_COORDTYPE_COMMON;
    if (engine && [BMKMapManager getCoordinateTypeUsedInBaiduMapSDK] != system) return NO;
    if (!engine) {
        if (![BMKMapManager setCoordinateTypeUsedInBaiduMapSDK:system] ||
            [BMKMapManager getCoordinateTypeUsedInBaiduMapSDK] != system) return NO;
        PVMapEngine *group = [PVMapEngine new];
        group.maps = [NSHashTable weakObjectsHashTable];
        if (![[BMKMapManager sharedInstance] start:key generalDelegate:group]) return NO;
        engine = group;
    }
    self.authentication = authentication;
    [engine.maps addObject:self];
    if (engine.lastStatus) authentication(engine.lastStatus.intValue);
    return YES;
}

- (UIView *)view { return self.surface; }

- (void)show:(CLLocationCoordinate2D)coordinate center:(BOOL)center {
    if (!self.pin) {
        self.pin = [BMKPointAnnotation new];
        self.pin.coordinate = coordinate;
        [self.surface addAnnotation:self.pin];
    } else {
        self.pin.coordinate = coordinate;
    }
    if (center) [self.surface setCenterCoordinate:coordinate animated:NO];
}

- (void)showLocation:(CLLocationCoordinate2D)coordinate accuracy:(double)accuracy center:(BOOL)center {
    BOOL moved = !self.locationPin || self.locationPin.coordinate.latitude != coordinate.latitude ||
                 self.locationPin.coordinate.longitude != coordinate.longitude;
    if (!self.locationPin) {
        self.locationPin = [BMKPointAnnotation new];
        self.locationPin.coordinate = coordinate;
        [self.surface addAnnotation:self.locationPin];
    } else if (moved) {
        self.locationPin.coordinate = coordinate;
    }
    if (self.accuracyCircle && (moved || self.accuracyCircle.radius != accuracy)) {
        [self.surface removeOverlay:self.accuracyCircle];
        self.accuracyCircle = nil;
    }
    if (accuracy > 0 && !self.accuracyCircle) {
        self.accuracyCircle = [BMKCircle circleWithCenterCoordinate:coordinate radius:accuracy];
        [self.surface addOverlay:self.accuracyCircle];
    }
    if (center) {
        [self.surface setCenterCoordinate:coordinate animated:NO];
    }
}

- (void)setEnglishLabels:(BOOL)english { self.surface.languageType = english ? kBMKMapLanguageTypeEnglish : kBMKMapLanguageTypeChinese; }

- (void)positionControlsAbove:(CGFloat)bottom {
    UIEdgeInsets insets = UIEdgeInsetsMake(0, 14, bottom, 0);
    if (!UIEdgeInsetsEqualToEdgeInsets(self.surface.mapPadding, insets)) {
        self.surface.updateTargetScreenPtWhenMapPaddingChanged = NO;
        self.surface.mapPadding = insets;
    }
    // The SDK positions its logo and scale independently. Reserve one line for the native attribution.
    CGFloat height = CGRectGetHeight(self.surface.bounds);
    if (height > 0) {
        CGSize scale = self.surface.mapScaleBarSize;
        CGPoint origin = CGPointMake(16, MAX(0, height - bottom - 31 - MAX(scale.height, 18)));
        if (!CGPointEqualToPoint(self.surface.mapScaleBarPosition, origin)) self.surface.mapScaleBarPosition = origin;
    }
}

- (void)setDarkAppearance:(BOOL)dark {
    BOOL changed = _darkAppearance != dark;
    _darkAppearance = dark;
    [self applyBasemap];
    if (changed && self.accuracyCircle) {
        BMKOverlayView *existing = [self.surface viewForOverlay:self.accuracyCircle];
        if ([existing isKindOfClass:BMKCircleView.class]) [self styleAccuracyCircle:(BMKCircleView *)existing];
    }
}

// Both properties belong to the same renderer. Apply the host's choices once the map is initialized.
- (void)applyBasemap {
    if (!self.ready) return;
    BMKMapType type = self.basemap;
    BMKMapThemeMode theme = type == BMKMapTypeSatellite
        ? (self.darkAppearance ? BMKMapThemeModeSatelliteDark : BMKMapThemeModeSatellite)
        : (self.darkAppearance ? BMKMapThemeModeBasicDark : BMKMapThemeModeBasic);
    if (self.surface.mapType != type) self.surface.mapType = type;
    if (type != BMKMapTypeNone && self.surface.mapThemeMode != theme) self.surface.mapThemeMode = theme;
}

- (void)initializeCamera:(CLLocationCoordinate2D)coordinate hasCenter:(BOOL)hasCenter zoom:(NSNumber *)zoom {
    // Set the initial view before attachment, without a zero-sized screen anchor or animation.
    if (zoom) self.surface.zoomLevel = zoom.floatValue;
    if (hasCenter) self.surface.centerCoordinate = coordinate;
}

- (void)move:(CLLocationCoordinate2D)coordinate zoom:(NSNumber *)zoom anchor:(NSValue *)anchor animated:(BOOL)animated {
    BMKMapStatus *status = self.surface.getMapStatus;
    status.targetGeoPt = coordinate;
    status.targetScreenPt = anchor ? anchor.CGPointValue : CGPointMake(CGRectGetMidX(self.surface.bounds), CGRectGetMidY(self.surface.bounds));
    if (zoom) status.fLevel = zoom.floatValue;
    [self.surface setMapStatus:status withAnimation:animated withAnimationTime:300];
}

- (BOOL)fit:(const CLLocationCoordinate2D *)points count:(NSUInteger)count padding:(UIEdgeInsets)padding {
    if (!count || CGRectGetWidth(self.surface.bounds) <= padding.left + padding.right || CGRectGetHeight(self.surface.bounds) <= padding.top + padding.bottom) return NO;
    BMKPolyline *line = [BMKPolyline polylineWithCoordinates:(CLLocationCoordinate2D *)points count:count];
    if (!line) return NO;
    [self.surface fitVisibleMapRect:line.boundingMapRect edgePadding:padding withAnimated:NO];
    return YES;
}

- (CGPoint)screenPosition:(CLLocationCoordinate2D)coordinate {
    return [self.surface convertCoordinate:coordinate toPointToView:self.surface];
}
- (void)setDeviceHeading:(NSNumber *)heading {
    self.bearing = heading;
    self.tip.hidden = heading == nil;
    if (heading) self.tip.transform = CGAffineTransformMakeRotation((heading.doubleValue + [self northAngle]) * M_PI / 180);
}

- (void)setSatellite:(BOOL)satellite {
    [self setBasemap:satellite ? BMKMapTypeSatellite : BMKMapTypeStandard];
}
- (void)setBasemap:(BMKMapType)basemap {
    _basemap = basemap;
    [self applyBasemap];
}

- (void)targetArea:(CLLocationCoordinate2D)coordinate radius:(double)radius {
    [self clearTargetArea];
    self.targetCircle = [BMKCircle circleWithCenterCoordinate:coordinate radius:radius];
    [self.surface addOverlay:self.targetCircle];
}
- (void)clearTargetArea {
    if (self.targetCircle) [self.surface removeOverlay:self.targetCircle];
    self.targetCircle = nil;
}
- (void)mapViewDidFinishLoading:(BMKMapView *)mapView {
    if (self.ready) return;
    self.ready = YES;
    [self applyBasemap];
    if (self.loaded) self.loaded();
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapViewDidFinishLoading:mapView];
}
- (void)mapview:(BMKMapView *)mapView onLongClick:(CLLocationCoordinate2D)coordinate {
    if (self.longPress) self.longPress(coordinate);
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapview:mapView onLongClick:coordinate];
}
- (void)mapView:(BMKMapView *)mapView didSelectAnnotationView:(BMKAnnotationView *)view {
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapView:mapView didSelectAnnotationView:view];
    NSString *identifier = [self.drawings identifierForItem:view.annotation];
    if (identifier && self.objectTap) { self.objectTap(identifier); return; }
    if (view.annotation == self.pin && self.tap) {
        [mapView deselectAnnotation:self.pin animated:NO];
        self.tap(self.pin.coordinate);
    }
}

- (void)clearPoint {
    if (self.pin) [self.surface removeAnnotation:self.pin];
    self.pin = nil;
}

- (void)resetNorth { self.surface.rotation = 0; }

- (CLLocationCoordinate2D)centerCoordinate { return self.surface.centerCoordinate; }

- (double)northAngle {
    if (!self.surface.rotation) return 0;
    CLLocationCoordinate2D c = self.surface.centerCoordinate;
    CGPoint origin = [self.surface convertCoordinate:c toPointToView:self.surface];
    BOOL reverse = c.latitude > 88;
    c.latitude += reverse ? -1 : 1;
    CGPoint north = [self.surface convertCoordinate:c toPointToView:self.surface];
    double sign = reverse ? -1 : 1;
    return atan2(sign * (north.x - origin.x), sign * (origin.y - north.y)) * 180 / M_PI;
}

- (void)clearLocation {
    if (self.locationPin) [self.surface removeAnnotation:self.locationPin];
    if (self.accuracyCircle) [self.surface removeOverlay:self.accuracyCircle];
    [self setDeviceHeading:nil];
    self.locationPin = nil;
    self.accuracyCircle = nil;
}

// The geographic boundary should remain legible without tinting the entire map at street scale.
- (void)styleAccuracyCircle:(BMKCircleView *)view {
    view.strokeColor = self.darkAppearance
        ? [UIColor colorWithRed:146/255.0 green:215/255.0 blue:240/255.0 alpha:0.68]
        : [UIColor colorWithRed:35/255.0 green:95/255.0 blue:133/255.0 alpha:0.68];
    view.fillColor = self.darkAppearance
        ? [UIColor colorWithRed:161/255.0 green:213/255.0 blue:242/255.0 alpha:0.055]
        : [UIColor colorWithRed:102/255.0 green:153/255.0 blue:189/255.0 alpha:0.055];
}

- (BMKOverlayView *)mapView:(BMKMapView *)mapView viewForOverlay:(id<BMKOverlay>)overlay {
    BMKOverlayView *custom = [self.drawings viewForOverlay:overlay];
    if (custom) return custom;
    BOOL target = overlay == self.targetCircle;
    if (!target && overlay != self.accuracyCircle) return nil;
    BMKCircleView *view = [[BMKCircleView alloc] initWithCircle:(BMKCircle *)overlay];
    if (target) {
        UIColor *ink = [UIColor colorWithRed:0.20 green:0.39 blue:0.31 alpha:1];
        view.fillColor = [ink colorWithAlphaComponent:0.13];
        view.strokeColor = [ink colorWithAlphaComponent:0.65];
    } else {
        [self styleAccuracyCircle:view];
    }
    view.lineWidth = 1;
    return view;
}

- (void)mapStatusDidChanged:(BMKMapView *)mapView {
    if (self.bearing) [self setDeviceHeading:self.bearing];
    if (self.cameraChanged) self.cameraChanged();
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapStatusDidChanged:mapView];
}

- (void)mapView:(BMKMapView *)mapView regionWillChangeAnimated:(BOOL)animated reason:(BMKRegionChangeReason)reason {
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapView:mapView regionWillChangeAnimated:animated reason:reason];
    if (reason == BMKRegionChangeReasonGesture) {
        if (self.cameraGesture) self.cameraGesture();
    }
}

- (BMKAnnotationView *)mapView:(BMKMapView *)view viewForAnnotation:(id<BMKAnnotation>)annotation {
    BMKAnnotationView *custom = [self.drawings viewForAnnotation:annotation];
    if (custom) return custom;
    if (annotation == self.locationPin) {
        PVDeviceAnnotationView *puck = [[PVDeviceAnnotationView alloc] initWithAnnotation:annotation reuseIdentifier:@"puntivia-location"];
        puck.placement = self.deviceViewPositioned;
        UIGraphicsImageRenderer *renderer = [[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(20, 20)];
        puck.image = [renderer imageWithActions:^(UIGraphicsImageRendererContext *context) {
            [UIColor.whiteColor setFill];
            [[UIBezierPath bezierPathWithOvalInRect:CGRectMake(1, 1, 18, 18)] fill];
            [[UIColor colorWithRed:0.78 green:0.32 blue:0.17 alpha:1] setFill];
            [[UIBezierPath bezierPathWithOvalInRect:CGRectMake(4, 4, 12, 12)] fill];
        }];
        UIImage *arrow = [[[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(60, 60)]
            imageWithActions:^(UIGraphicsImageRendererContext *context) {
                CGContextRef canvas = context.CGContext;
                CGContextTranslateCTM(canvas, 30, 30);
                UIBezierPath *tip = [UIBezierPath bezierPath];
                [tip moveToPoint:CGPointMake(-1.1, -25.1)];
                [tip addQuadCurveToPoint:CGPointMake(1.1, -25.1) controlPoint:CGPointMake(0, -27.2)];
                [tip addLineToPoint:CGPointMake(8.7, -11.3)];
                [tip addQuadCurveToPoint:CGPointMake(7.6, -10.1) controlPoint:CGPointMake(9.5, -9.5)];
                [tip addLineToPoint:CGPointMake(1.3, -12.7)];
                [tip addQuadCurveToPoint:CGPointMake(-1.3, -12.7) controlPoint:CGPointMake(0, -13.2)];
                [tip addLineToPoint:CGPointMake(-7.6, -10.1)];
                [tip addQuadCurveToPoint:CGPointMake(-8.7, -11.3) controlPoint:CGPointMake(-9.5, -9.5)];
                [tip closePath];
                CGContextSaveGState(canvas);
                CGContextSetShadowWithColor(canvas, CGSizeZero, 2, [UIColor colorWithRed:0.21 green:0.13 blue:0.09 alpha:0.38].CGColor);
                [[UIColor colorWithRed:0.84 green:0.36 blue:0.16 alpha:1] setFill];
                [tip fill];
                CGContextRestoreGState(canvas);
                [[UIColor colorWithRed:1 green:0.99 blue:0.96 alpha:1] setStroke];
                tip.lineJoinStyle = kCGLineJoinRound;
                tip.lineWidth = 1.5;
                [tip stroke];
            }];
        // Match the map's ordering for passive geometry, device position and selected pins.
        puck.layer.zPosition = 10;
        puck.enabled = NO;
        puck.userInteractionEnabled = NO;
        puck.clipsToBounds = NO;
        UIImageView *tip = [[UIImageView alloc] initWithImage:arrow];
        tip.userInteractionEnabled = NO;
        tip.center = CGPointMake(CGRectGetMidX(puck.bounds), CGRectGetMidY(puck.bounds));
        [puck addSubview:tip];
        self.tip = tip;
        [self setDeviceHeading:self.bearing];
        puck.centerOffset = CGPointZero;
        return puck;
    }
    if (annotation != self.pin) return nil;
    BMKAnnotationView *pin = [[BMKAnnotationView alloc] initWithAnnotation:annotation reuseIdentifier:@"puntivia-point"];
    pin.image = [[[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(26, 36)] imageWithActions:^(UIGraphicsImageRendererContext *context) {
        UIBezierPath *path = [UIBezierPath bezierPath];
        [path moveToPoint:CGPointMake(13, 34)];
        [path addCurveToPoint:CGPointMake(22,15) controlPoint1:CGPointMake(13,34) controlPoint2:CGPointMake(22,22)];
        [path addArcWithCenter:CGPointMake(13,15) radius:9 startAngle:0 endAngle:-M_PI clockwise:NO];
        [path addCurveToPoint:CGPointMake(13,34) controlPoint1:CGPointMake(4,22) controlPoint2:CGPointMake(13,34)];
        [path closePath];
        [[UIColor colorWithRed:0.988 green:0.984 blue:0.961 alpha:1] setFill]; [path fill];
        UIColor *ink = [UIColor colorWithRed:0.102 green:0.188 blue:0.157 alpha:1];
        [ink setStroke]; path.lineWidth = 2; [path stroke];
        [ink setFill]; [[UIBezierPath bezierPathWithOvalInRect:CGRectMake(10,12,6,6)] fill];
    }];
    pin.layer.zPosition = 12;
    pin.centerOffset = CGPointMake(0,-17);
    return pin;
}

- (void)mapView:(BMKMapView *)view onClickedMapBlank:(CLLocationCoordinate2D)coordinate {
    if (self.tap) self.tap(coordinate);
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapView:view onClickedMapBlank:coordinate];
}

- (void)mapView:(BMKMapView *)view onClickedMapPoi:(BMKMapPoi *)poi {
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapView:view onClickedMapPoi:poi];
    if (self.placeTap) self.placeTap(poi.pt, poi.text, poi.uid, poi.trafficUGCType);
    else if (self.tap) self.tap(poi.pt);
}

- (void)mapView:(BMKMapView *)mapView onClickedBMKOverlayView:(BMKOverlayView *)view {
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapView:mapView onClickedBMKOverlayView:view];
    NSString *identifier = [self.drawings identifierForItem:view.overlay];
    if (identifier && self.objectTap) self.objectTap(identifier);
}
- (BOOL)putObject:(NSString *)identifier kind:(NSString *)kind coordinates:(const CLLocationCoordinate2D *)points count:(NSUInteger)count
             text:(NSString *)text fill:(UIColor *)fill stroke:(UIColor *)stroke width:(CGFloat)width radius:(double)radius order:(NSInteger)order {
    return [self.drawings put:identifier kind:kind coordinates:points count:count text:text fill:fill stroke:stroke width:width radius:radius order:order];
}
- (BOOL)putProviderOverlay:(NSString *)identifier overlay:(id<BMKOverlay>)overlay order:(NSInteger)order
                  renderer:(BMKOverlayView * (^)(id<BMKOverlay>))renderer {
    return [self.drawings putProviderOverlay:identifier overlay:overlay order:order renderer:renderer];
}
- (void)mapView:(BMKMapView *)mapView onDrawMapFrame:(BMKMapStatus *)status {
    if (self.drawFrame) self.drawFrame(mapView, status);
    if ([self.eventDelegate respondsToSelector:_cmd]) [self.eventDelegate mapView:mapView onDrawMapFrame:status];
}
- (BOOL)removeObject:(NSString *)identifier { return [self.drawings remove:identifier]; }
- (BOOL)putAnnotations:(NSDictionary<NSString *, id<BMKAnnotation>> *)annotations
              renderer:(BMKAnnotationView * (^)(NSString *, id<BMKAnnotation>))renderer {
    return [self.drawings putAnnotations:annotations renderer:renderer];
}
- (BOOL)putOverlays:(NSDictionary<NSString *, id<BMKOverlay>> *)overlays
          renderer:(BMKOverlayView * (^)(NSString *, id<BMKOverlay>))renderer {
    return [self.drawings putOverlays:overlays renderer:renderer];
}
- (void)removeObjects:(NSArray<NSString *> *)identifiers { [self.drawings removeIdentifiers:identifiers]; }
- (NSArray<NSString *> *)objectIdentifiers { return self.drawings.identifiers; }
- (void)clearObjects { [self.drawings clear]; }
- (BOOL)layer:(NSString *)layer {
    if ([layer isEqual:@"scroll"]) return self.surface.scrollEnabled;
    if ([layer isEqual:@"zoom"]) return self.surface.zoomEnabled;
    if ([layer isEqual:@"rotate"]) return self.surface.rotateEnabled;
    if ([layer isEqual:@"tilt"]) return self.surface.overlookEnabled;
    if ([layer isEqual:@"scale"]) return self.surface.showMapScaleBar;
    if ([layer isEqual:@"buildings"]) return self.surface.buildingsEnabled;
    if ([layer isEqual:@"trafficEvents"]) return self.surface.showTrafficUGCLayer;
    if ([layer isEqual:@"traffic"]) return self.surface.trafficEnabled;
    if ([layer isEqual:@"places"]) return self.surface.showMapPoi;
    return self.surface.baseIndoorMapEnabled;
}
- (void)setLayer:(NSString *)layer value:(BOOL)value {
    if ([layer isEqual:@"scroll"]) self.surface.scrollEnabled = value;
    else if ([layer isEqual:@"zoom"]) self.surface.zoomEnabled = value;
    else if ([layer isEqual:@"rotate"]) self.surface.rotateEnabled = value;
    else if ([layer isEqual:@"tilt"]) self.surface.overlookEnabled = value;
    else if ([layer isEqual:@"scale"]) self.surface.showMapScaleBar = value;
    else if ([layer isEqual:@"buildings"]) self.surface.buildingsEnabled = value;
    else if ([layer isEqual:@"trafficEvents"]) self.surface.showTrafficUGCLayer = value;
    else if ([layer isEqual:@"traffic"]) self.surface.trafficEnabled = value;
    else if ([layer isEqual:@"places"]) self.surface.showMapPoi = value;
    else if ([layer isEqual:@"indoor"]) self.surface.baseIndoorMapEnabled = value;
}
- (NSDictionary *)indoorFloor {
    BMKBaseIndoorMapInfo *info = [self.surface getFocusedBaseIndoorMapInfo];
    if (!info) return nil;
    NSMutableDictionary *floor = [NSMutableDictionary dictionary];
    floor[@"buildingID"] = info.strID; floor[@"floor"] = info.strFloor; floor[@"floors"] = info.arrStrFloors;
    return floor;
}
- (NSInteger)switchBuilding:(NSString *)building floor:(NSString *)floor {
    return [self.surface switchBaseIndoorMapFloor:floor withID:building];
}
- (void)appear { [self.surface viewWillAppear]; }
- (void)disappear { [self.surface viewWillDisappear]; }

- (void)close {
    self.surface.delegate = nil;
    self.surface.gestureDelegate = nil;
    [self.surface viewWillDisappear];
    _eventDelegate = nil;
    [self.drawings clear];
    self.drawings = nil;
    self.placeTap = nil;
    self.objectTap = nil;
    [self.surface removeFromSuperview];
    self.surface = nil;
    self.pin = nil;
    [self setDeviceHeading:nil];
    self.locationPin = nil;
    self.accuracyCircle = nil;
    self.cameraGesture = nil;
    self.cameraChanged = nil;
    self.deviceViewPositioned = nil;
    self.targetCircle = nil;
    self.longPress = nil;
    self.loaded = nil;
    self.tap = nil;
    self.drawFrame = nil;
    self.authentication = nil;
    [engine.maps removeObject:self];
    if (engine && engine.maps.count == 0) {
        engine = nil;
        [[BMKMapManager sharedInstance] stop];
    }
}
@end
