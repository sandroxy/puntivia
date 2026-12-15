#import "PVNavigationDriver.h"

@interface PVNavigationDriver () <BMKWalkCycleRoutePlanDelegate, BMKWalkNaviCalcRouteDelegate, BMKWalkCycleManagerDelegate, BMKWalkCycleTTSPlayerDelegate, BMKWalkCycleLocationServiceDelegate>
@property(nonatomic, strong) BMKWalkNavigationManager *walk;
@property(nonatomic, strong) BMKCycleNavigationManager *ride;
@property(nonatomic) BOOL light, started;
@end

@implementation PVNavigationDriver
- (BOOL)open:(BOOL)cycling controller:(UIViewController *)controller options:(BMKWalkCycleNavigationOptions *)options {
    if (cycling) {
        self.ride = [BMKCycleNavigationManager sharedManager];
        self.ride.calcRouteDelegate = self;
        self.ride.routePlanDelegate = self; self.ride.managerDelegate = self;
        self.ride.ttsPlayerDelegate = self; self.ride.locationAuthorizationDelegate = self;
        return [self.ride initNaviEngine:controller options:options];
    }
    self.walk = [BMKWalkNavigationManager sharedManager];
    self.walk.calcRouteDelegate = self;
    self.walk.routePlanDelegate = self; self.walk.managerDelegate = self;
    self.walk.ttsPlayerDelegate = self; self.walk.locationAuthorizationDelegate = self;
    return [self.walk initNaviEngine:controller options:options];
}
- (void)planWalk:(BMKWalkNaviLaunchParam *)options { [self.walk routePlanWithParams:options]; }
- (void)planRide:(BMKCycleNaviLaunchParam *)options { [self.ride routePlanWithParams:options]; }
- (void)enableAlternatives:(BOOL)enabled {
    self.walk.enableMultiRoute = enabled; self.ride.enableMultiRoute = enabled;
}
- (NSArray<BMKWalkCycleRouteResult *> *)alternatives {
    NSArray *results = self.walk ? [self.walk getWalkNaviMulRouteInfos] : [self.ride getCycleNaviMulRouteInfos];
    return results ?: @[];
}
- (void)selectAlternative:(NSInteger)index { if (self.walk) [self.walk naviCalcRoute:index]; else [self.ride naviCalcRoute:index]; }
- (BOOL)start:(UIViewController *)controller push:(BOOL)push {
    self.light = NO;
    self.started = self.walk ? [self.walk startWalkNaviWithParentController:controller isPush:push] : [self.ride startCycleNaviWithParentController:controller isPush:push];
    return self.started;
}
- (BOOL)startLight:(UIView *)parent {
    self.light = YES;
    self.started = self.walk ? [self.walk startWalkLightNaviWithParentView:parent] : [self.ride startCycleLightNaviWithParentView:parent];
    return self.started;
}
- (void)setGuidance:(id<BMKWalkCycleRouteGuidanceDelegate>)guidance {
    self.walk.routeGuidanceDelegate = guidance;
    self.ride.routeGuidanceDelegate = guidance;
}
- (void)exitGuidance {
    if (!self.started) return;
    self.started = NO;
    if (self.light) { [self.walk exitWalkLightNavi]; [self.ride exitCycleLightNavi]; }
    else { [self.walk exitWalkNomalNavi]; [self.ride exitCycleNomalNavi]; }
}
- (void)onRoutePlanResult:(BMKWalkCycleRoutePlanErrorCode)code naviType:(BMKWalkCycleNavigationType)type {
    dispatch_async(dispatch_get_main_queue(), ^{ if (self.result) self.result(code); });
}
- (void)onNaviCalcRouteResult:(BMKWalkCycleRoutePlanErrorCode)code naviType:(BMKWalkCycleNavigationType)type {
    [self onNaviCalcRouteResult:code];
}
- (void)onNaviCalcRouteResult:(BMKWalkCycleRoutePlanErrorCode)code {
    dispatch_async(dispatch_get_main_queue(), ^{ if (self.calculation) self.calculation(code); });
}
- (void)exitWalkCycleNaviView:(BMKNaviExitType)type naviType:(BMKWalkCycleNavigationType)mode {
    dispatch_async(dispatch_get_main_queue(), ^{ self.started = NO; if (self.exitResult) self.exitResult(type); });
}
- (void)onPlayTTSText:(NSString *)text prior:(BOOL)prior naviType:(BMKWalkCycleNavigationType)mode {
    if (!text.length) return;
    dispatch_async(dispatch_get_main_queue(), ^{ if (self.speech) self.speech(text, prior); });
}
- (void)onLocationServiceError:(BMKWalkCycleNavigationLocationServiceErrorCode)code {
    dispatch_async(dispatch_get_main_queue(), ^{ if (self.locationError) self.locationError(code); });
}
- (void)close {
    self.calculation = nil;
    [self setGuidance:nil];
    self.walk.calcRouteDelegate = nil; self.ride.calcRouteDelegate = nil;
    self.result = nil; self.exitResult = nil; self.speech = nil; self.locationError = nil;
    self.walk.routePlanDelegate = nil; self.ride.routePlanDelegate = nil;
    self.walk.managerDelegate = nil; self.ride.managerDelegate = nil;
    self.walk.ttsPlayerDelegate = nil; self.ride.ttsPlayerDelegate = nil;
    self.walk.locationAuthorizationDelegate = nil; self.ride.locationAuthorizationDelegate = nil;
    [self exitGuidance]; [self.walk stop]; [self.ride stop];
    if (self.walk) [BMKWalkNavigationManager destroy];
    if (self.ride) [BMKCycleNavigationManager destroy];
    self.walk = nil; self.ride = nil;
}
@end
