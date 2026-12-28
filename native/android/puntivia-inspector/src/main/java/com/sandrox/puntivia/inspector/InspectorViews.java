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
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import static android.view.ViewGroup.LayoutParams.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorViews {
    final Context context;
    final boolean dark;
    private final boolean sideAction;
    final int pane, sub, wash, success, bad;
    final InspectorPalette palette;
    final int ink, muted, accent, tint, canvas, surface, outline, controlLine, dock, dockText, selectedColor;
    final int secondaryFill, onFaceFill, destructiveFill, disabledFill, disabledInk;
    final View insertionGuide;
    private InspectorDrawing guideEditor;
    final FrameLayout root, scene, body, mapPage, mapSlot, mapBackdrop;
    final InspectorGlassOwner glassOwner;
    final View paper;
    final InspectorToolSurface[] toolPages = new InspectorToolSurface[4];
    private final View readingFade;
    private int navigationBottom, keyboardBottom;
    final LinearLayout card, header, toolbar, routeJourney, routeTimeline;
    final ScrollView floating;
    final TextView title, subtitle, primary, readout, mode, recenterLabel;
    final InspectorMapReadings readings;
    final View liveDot, detailDivider;
    final ImageView modeIcon, targetIcon;
    final ProgressBar targetProgress;
    final LinearLayout blank;
    final TextView blankTitle, blankNote;
    final ImageView arrow, needle, retry;
    final LinearLayout accuracyMetric;
    final View disclosure, recenter, north, recordingPlate;
    final FrameLayout recordingSlot;
    private boolean hasRecording;
    final View[] tab = new View[4];
    final InspectorDock dockSurface;
    final InspectorMapActions mapActions;
    private int activeTab = -1;
    final Typeface serif, italic, displaySerif;
    // Instrument Serif has no tabular figures; reserve it for branding and use native serif measurements.
    final Typeface numericSerif = Typeface.create("serif", Typeface.NORMAL);
    final SheetDetents sheet;
    private final FrameLayout.LayoutParams cardParams, targetParams, toolbarParams, compassParams, dockParams;
    final FrameLayout deviceLayer;
    final View deviceMarker, selectedMarker;
    final ImageView deviceSymbol;
    final InspectorReticle reticle;
    final LinearLayout drawingPanel, geometryActions;
    final TextView geometryEdit, geometryRemove, geometryTest;
    final ImageView drawingCrosshair, drawingRename;
    final TextView drawingTitle, drawingNote, drawingSave, drawingCancel, drawingAdd, drawingUndo, drawingVertices;
    private final FrameLayout.LayoutParams drawingParams;

    InspectorViews(Context context, int accentColor) {
        this(context, accentColor, null);
    }
    InspectorViews(Context context, int accentColor, InspectorGlassOwner glassOwner) {
        this.context = context;
        this.glassOwner = glassOwner;
        dark = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bad = dark ? 0xffef9f99 : 0xff9a302b;
        pane = dark ? 0xff1c2b30 : 0xfff5f6f0;
        wash = dark ? 0xff27383d : 0xffdce6e2;
        secondaryFill = dark ? 0xff34474c : 0xffceddd8;
        onFaceFill = dark ? 0xff40595a : 0xfff7f8ef;
        destructiveFill = dark ? 0xff452e30 : 0xfff4dfdb;
        disabledFill = dark ? 0xff222e31 : 0xffe4e7e4;
        disabledInk = dark ? 0xff72807d : 0xff7b8884;
        sub = dark ? 0xffb7c4bd : 0xff405956;
        success = dark ? 0xffb6d2a3 : 0xff2d643e;
        ink = dark ? 0xffeeede3 : 0xff182e32;
        muted = dark ? 0xffa8b9b4 : 0xff4a605f;
        accent = accentColor;
        palette = new InspectorPalette(accent, dark);
        tint = palette.tint;
        canvas = dark ? 0xff111e22 : 0xffe6ebe6;
        surface = dark ? 0xff1c2b30 : 0xfff5f6f0;
        controlLine = dark ? 0xff8fa6a2 : 0xff627773;
        outline = dark ? 0xff39494a : 0xffb8c8c4;
        dock = palette.dock;
        dockText = palette.dockText;
        selectedColor = palette.selected;
        displaySerif = Typeface.createFromAsset(context.getAssets(), "type/PuntiviaDisplaySC-Regular.ttf");
        serif = Typeface.createFromAsset(context.getAssets(), "type/InstrumentSerif-Regular.ttf");
        italic = Typeface.createFromAsset(context.getAssets(), "type/InstrumentSerif-Italic.ttf");
        root = new FrameLayout(context);
        root.setBackgroundColor(canvas);
        body = new FrameLayout(context);
        // An inline selector reads only the page paper, never its own subtree or the map.
        paper = new View(context);
        paper.setBackground(InspectorOptics.material(this, InspectorOptics.Material.CANVAS, 0));
        body.addView(paper, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        mapPage = new FrameLayout(context);
        mapSlot = new FrameLayout(context);
        mapSlot.setTag("puntivia.surface");
        mapBackdrop = new FrameLayout(context);
        mapBackdrop.addView(mapSlot, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        insertionGuide = new View(context) {
            private final android.graphics.Paint stroke = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            @Override protected void onDraw(android.graphics.Canvas canvas) {
                if (guideEditor == null || !guideEditor.inserting()) return;
                android.graphics.Point origin = focusAnchor();
                stroke.setStrokeWidth(dp(2));
                stroke.setColor(accent);
                stroke.setPathEffect(new android.graphics.DashPathEffect(new float[]{dp(5), dp(4)}, 0));
                guideEditor.drawGuide(canvas, origin, stroke);
            }
        };
        insertionGuide.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mapBackdrop.addView(insertionGuide, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        scene = new FrameLayout(context);
        root.addView(scene, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        // The controls can yield to a recording without detaching the SDK's texture.
        scene.addView(mapBackdrop, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        scene.addView(mapPage, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        scene.addView(body, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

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
        blank.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> positionMapNotice());
        View fade = new View(context);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {canvas, (canvas & 0xffffff) | 0xb3000000, canvas & 0xffffff}));
        mapBackdrop.addView(fade, new FrameLayout.LayoutParams(MATCH_PARENT, dp(136), Gravity.TOP));
        // Move artwork and accessibility together. The parent spans the dial so
        // hardware clipping cannot crop it to the smaller accessibility target.
        deviceLayer = new FrameLayout(context);
        deviceLayer.setVisibility(View.INVISIBLE);
        reticle = new InspectorReticle(this);
        int side = reticle.diameter();
        mapPage.addView(deviceLayer, new FrameLayout.LayoutParams(side, side));
        deviceSymbol = new ImageView(context);
        deviceSymbol.setScaleType(ImageView.ScaleType.CENTER);
        deviceLayer.addView(deviceSymbol, new FrameLayout.LayoutParams(2 * dp(33), 2 * dp(33), Gravity.CENTER));
        deviceLayer.addView(reticle, new FrameLayout.LayoutParams(side, side));
        deviceMarker = marker("deviceMarker", pv_device_point);
        deviceLayer.addView(deviceMarker, new FrameLayout.LayoutParams(2 * dp(12), 2 * dp(16), Gravity.CENTER));
        selectedMarker = marker("selectedMarker", pv_selection);
        selectedMarker.setVisibility(View.GONE);
        mapPage.addView(selectedMarker, new FrameLayout.LayoutParams(dp(24), dp(32)));
        toolbar = row();
        toolbar.setClipChildren(false);
        toolbar.setClipToPadding(false);
        toolbar.setTag("puntivia.toolbar");
        toolbar.setPadding(dp(16), 0, dp(16), 0);

        mapActions = new InspectorMapActions(this);
        toolbarParams = new FrameLayout.LayoutParams(MATCH_PARENT, dp(48), Gravity.TOP);
        mapPage.addView(toolbar, toolbarParams);

        LinearLayout compass = column();
        compass.setGravity(Gravity.CENTER);
        TextView northLabel = text(8, accent, true);
        northLabel.setText("N");
        northLabel.setGravity(Gravity.CENTER);
        compass.addView(northLabel);
        needle = new ImageView(context);
        needle.setImageResource(R.drawable.pv_north);
        compass.addView(needle, new LinearLayout.LayoutParams(dp(13), dp(23)));
        north = InspectorMapActions.surface(this, compass, "north");
        compassParams = new FrameLayout.LayoutParams(dp(49), dp(49), Gravity.TOP | Gravity.END);
        compassParams.rightMargin = dp(16);
        mapPage.addView(north, compassParams);

        Configuration viewport = context.getResources().getConfiguration();
        sideAction = viewport.orientation == Configuration.ORIENTATION_LANDSCAPE && viewport.screenWidthDp >= 540;
        card = column();
        card.setTag("puntivia.sheet");
        card.setPadding(dp(19), dp(6), dp(19), dp(sideAction ? 8 : 12));
        card.setBackground(InspectorOptics.material(this,InspectorOptics.Material.FACE,21));
        card.setElevation(dp(3));
        card.setClipToOutline(true);
        card.setClipToPadding(false);
        cardParams = new FrameLayout.LayoutParams(
                MATCH_PARENT, WRAP_CONTENT, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        mapPage.addView(card, cardParams);
        header = column();
        header.setMinimumHeight(dp(sideAction ? 56 : 86));
        View handle = new View(context);
        handle.setBackground(shape(outline, 4, false));
        LinearLayout.LayoutParams grip = new LinearLayout.LayoutParams(dp(28), dp(3));
        grip.gravity = Gravity.CENTER_HORIZONTAL;
        header.addView(handle, grip);
        LinearLayout meta = row();
        meta.setPadding(0, dp(sideAction ? 4 : 9), 0, 0);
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
        summary.setGravity(Gravity.CENTER_VERTICAL);
        summary.setPadding(0, dp(sideAction ? 4 : 10), 0, 0);
        title = text(18, ink, true);
        title.setMaxLines(2); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setLetterSpacing(-.035f);
        title.setTag("puntivia.status");
        subtitle = text(12, muted, false);
        LinearLayout status = row(); status.setGravity(Gravity.CENTER_VERTICAL);
        status.addView(title, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        retry = new android.widget.ImageButton(context);
        retry.setImageResource(R.drawable.pv_refresh); retry.setImageTintList(ColorStateList.valueOf(accent));
        retry.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        retry.setPadding(dp(12), dp(12), dp(12), dp(12));
        retry.setContentDescription(s(pv_retry)); makeAction(retry, "retryLocation", 22, pane);
        InspectorActionButton.cardIcon(retry, this);
        retry.setVisibility(View.GONE); status.addView(retry, square(44)); words.addView(status);
        LinearLayout ageRow = row();
        ageRow.setPadding(0, dp(sideAction ? 2 : 6), dp(4), 0);
        liveDot = new View(context);
        ageRow.addView(liveDot, square(6));
        ageRow.addView(subtitle, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        words.addView(ageRow);
        summary.addView(words, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        readout = text(30, ink, false);
        readout.setTypeface(numericSerif);
        readout.setGravity(Gravity.END);
        accuracyMetric = column();
        accuracyMetric.setGravity(Gravity.END);
        accuracyMetric.addView(readout);
        TextView unit = text(11, muted, false);
        unit.setText(pv_accuracy);
        unit.setGravity(Gravity.END);
        accuracyMetric.addView(unit);
        if (context.getResources().getConfiguration().fontScale >= 1.3f) {
            summary.setOrientation(LinearLayout.VERTICAL);
            words.setLayoutParams(new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            accuracyMetric.setOrientation(LinearLayout.HORIZONTAL);
            accuracyMetric.setGravity(Gravity.CENTER_VERTICAL);
            readout.setLayoutParams(new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
            unit.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            unit.setGravity(Gravity.START);
            unit.setPadding(dp(6), 0, 0, 0);
        }
        summary.addView(accuracyMetric);
        status.addOnLayoutChangeListener((view, l, t, r, b, ol, ot, or, ob) -> {
            int available = Math.max(0, status.getWidth() - (retry.getVisibility() == View.VISIBLE ? dp(44) : 0));
            if (title.getMaxWidth() != available) title.setMaxWidth(available);
        });
        header.addView(summary, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        makeAction(header, "details", 12, android.graphics.Color.TRANSPARENT);
        disclosure = header;
        primary = button(pv_enable, "primary", null);
        InspectorActionButton.style(primary, this, true, false, 10);
        if (sideAction) {
            LinearLayout band = row();
            band.setGravity(Gravity.CENTER_VERTICAL);
            band.addView(header, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            LinearLayout.LayoutParams action = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            action.leftMargin = dp(12);
            primary.setMaxWidth(dp(154));
            band.addView(primary, action);
            card.addView(band);
        } else card.addView(header);
        routeJourney = column();
        routeJourney.setPadding(0, dp(10), 0, dp(10));
        routeJourney.setVisibility(View.GONE);
        card.addView(routeJourney);
        if (!sideAction) card.addView(primary);
        detailDivider = new View(context); detailDivider.setBackgroundColor(outline);
        detailDivider.setTag("puntivia.mapDivider"); detailDivider.setVisibility(View.GONE);
        card.addView(detailDivider, new LinearLayout.LayoutParams(MATCH_PARENT, dp(1)));
        floating = new ScrollView(context);
        floating.setTag("puntivia.mapReadings");
        floating.setVisibility(View.GONE);
        readings = new InspectorMapReadings(this);
        floating.setFillViewport(false);
        int shadowGutter = dp(8);
        // The scroll child owns the gutters so its clipped bounds include button shadows.
        readings.content.setPadding(shadowGutter, dp(12), shadowGutter, readings.content.getPaddingBottom());
        floating.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        floating.setVerticalScrollBarEnabled(true);
        floating.setScrollbarFadingEnabled(false);
        floating.setScrollBarSize(dp(2));
        if (android.os.Build.VERSION.SDK_INT >= 29) floating.setVerticalScrollbarThumbDrawable(shape((muted & 0x00ffffff) | 0x66000000, 1, false));
        LinearLayout detailContent=column(); detailContent.addView(readings.content);
        geometryTest=text(14,ink,true); geometryTest.setText(pv_region_test);
        geometryTest.setGravity(Gravity.CENTER_VERTICAL); geometryTest.setMinHeight(dp(44));
        geometryTest.setPadding(0,dp(12),0,dp(12)); makeAction(geometryTest,"region.geometry",0,android.graphics.Color.TRANSPARENT);
        android.graphics.drawable.Drawable regionChevron = context.getDrawable(R.drawable.pv_chevron).mutate();
        regionChevron.setTint(sub); regionChevron.setBounds(0,0,dp(12),dp(12));
        geometryTest.setCompoundDrawables(null,null,regionChevron,null); geometryTest.setCompoundDrawablePadding(dp(8));
        LinearLayout.LayoutParams testBounds = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        testBounds.leftMargin = testBounds.rightMargin = shadowGutter;
        testBounds.topMargin = dp(10);
        detailContent.addView(geometryTest, testBounds);geometryTest.setVisibility(View.GONE);
        geometryActions=row();geometryActions.setPadding(shadowGutter,dp(10),shadowGutter,0);geometryActions.setVisibility(View.GONE);
        geometryEdit=button(pv_drawing_edit,"editSelectedObject",null);geometryRemove=button(pv_remove_object,"removeSelectedObject",null);
        InspectorActionButton.style(geometryEdit,this,false,false,10,InspectorActionButton.Elevation.ON_FACE);
        InspectorActionButton.style(geometryRemove,this,false,true,10,InspectorActionButton.Elevation.ON_FACE);
        for (TextView action : new TextView[]{geometryEdit, geometryRemove}) { action.setTextSize(13); action.setPadding(dp(8),dp(10),dp(8),dp(10)); }
        LinearLayout.LayoutParams editing = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1); editing.leftMargin=dp(8); geometryActions.addView(geometryEdit,editing);
        LinearLayout.LayoutParams removal=new LinearLayout.LayoutParams(0,-2,1);removal.leftMargin=dp(8);geometryActions.addView(geometryRemove,removal);detailContent.addView(geometryActions);
        routeTimeline=column(); routeTimeline.setPadding(shadowGutter,dp(12),shadowGutter,dp(4)); routeTimeline.setVisibility(View.GONE);
        detailContent.addView(routeTimeline); floating.addView(detailContent);
        LinearLayout.LayoutParams detailBounds = new LinearLayout.LayoutParams(MATCH_PARENT, 0);
        detailBounds.leftMargin = detailBounds.rightMargin = -shadowGutter;
        card.addView(floating, detailBounds);

        LinearLayout target = row();
        target.setGravity(Gravity.CENTER);
        target.setPadding(dp(13), 0, dp(13), 0);
        targetIcon = icon(R.drawable.pv_target, accent);
        FrameLayout targetSlot = new FrameLayout(context);
        targetSlot.addView(targetIcon, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        targetProgress = new ProgressBar(context);
        targetProgress.setIndeterminateTintList(ColorStateList.valueOf(accent));
        targetProgress.setVisibility(View.GONE);
        targetSlot.addView(targetProgress, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        target.addView(targetSlot, square(22));
        recenterLabel = text(13, accent, true);
        recenterLabel.setPadding(dp(6), 0, 0, 0);
        target.addView(recenterLabel);
        recenter = InspectorMapActions.surface(this, target, "recenter");
        targetParams = new FrameLayout.LayoutParams(WRAP_CONTENT, dp(48), Gravity.BOTTOM | Gravity.END);
        targetParams.rightMargin = dp(16);
        mapPage.addView(recenter, targetParams);
        recordingSlot = new FrameLayout(context);
        recordingPlate = InspectorMapActions.surface(this,recordingSlot,"mapRecording");
        recordingPlate.setVisibility(View.GONE);
        FrameLayout.LayoutParams recordingParams = new FrameLayout.LayoutParams(dp(166),dp(48),Gravity.LEFT|Gravity.TOP);
        recordingParams.leftMargin = dp(16);
        mapPage.addView(recordingPlate,recordingParams);
        if (glassOwner != null) glassOwner.bindMapSurfaces(this);
        recenter.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { mapActions.position(); positionRecording(); });
        toolbar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> mapActions.position());
        sheet = new SheetDetents(this);

        for (int i = 0; i < toolPages.length; i++) {
            toolPages[i] = new InspectorToolSurface(this);
            body.addView(toolPages[i], new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
        // Keep content visible through and below the dock. Only soften the gesture edge.
        readingFade = new View(context);
        readingFade.setTag("puntivia.readingFade");
        int base = InspectorOptics.canvasBottom(dark);
        readingFade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{base & 0xffffff, base & 0xffffff, base & 0xffffff, 0x94000000 | (base & 0xffffff)}));
        readingFade.setClickable(true); // Never tap through the lower edge into a hidden action.
        readingFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        body.addView(readingFade, new FrameLayout.LayoutParams(MATCH_PARENT, 0, Gravity.BOTTOM));
        dockSurface = glassOwner == null ? new InspectorDock(this) : glassOwner.create(this);
        dockParams = new FrameLayout.LayoutParams(dp(360), dp(64), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        root.addView(dockSurface, dockParams);
        addTab(0, pv_map, R.drawable.pv_map);
        addTab(1, pv_tools, R.drawable.pv_tools);
        addTab(2, pv_history, R.drawable.pv_history);
        addTab(3, pv_application, R.drawable.pv_settings);
        drawingCrosshair = icon(R.drawable.pv_target, accent); drawingCrosshair.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        mapPage.addView(drawingCrosshair, new FrameLayout.LayoutParams(dp(28), dp(28)));
        drawingPanel = column(); drawingPanel.setPadding(dp(14), dp(14), dp(14), dp(14));
        drawingPanel.setClipChildren(false);
        drawingPanel.setClipToPadding(false);
        drawingPanel.setBackground(InspectorOptics.material(this,InspectorOptics.Material.FACE,21)); drawingPanel.setTag("puntivia.drawingPanel");
        drawingTitle = text(18, ink, true); drawingNote = text(12, sub, false); drawingNote.setTag("puntivia.vertexCount");
        drawingNote.setPadding(0, dp(6), 0, dp(10));
        drawingRename=icon(R.drawable.pv_edit,accent);InspectorActionButton.cardIcon(drawingRename,this);
        drawingRename.setTag("puntivia.drawingRename");drawingRename.setContentDescription(s(pv_drawing_rename));
        LinearLayout drawingHeading=row();drawingHeading.setGravity(Gravity.CENTER_VERTICAL);drawingHeading.addView(drawingTitle,new LinearLayout.LayoutParams(0,-2,1));drawingHeading.addView(drawingRename,new LinearLayout.LayoutParams(dp(48),dp(48)));
        drawingPanel.addView(drawingHeading); drawingPanel.addView(drawingNote);
        drawingSave = button(pv_drawing_done, "mapSaveGeometry", () -> {});
        drawingCancel = button(pv_cancel, "mapCancelGeometry", () -> {});
        drawingAdd = button(pv_add_center, "addCenter", () -> {});
        drawingUndo = button(pv_undo_vertex, "undoVertex", () -> {});
        InspectorActionButton.style(drawingAdd, this, false, false, 10,InspectorActionButton.Elevation.ON_FACE);
        InspectorActionButton.leadingIcon(drawingAdd, this, R.drawable.pv_target, 18, 6);
        InspectorMapActions.installDrawingToolbar(this, drawingCancel, drawingUndo, drawingSave);
        LinearLayout actions = row(); actions.addView(drawingAdd, new LinearLayout.LayoutParams(0, -2, 1));
        actions.setClipChildren(false);

        drawingPanel.addView(actions);
        drawingVertices = text(13, accent, true);
        drawingVertices.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        drawingVertices.setMinHeight(dp(48));
        ColorStateList disclosureInk = new ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}}, new int[]{disabledInk, accent});
        drawingVertices.setTextColor(disclosureInk);
        android.graphics.drawable.Drawable disclosure = context.getDrawable(R.drawable.pv_down).mutate();
        disclosure.setBounds(0, 0, dp(14), dp(14));
        drawingVertices.setCompoundDrawablesRelative(null, null, disclosure, null);
        drawingVertices.setCompoundDrawableTintList(disclosureInk);
        makeAction(drawingVertices, "drawingVertices", 10, android.graphics.Color.TRANSPARENT);
        LinearLayout.LayoutParams properties = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        properties.topMargin = dp(8);
        drawingPanel.addView(drawingVertices, properties);
        drawingParams = new FrameLayout.LayoutParams(cardParams); mapPage.addView(drawingPanel, drawingParams);
        drawingPanel.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> positionControl());
        renderDrawing(null);
        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, oright, ob) -> {
            int width = Math.min(dp(360), r - l - root.getPaddingLeft() - root.getPaddingRight() - dp(32));
            if (width > 0 && dockParams.width != width) {
                dockParams.width = width;
                dockSurface.setLayoutParams(dockParams);
            }
        });
        card.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> { mapActions.position(); positionControl(); sheet.resized(); });
        toolbar.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> positionMapNotice());
        mapPage.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            positionMapNotice();
            int width = Math.min(dp(490), Math.max(1, r - l - dp(32)));
            if (cardParams.width != width) {
                cardParams.width = width;
                card.setLayoutParams(cardParams);
                if (drawingPanel != null) { drawingParams.width = width; drawingPanel.setLayoutParams(drawingParams); }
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
        return target;
    }
    void indexDevice(android.graphics.Point position, boolean showScale, float northAngle) {
        if (position != null) {
            deviceLayer.setX(position.x - reticle.diameter() / 2f);
            deviceLayer.setY(position.y - reticle.diameter() / 2f);
        }
        deviceLayer.setVisibility(position == null ? View.INVISIBLE : View.VISIBLE);
        boolean inside = position != null && position.x >= 0 && position.x <= mapPage.getWidth()
                && position.y >= 0 && position.y <= mapPage.getHeight();
        deviceMarker.setVisibility(inside ? View.VISIBLE : View.INVISIBLE);
        reticle.updateScale(showScale && position != null, northAngle);
    }
    void indexSelection(android.graphics.Point p) {
        if (p == null || p.x < 0 || p.y < 0 || p.x > mapPage.getWidth() || p.y > mapPage.getHeight()) {
            selectedMarker.setVisibility(View.GONE);
            return;
        }
        selectedMarker.setX(p.x - dp(24) / 2f);
        selectedMarker.setY(p.y - dp(32));
        selectedMarker.setVisibility(View.VISIBLE);
    }
    final TextView disclosureHint;
    void padMapControls(View controls) {
        controls.setPadding(0,Math.max(0,toolbarParams.topMargin-dp(8)),0,navigationBottom);
    }
    void insets(int left, int top, int right, int bottom) {
        root.setPadding(left, 0, right, 0);
        toolbarParams.topMargin = top + dp(8);
        toolbar.setLayoutParams(toolbarParams);
        compassParams.topMargin = toolbarParams.topMargin;
        north.setLayoutParams(compassParams);
        navigationBottom = bottom;
        for (InspectorToolSurface page : toolPages) page.setPadding(0, top, 0, 0);
        layoutFooter();
    }
    private void layoutFooter() {
        // Reserve the SDK attribution row above the dock without moving the navigation targets.
        boolean compact = body.getVisibility() == View.VISIBLE || (sideAction && blank.getVisibility() != View.GONE);
        dockParams.bottomMargin = navigationBottom + dp(8);
        cardParams.bottomMargin = dockParams.bottomMargin + dockParams.height + dp(compact ? 9 : 44);
        card.setLayoutParams(cardParams);
        drawingParams.bottomMargin = cardParams.bottomMargin;
        drawingPanel.setLayoutParams(drawingParams);
        dockSurface.setLayoutParams(dockParams);
        FrameLayout.LayoutParams fade = (FrameLayout.LayoutParams) readingFade.getLayoutParams();
        fade.height = dockParams.bottomMargin + dockParams.height / 2;
        readingFade.setLayoutParams(fade);
        updateReadingInsets();
        positionControl();
    }
    void keyboardInset(int pixels) {
        if (keyboardBottom == pixels)
            return;
        keyboardBottom = pixels;
        readingFade.setVisibility(pixels > navigationBottom ? View.GONE : View.VISIBLE);
        updateReadingInsets();
    }
    int mapFooterBottom() { return dockParams.bottomMargin + dockParams.height + dp(11); }
    void spaceMapSummary(boolean expanded, boolean route) {
        int gap = !sideAction && !route && (expanded || primary.getVisibility() == View.VISIBLE) ? dp(12) : 0;
        if (header.getPaddingBottom() != gap) header.setPadding(0, 0, 0, gap);
        sheet.resized();
    }
    int mapDetailBudget() {
        int summary = Math.max(header.getHeight(), header.getMinimumHeight());
        if (primary.getVisibility() == View.VISIBLE)
            summary = sideAction ? Math.max(summary, primary.getHeight()) : summary + primary.getHeight();
        summary += card.getPaddingTop() + card.getPaddingBottom();
        if (routeJourney.getVisibility() == View.VISIBLE) summary += routeJourney.getHeight();
        int controls = mapPage.getWidth() > mapPage.getHeight() ? dp(12) : dp(70);
        int room = mapPage.getHeight() - cardParams.bottomMargin - toolbar.getBottom() - controls - summary;
        // On a very short display the expanded details can use the toolbar's row.
        if (sideAction && room < dp(48)) room += toolbar.getHeight();
        return Math.max(dp(32), room);
    }
    private void updateReadingInsets() {
        int dock = dockSurface.isShown() || dockSurface.getVisibility() == View.VISIBLE
                ? dockParams.bottomMargin + Math.max(dockSurface.getMeasuredHeight(), dockParams.height)
                : navigationBottom;
        int cover = Math.max(dock, keyboardBottom);
        for (InspectorToolSurface page : toolPages) page.readingInset(this, cover);
    }

    // The sheet already carries the status and recovery action in short viewports.
    private void positionMapNotice() {
        if (blank.getVisibility() == View.GONE) return;
        int top = toolbar.getBottom() + dp(12), bottom = card.getTop() - dp(12);
        boolean fits = blank.getHeight() > 0 && bottom - top >= blank.getHeight();
        blank.setVisibility(fits ? View.VISIBLE : View.INVISIBLE);
        if (fits) blank.setY((top + bottom - blank.getHeight()) / 2f);
    }
    void showMapNotice(boolean show) {
        boolean changed = show != (blank.getVisibility() != View.GONE);
        if (!show) blank.setVisibility(View.GONE);
        else {
            if (blank.getVisibility() == View.GONE) blank.setVisibility(View.INVISIBLE);
            positionMapNotice();
        }
        if (changed && sideAction) layoutFooter();
    }
    private void positionControl() {
        positionMapNotice();
        if (sideAction) {
            boolean covered = card.getVisibility() == View.VISIBLE && floating.getVisibility() == View.VISIBLE
                    && drawingPanel.getVisibility() != View.VISIBLE && card.getTop() < toolbar.getBottom() + dp(8);
            toolbar.setVisibility(covered ? View.INVISIBLE : View.VISIBLE);
        }
        if (drawingCrosshair != null && drawingPanel != null && drawingPanel.getVisibility() == View.VISIBLE) {
            android.graphics.Point anchor = focusAnchor();
            drawingCrosshair.setX(anchor.x - dp(14)); drawingCrosshair.setY(anchor.y - dp(14));
        }
        int margin = cardParams.bottomMargin + (drawingPanel != null && drawingPanel.getVisibility() == View.VISIBLE ? drawingPanel.getHeight() : card.getHeight()) + dp(10);
        if (mapPage.getWidth() > mapPage.getHeight()) margin = cardParams.bottomMargin;
        if (targetParams.bottomMargin != margin) {
            targetParams.bottomMargin = margin;
            recenter.setLayoutParams(targetParams);
        }
        positionRecording();
    }
    void showRecording(boolean visible) {
        hasRecording = visible;
        positionRecording();
    }

    // This action shares the recenter row. It must never change the measured viewport.
    private void positionRecording() {
        int left = dp(16), top = card.getTop()-dp(58);
        int right = Math.min(mapPage.getWidth()-left,recenter.getLeft()-dp(8));
        if (sideAction) {
            // In landscape the recenter control sits beside the card.
            if (card.getLeft() >= dp(146)) {
                top = recenter.getTop();
                right = Math.min(right,card.getLeft()-dp(10));
            } else right = Math.min(right,mapPage.getWidth()-dp(72));
        }
        int width = Math.min(dp(166),right-left);
        boolean visible = hasRecording && card.getVisibility()==View.VISIBLE &&
                width>=dp(112) && top>=toolbar.getBottom()+dp(6);
        recordingPlate.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) return;
        FrameLayout.LayoutParams bounds = (FrameLayout.LayoutParams)recordingPlate.getLayoutParams();
        if (bounds.width!=width || bounds.topMargin!=top) {
            bounds.width = width;
            bounds.topMargin = top;
            recordingPlate.setLayoutParams(bounds);
        }
    }

    void disclosure(boolean expanded) {
        disclosureHint.setText(expanded ? pv_collapse_short : pv_expand_short);
        arrow.setImageResource(expanded ? R.drawable.pv_down : R.drawable.pv_up);
    }
    android.graphics.Point focusAnchor() {
        int top = toolbar.getBottom();
        int settledTop = drawingPanel.getVisibility() == View.VISIBLE ? drawingPanel.getTop()
            : mapPage.getHeight() - cardParams.bottomMargin - card.getHeight() + floating.getHeight() - sheet.finalHeight();
        return new android.graphics.Point(mapSlot.getWidth() / 2, Math.max(0, (top + settledTop) / 2));
    }
    void renderDrawing(InspectorDrawing editor) {
        boolean editing = editor != null;
        guideEditor = editing && editor.inserting() ? editor : null;
        insertionGuide.setVisibility(guideEditor == null ? View.GONE : View.VISIBLE);
        if (guideEditor != null) insertionGuide.invalidate();
        drawingPanel.setVisibility(editing ? View.VISIBLE : View.GONE);
        drawingCrosshair.setVisibility(editing ? View.VISIBLE : View.GONE);
        drawingSave.setVisibility(editing ? View.VISIBLE : View.GONE); drawingCancel.setVisibility(editing ? View.VISIBLE : View.GONE); drawingUndo.setVisibility(editing ? View.VISIBLE : View.GONE);
        card.setVisibility(editing ? View.GONE : View.VISIBLE);
        mapActions.editing(editing);
        if (editing) {
            north.setVisibility(View.GONE); drawingTitle.setText(editor.title()); drawingNote.setText(editor.detail());
            drawingSave.setText(s(editor.editsStar()?pv_save:pv_drawing_done)); drawingSave.setEnabled(editor.canSave()); drawingUndo.setEnabled(editor.canUndo());
            drawingCancel.setEnabled(editor.canEdit()); drawingRename.setEnabled(editor.canEdit());
            drawingVertices.setEnabled(!editor.inserting() && editor.canEdit() && (editor.isCircle() || editor.hasVertices()));
            drawingVertices.setText(editor.isCircle()?editor.radiusText():s(pv_drawing_adjust_vertex)+" · "+editor.vertexCount());
            drawingVertices.setVisibility(editor.isPoint()||(!editor.isCircle()&&!editor.hasVertices())?View.GONE:View.VISIBLE);
            drawingAdd.setVisibility(editor.isPoint()?View.GONE:View.VISIBLE);drawingUndo.setVisibility(editor.isPoint()?View.GONE:View.VISIBLE); drawingAdd.setText(s(editor.inserting()?pv_vertex_insert:editor.isCircle()?(editor.hasVertices()?pv_circle_move_center:pv_circle_set_center):editor.replacingVertex()?pv_drawing_replace_vertex:pv_add_center));
        }
        positionControl();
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
    String s(int id, Object... values) {
        return context.getString(id, values);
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
    LinearLayout sectionHeading(TextView title, boolean hasValue) {
        LinearLayout label = row();
        label.addView(title);
        View rule = new View(context);
        rule.setBackgroundColor(outline);
        LinearLayout.LayoutParams span = new LinearLayout.LayoutParams(0, Math.max(1, dp(1) / 2), 1);
        span.leftMargin = dp(14);
        if (hasValue) span.rightMargin = dp(12);
        label.addView(rule, span);
        return label;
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
        label.setFontFeatureSettings("tnum");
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
    RippleDrawable actionBackground(int radius, int color) {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x28ffffff : 0x14000000),
                shape(color, radius, false), shape(android.graphics.Color.WHITE, radius, false));
    }
    void makeAction(View v, String id, int radius, int color) {
        v.setBackground(actionBackground(radius, color));
        markAction(v, id);
    }
    void markAction(View v, String id) {
        v.setTag("puntivia." + id);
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
        InspectorActionButton.style(v, this, false, false, 10);
        if (action != null)
            v.setOnClickListener(ignored -> action.run());
        return v;
    }
    private void addTab(int i, int label, int image) {
        InspectorDock.Tab item = new InspectorDock.Tab(context);
        item.setMinimumHeight(dp(48));
        item.addView(icon(image, dockText), square(18));
        TextView caption = text(12, ink, true);
        caption.setMaxLines(1);
        caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
        caption.setPadding(0, dp(3), 0, 0);
        caption.setText(label);
        caption.setGravity(Gravity.CENTER);
        item.addView(caption);
        item.setContentDescription(s(label));
        tab[i] = item;
        makeAction(item, new String[]{"map", "tools", "history", "application"}[i], 25, android.graphics.Color.TRANSPARENT);
        dockSurface.addView(item, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
    }
    void closeSurfaces() {
        dockSurface.close();
        for (InspectorToolSurface page : toolPages) page.closeChoices();
    }

    void select(int next) {
        select(next, false);
    }
    void select(int next, boolean mapTask) {
        mapPage.setVisibility(next == 0 && !mapTask ? View.VISIBLE : View.GONE);
        mapBackdrop.setVisibility(mapPage.getVisibility());
        for (int i = 0; i < toolPages.length; i++) toolPages[i].setVisibility((mapTask ? i == 3 : next == i + 1) ? View.VISIBLE : View.GONE);
        int visibility = next == 0 && !mapTask ? View.GONE : View.VISIBLE;
        if (body.getVisibility() != visibility) {
            body.setVisibility(visibility);
            layoutFooter();
        }
        if (next == activeTab) return;
        activeTab = next;
        for (int i = 0; i < tab.length; i++) {
            boolean selected = i == next;
            int color = selected ? palette.selectedInk : dockText;
            LinearLayout item = (LinearLayout) tab[i];
            ((ImageView) item.getChildAt(0)).setColorFilter(color);
            ((TextView) item.getChildAt(1)).setTextColor(color);
            item.setSelected(selected);
        }
        dockSurface.select(next);
    }
}
