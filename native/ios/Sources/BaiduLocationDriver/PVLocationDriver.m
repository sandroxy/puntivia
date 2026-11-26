#import "PVLocationDriver.h"
#import <BMKLocationKit/BMKLocationComponent.h>

@interface PVLocationDriver () <BMKLocationAuthDelegate, BMKLocationManagerDelegate>
@property(nonatomic, strong) BMKLocationManager *manager;
@property(nonatomic, copy) void (^headingReply)(NSNumber *);
@property(nonatomic, copy) void (^authReply)(NSInteger);
@property(nonatomic, copy) void (^fixReply)(CLLocation *, NSError *, NSDate *, BOOL, BOOL, NSString *);
@end

@implementation PVLocationDriver
+ (PVErrorDisposition)disposition:(NSError *)error {
    if ([error.domain isEqualToString:BMKLocationErrorDomain]) {
        switch (error.code) {
            case BMKLocationErrorLocFailed: return PVErrorDispositionRetry;
            case BMKLocationErrorDenied: return PVErrorDispositionDenied;
            case BMKLocationErrorFailureAuth: return PVErrorDispositionAuthentication;
        }
    } else if ([error.domain isEqualToString:kCLErrorDomain]) {
        if (error.code == kCLErrorLocationUnknown) return PVErrorDispositionRetry;
        if (error.code == kCLErrorDenied) return PVErrorDispositionDenied;
    }
    return PVErrorDispositionFailed;
}

+ (void)setConsent:(BOOL)granted {
    [[BMKLocationAuth sharedInstance] setAgreePrivacy:granted];
}

+ (BOOL)covers:(CLLocationCoordinate2D)coordinate bd09:(BOOL)bd09 {
    return [BMKLocationManager BMKLocationDataAvailableForCoordinate:coordinate
        withCoorType:bd09 ? BMKLocationCoordinateTypeBMK09LL : BMKLocationCoordinateTypeGCJ02];
}

- (void)authenticate:(NSString *)key completion:(void (^)(NSInteger))completion {
    self.authReply = completion;
    [[BMKLocationAuth sharedInstance] checkPermisionWithKey:key authDelegate:self];
}

- (void)onCheckPermissionState:(BMKLocationAuthErrorCode)status {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (self.authReply) {
            void (^reply)(NSInteger) = self.authReply;
            self.authReply = nil;
            reply(status);
        }
    });
}

- (BOOL)start:(BOOL)bd09 receive:(void (^)(CLLocation *, NSError *, NSDate *, BOOL, BOOL, NSString *))receive {
    self.manager = [[BMKLocationManager alloc] init];
    if (!self.manager) return NO;
    self.fixReply = receive;
    self.manager.coordinateType = bd09 ? BMKLocationCoordinateTypeBMK09LL : BMKLocationCoordinateTypeGCJ02;
    self.manager.activityType = CLActivityTypeOther;
    self.manager.locatingWithReGeocode = NO;
    self.manager.delegate = self;
    [self.manager startUpdatingLocation];
    return YES;
}

- (void)BMKLocationManager:(BMKLocationManager *)manager didUpdateLocation:(BMKLocation *)location orError:(NSError *)error {
    CLLocation *sample = location.location;
    NSDate *received = [NSDate date];
    NSString *floor = location.floorString.length ? location.floorString : sample.floor ? @(sample.floor.level).stringValue : nil;
    BOOL indoor = floor.length > 0 || location.buildingID.length > 0 || location.buildingName.length > 0;
    BOOL system = location && location.provider == BMKLocationProviderIOS;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (self.manager == manager && self.fixReply) self.fixReply(sample, error, received, system, indoor, floor);
    });
}

- (void)BMKLocationManager:(BMKLocationManager *)manager didFailWithError:(NSError *)error {
    if ([error.domain isEqualToString:BMKLocationErrorDomain] && error.code == BMKLocationErrorHeadingFailed) {
        [self BMKLocationManager:manager didUpdateHeading:nil];
        return;
    }
    [self BMKLocationManager:manager didUpdateLocation:nil orError:error];
}

- (void)observeHeading:(void (^)(NSNumber *))observer {
    self.headingReply = observer;
    if (observer && [BMKLocationManager headingAvailable]) {
        self.manager.headingFilter = 1;
        [self.manager startUpdatingHeading];
    } else [self.manager stopUpdatingHeading];
}
- (void)BMKLocationManager:(BMKLocationManager *)manager didUpdateHeading:(CLHeading *)heading {
    NSNumber *bearing = heading && heading.headingAccuracy >= 0 && heading.trueHeading >= 0 && heading.trueHeading < 360
        ? @(heading.trueHeading) : nil;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (self.manager == manager && self.headingReply) self.headingReply(bearing);
    });
}

- (void)stop {
    self.headingReply = nil;
    [self.manager stopUpdatingHeading];
    self.authReply = nil;
    self.fixReply = nil;
    self.manager.delegate = nil;
    [self.manager stopUpdatingLocation];
    self.manager = nil;
}
@end
