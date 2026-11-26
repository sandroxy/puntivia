#import <CoreLocation/CoreLocation.h>

NS_ASSUME_NONNULL_BEGIN
typedef NS_ENUM(NSInteger, PVErrorDisposition) {
    PVErrorDispositionRetry,
    PVErrorDispositionDenied,
    PVErrorDispositionAuthentication,
    PVErrorDispositionFailed
};

@interface PVLocationDriver : NSObject
+ (PVErrorDisposition)disposition:(NSError *)error NS_SWIFT_NAME(disposition(_:));
+ (void)setConsent:(BOOL)granted NS_SWIFT_NAME(setConsent(_:));
+ (BOOL)covers:(CLLocationCoordinate2D)coordinate bd09:(BOOL)bd09 NS_SWIFT_NAME(covers(_:bd09:));
- (void)authenticate:(NSString *)key completion:(void (^)(NSInteger))completion;
- (BOOL)start:(BOOL)bd09 receive:(void (^)(CLLocation * _Nullable, NSError * _Nullable, NSDate *, BOOL, BOOL, NSString * _Nullable))receive;
- (void)observeHeading:(void (^ _Nullable)(NSNumber * _Nullable))observer;
- (void)stop;
@end
NS_ASSUME_NONNULL_END
