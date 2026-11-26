#import "PVMapDriver.h"
#import <BaiduMapAPI_Base/BMKMapManager.h>
#import <BaiduMapAPI_Map/BMKMapComponent.h>

@interface PVMapDriver () <BMKMapViewDelegate>
@property(nonatomic, strong) BMKMapView *surface;
@property(nonatomic, strong) BMKPointAnnotation *pin;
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
    if (center) [self.surface setCenterCoordinate:coordinate animated:NO];
}

- (BMKAnnotationView *)mapView:(BMKMapView *)view viewForAnnotation:(id<BMKAnnotation>)annotation {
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
    self.tap = nil;
    self.authentication = nil;
    [engine.maps removeObject:self];
    if (engine && engine.maps.count == 0) {
        engine = nil;
        [[BMKMapManager sharedInstance] stop];
    }
}
@end
