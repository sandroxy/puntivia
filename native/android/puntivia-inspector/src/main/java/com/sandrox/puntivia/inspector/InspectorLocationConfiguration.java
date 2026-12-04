package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.BaiduLocationSettings;
import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import com.sandrox.puntivia.location.PuntiviaLocation;
import com.sandrox.puntivia.location.CoordinateSystem;
import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Objects;

/** Shared editable values; request lifecycle flags are derived from the operation, never a second profile. */
final class InspectorLocationConfiguration {
    BaiduLocationSettings draft;
    String error;
    final EnumMap<Option, String> inputs = new EnumMap<>(Option.class);
    final EnumSet<Option> invalid = EnumSet.noneOf(Option.class);
    private final EnumSet<Option> pendingInputs = EnumSet.noneOf(Option.class);
    String deadline, stale;
    private String savedDeadline, savedStale;
    boolean checksStale;
    PuntiviaLocation.RecoveryPolicy recovery;

    void clear() {
        draft = null; inputs.clear(); invalid.clear(); pendingInputs.clear(); error = null;
        deadline = stale = savedDeadline = savedStale = null;
    }
    static java.util.Map<Option, String> values(BaiduLocationSettings settings, CoordinateSystem system) {
        java.util.Map<Option, String> values = new EnumMap<>(settings.preview(false, system));
        if ("false".equals(values.get(Option.AUTO_NOTIFY))) {
            java.util.Map<Option, String> enabled = settings.with(Option.AUTO_NOTIFY, "true").preview(false, system);
            for (Option key : new Option[]{Option.AUTO_MIN_MS, Option.AUTO_MAX_MS, Option.AUTO_DISTANCE_M, Option.AUTO_SENSITIVITY}) values.put(key, enabled.get(key));
        }
        return values;
    }
    void load(PuntiviaLocation runtime) {
        if (draft == null) draft = runtime.settings(false);
    }

    void loadTiming(InspectorRequestPolicy policy, PuntiviaLocation runtime) {
        if (deadline != null) return;
        deadline = seconds(policy.firstFixTimeoutMs);
        checksStale = policy.staleAfterMs != null;
        stale = policy.staleAfterMs == null ? "" : seconds(policy.staleAfterMs);
        savedDeadline = deadline; savedStale = stale;
        recovery = runtime.recoveryPolicy();
    }

    void restorePreferred() {
        draft = BaiduLocationSettings.initial(); inputs.clear(); invalid.clear(); pendingInputs.clear(); error = null;
        deadline = "90"; stale = "30"; checksStale = true;
        savedDeadline = deadline; savedStale = stale;
        recovery = PuntiviaLocation.RecoveryPolicy.PASSIVE;
    }

    String input(Option key, CoordinateSystem system) {
        if (inputs.containsKey(key)) return inputs.get(key);
        String value = values(draft, system).get(key);
        if (key.isPrivate() || value == null || value.equals("—") || key == Option.PROXY_PORT && value.equals("-1")) return "";
        return key.domain.startsWith("ms:") ? seconds(Long.parseLong(value)) : value;
    }

    boolean edit(Option key, String input) {
        inputs.put(key, input);
        try {
            String value = key.isPrivate() ? input : input.trim();
            if (value.isEmpty() && (key.isPrivate() || key.domain.equals("text") || key == Option.PROXY_PORT))
                draft = draft.followingSdk(key);
            else {
                if (key.domain.startsWith("ms:")) value = Integer.toString(new BigDecimal(value).movePointRight(3).intValueExact());
                draft = draft.with(key, value);
                Option[] dependent = key == Option.PURPOSE ? new Option[]{Option.MODE, Option.GNSS, Option.PRIORITY, Option.GNSS_NOTIFY, Option.SCAN_MS, Option.NEW_RGC, Option.ADDRESS, Option.POIS, Option.ALTITUDE, Option.DESCRIPTION, Option.WIFI_CACHE_MS}
                        : key == Option.MODE ? new Option[]{Option.GNSS, Option.PRIORITY} : new Option[0];
                for (Option child : dependent) { draft = draft.followingSdk(child); inputs.remove(child); invalid.remove(child); }
            }
            invalid.remove(key); return true;
        } catch (IllegalArgumentException | ArithmeticException problem) {
            invalid.add(key); return false;
        }
    }

    void typeInput(Option key, String input) {
        inputs.put(key, input); pendingInputs.add(key);
        try {
            String value = key.isPrivate() ? input : input.trim();
            if (!(value.isEmpty() && (key.isPrivate() || key.domain.equals("text") || key == Option.PROXY_PORT)))
                draft.with(key, key.domain.startsWith("ms:") ? Integer.toString(new BigDecimal(value).movePointRight(3).intValueExact()) : value);
            invalid.remove(key);
        } catch (IllegalArgumentException | ArithmeticException problem) { invalid.add(key); }
    }
    void finishInputs() {
        for (Option key : EnumSet.copyOf(pendingInputs)) {
            if (invalid.remove(key)) inputs.remove(key);
            else edit(key, inputs.get(key));
        }
        pendingInputs.clear();
    }
    void finishTiming() {
        if (deadline == null) return;
        try { millis(deadline); savedDeadline = deadline; }
        catch (IllegalArgumentException | ArithmeticException problem) { deadline = savedDeadline; }
        if (checksStale) {
            try { millis(stale); savedStale = stale; }
            catch (IllegalArgumentException | ArithmeticException problem) { stale = savedStale; if (stale.isEmpty()) checksStale = false; }
        }
    }

    boolean changed(Option key, BaiduLocationSettings active, CoordinateSystem system) {
        return invalid.contains(key) || !Objects.equals(values(draft, system).get(key), values(active, system).get(key))
                || key.isPrivate() && "•••".equals(draft.preview(false, system).get(key)) && !draft.hasSameOverride(key, active);
    }

    boolean timingValid() {
        try { millis(deadline); if (checksStale) millis(stale); return true; }
        catch (IllegalArgumentException | ArithmeticException problem) { return false; }
    }

    String dependencyProblem(CoordinateSystem system) {
        java.util.Map<Option, String> values = draft.preview(false, system);
        if (!"—".equals(values.get(Option.PROXY_HOST)) && Integer.parseInt(values.get(Option.PROXY_PORT)) <= 0)
            return "proxyPort";
        if ("true".equals(values.get(Option.AUTO_NOTIFY)) && Long.parseLong(values.get(Option.AUTO_MAX_MS)) <= Long.parseLong(values.get(Option.AUTO_MIN_MS)))
            return "notificationInterval";
        return null;
    }

    static long millis(String text) {
        long value = new BigDecimal(text.trim()).movePointRight(3).longValueExact();
        if (value <= 0 || value > Integer.MAX_VALUE) throw new IllegalArgumentException();
        return value;
    }
    static String seconds(long ms) { return BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString(); }

    void applyTiming(InspectorRequestPolicy policy, PuntiviaLocation runtime) {
        long first = millis(deadline);
        Long age = checksStale ? millis(stale) : null;
        policy.firstFixTimeoutMs = first; policy.staleAfterMs = age;
        runtime.setRecoveryPolicy(recovery);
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
