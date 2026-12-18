package com.sandrox.puntivia.inspector;

import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.map.PlaceAddress;

/** A visual line break must preserve the full address, including its original spelling. */
final class InspectorAddressHeading extends LinearLayout {
    InspectorAddressHeading(InspectorViews ui, PlaceAddress address) {
        super(ui.context);
        setOrientation(VERTICAL);
        setTag("puntivia.nearbyAddress");
        setPadding(0, ui.dp(22), 0, ui.dp(6));
        String line = address.formatted;
        if (line == null) {
            TextView missing = ui.text(15, ui.sub, false);
            missing.setText(R.string.pv_field_absent);
            addView(missing);
            return;
        }
        setContentDescription(line);
        String region = InspectorAddressLines.region(address);
        if (region != null) {
            LinearLayout locality = ui.row();
            locality.setGravity(Gravity.CENTER_VERTICAL);
            locality.setPadding(0, 0, 0, ui.dp(8));
            locality.addView(ui.icon(R.drawable.pv_pin, ui.accent), ui.square(16));
            TextView label = ui.text(15, ui.sub, false);
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            label.setPadding(ui.dp(5), 0, 0, 0);
            label.setText(region);
            locality.addView(label);
            addView(locality);
        }
        TextView street = ui.text(24, ui.ink, true);
        street.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_BALANCED);
        street.setLineSpacing(ui.dp(4), 1);
        street.setText(region == null ? line : line.substring(region.length()));
        addView(street);
    }
}
