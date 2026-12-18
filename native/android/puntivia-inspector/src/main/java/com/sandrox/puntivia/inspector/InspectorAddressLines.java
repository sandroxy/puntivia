package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.map.PlaceAddress;

/** Both surfaces keep the provider's text. Only split at a verified administrative prefix or street. */
final class InspectorAddressLines {
    private InspectorAddressLines() {}

    // TextView has supported balanced breaks since API 23. Its current IntDef uses
    // the API 29 name for the same inlined value as Layout.BREAK_STRATEGY_BALANCED.
    @android.annotation.SuppressLint("InlinedApi")
    static final int BREAK_STRATEGY = android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED;

    static String region(PlaceAddress address) {
        return region(address.formatted, address.province, address.city, address.district, address.street);
    }

    static String region(String line, String province, String city, String district, String street) {
        String prefix = "";
        for (String part : new String[]{province, city, district})
            if (part != null && !prefix.endsWith(part)) prefix += part;
        if (line == null || prefix.isEmpty() || !line.startsWith(prefix) || line.length() == prefix.length()) return null;
        char last = prefix.charAt(prefix.length() - 1);
        if (last < 0x4E00 || last > 0x9FFF) return null;
        if (street != null && !street.isEmpty()) {
            int start = line.indexOf(street, prefix.length());
            if (start >= 0 && start == line.lastIndexOf(street)) return line.substring(0, start);
        }
        return prefix;
    }
}
