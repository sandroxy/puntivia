package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.inspector.InspectorBackgroundSnapshot.Period;
import com.sandrox.puntivia.inspector.InspectorBackgroundSnapshot.Phase;
import java.util.Locale;

/** A fixed, task-scoped inspection. Refresh is explicit even when the subscription is still live. */
final class InspectorBackgroundDetail {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private InspectorViews ui;
    private InspectorHistoryText clock;
    private final String id;
    private int blue;
    private InspectorBackgroundSnapshot data;
    private InspectorBackgroundDistribution plot;
    private TextView refresh;
    private LinearLayout summary, timeline;
    private int selected = -1, generation;
    private boolean consent, crossesDay;

    InspectorBackgroundDetail(PuntiviaInspectorActivity host, InspectorToolLayout layout, String id) {
        this.host = host;
        this.layout = layout;
        this.id = id;
    }

    // Keep only the inspected data through configuration changes. No views, activity or subscription.
    static final class Reading {
        final String id;
        final InspectorBackgroundSnapshot data;
        final int selected;
        InspectorTrackPlayer.Session localPlayback;

        Reading(InspectorBackgroundSnapshot data,int selected) {
            this.id=data.id;
            this.data=data;
            this.selected=selected;
        }

        Reading(InspectorBackgroundDetail page) {
            id = page.id;
            data = page.data;
            selected = page.selected;
        }
    }

    InspectorBackgroundDetail(PuntiviaInspectorActivity host, InspectorToolLayout layout, Reading reading) {
        this(host, layout, reading.id);
        data = reading.data;
        selected = reading.selected;
    }

    private InspectorSheet sheet;
    private InspectorRecordingScreen archive;

    static InspectorBackgroundDetail archived(PuntiviaInspectorActivity host, InspectorRecordingScreen archive,
                                              InspectorSheet sheet, InspectorBackgroundSnapshot data, int index,
                                              boolean returning) {
        InspectorToolLayout layout = new InspectorToolLayout(host.ui, sheet.content);
        InspectorBackgroundDetail page = new InspectorBackgroundDetail(host, layout, data.id);
        page.archive = archive;
        page.sheet = sheet;
        page.data = data;
        page.ui = host.ui;
        page.clock = new InspectorHistoryText(host);
        page.blue = page.ui.dark ? 0xff99ceff : 0xff2e5c8f;
        if (returning) page.selected = index;
        page.showArchive();
        sheet.show();
        if (!returning && index >= 0) sheet.content.postDelayed(() -> {
            if (page.generation == 0 && sheet.dialog.isShowing()) page.choose(index);
        }, 240);
        return page;
    }

    private void showArchive() {
        sheet.content.removeAllViews();
        sheet.readingTitle(ui.s(pv_recording_periods), null, true);
        render();
    }

    void show() {
        ui = layout.u;
        clock = new InspectorHistoryText(host);
        blue = ui.dark ? 0xff99ceff : 0xff2e5c8f;
        consent = host.runtime.hasConsent();
        if (!consent) {
            close();
            layout.note(ui.s(pv_history_consent));
            return;
        }
        refresh = layout.surface.toolbarActions.add(
                pv_background_refresh, "backgroundRefresh", false, R.drawable.pv_refresh, this::reload);
        if (data == null) reload();
        else render();
    }

    void checkConsent() {
        if (consent == host.runtime.hasConsent()) return;
        layout.surface.toolbarActions.clear();
        layout.page.removeAllViews();
        show();
    }

    void close() {
        generation++;
        data = null;
        plot = null;
        summary = timeline = null;
    }

