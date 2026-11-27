package com.sandrox.puntivia.location;

import java.util.Map;

/** Readback from the client that serves this request, including when a single joins a watch. */
public final class ProviderConfiguration {
    public final long attempt;
    public final boolean single, usesVendorDefaults;
    public final CoordinateSystem coordinateSystem;
    public final Map<BaiduLocationSettings.Option, String> values;
    ProviderConfiguration(long attempt, boolean single, boolean vendor, CoordinateSystem system,
                          Map<BaiduLocationSettings.Option, String> values) {
        this.attempt = attempt;
        this.single = single;
        usesVendorDefaults = vendor;
        coordinateSystem = system;
        this.values = values;
    }
}
