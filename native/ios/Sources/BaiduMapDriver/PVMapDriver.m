#import "PVMapDriver.h"
#import <BaiduMapAPI_Base/BMKMapManager.h>
#import <BaiduMapAPI_Map/BMKMapComponent.h>

@interface PVMapDriver () <BMKMapViewDelegate>
@property(nonatomic, strong) BMKMapView *surface;
@property(nonatomic, strong) BMKPointAnnotation *pin;
@property(nonatomic, strong) BMKPointAnnotation *locationPin;
@property(nonatomic, strong) BMKCircle *accuracyCircle;
@property(nonatomic) BOOL hasChosenViewport;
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
+ (void)setConsent:(BOOL)granted { [BMKMapManager setAgreePrivacy:granted]; }

- (BOOL)open:(NSString *)key bd09:(BOOL)bd09 tap:(void (^)(CLLocationCoordinate2D))tap authentication:(void (^)(int))authentication {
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
    self.tap = tap;
    self.authentication = authentication;
    [engine.maps addObject:self];
    self.surface = [[BMKMapView alloc] initWithFrame:CGRectZero];
    if (!self.surface) { [self close]; return NO; }
    self.surface.delegate = self;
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
    if (center) {
        self.hasChosenViewport = YES;
        [self.surface setCenterCoordinate:coordinate animated:NO];
    }
}

- (void)showLocation:(CLLocationCoordinate2D)coordinate accuracy:(double)accuracy center:(BOOL)center {
    if (!self.locationPin) {
        self.locationPin = [BMKPointAnnotation new];
        self.locationPin.coordinate = coordinate;
        [self.surface addAnnotation:self.locationPin];
    } else self.locationPin.coordinate = coordinate;
    if (self.accuracyCircle) [self.surface removeOverlay:self.accuracyCircle];
    self.accuracyCircle = nil;
    if (accuracy > 0) {
        self.accuracyCircle = [BMKCircle circleWithCenterCoordinate:coordinate radius:accuracy];
        [self.surface addOverlay:self.accuracyCircle];
    }
    if (center) {
        if (!self.hasChosenViewport) self.surface.zoomLevel = 16;
        self.hasChosenViewport = YES;
        [self.surface setCenterCoordinate:coordinate animated:NO];
    }
}

- (void)setEnglishLabels:(BOOL)english { self.surface.languageType = english ? kBMKMapLanguageTypeEnglish : kBMKMapLanguageTypeChinese; }

- (void)setDarkAppearance:(BOOL)dark { self.surface.mapThemeMode = dark ? BMKMapThemeModeBasicDark : BMKMapThemeModeBasic; }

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
    self.locationPin = nil;
    self.accuracyCircle = nil;
}

- (BMKOverlayView *)mapView:(BMKMapView *)mapView viewForOverlay:(id<BMKOverlay>)overlay {
    if (overlay != self.accuracyCircle) return nil;
    BMKCircleView *view = [[BMKCircleView alloc] initWithCircle:self.accuracyCircle];
    view.fillColor = [UIColor.systemBlueColor colorWithAlphaComponent:0.12];
    view.strokeColor = [UIColor.systemBlueColor colorWithAlphaComponent:0.4];
    view.lineWidth = 1;
    return view;
}

- (void)mapStatusDidChanged:(BMKMapView *)mapView {
    if (self.cameraChanged) self.cameraChanged();
}

- (void)mapView:(BMKMapView *)mapView regionWillChangeAnimated:(BOOL)animated reason:(BMKRegionChangeReason)reason {
    if (reason == BMKRegionChangeReasonGesture) {
        self.hasChosenViewport = YES;
        if (self.cameraGesture) self.cameraGesture();
    }
}

- (BMKAnnotationView *)mapView:(BMKMapView *)view viewForAnnotation:(id<BMKAnnotation>)annotation {
    if (annotation == self.locationPin) {
        BMKAnnotationView *puck = [[BMKAnnotationView alloc] initWithAnnotation:annotation reuseIdentifier:@"puntivia-location"];
        UIGraphicsImageRenderer *renderer = [[UIGraphicsImageRenderer alloc] initWithSize:CGSizeMake(20, 20)];
        puck.image = [renderer imageWithActions:^(UIGraphicsImageRendererContext *context) {
            [UIColor.whiteColor setFill];
            [[UIBezierPath bezierPathWithOvalInRect:CGRectMake(1, 1, 18, 18)] fill];
            [UIColor.systemBlueColor setFill];
            [[UIBezierPath bezierPathWithOvalInRect:CGRectMake(4, 4, 12, 12)] fill];
        }];
        puck.centerOffset = CGPointZero;
        return puck;
    }
    if (annotation != self.pin) return nil;
    return [[BMKPinAnnotationView alloc] initWithAnnotation:annotation reuseIdentifier:@"puntivia-point"];
}

- (void)mapView:(BMKMapView *)view onClickedMapBlank:(CLLocationCoordinate2D)coordinate {
    if (self.tap) self.tap(coordinate);
}

- (void)mapView:(BMKMapView *)view onClickedMapPoi:(BMKMapPoi *)poi {
    if (self.tap) self.tap(poi.pt);
}

- (void)appear { [self.surface viewWillAppear]; }
- (void)disappear { [self.surface viewWillDisappear]; }

- (void)close {
    self.surface.delegate = nil;
    [self.surface removeFromSuperview];
    self.surface = nil;
    self.pin = nil;
    self.locationPin = nil;
    self.accuracyCircle = nil;
    self.cameraGesture = nil;
    self.cameraChanged = nil;
    self.tap = nil;
    self.authentication = nil;
    [engine.maps removeObject:self];
    if (engine && engine.maps.count == 0) {
        engine = nil;
        [[BMKMapManager sharedInstance] stop];
    }
}
@end