    private void reload() {
        if (!host.runtime.hasConsent()) { checkConsent(); return; }
        close();
        selected = -1;
        layout.surface.scroll.scrollTo(0, 0);
        layout.page.removeAllViews();
        for (InspectorBackgroundTask.Run run : host.backgroundTask().runs) {
            if (!run.id.equals(id)) continue;
            int request = generation;
            layout.note(ui.s(pv_history_loading));
            refresh.setEnabled(false);
            host.history.backgroundSnapshot(run, (snapshot, error) -> {
                if (generation != request || host.isDestroyed()) return;
                if (!host.runtime.hasConsent()) { checkConsent(); return; }
                refresh.setEnabled(true);
                layout.page.removeAllViews();
                if (error != null) {
                    layout.note(ui.s(pv_history_storage_failed) + " · " + InspectorHistory.describe(error)).setTextColor(ui.bad);
                    return;
                }
                data = snapshot;
                render();
            });
            return;
        }
        layout.note(ui.s(pv_background_not_found)).setTextColor(ui.bad);
    }

    private void render() {
        // Reading faces have their own material. The sheet flattens ordinary row groups.
        LinearLayout face = ui.column();
        layout.page.addView(face);
        layout.readingFace(face);
        header(face);
        if (data.ordered && data.entire.duration() > 0) {
            layout.gap(face, 15);
            scale(face, data.entire);
            plot = new InspectorBackgroundDistribution(ui, data, this::choose);
            face.addView(plot, layout.lp(-1, -2));
            if (selected >= 0) plot.focus(data.periods.get(selected), false);
        }
        summary = ui.column();
        face.addView(summary);
        readout();
        new InspectorCaptureInquiry(host,layout,data,archive==null ? null : archive.recording).attach();
        if (!data.periods.isEmpty()) {
            layout.section(ui.s(archive == null ? pv_background_periods : pv_recording_interval_list), Integer.toString(data.periods.size()));
            timeline = ui.column();
            layout.page.addView(timeline);
            for (int i = 0; i < data.periods.size(); i++) timeline.addView(new PeriodRow(i));
        }
    }

    private void header(LinearLayout face) {
        LinearLayout state = ui.row();
        state.setGravity(Gravity.CENTER_VERTICAL);
        layout.flexible(state, layout.text(ui.s(archive == null ? InspectorBackgroundPage.label(data.state) : pv_recording_summary), 14, ui.ink, true));
        String start = clock.date(data.entire.start, false), end = clock.date(data.entire.end, false);
        crossesDay = !start.equals(end);
        TextView date = layout.text(crossesDay ? start + " – " + end : start, 12, ui.sub, false);
        date.setGravity(Gravity.END);
        date.setTag("puntivia.backgroundSession." + data.id);
        if (start.equals(end)) state.addView(date); else layout.flexible(state, date);
        face.addView(state);
        if (archive == null && data.interrupted) {
            layout.gap(face, 6);
            face.addView(layout.text(ui.s(pv_background_saved_totals), 12, ui.sub, false));
        }
        if (data.problem != null && !data.problem.isEmpty()) {
            layout.gap(face, 9);
            face.addView(layout.text(data.problem, 13, ui.bad, false));
        }
        layout.gap(face, 9);
        LinearLayout readings = ui.row();
        readings.setGravity(Gravity.TOP);
        LinearLayout time = ui.column(), counts = ui.column();
        layout.flexible(readings, time);
        layout.flexible(readings, counts);
        counts.setGravity(Gravity.END);
        time.addView(layout.text(ui.s(pv_background_duration), 12, ui.sub, false));
        layout.gap(time, 3);
        TextView duration = number(33, ui.ink);
        if (data.backgroundDuration == null) duration.setText("—");
        else styled(duration, elapsed(data.backgroundDuration), 4, 19f / 33);
        time.addView(duration, layout.lp(-1, -2));
        TextView title = layout.text(ui.s(pv_background_receipts), 12, ui.sub, false);
        title.setGravity(Gravity.END);
        counts.addView(title);
        layout.gap(counts, 5);
        TextView value = number(28, blue);
        value.setGravity(Gravity.END);
        String tail = " / " + data.total;
        styled(value, (archive != null && data.backgroundDuration == null ? "—" : data.background) + tail, tail.length(), 20f / 28);
        counts.addView(value, layout.lp(-1, -2));
        face.addView(readings);
        if ("background_running".equals(data.state) || "background_preparing".equals(data.state)) {
            layout.gap(face, 8);
            TextView stamp = layout.text(ui.s(pv_background_as_of) + " " + clock.readingTime(data.captured, false),
                    12, ui.sub, false);
            stamp.setTag("puntivia.backgroundSnapshotTime");
            face.addView(stamp);
        }
    }

