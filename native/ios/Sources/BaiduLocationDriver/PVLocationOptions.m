#import "PVLocationOptions.h"

static NSDictionary<NSString *, NSNumber *> *accuracyValues(void) {
    return @{@"navigation": @(kCLLocationAccuracyBestForNavigation), @"best": @(kCLLocationAccuracyBest),
             @"10": @(kCLLocationAccuracyNearestTenMeters), @"100": @(kCLLocationAccuracyHundredMeters),
             @"1000": @(kCLLocationAccuracyKilometer), @"3000": @(kCLLocationAccuracyThreeKilometers),
             @"reduced": @(kCLLocationAccuracyReduced)};
}
static NSDictionary<NSString *, NSNumber *> *activities(void) {
    return @{@"other": @(CLActivityTypeOther), @"automotive": @(CLActivityTypeAutomotiveNavigation),
             @"fitness": @(CLActivityTypeFitness), @"otherNavigation": @(CLActivityTypeOtherNavigation),
             @"airborne": @(CLActivityTypeAirborne)};
}
static NSString *flag(BOOL yes) { return yes ? @"true" : @"false"; }

void PVApplyLocationOptions(BMKLocationManager *m, NSDictionary<NSString *, NSString *> *v) {
    if (v[@"desiredAccuracy"]) m.desiredAccuracy = (accuracyValues()[v[@"desiredAccuracy"]] ?: @([v[@"desiredAccuracy"] doubleValue])).doubleValue;
    if (v[@"distanceFilter"]) m.distanceFilter = v[@"distanceFilter"].doubleValue;
    if (v[@"headingFilter"]) m.headingFilter = v[@"headingFilter"].doubleValue;
    if (v[@"activityType"]) m.activityType = activities()[v[@"activityType"]].integerValue;
    if (v[@"pausesAutomatically"]) m.pausesLocationUpdatesAutomatically = [v[@"pausesAutomatically"] isEqual:@"system"]
        ? [[CLLocationManager alloc] init].pausesLocationUpdatesAutomatically : v[@"pausesAutomatically"].boolValue;
    if (v[@"backgroundUpdates"]) m.allowsBackgroundLocationUpdates = v[@"backgroundUpdates"].boolValue;
    if (v[@"backgroundIndicator"]) m.showsBackgroundLocationIndicator = v[@"backgroundIndicator"].boolValue;
    if (v[@"locationTimeout"]) m.locationTimeout = v[@"locationTimeout"].integerValue;
    if (v[@"reGeocodeTimeout"]) m.reGeocodeTimeout = v[@"reGeocodeTimeout"].integerValue;
    if (v[@"continuousAddress"]) m.locatingWithReGeocode = v[@"continuousAddress"].boolValue;
    if (v[@"newReGeocode"]) m.isNeedNewVersionReGeocode = v[@"newReGeocode"].boolValue;
    if (v[@"userID"]) m.userID = v[@"userID"];
}
NSDictionary<NSString *, NSString *> *PVReadLocationOptions(BMKLocationManager *m, BOOL single,
    NSDictionary<NSString *, NSString *> *v) {
    return @{
        @"coordinateType": @(m.coordinateType).stringValue,
        @"providerAccuracyAuthorization": @(m.accuracyAuthorization).stringValue,
        @"desiredAccuracy": [accuracyValues() allKeysForObject:@(m.desiredAccuracy)].firstObject ?: @(m.desiredAccuracy).stringValue,
        @"distanceFilter": @(m.distanceFilter).stringValue, @"headingFilter": @(m.headingFilter).stringValue,
        @"headingCalibration": v[@"headingCalibration"] ?: @"undocumented",
        @"activityType": [activities() allKeysForObject:@(m.activityType)].firstObject ?: @(m.activityType).stringValue,
        @"pausesAutomatically": flag(m.pausesLocationUpdatesAutomatically), @"backgroundUpdates": flag(m.allowsBackgroundLocationUpdates),
        @"backgroundIndicator": flag(m.showsBackgroundLocationIndicator), @"locationTimeout": @(m.locationTimeout).stringValue,
        @"reGeocodeTimeout": @(m.reGeocodeTimeout).stringValue, @"continuousAddress": flag(m.locatingWithReGeocode),
        @"newReGeocode": flag(m.isNeedNewVersionReGeocode), @"userID": m.userID.length ? @"•••" : @"—",
        @"singleAddress": single ? flag([v[@"singleAddress"] boolValue]) : @"—",
        @"singleNetwork": single ? flag([v[@"singleNetwork"] boolValue]) : @"—",
        @"indoor": flag([v[@"indoor"] boolValue])
    };
}
