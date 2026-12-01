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
/// stop suppresses pending authentication callbacks, so this must not import as an uncancellable Swift continuation.
- (void)authenticate:(NSString *)key completion:(void (^)(NSInteger))completion NS_SWIFT_DISABLE_ASYNC;
+ (NSString *)indoorAvailability;
+ (NSString *)sdkVersion NS_SWIFT_NAME(sdkVersion());
+ (BOOL)covers:(CLLocationCoordinate2D)coordinate system:(NSString *)system NS_SWIFT_NAME(covers(_:system:));
+ (CLLocationCoordinate2D)convert:(CLLocationCoordinate2D)coordinate from:(NSString *)source to:(NSString *)target
      NS_SWIFT_NAME(convert(_:from:to:));
- (BOOL)requestNetworkState:(void (^)(NSInteger state, NSError * _Nullable error, NSDate *received))observer
      NS_SWIFT_NAME(requestNetworkState(_:));
- (void)cancelNetworkObservation;
@property(nonatomic, readonly) BOOL backgroundEnabled;
/// Requires a continuous manager; restarts its acquisition to apply the SDK setting.
- (BOOL)enableBackground:(BOOL)enabled;
- (void)beginBackgroundActivity;
- (void)endBackgroundActivity;
- (void)requestTemporaryAccuracy:(NSString *)purpose completion:(void (^)(NSError * _Nullable error))completion
      NS_SWIFT_NAME(requestTemporaryAccuracy(_:completion:));
@property(nonatomic, readonly) NSDictionary<NSString *, NSString *> *effectiveSettings;
- (BOOL)start:(BOOL)bd09 single:(BOOL)single options:(NSDictionary<NSString *, NSString *> *)options
      receive:(void (^)(CLLocation * _Nullable, NSError * _Nullable, NSDate *, BOOL, NSDictionary<NSString *, id> *))receive
      NS_SWIFT_NAME(start(_:single:options:receive:));
- (BOOL)retrySingle;
- (BOOL)startWithCoordinateType:(NSString *)coordinateType single:(BOOL)single options:(NSDictionary<NSString *, NSString *> *)options
      receive:(void (^)(CLLocation * _Nullable, NSError * _Nullable, NSDate *, BOOL, NSDictionary<NSString *, id> *))receive
      NS_SWIFT_NAME(start(coordinateType:single:options:receive:));
+ (BOOL)isSupplementError:(NSError *)error NS_SWIFT_NAME(isSupplementError(_:));
- (void)observeHeading:(void (^ _Nullable)(NSNumber * _Nullable))observer;
- (void)stop;
@end
NS_ASSUME_NONNULL_END