    private TextView number(int size, int color) {
        TextView text = layout.text("", size, color, false);
        text.setTypeface(ui.numericSerif);
        text.setFontFeatureSettings("tnum");
        text.setSingleLine();
        float normal = text.getTextSize();
        text.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r <= l || r - l == or - ol) return;
            android.text.TextPaint paint = new android.text.TextPaint(text.getPaint());
            paint.setTextSize(normal);
            float natural = android.text.Layout.getDesiredWidth(text.getText(), paint) + ui.dp(3);
            text.setTextSize(TypedValue.COMPLEX_UNIT_PX, normal * Math.min(1f, (r - l) / natural));
        });
        return text;
    }

    private void styled(TextView field, String value, int suffix, float scale) {
        SpannableString text = new SpannableString(value);
        int at = value.length() - suffix;
        text.setSpan(new RelativeSizeSpan(scale), at, value.length(), 0);
        text.setSpan(new ForegroundColorSpan(ui.sub), at, value.length(), 0);
        field.setText(text);
    }

    private void scale(LinearLayout parent, Period p) {
        LinearLayout row = ui.row();
        for (int i = 0; i < 2; i++) {
            String time = clock.readingTime(i == 0 ? p.start : p.end, p != data.entire || p.duration() < 1000);
            TextView field = layout.text(time, 11, ui.sub, false);
            field.setTypeface(Typeface.MONOSPACE);
            field.setGravity(i == 0 ? Gravity.START : Gravity.END);
            field.setSingleLine();
            if (android.os.Build.VERSION.SDK_INT >= 26)
                field.setAutoSizeTextTypeUniformWithConfiguration(8, 11, 1, TypedValue.COMPLEX_UNIT_SP);
            layout.flexible(row, field);
        }
        parent.addView(row);
    }

    private void choose(int index) {
        generation++;
        int old = selected;
        selected = old == index ? -1 : index;
        if (plot != null) plot.focus(selected < 0 ? null : data.periods.get(selected), true);
        readout();
        mark(old);
        mark(selected);
    }

    private void readout() {
        summary.removeAllViews();
        Period part = selected < 0 ? data.entire : data.periods.get(selected);
        if (selected >= 0 && plot != null) {
            scale(summary, part);
            layout.gap(summary, 9);
        }
        LinearLayout scope = ui.row();
        scope.setGravity(Gravity.CENTER_VERTICAL);
        scope.setMinimumHeight(ui.dp(44));
        String label = selected < 0 ? ui.s(pv_background_all) : phase(part) + " · " + duration(part.duration());
        TextView title = layout.text(label, 14, ui.ink, true);
        LinearLayout text = ui.row();
        layout.flexible(scope, text);
        TextView count = layout.text(count(part), 12, ui.sub, false);
        count.setTag("puntivia.backgroundScopeCount");
        text.setGravity(Gravity.CENTER_VERTICAL);
        text.addView(title);
        text.addView(count);
        text.setPadding(0, 0, ui.dp(5), 0);
        text.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r <= l || r - l == or - ol) return;
            float natural = title.getPaint().measureText(title.getText().toString())
                    + count.getPaint().measureText(count.getText().toString()) + ui.dp(16);
            boolean stack = natural > r - l;
            text.setOrientation(stack ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
            count.setPadding(stack ? 0 : ui.dp(9), stack ? ui.dp(3) : 0, 0, 0);
        });
        if (selected >= 0) {
            TextView all = layout.button(scope, pv_background_all, "backgroundAll", 0, () -> choose(-1), false);
            InspectorActionButton.style(all, ui, false, false, 10, InspectorActionButton.Elevation.ON_FACE);
        } else if (data.periods.size() > 1) {
            int ink = data.periods.stream().anyMatch(p -> p.phase == Phase.BACKGROUND) ? blue : ui.sub;
            View band = new View(ui.context);
            android.graphics.drawable.GradientDrawable key = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{(ink & 0xffffff) | 0xab000000, (ink & 0xffffff) | 0x29000000});
            key.setCornerRadius(ui.dp(2));
            band.setBackground(key);
            scope.addView(band, layout.lp(13, 10));
            TextView hint = layout.text(ui.s(pv_background_explore), 12, ink, false);
            hint.setGravity(Gravity.END);
            hint.setPadding(ui.dp(5), 0, 0, 0);
            hint.setMaxWidth(ui.dp(124));
            scope.addView(hint);
        }
        summary.addView(scope);
        layout.gap(summary, 5);
        if (part.phase.idle()) {
            note(pv_recording_idle_note);
            return;
        }
        LinearLayout metrics = ui.row();
        metrics.setGravity(Gravity.TOP);
        metric(metrics, pv_history_accepted, "history_accepted", part.accepted);
        metric(metrics, pv_history_discarded, "history_discarded", part.discarded);
        metric(metrics, pv_history_error, "history_error", part.failed);
        summary.addView(metrics);
        layout.gap(summary, 12);
        if (!data.complete) {
            note(pv_background_partial);
            if (archive == null && !data.interrupted && data.total > data.rows.size())
                summary.addView(layout.text(ui.s(pv_capture_task_summary,data.total,data.rows.size()),13,ui.sub,false));
        }
        if (!data.ordered) note(pv_background_reversed);
        else if (data.periods.isEmpty() && data.entire.duration() > 0) note(pv_background_no_phase);
        else if (!data.periods.isEmpty() && data.periods.get(0).phase == Phase.UNKNOWN) note(pv_background_unknown);
        if (data.interrupted) note(pv_background_until_known);
        if (data.complete && part.count() == 0) note(pv_background_no_receipts);
        fact(pv_background_longest_gap, part.longest);
        fact(pv_background_first_wait, part.firstWait);
        fact(pv_background_last_wait, part.lastWait);
        if (archive!=null && selected>=0) InspectorMarkEditor.interval(host,summary,data,selected);
        if (part.count() > 0) investigations(part);
        else if (!data.complete) note(pv_background_no_retained);
    }

    private void investigations(Period part) {
        boolean all = part == data.entire;
        int unavailable = all ? pv_background_no_pair : pv_background_no_pair_part;
        layout.line(summary, 0);
        layout.gap(summary, 12);
        LinearLayout actions = ui.row();
        TextView message = layout.text("", 12, ui.sub, false);
        message.setTag("puntivia.backgroundNotice");
        message.setVisibility(View.GONE);
        TextView reports = layout.button(actions, pv_track_inspect_reports, "backgroundReports", 0,
                () -> inspect(part, false, actions, message), true);
        reports.setText(ui.s(pv_background_reports, part.count()));
        InspectorActionButton.style(reports, ui, false, false, 10, InspectorActionButton.Elevation.ON_FACE);
        if (part.accepted >= 2) {
            actions.addView(new View(ui.context), layout.lp(8, 1));
            TextView replay = layout.button(actions, all ? pv_background_replay : pv_background_replay_part,
                    "backgroundReplay", R.drawable.pv_track_play, () -> inspect(part, true, actions, message), true);
            InspectorActionButton.style(replay, ui, false, false, 10, InspectorActionButton.Elevation.ON_FACE);
        } else {
            message.setText(ui.s(unavailable));
            message.setVisibility(View.VISIBLE);
        }
        summary.addView(actions);
        message.setPadding(0, ui.dp(8), 0, 0);
        summary.addView(message);
    }

    private void inspect(Period part, boolean replay, LinearLayout actions, TextView message) {
        if (!host.runtime.hasConsent() || !actions.isEnabled()) return;
        int ticket = ++generation;
        actions.setEnabled(false);
        Runnable pending = () -> {
            if (generation != ticket) return;
            message.setTextColor(ui.sub);
            message.setText(pv_history_loading);
            message.setVisibility(View.VISIBLE);
        };
        message.postDelayed(pending, 180);
        java.util.function.BiConsumer<InspectorTrack, Exception> done = (track, error) -> {
            message.removeCallbacks(pending);
            if (ticket != generation || host.isDestroyed()) return;
            actions.setEnabled(true);
            if (!host.runtime.hasConsent()) {
                if (sheet != null) sheet.dialog.dismiss(); else checkConsent();
                return;
            }
            message.setTextColor(error == null ? ui.sub : ui.bad);
            boolean all = part == data.entire;
            if (error != null) {
                message.setText(error instanceof InspectorHistoryDatabase.ReceiptsChanged ? ui.s(pv_background_changed)
                        : ui.s(pv_history_storage_failed) + " · " + InspectorHistory.describe(error));
                message.setVisibility(View.VISIBLE);
                return;
            }
            message.setText(all ? pv_background_no_pair : pv_background_no_pair_part);
            message.setVisibility(track.playback == null ? View.VISIBLE : View.GONE);
            if (!actions.isAttachedToWindow() || !actions.hasWindowFocus() || !host.isInspectorForeground()
                    || host.isFinishing() || host.trackPlayer != null) return;
            InspectorReviewScope scope = InspectorReviewScope.interval(data, part,
                    archive == null ? null : archive.recordingTitle());
            if (replay) {
                if (track.playback == null) return;
                if (archive == null) InspectorTrackPlayer.open(host, track, scope);
                else archive.playPeriod(track);
            } else if (archive != null) {
                InspectorReportSheet trace = new InspectorReportSheet(host, track, scope, sheet, null);
                trace.returnToPeriods(this::showArchive);
                trace.background(data, part, (all ? ui.s(pv_background_all)+"  ·  " : "") + range(part, true));
            } else {
                InspectorSheet sheet = new InspectorSheet(ui, ui.s(pv_track_reports));
                String label = (all ? ui.s(pv_background_all)+"  ·  " : "") + range(part, true);
                new InspectorReportSheet(host, track, scope, sheet, null).background(data, part, label);
                com.sandrox.puntivia.location.Subscription withdrawal = host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
                sheet.onDismiss(withdrawal::close);
                sheet.show();
            }
        };
        if (archive == null) host.history.backgroundTrack(data, part, done);
        else {
            InspectorRecording.Capture capture = archive.recording.capture;
            host.recording.access(db -> part == data.entire ? capture.review(db) : capture.review(db, part), done::accept);
        }
    }

    private void metric(LinearLayout row, int key, String id, int n) {
        LinearLayout cell = ui.column();
        layout.flexible(row, cell);
        TextView value = number(21, ui.ink);
        value.setTag("puntivia.backgroundScope." + id);
        value.setText(String.format(Locale.ROOT, "%d", n));
        cell.addView(value);
        LinearLayout legend = ui.row();
        legend.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bounds = layout.lp(10, 14);
        bounds.setMarginEnd(ui.dp(4));
        legend.addView(InspectorBackgroundStrip.key(ui, key), bounds);
        legend.addView(layout.text(ui.s(key), 12, ui.sub, false));
        cell.addView(legend);
    }

    private void note(int key) {
        summary.addView(layout.text(ui.s(key), 12, ui.sub, false));
        layout.gap(summary, 7);
    }

    private void fact(int key, Long value) {
        if (value == null) return;
        layout.line(summary, 0);
        LinearLayout row = ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(40));
        layout.flexible(row, layout.text(ui.s(key), 12, ui.sub, false));
        TextView field = layout.text(duration(value), 14, ui.ink, true);
        field.setGravity(Gravity.END);
        field.setFontFeatureSettings("tnum");
        row.addView(field);
        summary.addView(row);
    }

    private final class PeriodRow extends LinearLayout {
        private final TextView when;
        private final Period period;
        private final int color;
        private final boolean first, last;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ImageView arrow;

        PeriodRow(int index) {
            super(ui.context);
            Period p = data.periods.get(index);
            period = p;
            first = index == 0;
            last = index == data.periods.size() - 1;
            color = p.phase == Phase.BACKGROUND ? blue
                    : p.phase == Phase.FOREGROUND ? InspectorBackgroundStrip.acceptedColor(ui) : ui.sub;
            setWillNotDraw(false);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(ui.dp(18), 0, 0, 0);
            LinearLayout body = ui.column();
            body.setPadding(ui.dp(6), ui.dp(12), ui.dp(10), ui.dp(12));
            layout.flexible(this, body);
            LinearLayout top = ui.row();
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(layout.text(phase(p), 15, color, true));
            TextView duration = layout.text(duration(p.duration()), 14, ui.ink, true);
            duration.setPadding(ui.dp(8), 0, ui.dp(6), 0);
            layout.flexible(top, duration);
            top.addView(layout.text(count(p), 13, ui.ink, true));
            body.addView(top);
            layout.gap(body, 4);
            when = layout.text(range(p, selected == index), 12, ui.sub, false);
            when.setTypeface(Typeface.MONOSPACE);
            body.addView(when);
            if (data.periods.size() > 1) {
                arrow = ui.icon(R.drawable.pv_chevron, ui.sub);
                addView(arrow, layout.lp(13, 13));
                layout.tap(this, "backgroundPeriod." + index, () -> {
                    choose(index);
                    if (sheet != null) sheet.restoreReading(0);
                    else layout.surface.scroll.smoothScrollTo(0, 0);
                });
            }
            if (selected == index) highlight(true);
        }

        void highlight(boolean active) {
            setSelected(active);
            when.setText(range(period, active));
            if (arrow != null) arrow.setRotation(active ? -90 : 0);
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            float x = ui.dp(9), y = getHeight() / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(ui.sub);
            paint.setAlpha(90);
            paint.setStrokeWidth(ui.dp(1));
            c.drawLine(x, first ? y : 0, x, last ? y : getHeight(), paint);
            paint.setColor(color);
            c.drawCircle(x, y, ui.dp(7) / 2f, paint);
            if (isSelected()) {
                paint.setStyle(Paint.Style.STROKE);
                c.drawCircle(x, y, ui.dp(15) / 2f, paint);
            }
        }
    }

    private void mark(int index) {
        if (index >= 0) ((PeriodRow) timeline.getChildAt(index)).highlight(selected == index);
    }

    private String range(Period p, boolean focused) {
        boolean precise = focused || p.duration() < 1000;
        return stamp(p.start, precise) + " – " + stamp(p.end, precise);
    }

    private String stamp(long ms, boolean precise) {
        return (crossesDay ? clock.date(ms, false) + " " : "") + clock.readingTime(ms, precise);
    }

    private String phase(Period p) {
        if (p.phase == Phase.PAUSE) return ui.s(pv_recording_phase_pause);
        if (p.phase == Phase.AUTOMATIC_PAUSE) return ui.s(pv_recording_phase_auto);
        if (p.phase == Phase.INTERRUPTION) return ui.s(pv_recording_phase_interruption);
        return ui.s(p.phase == Phase.BACKGROUND ? pv_background_phase_back
                : p.phase == Phase.FOREGROUND ? pv_background_phase_front : pv_background_phase_unknown);
    }

    private String count(Period p) {
        if (p.phase.idle()) return "";
        return ui.s(data.complete ? pv_background_updates : pv_background_retained) + " " + p.count();
    }

    private static String elapsed(long ms) {
        long seconds = ms / 1000;
        String hours = seconds >= 3600 ? String.format(Locale.ROOT, "%02d:", seconds / 3600) : "";
        return hours + String.format(Locale.ROOT, "%02d:%02d.%03d", seconds / 60 % 60, seconds % 60, ms % 1000);
    }

    private static String duration(long ms) {
        return ms >= 60000 ? elapsed(ms) : String.format(Locale.ROOT, "%d.%03d s", ms / 1000, ms % 1000);
    }
}
