package com.sandrox.puntivia.inspector;

import android.graphics.Rect;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The library only returns to a recording. Map and tools also accept an independent task. */
final class InspectorRecordingReturn extends LinearLayout {
    enum Place { MAP, TOOLS, LIBRARY }
    final InspectorReceiptScale scale;
    private final InspectorViews ui;
    private final InspectorRecording model;
    private final Place place;
    private final InspectorBackgroundTask background;
    private final InspectorTaskChooser.Ticks ticks;
    private boolean showingWatch, paired;
    boolean hasWatch() { return background != null && background.active(); }
    boolean shownTask() { return model.hasTask() || hasWatch(); }
    private final TextView status, clock;
    private final View action;
    private final Rect visible = new Rect();
    private final Runnable refresh = this::update;
    private final Runnable observer = this::stateChanged;
    private long seconds = -1;
    private int label;
    Runnable onStatus;

    InspectorRecordingReturn(InspectorViews ui, InspectorRecording model, Place place, View action) {
        this(ui,model,place,action,null);
    }

    InspectorRecordingReturn(InspectorViews ui, InspectorRecording model, Place place, View action,
                             InspectorBackgroundTask background) {
        super(ui.context);
        this.background = background;
        this.ui = ui;
        this.model = model;
        this.place = place;
        this.action = action == null ? this : action;
        setGravity(Gravity.CENTER_VERTICAL);
        boolean library = place == Place.LIBRARY;
        setPadding(place == Place.MAP ? ui.dp(11) : 0,0,place == Place.MAP ? ui.dp(9) : 0,library ? ui.dp(8) : 0);
        scale = new InspectorReceiptScale(ui,model);
        scale.compact();
        addView(scale,new LayoutParams(ui.dp(library ? 80 : 48),ui.dp(36)));
        ticks = new InspectorTaskChooser.Ticks(ui, model, background);
        ticks.setVisibility(GONE);
        addView(ticks,new LayoutParams(ui.dp(48),ui.dp(36)));
        LinearLayout text = ui.column();
        text.setGravity(Gravity.CENTER_VERTICAL);
        LayoutParams bounds = new LayoutParams(0,-1,1);
        bounds.leftMargin = ui.dp(library ? 12 : 6);
        addView(text,bounds);
        status = line(text,library ? 13 : 11);
        clock = line(text,library ? 17 : 15);
        clock.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        addView(ui.icon(R.drawable.pv_chevron,ui.sub),ui.square(14));
        setVisibility(shownTask() ? VISIBLE : GONE);
    }

    private TextView line(LinearLayout parent,int size) {
        TextView view = ui.text(size,ui.ink,true);
        view.setMaxLines(1);
        view.setIncludeFontPadding(false);
        view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        size(view, size);
        parent.addView(view,new LayoutParams(-1,ui.dp(size>=15 ? 22 : 17)));
        return view;
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        if (place == Place.MAP) {
            int available = MeasureSpec.getSize(widthSpec)-ui.dp(116);
            scale.setVisibility(hasWatch() || available < ui.dp(28) ? GONE : VISIBLE);
            int extra = MeasureSpec.getSize(widthSpec)-ui.dp(107);
            ticks.setVisibility(hasWatch() && extra >= ui.dp(26) ? VISIBLE : GONE);
            ticks.getLayoutParams().width = Math.max(0,Math.min(extra,ui.dp(48)));
            scale.getLayoutParams().width = Math.max(0,Math.min(available,ui.dp(48)));
        }
        super.onMeasure(widthSpec,heightSpec);
    }

    private void stateChanged() {
        setVisibility(shownTask() ? VISIBLE : GONE);
        if (hasWatch() != showingWatch) {
            showingWatch = hasWatch();
            seconds = -1;
            clock.setTextColor(ui.ink);
            pairLabels(false);
            scale.setVisibility(showingWatch ? GONE : VISIBLE);
            ticks.setVisibility(showingWatch ? VISIBLE : GONE);
            requestLayout();
        }
        if (onStatus != null) onStatus.run();
        update();
    }

    static int label(InspectorRecording model, long now) {
        if (model.storageError!=null) return pv_recording_return_unsaved;
        if (model.saving) return pv_recording_return_saving;
        if (model.state==InspectorRecording.State.FAILED) return pv_recording_return_failed;
        if (!model.running()) return pv_recording_return_paused;
        if (model.capture.latest==null) return pv_recording_return_waiting;
        return model.capture.fresh(now) ? pv_recording_return_active : pv_recording_return_stale;
    }

