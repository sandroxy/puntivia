package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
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
    final int ink, muted, accent, tint, canvas, surface, outline, dock, dockText, selectedColor;
    final FrameLayout root, body, mapPage, mapSlot;
    final LinearLayout tabs, tools, card, header, toolbar;
    final ScrollView toolScroll, floating;
    final TextView title, subtitle, details, selection, primary, copy, readout, mode, chip, recenterLabel;
    final ImageView arrow, needle;
    final LinearLayout accuracyMetric;
    final View disclosure, recenter, north;
    final TextView deviceAddress, pickedAddress, copyPick;
    final View[] tab = new View[2];
    final Typeface serif, italic;
    final SheetDetents sheet;
    private final FrameLayout.LayoutParams cardParams, targetParams, toolbarParams, compassParams, dockParams;
    final View deviceMarker, selectedMarker;

    InspectorViews(Context context) {
        this.context = context;
        boolean dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) ==
                       Configuration.UI_MODE_NIGHT_YES;
        ink = dark ? 0xffeff0df : 0xff1a3028;
        muted = dark ? 0xffa6b7a8 : 0xff59695e;
        accent = dark ? 0xffff9d6c : 0xffad3e1c;
        tint = dark ? 0xff4c3529 : 0xfff2e3d6;
        canvas = dark ? 0xff17231f : 0xfff5f3eb;
        surface = dark ? 0xff23312a : 0xfffcfbf5;
        outline = dark ? 0xff425246 : 0xffced2c4;
        dock = dark ? 0xff17251f : 0xff21372e;
        dockText = dark ? 0xffc5d4c6 : 0xffd3ddd1;
        selectedColor = dark ? 0xffdce4cc : 0xffeff2e2;
        serif = Typeface.createFromAsset(context.getAssets(), "type/InstrumentSerif-Regular.ttf");
        italic = Typeface.createFromAsset(context.getAssets(), "type/InstrumentSerif-Italic.ttf");
        root = new FrameLayout(context);
        root.setBackgroundColor(canvas);
        body = root;
        mapPage = new FrameLayout(context);
        mapSlot = new FrameLayout(context);
        mapSlot.setTag("puntivia.surface");
        mapPage.addView(mapSlot, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        body.addView(mapPage, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        deviceMarker = marker("deviceMarker", pv_device_point);
        selectedMarker = marker("selectedMarker", pv_selection);
        toolbar = row();
        toolbar.setTag("puntivia.toolbar");
        toolbar.setPadding(dp(16), 0, dp(16), 0);
        toolbar.setBackground(
                new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[] {canvas, canvas & 0x00ffffff}));
        addBrand(toolbar);
        toolbar.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        chip = text(12, ink, true);
        chip.setGravity(Gravity.CENTER);
        chip.setPadding(dp(13), 0, dp(13), 0);
        chip.setBackground(shape(surface, 24, true));
        toolbar.addView(chip, new LinearLayout.LayoutParams(WRAP_CONTENT, dp(44)));
        toolbarParams = new FrameLayout.LayoutParams(MATCH_PARENT, dp(55), Gravity.TOP);
        mapPage.addView(toolbar, toolbarParams);

        LinearLayout compass = column();
        compass.setGravity(Gravity.CENTER);
        makeAction(compass, "north", 25, surface);
        TextView northLabel = text(10, ink, true);
        northLabel.setText(pv_north_symbol);
        compass.addView(northLabel);
        needle = new ImageView(context);
        needle.setImageResource(R.drawable.pv_north);
        compass.addView(needle, square(22));
        compass.setElevation(dp(2));
        compassParams = new FrameLayout.LayoutParams(dp(49), dp(49), Gravity.TOP | Gravity.END);
        compassParams.rightMargin = dp(16);
        mapPage.addView(compass, compassParams);
        north = compass;

        card = column();
        card.setTag("puntivia.sheet");
        card.setPadding(dp(19), dp(3), dp(19), dp(9));
        card.setBackground(shape(surface, 21, true));
        card.setElevation(dp(5));
        card.setClipToOutline(true);
        cardParams =
                new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mapPage.addView(card, cardParams);
        header = column();
        header.setMinimumHeight(dp(112));
        View handle = new View(context);
        handle.setBackground(shape(outline, 4, false));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(30), dp(3));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        header.addView(handle, grip);
        LinearLayout meta = row();
        meta.setPadding(0, dp(4), 0, 0);
        mode = text(12, muted, true);
        meta.addView(mode, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        disclosureHint = text(12, muted, true);
        meta.addView(disclosureHint);
        arrow = icon(R.drawable.pv_down, muted);
        meta.addView(arrow, square(16));
        header.addView(meta);
        LinearLayout summary = row(), words = column();
        title = text(24, ink, true);
        title.setTag("puntivia.status");
        subtitle = text(13, muted, false);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(title);
        words.addView(subtitle);
        summary.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        readout = text(47, ink, false);
        readout.setTypeface(serif);
        accuracyMetric = column();
        accuracyMetric.setGravity(Gravity.END);
        accuracyMetric.addView(readout);
        TextView unit = text(11, muted, false);
        unit.setText(pv_accuracy);
        accuracyMetric.addView(unit);
        summary.addView(accuracyMetric);
        header.addView(summary, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        makeAction(header, "details", 12, surface);
        disclosure = header;
        card.addView(header);
        primary = button(pv_enable, "primary", null);
        card.addView(primary);
        floating = new ScrollView(context);
        floating.setVisibility(View.GONE);
        LinearLayout content = column();
        View rule = new View(context);
        rule.setBackgroundColor(outline);
        content.addView(rule, new LinearLayout.LayoutParams(MATCH_PARENT, dp(1)));
        details = text(14, ink, false);
        selection = text(16, ink, false);
        details.setTag("puntivia.sample");
        selection.setTag("puntivia.selection");
        for (TextView value : new TextView[] {details, selection}) {
            value.setTypeface(Typeface.MONOSPACE);
            value.setTextIsSelectable(true);
            value.setPadding(0, dp(12), 0, dp(6));
            content.addView(value);
        }
        deviceAddress = addressLine("deviceAddress");
        pickedAddress = addressLine("pickedAddress");
        content.addView(deviceAddress);
        content.addView(pickedAddress);
        copy = button(pv_copy, "copy", null);
        copyPick = button(pv_copy_pick, "copyPick", null);
        content.addView(copy);
        content.addView(copyPick);
        floating.addView(content);
        card.addView(floating, new LinearLayout.LayoutParams(MATCH_PARENT, 0));

        LinearLayout target = row();
        target.setGravity(Gravity.CENTER);
        target.setPadding(dp(13), 0, dp(13), 0);
        target.addView(icon(R.drawable.pv_target, accent), square(22));
        recenterLabel = text(14, accent, true);
        recenterLabel.setPadding(dp(6), 0, 0, 0);
        target.addView(recenterLabel);
        makeAction(target, "recenter", 24, surface);
        target.setElevation(dp(3));
        targetParams = new FrameLayout.LayoutParams(WRAP_CONTENT, dp(48), Gravity.BOTTOM | Gravity.END);
        targetParams.rightMargin = dp(16);
        mapPage.addView(target, targetParams);
        recenter = target;
        sheet = new SheetDetents(this);

        toolScroll = new ScrollView(context);
        toolScroll.setFillViewport(true);
        tools = column();
        toolScroll.addView(tools);
        body.addView(toolScroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        tabs = row();
        tabs.setPadding(dp(5), dp(5), dp(5), dp(5));
        tabs.setBackground(shape(dock, 30, true));
        tabs.setElevation(dp(5));
        dockParams = new FrameLayout.LayoutParams(dp(228), dp(60), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        root.addView(tabs, dockParams);
        addTab(0, pv_map, R.drawable.pv_map);
        addTab(1, pv_tools, R.drawable.pv_tools);
        card.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> positionControl());
        mapPage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int width = Math.min(dp(490), Math.max(1, r - l - dp(32)));
            if (cardParams.width != width) {
                cardParams.width = width;
                card.setLayoutParams(cardParams);
            }
            if (b - t != ob - ot)
                sheet.resized();
        });
        insets(0, 0, 0, 0);
    }

    private View marker(String id, int label) {
        View target = new View(context);
        target.setContentDescription(s(label));
        target.setTag("puntivia." + id);
        target.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        target.setVisibility(View.GONE);
        mapPage.addView(target, new FrameLayout.LayoutParams(dp(24), dp(32)));
        return target;
    }
    void placeMarker(View marker, android.graphics.Point p, boolean pin) {
        if (p == null || p.x < 0 || p.y < 0 || p.x > mapPage.getWidth() || p.y > mapPage.getHeight()) {
            marker.setVisibility(View.GONE);
            return;
        }
        marker.setX(p.x - dp(24) / 2f);
        marker.setY(p.y - (pin ? dp(32) : dp(32) / 2f));
        marker.setVisibility(View.VISIBLE);
    }
    private final TextView disclosureHint;
    void insets(int left, int top, int right, int bottom) {
        root.setPadding(left, 0, right, 0);
        toolbarParams.topMargin = top;
        toolbar.setLayoutParams(toolbarParams);
        compassParams.topMargin = top + dp(62);
        north.setLayoutParams(compassParams);
        cardParams.bottomMargin = bottom + dp(83);
        card.setLayoutParams(cardParams);
        dockParams.bottomMargin = bottom + dp(10);
        tabs.setLayoutParams(dockParams);
        tools.setPadding(dp(18), top + dp(18), dp(18), bottom + dp(90));
        positionControl();
    }
    private void positionControl() {
        int margin = cardParams.bottomMargin + card.getHeight() + dp(8);
        if (targetParams.bottomMargin != margin) {
            targetParams.bottomMargin = margin;
            recenter.setLayoutParams(targetParams);
        }
    }
    void disclosure(boolean expanded) {
        disclosureHint.setText(expanded ? pv_collapse_short : pv_expand_short);
        arrow.setImageResource(expanded ? R.drawable.pv_up : R.drawable.pv_down);
    }
    android.graphics.Point focusAnchor() {
        int top = toolbar.getBottom();
        int settledTop = mapPage.getHeight() - cardParams.bottomMargin - card.getHeight() + floating.getHeight() -
                         sheet.finalHeight();
        return new android.graphics.Point(mapSlot.getWidth() / 2, Math.max(0, (top + settledTop) / 2));
    }
    void addBrand(LinearLayout parent) {
        parent.addView(icon(R.drawable.pv_art_brand, accent), square(22));
        TextView brand = text(29, ink, false);
        brand.setTypeface(italic);
        brand.setText("Puntivia");
        brand.setPadding(dp(6), 0, 0, 0);
        parent.addView(brand);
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
        LinearLayout item = row();
        item.setGravity(Gravity.CENTER);
        item.setMinimumHeight(dp(48));
        item.addView(icon(image, dockText), square(19));
        TextView caption = text(12, ink, true);
        caption.setPadding(dp(5), 0, 0, 0);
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
            makeAction(tab[i], i == 0 ? "map" : "tools", 19, selected ? selectedColor : dock);
            int color = selected ? 0xff263e2e : dockText;
            LinearLayout item = (LinearLayout)tab[i];
            ((ImageView)item.getChildAt(0)).setColorFilter(color);
            ((TextView)item.getChildAt(1)).setTextColor(color);
            item.setSelected(selected);
        }
    }
    void toolHeader(int titleId, Runnable back) {
        tools.removeAllViews();
        toolScroll.scrollTo(0, 0);
        if (back == null) {
            LinearLayout brand = row();
            addBrand(brand);
            tools.addView(brand);
        }
        if (back != null)
            tools.addView(button(pv_back, "back", back), new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        TextView label = text(30, ink, true);
        label.setText(titleId == pv_tools ? pv_tools_title : titleId);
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
    TextView hero(Runnable action) {
        LinearLayout group = section();
        group.setPadding(dp(20), dp(18), dp(20), dp(18));
        LinearLayout row = row(), words = column();
        TextView title = text(18, 0xffeff2e2, true);
        title.setText(pv_requests);
        TextView label = text(13, 0xffd3ddd1, false);
        label.setText(pv_latest_first);
        TextView value = text(55, 0xffeff2e2, false);
        value.setTypeface(serif);
        words.addView(title);
        words.addView(value);
        words.addView(label);
        row.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        ImageView chart = new ImageView(context);
        chart.setImageResource(R.drawable.pv_art_chart);
        chart.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chart, square(90));
        group.addView(row);
        makeAction(group, "requests", 20, 0xff254335);
        group.setOnClickListener(v -> action.run());
        return value;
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
