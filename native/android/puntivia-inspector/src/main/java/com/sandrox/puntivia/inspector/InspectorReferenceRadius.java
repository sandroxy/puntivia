package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

/** Only an accepted whole-meter value may change the reference circle. */
final class InspectorReferenceRadius {
    final Integer meters;
    final int message;

    private InspectorReferenceRadius(Integer meters, int message) {
        this.meters = meters;
        this.message = message;
    }

    static InspectorReferenceRadius parse(String input) {
        String text = input.trim();
        if (text.isEmpty()) return new InspectorReferenceRadius(null, pv_input_positive_integer);
        if (!text.matches("[+-]?[0-9]+")) return new InspectorReferenceRadius(null, pv_radius_whole_number);
        if (text.startsWith("-")) return new InspectorReferenceRadius(null, pv_radius_minimum);
        try {
            int meters = Integer.parseInt(text);
            return meters > 0 ? new InspectorReferenceRadius(meters, pv_input_positive_integer)
                              : new InspectorReferenceRadius(null, pv_radius_minimum);
        } catch (NumberFormatException overflow) {
            return new InspectorReferenceRadius(null, pv_radius_too_large);
        }
    }
}
