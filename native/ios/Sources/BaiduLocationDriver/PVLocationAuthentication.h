#import <Foundation/Foundation.h>

/// Coalesces concurrent users of the vendor's single authentication delegate. Call on the main thread.
void (^PVAuthenticateLocation(NSString *key, void (^completion)(NSInteger)))(void);
