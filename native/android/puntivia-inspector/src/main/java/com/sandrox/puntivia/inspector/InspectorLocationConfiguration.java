package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.BaiduLocationSettings;
import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import com.sandrox.puntivia.location.PuntiviaLocation;

/** Shared editable values; request lifecycle flags are derived from the operation, never a second profile. */
final class InspectorLocationConfiguration {
    BaiduLocationSettings draft;
    String error;

    void load(PuntiviaLocation runtime) {
        if (draft == null) draft = runtime.settings(false);
    }

    static BaiduLocationSettings settings(BaiduLocationSettings shared, boolean single) {
        BaiduLocationSettings result = shared.with(Option.ONCE, Boolean.toString(single));
        // The continuous initial configuration is the inspector's common baseline. Preserve an
        // explicit value or SDK inheritance, including when the SDK default differs from this baseline.
        if (single && !shared.usesVendorDefaults && !shared.overrides(Option.GNSS_NOTIFY))
            result = result.with(Option.GNSS_NOTIFY, Option.GNSS_NOTIFY.initial(false));
        return result;
    }

    static void apply(PuntiviaLocation runtime, BaiduLocationSettings shared) {
        if (runtime.hasActiveRequests())
            throw new com.sandrox.puntivia.location.LocationProblem("activeRequests", "configuration", "Location requests are still active");
        BaiduLocationSettings once = settings(shared, true);
        runtime.setSettings(true, once);
        runtime.setSettings(false, settings(shared, false));
    }
}
