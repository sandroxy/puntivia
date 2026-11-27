#import <BMKLocationKit/BMKLocationComponent.h>

void PVApplyLocationOptions(BMKLocationManager *manager, NSDictionary<NSString *, NSString *> *settings);
NSDictionary<NSString *, NSString *> *PVReadLocationOptions(BMKLocationManager *manager, BOOL single,
    NSDictionary<NSString *, NSString *> *settings);
