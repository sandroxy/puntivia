#import <Foundation/Foundation.h>
NS_ASSUME_NONNULL_BEGIN
@interface PVMapSearch : NSObject
- (BOOL)start:(NSString *)kind options:(NSObject *)options reply:(void (^)(NSObject * _Nullable, NSInteger))reply NS_SWIFT_NAME(start(_:options:reply:));
- (void)cancel;
@end
NS_ASSUME_NONNULL_END
