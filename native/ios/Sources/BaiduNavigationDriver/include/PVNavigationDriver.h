#import <BaiduMapAPI_WalkNavi/BMKWalkNaviComponent.h>
#import <UIKit/UIKit.h>

NS_ASSUME_NONNULL_BEGIN
@interface PVNavigationDriver : NSObject
@property(nonatomic, copy, nullable) void (^result)(NSInteger);
@property(nonatomic, copy, nullable) void (^calculation)(NSInteger);
@property(nonatomic, copy, nullable) void (^exitResult)(NSInteger);
@property(nonatomic, copy, nullable) void (^locationError)(NSInteger);
@property(nonatomic, copy, nullable) void (^speech)(NSString *, BOOL);
- (BOOL)open:(BOOL)cycling controller:(UIViewController *)controller options:(BMKWalkCycleNavigationOptions *)options;
- (void)planWalk:(BMKWalkNaviLaunchParam *)options;
- (void)planRide:(BMKCycleNaviLaunchParam *)options;
- (void)enableAlternatives:(BOOL)enabled;
- (NSArray<BMKWalkCycleRouteResult *> *)alternatives;
- (void)selectAlternative:(NSInteger)index;
- (BOOL)start:(UIViewController *)controller push:(BOOL)push;
- (BOOL)startLight:(UIView *)parent;
- (void)setGuidance:(nullable id<BMKWalkCycleRouteGuidanceDelegate>)guidance;
- (void)exitGuidance;
- (void)close;
@end
NS_ASSUME_NONNULL_END
