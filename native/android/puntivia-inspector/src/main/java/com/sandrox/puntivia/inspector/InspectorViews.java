package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorViews {
    final Context context;
    final int ink, muted, accent, tint, canvas, surface, outline;
    final LinearLayout root, tabs, tools, card;
    final FrameLayout body, mapPage, mapSlot;
    final ScrollView toolScroll, floating;
    final TextView title, subtitle, details, selection, primary, copy;
    final ImageView arrow;
    final View disclosure, recenter, north;
    final ImageView needle;
    final TextView deviceHeading, pickedHeading, deviceAddress, pickedAddress, clearPoint, copyPick;
    final LinearLayout pickedActions;
    final View[] tab = new View[2];

    InspectorViews(Context context) {
        this.context = context;
        boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xffedf5f3 : 0xff142d29;
        muted = dark ? 0xffadbfba : 0xff47635c;
        accent = dark ? 0xff85dcc5 : 0xff086750;
        tint = dark ? 0xff203e35 : 0xffdff4eb;
        canvas = dark ? 0xff0e1917 : 0xffedf3f0;
        surface = dark ? 0xff1a2925 : 0xfffcfefd;
        outline = dark ? 0xff3a4c46 : 0xffd2dfd9;
        root = column();
        root.setBackgroundColor(canvas);
        body = new FrameLayout(context);
        root.addView(body, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        mapPage = new FrameLayout(context);
        mapSlot = new FrameLayout(context);
        mapSlot.setTag("puntivia.surface");
        mapPage.addView(mapSlot, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        body.addView(mapPage);
        card = column();
        card.setPadding(dp(14), dp(4), dp(14), dp(5));
        floating = new ScrollView(context) {
            @Override
            protected void onMeasure(int w, int h) {
                int cap = Math.max(dp(80), mapPage.getHeight() * 44 / 100);
                if (mapPage.getHeight() > 0)
                    h = MeasureSpec.makeMeasureSpec(cap, MeasureSpec.AT_MOST);
                super.onMeasure(w, h);
            }
        };
        floating.setBackground(shape(surface, 20, true));
        floating.setClipToOutline(true);
        floating.setElevation(dp(5));
        floating.addView(card);
        FrameLayout.LayoutParams cardParams =
                new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        cardParams.setMargins(dp(14), dp(12), dp(14), dp(4));
        mapPage.addView(floating, cardParams);
        mapPage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.min(dp(450), r - l - dp(28));
            if (width > 0 && cardParams.width != width) {
                cardParams.width = width;
                floating.setLayoutParams(cardParams);
            }
        });
        LinearLayout head = row();
        head.setMinimumHeight(dp(62));
        head.addView(icon(R.drawable.pv_target, accent), square(32));
        LinearLayout labels = column();
        labels.setPadding(dp(10), dp(6), dp(6), dp(6));
        title = text(18, ink, true);
        title.setTag("puntivia.status");
        subtitle = text(13, muted, false);
        labels.addView(title);
        labels.addView(subtitle);
        head.addView(labels, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        arrow = icon(R.drawable.pv_down, muted);
        head.addView(arrow, square(22));
        disclosure = head;
        makeAction(head, "details", 12, surface);
        card.addView(head);
        details = text(15, ink, false);
        details.setTag("puntivia.sample");
        details.setTextIsSelectable(true);
        selection = text(14, muted, false);
        selection.setTag("puntivia.selection");
        pickedHeading = sectionTitle(pv_selection, "pickedHeading");
        deviceHeading = sectionTitle(pv_device_point, "deviceHeading");
        pickedAddress = addressLine("pickedAddress");
        deviceAddress = addressLine("deviceAddress");
        card.addView(pickedHeading);
        card.addView(selection);
        card.addView(pickedAddress);
        pickedActions = row();
        copyPick = button(pv_copy_pick, "copyPick", null);
        clearPoint = button(pv_clear_point, "clearPoint", null);
        pickedActions.addView(copyPick, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        pickedActions.addView(clearPoint, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        card.addView(pickedActions);
        card.addView(deviceHeading);
        card.addView(details);
        card.addView(deviceAddress);
        copy = button(pv_copy, "copy", null);
        primary = button(pv_enable, "primary", null);
        card.addView(copy);
        card.addView(primary);
        ImageView target = icon(R.drawable.pv_target, accent);
        target.setPadding(dp(12), dp(12), dp(12), dp(12));
        makeAction(target, "recenter", 24, surface);
        target.setContentDescription(s(pv_recenter));
        target.setElevation(dp(4));
        FrameLayout.LayoutParams targetParams =
                new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.END);
        targetParams.setMargins(dp(16), 0, dp(16), dp(35));
        mapPage.addView(target, targetParams);
        recenter = target;
        LinearLayout compass = column();
        compass.setGravity(Gravity.CENTER);
        makeAction(compass, "north", 24, surface);
        needle = new ImageView(context);
        needle.setImageResource(R.drawable.pv_north);
        compass.addView(needle, square(22));
        TextView northLabel = text(11, ink, true);
        northLabel.setText(pv_north_symbol);
        compass.addView(northLabel);
        compass.setElevation(dp(4));
        FrameLayout.LayoutParams compassParams = new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.END);
        compassParams.setMargins(dp(16), 0, dp(16), dp(90));
        mapPage.addView(compass, compassParams);
        north = compass;
        toolScroll = new ScrollView(context);
        toolScroll.setFillViewport(true);
        tools = column();
        tools.setPadding(dp(18), dp(12), dp(18), dp(16));
        toolScroll.addView(tools);
        body.addView(toolScroll);
        tabs = row();
        tabs.setPadding(dp(8), dp(4), dp(8), dp(4));
        tabs.setBackgroundColor(surface);
        root.addView(tabs, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        addTab(0, pv_map, R.drawable.pv_map);
        addTab(1, pv_tools, R.drawable.pv_tools);
    }

    private TextView sectionTitle(int label, String id) {
        TextView v = text(16, ink, true);
        v.setText(label);
        v.setPadding(0, dp(8), 0, dp(2));
        v.setTag("puntivia." + id);
        if (android.os.Build.VERSION.SDK_INT >= 28) v.setAccessibilityHeading(true);
        return v;
    }
    private TextView addressLine(String id) {
        TextView v = text(14, muted, false);
        v.setTag("puntivia." + id);
        v.setPadding(0, dp(4), 0, dp(6));
        return v;
    }
    String s(int id) {
        return context.getString(id);
    }
    int dp(int v) {
        return Math.round(v * context.getResources().getDisplayMetrics().density);
    }
    LinearLayout column() {
        LinearLayout v = new LinearLayout(context);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    LinearLayout row() {
        LinearLayout v = new LinearLayout(context);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    LinearLayout.LayoutParams square(int size) {
        return new LinearLayout.LayoutParams(dp(size), dp(size));
    }
    GradientDrawable shape(int color, int radius, boolean border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (border)
            d.setStroke(dp(1), outline);
        return d;
    }
    TextView text(int size, int color, boolean strong) {
        TextView label = new TextView(context);
        label.setTextSize(size);
        label.setTextColor(color);
        if (strong)
            label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }
    ImageView icon(int resource, int color) {
        ImageView v = new ImageView(context);
        v.setImageResource(resource);
        v.setColorFilter(color);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }
    void makeAction(View v, String id, int radius, int color) {
        v.setTag("puntivia." + id);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x2682a899), shape(color, radius, false), null));
        v.setFocusable(true);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    }
    TextView button(int label, String id, Runnable action) {
        TextView v = text(15, accent, true);
        v.setText(label);
        v.setGravity(Gravity.CENTER);
        v.setMinHeight(dp(48));
        v.setPadding(dp(12), dp(6), dp(12), dp(6));
        makeAction(v, id, 14, tint);
        if (action != null)
            v.setOnClickListener(ignored -> action.run());
        return v;
    }
    private void addTab(int i, int label, int image) {
        LinearLayout item = column();
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(dp(52));
        item.addView(icon(image, accent), square(22));
        TextView caption = text(12, ink, true);
        caption.setText(label);
        caption.setGravity(Gravity.CENTER);
        item.addView(caption);
        item.setContentDescription(s(label));
        tab[i] = item;
        tabs.addView(item, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
    }
    void select(boolean map) {
        mapPage.setVisibility(map ? View.VISIBLE : View.GONE);
        toolScroll.setVisibility(map ? View.GONE : View.VISIBLE);
        for (int i = 0; i < 2; i++) {
            boolean selected = (i == 0) == map;
            makeAction(tab[i], i == 0 ? "map" : "tools", 19, selected ? tint : surface);
            tab[i].setSelected(selected);
        }
    }
    void toolHeader(int titleId, Runnable back) {
        tools.removeAllViews();
        toolScroll.scrollTo(0, 0);
        if (back != null)
            tools.addView(button(pv_back, "back", back), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        TextView label = text(30, ink, true);
        label.setText(titleId);
        label.setPadding(dp(2), dp(13), 0, dp(13));
        tools.addView(label);
    }
    LinearLayout section() {
        LinearLayout group = column();
        group.setBackground(shape(surface, 20, true));
        group.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        lp.bottomMargin = dp(12);
        tools.addView(group, lp);
        return group;
    }
    void link(int title, int summary, int symbol, String id, Runnable action) {
        LinearLayout group = section(), line = row(), words = column();
        ImageView icon = icon(symbol, accent);
        icon.setBackground(shape(tint, 13, false));
        icon.setPadding(dp(9), dp(9), dp(9), dp(9));
        line.addView(icon, square(43));
        words.setPadding(dp(12), 0, dp(6), 0);
        TextView name = text(17, ink, true), hint = text(13, muted, false);
        name.setText(title);
        hint.setText(summary);
        words.addView(name);
        words.addView(hint);
        line.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        line.addView(icon(R.drawable.pv_chevron, muted), square(20));
        group.addView(line);
        makeAction(group, id, 20, surface);
        group.setContentDescription(s(title) + ". " + s(summary));
        group.setOnClickListener(v -> action.run());
    }
    TextView info(LinearLayout group, String id) {
        TextView v = text(15, ink, false);
        v.setTag("puntivia." + id);
        v.setTextIsSelectable(true);
        v.setPadding(0, dp(4), 0, dp(8));
        group.addView(v);
        return v;
    }
    TextView action(LinearLayout group, int title, String id, Runnable callback) {
        TextView v = button(title, id, callback);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        lp.topMargin = dp(5);
        group.addView(v, lp);
        return v;
    }
}
