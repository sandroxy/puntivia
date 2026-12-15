package com.sandrox.puntivia.inspector;

import android.graphics.Color;

/** Emphasis surfaces share the selected accent; status colors retain their own meaning. */
final class InspectorPalette {
    final int onAccent, tint, dock, dockText, dockLine, selected, selectedInk;

    InspectorPalette(int accent, boolean dark) {
        onAccent = foreground(accent);
        tint = dark ? 0xff1c2b30 : 0xfff5f6f0;
        dock = dark ? 0xff233337 : 0xffedf2ee;
        dockText = dark ? 0xffd1d9d4 : 0xff223d3a;
        dockLine = dark ? 0x66d1d9d4 : 0x88ffffff;
        selected = dark ? 0xff394a48 : 0xffd5e3de;
        if (accent == InspectorDisplay.swatch("gold",dark)) selectedInk = dark ? 0xfff0d5b3 : 0xff644221;
        else if (accent == InspectorDisplay.swatch("blue",dark)) selectedInk = dark ? 0xffc7dcf0 : 0xff2e4d67;
        else if (accent == InspectorDisplay.swatch("silver",dark)) selectedInk = dark ? 0xffe7eee6 : 0xff344b3f;
        else selectedInk = foreground(accent) == foreground(selected) ? dockText : accent;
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
