#import "PVLocationSupplement.h"

static void PVText(NSMutableDictionary *output, NSString *key, NSString *value) {
    if (value.length) output[key] = value;
}

NSDictionary<NSString *, id> *PVLocationSupplement(BMKLocation *location) {
    if (!location) return @{};
    BMKLocationReGeocode *rgc = location.rgcData;
    NSMutableDictionary *address = [NSMutableDictionary dictionary];
    PVText(address, @"formatted", rgc.address);
    PVText(address, @"country", rgc.country); PVText(address, @"countryCode", rgc.countryCode);
    PVText(address, @"province", rgc.province); PVText(address, @"city", rgc.city);
    PVText(address, @"cityCode", rgc.cityCode); PVText(address, @"district", rgc.district);
    PVText(address, @"districtCode", rgc.adCode); PVText(address, @"town", rgc.town);
    PVText(address, @"street", rgc.street); PVText(address, @"streetNumber", rgc.streetNumber);
    NSMutableArray *places = [NSMutableArray array];
    for (BMKLocationPoi *poi in rgc.poiList) {
        NSMutableDictionary *place = [NSMutableDictionary dictionary];
        PVText(place, @"id", poi.uid); PVText(place, @"name", poi.name);
        PVText(place, @"address", poi.addr); PVText(place, @"tags", poi.tags);
        if (isfinite(poi.relaiability)) place[@"reliability"] = @(poi.relaiability);
        [places addObject:place];
    }
    NSMutableDictionary *region = [NSMutableDictionary dictionary];
    PVText(region, @"name", rgc.poiRegion.name); PVText(region, @"tags", rgc.poiRegion.tags);
    PVText(region, @"direction", rgc.poiRegion.directionDesc);
    NSDictionary *fields = @{@"provider": @(location.provider).stringValue,
                              @"mockProbability": @(location.mockProbability).stringValue};
    NSMutableDictionary *extras = [NSMutableDictionary dictionary];
    [location.extraInfo enumerateKeysAndObjectsUsingBlock:^(id key, id value, BOOL *stop) {
        if (![key isKindOfClass:NSString.class]) return;
        if ([value isKindOfClass:NSString.class]) PVText(extras, key, value);
        else if ([value isKindOfClass:NSNumber.class]) extras[key] = [value stringValue];
    }];
    NSMutableDictionary *result = [@{@"addressParts": address, @"attachedPlaces": places, @"regionFields": region,
             @"providerFields": fields, @"providerExtras": extras} mutableCopy];
    result[@"locationID"] = location.locationID;
    result[@"nativeExtras"] = location.extraInfo;
    return result;
}
