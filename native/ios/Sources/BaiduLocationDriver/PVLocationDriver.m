#import "PVLocationDriver.h"
#import "PVLocationOptions.h"
#import <CoreBluetooth/CoreBluetooth.h>
#import <BMKLocationKit/BMKLocationComponent.h>

@interface PVLocationDriver () <BMKLocationAuthDelegate, BMKLocationManagerDelegate>
@property(nonatomic, strong) BMKLocationManager *manager;
@property(nonatomic, copy) void (^headingReply)(NSNumber *);
@property(nonatomic, copy) void (^authReply)(NSInteger);
@property(nonatomic, copy) void (^fixReply)(CLLocation *, NSError *, NSDate *, BOOL, NSDictionary<NSString *, id> *);
@property(nonatomic, readwrite) NSDictionary<NSString *, NSString *> *effectiveSettings;
@property(nonatomic) NSNumber *headingCalibration;
@property(nonatomic) BOOL requestedIndoor, singleAddress, singleNetwork;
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

+ (NSString *)indoorAvailability {
#if defined(PUNTIVIA_INDOOR) && !TARGET_OS_SIMULATOR
    if (![[NSBundle mainBundle] objectForInfoDictionaryKey:@"NSBluetoothAlwaysUsageDescription"]) return @"missingBluetoothUsage";
    if ([CBManager authorization] == CBManagerAuthorizationNotDetermined) return @"bluetoothNotDetermined";
    if ([CBManager authorization] != CBManagerAuthorizationAllowedAlways) return @"bluetoothNotAuthorized";
    return @"available";
#else
    return @"standardPackage";
#endif
}

- (BOOL)start:(BOOL)bd09 single:(BOOL)single options:(NSDictionary<NSString *, NSString *> *)options
      receive:(void (^)(CLLocation *, NSError *, NSDate *, BOOL, NSDictionary<NSString *, id> *))receive {
    BMKLocationManager *manager = [[BMKLocationManager alloc] init];
    if (!manager) return NO;
    self.manager = manager;
    self.fixReply = receive;
    self.headingCalibration = options[@"headingCalibration"] ? @([options[@"headingCalibration"] boolValue]) : nil;
    manager.delegate = self;
    manager.coordinateType = bd09 ? BMKLocationCoordinateTypeBMK09LL : BMKLocationCoordinateTypeGCJ02;
    PVApplyLocationOptions(manager, options);
    self.effectiveSettings = PVReadLocationOptions(manager, single, options);
    self.requestedIndoor = options[@"indoor"].boolValue;
    if (self.requestedIndoor) [manager tryIndoorLocation];
    if (!single) {
        [manager startUpdatingLocation];
        return YES;
    }
    self.singleAddress = options[@"singleAddress"].boolValue;
    self.singleNetwork = options[@"singleNetwork"].boolValue;
    return [self retrySingle];
}
+ (BOOL)isSupplementError:(NSError *)error {
    return [error.domain isEqual:BMKLocationErrorDomain] &&
        (error.code == BMKLocationErrorGetExtraNetworkFailed || error.code == BMKLocationErrorGetExtraParseFailed);
}
- (BOOL)retrySingle {
    BMKLocationManager *manager = self.manager;
    __weak typeof(self) weakSelf = self;
    BOOL network = self.singleNetwork;
    return [manager requestLocationWithReGeocode:self.singleAddress withNetworkState:network
        completionBlock:^(BMKLocation *location, BMKLocationNetworkState state, NSError *error) {
            [weakSelf deliver:location error:error manager:manager network:network ? @(state) : nil];
        }];
}

- (void)deliver:(BMKLocation *)location error:(NSError *)error manager:(BMKLocationManager *)manager network:(NSNumber *)network {
    CLLocation *sample = location.location;
    NSDate *received = [NSDate date];
    NSString *floor = location.floorString.length ? location.floorString : sample.floor ? @(sample.floor.level).stringValue : nil;
    NSMutableDictionary *details = [NSMutableDictionary dictionary];
    details[@"floor"] = floor;
    details[@"buildingID"] = location.buildingID;
    details[@"buildingName"] = location.buildingName;
    details[@"address"] = location.rgcData.address;
    details[@"description"] = location.rgcData.locationDescribe;
    details[@"places"] = [location.rgcData.poiList valueForKey:@"name"];
    details[@"poiRegion"] = location.rgcData.poiRegion.name;
    details[@"network"] = network;
    BOOL system = location && location.provider == BMKLocationProviderIOS;
    dispatch_async(dispatch_get_main_queue(), ^{
        if (self.manager == manager && self.fixReply) self.fixReply(sample, error, received, system, details);
    });
}
- (void)BMKLocationManager:(BMKLocationManager *)manager didUpdateLocation:(BMKLocation *)location orError:(NSError *)error {
    [self deliver:location error:error manager:manager network:nil];
}

- (void)BMKLocationManager:(BMKLocationManager *)manager didFailWithError:(NSError *)error {
    if ([error.domain isEqualToString:BMKLocationErrorDomain] && error.code == BMKLocationErrorHeadingFailed) {
        [self BMKLocationManager:manager didUpdateHeading:nil];
        return;
    }
    [self BMKLocationManager:manager didUpdateLocation:nil orError:error];
}

- (BOOL)respondsToSelector:(SEL)selector {
    if (selector == @selector(BMKLocationManagerShouldDisplayHeadingCalibration:)) return self.headingCalibration != nil;
    return [super respondsToSelector:selector];
}
- (BOOL)BMKLocationManagerShouldDisplayHeadingCalibration:(BMKLocationManager *)manager {
    return self.headingCalibration.boolValue;
}

- (void)observeHeading:(void (^)(NSNumber *))observer {
    self.headingReply = observer;
    if (observer && [BMKLocationManager headingAvailable]) {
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
    if (self.requestedIndoor) [self.manager stopIndoorLocation];
    self.requestedIndoor = NO;
    [self.manager stopUpdatingHeading];
    self.authReply = nil;
    self.fixReply = nil;
    self.manager.delegate = nil;
    [self.manager stopUpdatingLocation];
    self.manager = nil;
}
@end
