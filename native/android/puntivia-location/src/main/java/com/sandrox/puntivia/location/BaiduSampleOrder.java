package com.sandrox.puntivia.location;

import com.baidu.location.BDLocation;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Tracks accepted sampling times for one provider session on the main thread. */
final class BaiduSampleOrder {
    private final SimpleDateFormat networkClock = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
    private long lastEpochMs;
    private Date lastNetworkSecond;
    private boolean lastNetworkHadEpoch;

    BaiduSampleOrder() {
        networkClock.setLenient(false);
        // A fixed zone orders the network clock's fields without assigning a zone to the public fix.
        networkClock.setTimeZone(TimeZone.getTimeZone("UTC"));
    }

    /** Records the fix if accepted, otherwise returns the diagnostic stage for the raw callback. */
    String record(int rawCode, Long sampledAtMs, String providerTime, long delaySeconds) {
        // The SDK can re-stamp a stored network estimate on delivery. A positive delay identifies
        // that replay even when both its delivery timestamp and its location ID have changed.
        if (rawCode == BDLocation.TypeNetWorkLocation && delaySeconds > 0) return "networkCacheReplay";

        boolean hasEpoch = sampledAtMs != null && sampledAtMs > 0;
        if (hasEpoch && sampledAtMs <= lastEpochMs) {
            return sampledAtMs == lastEpochMs ? "sampleTimeRepeated" : "sampleOutOfOrder";
        }

        // Network subtypes share a clock. Satellite time strings can use a different time basis.
        Date second = rawCode == BDLocation.TypeNetWorkLocation ? networkSecond(providerTime) : null;
        if (second != null && lastNetworkSecond != null) {
            int order = second.compareTo(lastNetworkSecond);
            if (order < 0) return "sampleOutOfOrder";
            if (order == 0 && !(hasEpoch && lastNetworkHadEpoch)) return "sampleTimeRepeated";
        }

        if (hasEpoch) lastEpochMs = sampledAtMs;
        if (second != null) {
            lastNetworkSecond = second;
            lastNetworkHadEpoch = hasEpoch;
        }
        return null;
    }

    private Date networkSecond(String text) {
        if (text == null || text.length() != 19) return null;
        ParsePosition cursor = new ParsePosition(0);
        Date value = networkClock.parse(text, cursor);
        return cursor.getIndex() == text.length() ? value : null;
    }
}
