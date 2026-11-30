package com.sandrox.puntivia.location;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/** Readback from the client that serves this request, including when a single joins a watch. */
public final class ProviderConfiguration {
    public final long attempt, configuredAtMs;
    public final int processId;
    /** Version reported by this SDK client at configuration readback. */
    public final String providerVersion;
    public final boolean single, usesVendorDefaults;
    public final CoordinateSystem coordinateSystem;
    public final Set<BaiduLocationSettings.Option> overrides;
    /** Explicit option arguments before the provider applies presets or clamps values. */
    public final Map<BaiduLocationSettings.Option, String> arguments;
    public final Map<BaiduLocationSettings.Option, String> values;
    ProviderConfiguration(long attempt, boolean single, BaiduLocationSettings settings, CoordinateSystem system,
                          Map<BaiduLocationSettings.Option, String> values, String providerVersion) {
        configuredAtMs = System.currentTimeMillis();
        processId = android.os.Process.myPid();
        this.providerVersion = providerVersion;
        this.attempt = attempt;
        this.single = single;
        usesVendorDefaults = settings.usesVendorDefaults;
        EnumSet<BaiduLocationSettings.Option> keys = EnumSet.noneOf(BaiduLocationSettings.Option.class);
        for (BaiduLocationSettings.Option key : BaiduLocationSettings.Option.values())
            if (settings.overrides(key)) keys.add(key);
        overrides = Collections.unmodifiableSet(keys);
        coordinateSystem = system;
        arguments = settings.arguments(single);
        this.values = Collections.unmodifiableMap(new java.util.LinkedHashMap<>(values));
    }
}
