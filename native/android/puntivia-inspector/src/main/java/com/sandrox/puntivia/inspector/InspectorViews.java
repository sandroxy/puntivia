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
    final boolean dark;
    final int pane, sub, wash, success, bad;
    final int ink, muted, accent, tint, canvas, surface, outline, dock, dockText, selectedColor;
    final FrameLayout root, body, mapPage, mapSlot;
    final LinearLayout toolPage, navigation, pinned, shelf;
    private final FrameLayout.LayoutParams shelfBounds;
    private int navigationBottom, keyboardBottom;
    final LinearLayout tabs, tools, card, header, toolbar;
    final ScrollView toolScroll, floating;
    final TextView title, subtitle, primary, readout, mode, chip, recenterLabel;
    final InspectorMapReadings readings;
    final View liveDot;
    final ImageView modeIcon, targetIcon;
    final LinearLayout blank;
    final TextView blankTitle, blankNote;
    final ImageView arrow, needle;
    final LinearLayout accuracyMetric;
    final View disclosure, recenter, north;
    final View chipControl;
    final View[] tab = new View[2];
    private final FrameLayout dockSurface;
    private final View selectionLens;
    private int activeTab = -1;
    final Typeface serif, italic;
    final SheetDetents sheet;
    private final FrameLayout.LayoutParams cardParams, targetParams, toolbarParams, compassParams, dockParams;
    final View deviceMarker, selectedMarker;

    InspectorViews(Context context, int accentColor) {
        this.context = context;
        dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bad = dark ? 0xffff9c83 : 0xffa6382c;
        pane = dark ? 0xff23312b : 0xfffaf9f2;
        wash = dark ? 0xff2c3c32 : 0xffe8eadf;
        sub = dark ? 0xffc2cfbe : 0xff43594e;
        success = dark ? 0xffb4cc9c : 0xff32634e;
        ink = dark ? 0xffeff0df : 0xff1a3028;
        muted = dark ? 0xffa6b7a8 : 0xff59695e;
        accent = accentColor;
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

        blank = column();
        blank.setGravity(Gravity.CENTER);
        ImageView mark = icon(R.drawable.pv_art_brand, accent);
        blank.addView(mark, square(52));
        blankTitle = text(21, ink, true);
        blankTitle.setPadding(0, dp(12), 0, dp(6));
        blank.addView(blankTitle);
        blankNote = text(13, muted, false);
        blankNote.setGravity(Gravity.CENTER);
        blank.addView(blankNote);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(250), WRAP_CONTENT, Gravity.CENTER);
        mapPage.addView(blank, bp);
        blank.setTranslationY(-dp(78));
        View fade = new View(context);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {canvas, (canvas & 0xffffff) | 0xb3000000, canvas & 0xffffff}));
        mapPage.addView(fade, new FrameLayout.LayoutParams(MATCH_PARENT, dp(136), Gravity.TOP));
        View foot = new View(context);
        foot.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {canvas & 0xffffff, (canvas & 0xffffff) | 0xba000000}));
        mapPage.addView(foot, new FrameLayout.LayoutParams(MATCH_PARENT, dp(118), Gravity.BOTTOM));
        deviceMarker = marker("deviceMarker", pv_device_point);
        selectedMarker = marker("selectedMarker", pv_selection);
        toolbar = row();
        toolbar.setTag("puntivia.toolbar");
        toolbar.setPadding(dp(19), 0, dp(18), 0);

        addBrand(toolbar, 29);
        LinearLayout crs = row();
        crs.setPadding(dp(11), 0, dp(11), 0);
        crs.setBackground(shape(pane, 16, true));
        crs.setFocusable(true);
        crs.addView(icon(R.drawable.pv_back, sub), square(15));
        chip = text(11, ink, true);
        chip.setPadding(dp(7), 0, 0, 0);
        crs.addView(chip);
        chipControl = crs;
        crs.setTag("puntivia.mapOrigin");
        crs.setVisibility(View.GONE);
        LinearLayout.LayoutParams backBounds = new LinearLayout.LayoutParams(WRAP_CONTENT, dp(44));
        backBounds.leftMargin = dp(9);
        toolbar.addView(crs, backBounds);

        toolbarParams = new FrameLayout.LayoutParams(MATCH_PARENT, dp(48), Gravity.TOP);
        mapPage.addView(toolbar, toolbarParams);

        LinearLayout compass = column();
        compass.setGravity(Gravity.CENTER);
        makeAction(compass, "north", 25, canvas);
        compass.setBackground(shape(canvas, 25, true));
        TextView northLabel = text(8, ink, true);
        northLabel.setText("N");
        northLabel.setGravity(Gravity.CENTER);
        compass.addView(northLabel);
        needle = new ImageView(context);
        needle.setImageResource(R.drawable.pv_north);
        compass.addView(needle, new LinearLayout.LayoutParams(dp(13), dp(23)));
        compass.setElevation(dp(1));
        compassParams = new FrameLayout.LayoutParams(dp(49), dp(49), Gravity.TOP | Gravity.END);
        compassParams.rightMargin = dp(16);
        mapPage.addView(compass, compassParams);
        north = compass;

        card = column();
        card.setTag("puntivia.sheet");
        card.setPadding(dp(19), dp(6), dp(19), dp(12));
        card.setBackground(shape(pane, 21, true));
        card.setElevation(dp(3));
        card.setClipToOutline(true);
        cardParams = new FrameLayout.LayoutParams(
                MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mapPage.addView(card, cardParams);
        header = column();
        header.setMinimumHeight(dp(106));
        View handle = new View(context);
        handle.setBackground(shape(outline, 4, false));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(28), dp(3));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        header.addView(handle, grip);
        LinearLayout meta = row();
        meta.setPadding(0, dp(9), 0, 0);
        modeIcon = icon(R.drawable.pv_pulse, muted);
        meta.addView(modeIcon, square(14));
        mode = text(11, muted, true);
        mode.setPadding(dp(6), 0, 0, 0);
        meta.addView(mode, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        disclosureHint = text(11, muted, true);
        meta.addView(disclosureHint);
        arrow = icon(R.drawable.pv_down, muted);
        meta.addView(arrow, square(12));
        header.addView(meta);
        LinearLayout summary = row(), words = column();
        summary.setGravity(Gravity.BOTTOM);
        summary.setPadding(0, dp(10), 0, 0);
        title = text(24, ink, true);
        title.setLetterSpacing(-.035f);
        title.setTag("puntivia.status");
        subtitle = text(12, muted, false);
        subtitle.setMaxLines(2);
        subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(title);
        LinearLayout ageRow = row();
        ageRow.setPadding(0, dp(6), dp(4), 0);
        liveDot = new View(context);
        ageRow.addView(liveDot, square(6));
        ageRow.addView(subtitle);
        words.addView(ageRow);
        summary.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        readout = text(49, ink, false);
        readout.setTypeface(serif);
        readout.setGravity(Gravity.END);
        accuracyMetric = column();
        accuracyMetric.setGravity(Gravity.END);
        accuracyMetric.addView(readout);
        TextView unit = text(11, muted, false);
        unit.setText(pv_accuracy);
        unit.setGravity(Gravity.END);
        accuracyMetric.addView(unit);
        summary.addView(accuracyMetric);
        header.addView(summary, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        makeAction(header, "details", 12, pane);
        disclosure = header;
        card.addView(header);
        primary = button(pv_enable, "primary", null);
        primary.setBackground(shape(wash, 8, true));
        primary.setTextColor(ink);
        card.addView(primary);
        floating = new ScrollView(context);
        floating.setVisibility(View.GONE);
        readings = new InspectorMapReadings(this);
        floating.setFillViewport(true);
        floating.setVerticalScrollBarEnabled(false);
        floating.addView(readings.content);
        card.addView(floating, new LinearLayout.LayoutParams(MATCH_PARENT, 0));

        LinearLayout target = row();
        target.setGravity(Gravity.CENTER);
        target.setPadding(dp(13), 0, dp(13), 0);
        targetIcon = icon(R.drawable.pv_target, accent);
        target.addView(targetIcon, square(22));
        recenterLabel = text(13, accent, true);
        recenterLabel.setPadding(dp(6), 0, 0, 0);
        target.addView(recenterLabel);
        makeAction(target, "recenter", 24, pane);
        target.setBackground(shape(pane, 24, true));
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
        toolPage = column();
        navigation = row();
        navigation.setMinimumHeight(dp(61));
        navigation.setPadding(dp(16), dp(2), dp(16), dp(8));
        toolPage.addView(navigation);
        View separator = new View(context);
        separator.setBackgroundColor(outline);
        toolPage.addView(separator, new LinearLayout.LayoutParams(MATCH_PARENT, dp(1)));
        pinned = column();
        pinned.setPadding(dp(20), 0, dp(20), 0);
        toolPage.addView(pinned);
        toolPage.setFocusableInTouchMode(true);
        toolScroll.setTag("puntivia.reading");
        FrameLayout reading = new FrameLayout(context);
        toolPage.addView(reading, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        reading.addView(toolScroll, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        shelf = column();
        shelfBounds = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM);
        shelfBounds.leftMargin = dp(20);
        shelfBounds.rightMargin = dp(20);
        reading.addView(shelf, shelfBounds);
        shelf.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, oright, ob) -> {
            if (b - t != ob - ot)
                updateReadingInsets();
        });
        body.addView(toolPage, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        tabs = row();
        dockSurface = new FrameLayout(context);
        dockSurface.setTag("puntivia.dock");
        dockSurface.setPadding(dp(5), dp(5), dp(5), dp(5));
        dockSurface.setBackground(shape(dock, 30, true));
        dockSurface.setElevation(dp(5));
        selectionLens = new View(context);
        selectionLens.setBackground(shape(selectedColor, 25, false));
        selectionLens.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        dockSurface.addView(selectionLens, new FrameLayout.LayoutParams(dp(109), MATCH_PARENT));
        dockSurface.addView(tabs, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        dockParams = new FrameLayout.LayoutParams(dp(228), dp(60), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        root.addView(dockSurface, dockParams);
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
        dockSurface.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, oright, ob) -> {
            if (b - t != ob - ot)
                updateReadingInsets();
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
    final TextView disclosureHint;
    void insets(int left, int top, int right, int bottom) {
        root.setPadding(left, 0, right, 0);
        toolbarParams.topMargin = top + dp(8);
        toolbar.setLayoutParams(toolbarParams);
        compassParams.topMargin = toolbarParams.topMargin;
        north.setLayoutParams(compassParams);
        navigationBottom = bottom;
        cardParams.bottomMargin = Math.max(dp(21), bottom + dp(4)) + dp(79);
        card.setLayoutParams(cardParams);
        dockParams.bottomMargin = Math.max(dp(21), bottom + dp(4));
        dockSurface.setLayoutParams(dockParams);
        toolPage.setPadding(0, top, 0, 0);
        updateReadingInsets();
        positionControl();
    }
    void keyboardInset(int pixels) {
        if (keyboardBottom == pixels)
            return;
        keyboardBottom = pixels;
        updateReadingInsets();
    }
    private void updateReadingInsets() {
        int dock = dockSurface.isShown() || dockSurface.getVisibility() == View.VISIBLE
                ? dockParams.bottomMargin + Math.max(dockSurface.getMeasuredHeight(), dockParams.height)
                : navigationBottom;
        int cover = Math.max(dock, keyboardBottom);
        if (shelfBounds.bottomMargin != cover + dp(9)) {
            shelfBounds.bottomMargin = cover + dp(9);
            shelf.setLayoutParams(shelfBounds);
        }
        int action = shelf.getChildCount() == 0 ? 0 : shelf.getMeasuredHeight() + dp(9);
        int tail = cover + action + dp(12);
        if (tools.getPaddingBottom() != tail)
            tools.setPadding(dp(20), dp(12), dp(20), tail);
    }
    private void positionControl() {
        int margin = cardParams.bottomMargin + card.getHeight() + dp(10);
        if (targetParams.bottomMargin != margin) {
            targetParams.bottomMargin = margin;
            recenter.setLayoutParams(targetParams);
        }
    }
    void disclosure(boolean expanded) {
        disclosureHint.setText(expanded ? pv_collapse_short : pv_expand_short);
        arrow.setImageResource(expanded ? R.drawable.pv_down : R.drawable.pv_up);
    }
    android.graphics.Point focusAnchor() {
        int top = toolbar.getBottom();
        int settledTop = mapPage.getHeight() - cardParams.bottomMargin - card.getHeight() + floating.getHeight()
                - sheet.finalHeight();
        return new android.graphics.Point(mapSlot.getWidth() / 2, Math.max(0, (top + settledTop) / 2));
    }
    void addBrand(LinearLayout parent, int size) {
        parent.addView(icon(R.drawable.pv_art_brand, accent), square(size == 29 ? 25 : 22));
        TextView brand = text(size, ink, false);
        brand.setTypeface(italic);
        brand.setLetterSpacing(-0.035f);
        brand.setText(pv_brand_name);
        brand.setPadding(dp(6), 0, 0, 0);
        parent.addView(brand);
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
    CharSequence measurement(String digits, String unit, int unitSize) {
        android.text.SpannableString value = new android.text.SpannableString(digits + " " + unit);
        value.setSpan(new android.text.style.MetricAffectingSpan() {
            private void apply(android.text.TextPaint paint) {
                paint.setTypeface(italic);
                paint.setTextSize(
                        android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,
                                unitSize, context.getResources().getDisplayMetrics()));
            }
            public void updateMeasureState(android.text.TextPaint paint) {
                apply(paint);
            }
            public void updateDrawState(android.text.TextPaint paint) {
                apply(paint);
            }
        }, digits.length(), value.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return value;
    }
    TextView text(int size, int color, boolean strong) {
        TextView label = new TextView(context);
        label.setTextSize(size);
        label.setIncludeFontPadding(false);
        label.setTextColor(color);
        if (strong) {
            if (android.os.Build.VERSION.SDK_INT >= 28)
                label.setTypeface(Typeface.create(Typeface.DEFAULT, size >= 23 ? 660 : 600, false));
            else label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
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
        v.setBackground(
                new RippleDrawable(ColorStateList.valueOf(0x2682a899), shape(color, radius, false), null));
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
        item.addView(icon(image, dockText), square(18));
        TextView caption = text(14, ink, true);
        caption.setPadding(dp(7), 0, 0, 0);
        caption.setText(label);
        caption.setGravity(Gravity.CENTER);
        item.addView(caption);
        item.setContentDescription(s(label));
        tab[i] = item;
        makeAction(item, i == 0 ? "map" : "tools", 25, android.graphics.Color.TRANSPARENT);
        tabs.addView(item, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        item.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (activeTab == i && (l != ol || r != or)) placeLens(item, false);
        });
    }
    private void placeLens(View item, boolean animate) {
        if (item.getWidth() == 0) return;
        if (selectionLens.getLayoutParams().width != item.getWidth()) {
            android.view.ViewGroup.LayoutParams size = selectionLens.getLayoutParams();
            size.width = item.getWidth();
            selectionLens.setLayoutParams(size);
        }
        selectionLens.animate().cancel();
        if (animate && (android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled()))
            selectionLens.animate().translationX(item.getLeft()).setDuration(220).start();
        else selectionLens.setTranslationX(item.getLeft());
    }
    void select(boolean map) {
        mapPage.setVisibility(map ? View.VISIBLE : View.GONE);
        toolPage.setVisibility(map ? View.GONE : View.VISIBLE);
        int next = map ? 0 : 1;
        if (next == activeTab) return;
        placeLens(tab[next], activeTab >= 0 && dockSurface.isLaidOut());
        activeTab = next;
        for (int i = 0; i < 2; i++) {
            boolean selected = i == next;
            int color = selected ? 0xff263e2e : dockText;
            LinearLayout item = (LinearLayout) tab[i];
            ((ImageView) item.getChildAt(0)).setColorFilter(color);
            ((TextView) item.getChildAt(1)).setTextColor(color);
            item.setSelected(selected);
        }
    }
}