    private void update() {
        removeCallbacks(refresh);
        if (!shownTask() || !isShown() || !isAttachedToWindow() || getWindowVisibility()!=VISIBLE) return;
        boolean exposed = getLocalVisibleRect(visible);
        // A paused header may be scrolled offscreen and has no future clock tick.
        if (hasWatch()) {
            if (exposed || seconds<0) updateWatch();
        } else if (exposed || seconds<0 || !model.running()) {
            long next = model.elapsed()/1000;
            int title = label(model,System.currentTimeMillis());
            if (seconds!=next || title!=label) {
                seconds = next;
                label = title;
                clock.setText(String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60));
                status.setText(title);
                status.setTextColor(title==pv_recording_return_failed || title==pv_recording_return_unsaved ? ui.bad :
                        title==pv_recording_return_stale ? InspectorOptics.etch(ui) :
                        title==pv_recording_return_active ? (ui.dark ? 0xff9aeaf3 : 0xff006878) : ui.sub);
                action.setContentDescription(ui.s(pv_recording_return_open)+", "+
                        ui.s(model.state==InspectorRecording.State.BACKGROUND ? pv_recording_background : title)+", "+clock.getText());
            }
            scale.invalidate();
        }
        if (hasWindowFocus() && (model.running() || hasWatch())) postDelayed(refresh,exposed ? 200 : 1000);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        model.observeStatus(observer);
        if (background != null) background.observeStatus(observer);
        stateChanged();
    }
    private void pairLabels(boolean enabled) {
        if (paired == enabled) return;
        paired = enabled;
        status.getLayoutParams().height = ui.dp(enabled ? 18 : 17);
        clock.getLayoutParams().height = ui.dp(enabled ? 18 : 22);
        size(status, enabled ? 12 : 11);
        size(clock, enabled ? 12 : 15);
        requestLayout();
    }

    private void size(TextView view, int sp) {
        int max = (int)(ui.dp(sp)*Math.min(1.12f,getResources().getConfiguration().fontScale));
        if (android.os.Build.VERSION.SDK_INT >= 26)
            view.setAutoSizeTextTypeUniformWithConfiguration(ui.dp(9),max,1,TypedValue.COMPLEX_UNIT_PX);
        else view.setTextSize(TypedValue.COMPLEX_UNIT_PX,max);
    }

    private void updateWatch() {
        long now = System.currentTimeMillis();
        InspectorBackgroundTask.Run run = background.runs.get(0);
        boolean paired = model.hasTask();
        long next = Math.max(0, (now - run.started) / 1000);
        int role = paired ? label(model,now) : pv_recording_background_compact;
        if (seconds != next || label != role) {
            label = role;
            seconds = next;
            int blue = InspectorTaskChooser.blue(ui);
            status.setText(role == pv_recording_return_active ? pv_recording_compact : role);
            status.setTextColor(!paired ? blue : role == pv_recording_return_active ? InspectorTaskChooser.teal(ui)
                    : role == pv_recording_return_failed || role == pv_recording_return_unsaved ? ui.bad : ui.sub);
            pairLabels(paired);
            clock.setTextColor(paired ? blue : ui.ink);
            clock.setText(paired ? ui.s(pv_recording_background_compact) :
                    String.format(Locale.ROOT,"%02d:%02d:%02d",next/3600,next/60%60,next%60));
            action.setContentDescription((paired ? ui.s(pv_recording_tasks)+", "+ui.s(role) : ui.s(pv_provider_services))
                    +", "+ui.s(InspectorBackgroundPage.label(run.state))+", "+clock.getText());
        }
        ticks.refresh(now);
    }

    @Override public void onVisibilityAggregated(boolean visible) {
        super.onVisibilityAggregated(visible);
        if (visible) update(); else removeCallbacks(refresh);
    }
    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) update(); else removeCallbacks(refresh);
    }
    @Override protected void onDetachedFromWindow() {
        model.removeStatusObserver(observer);
        if (background != null) background.removeStatusObserver(observer);
        removeCallbacks(refresh);
        super.onDetachedFromWindow();
    }
}
