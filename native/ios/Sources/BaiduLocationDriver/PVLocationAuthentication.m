#import "PVLocationAuthentication.h"
#import <BMKLocationKit/BMKLocationComponent.h>

@interface PVLocationAuthAttempt : NSObject <BMKLocationAuthDelegate>
@property(nonatomic, copy) NSString *key;
@property(nonatomic) NSMutableDictionary<NSUUID *, void (^)(NSInteger)> *replies;
@end

static PVLocationAuthAttempt *pending;

@implementation PVLocationAuthAttempt
- (void)onCheckPermissionState:(BMKLocationAuthErrorCode)status {
    dispatch_async(dispatch_get_main_queue(), ^{
        if (pending != self) return;
        pending = nil;
        NSArray *replies = self.replies.allValues;
        [self.replies removeAllObjects];
        for (void (^reply)(NSInteger) in replies) reply(status);
    });
}
@end

void (^PVAuthenticateLocation(NSString *key, void (^completion)(NSInteger)))(void) {
    NSCAssert([NSThread isMainThread], @"Location authentication uses the main thread");
    PVLocationAuthAttempt *attempt = pending;
    BOOL newAttempt = !attempt;
    if (newAttempt) {
        attempt = [[PVLocationAuthAttempt alloc] init];
        attempt.key = key;
        attempt.replies = [NSMutableDictionary dictionary];
        pending = attempt;
    }
    NSCAssert([attempt.key isEqual:key], @"One location key per process");
    NSUUID *token = NSUUID.UUID;
    attempt.replies[token] = [completion copy];
    if (newAttempt) [[BMKLocationAuth sharedInstance] checkPermisionWithKey:key authDelegate:attempt];
    __weak PVLocationAuthAttempt *weakAttempt = attempt;
    return [^{
        PVLocationAuthAttempt *active = weakAttempt;
        [active.replies removeObjectForKey:token];
        if (active && pending == active && active.replies.count == 0) pending = nil;
    } copy];
}
