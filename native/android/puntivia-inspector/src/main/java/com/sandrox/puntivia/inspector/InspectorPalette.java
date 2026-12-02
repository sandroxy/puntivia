package com.sandrox.puntivia.inspector;

import android.graphics.Color;

/** Emphasis surfaces share the selected accent; status colors retain their own meaning. */
final class InspectorPalette {
    final int onAccent, tint, dock, dockText, dockLine, selected, selectedInk;

    InspectorPalette(int accent, boolean dark) {
        onAccent = foreground(accent);
        tint = 0xfffaf9f2;
        dock = accent;
        dockText = onAccent;
        dockLine = (onAccent & 0xffffff) | 0x40000000;
        selected = tint;
        selectedInk = accent;
    }

    static int foreground(int color) {
        double luminance = .2126 * linear(Color.red(color)) + .7152 * linear(Color.green(color)) + .0722 * linear(Color.blue(color));
        return luminance > .179 ? Color.BLACK : Color.WHITE;
    }

    private static double linear(int value) {
        double channel = value / 255d;
        return channel <= .04045 ? channel / 12.92 : Math.pow((channel + .055) / 1.055, 2.4);
    }
}
