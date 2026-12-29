package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Only existing tasks can be opened here. The shared background lease is never a third task. */
final class InspectorTaskChooser {
    private final PuntiviaInspectorActivity host;
    private final InspectorRecording recording;
    private final InspectorBackgroundTask background;
    private final InspectorViews ui;
    private final InspectorSheet sheet;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText clock;
    private final InspectorRecording.Capture capture;
    private final InspectorBackgroundTask.Run run;
    private final Row track, watch;
    private final Runnable update = this::refresh;

    static void open(PuntiviaInspectorActivity host, Runnable record, Runnable services) {
        if (!host.isInspectorForeground() || !host.runtime.hasConsent()) return;
        if (!host.backgroundTask().active()) {
            if (host.recording.hasTask()) record.run();
        } else if (!host.recording.hasTask()) services.run();
        else new InspectorTaskChooser(host, record, services).show();
    }

    private InspectorTaskChooser(PuntiviaInspectorActivity host, Runnable record, Runnable services) {
        this.host = host;
        recording = host.recording;
        background = host.backgroundTask();
        capture = recording.capture;
        run = background.runs.get(0);
        ui = host.ui;
        clock = new InspectorHistoryText(host);
        sheet = new InspectorSheet(ui, ui.s(pv_recording_tasks));
        layout = new InspectorToolLayout(ui, sheet.content);
        sheet.content.addView(layout.text(ui.s(pv_recording_recent_minute),12,ui.sub,false));
        track = new Row(true, record);
        layout.line(sheet.content, 0);
        watch = new Row(false, services);
    }

    private void show() {
        sheet.onDismiss(() -> {
            recording.removeStatusObserver(update);
            background.removeStatusObserver(update);
            sheet.content.removeCallbacks(update);
        });
        recording.observeStatus(update);
        background.observeStatus(update);
        sheet.show();
        refresh();
    }

    private boolean paired() {
        return !host.isDestroyed() && !host.isFinishing() && host.runtime.hasConsent()
                && recording.hasTask() && capture == recording.capture
                && background.active() && run == background.runs.get(0);
    }

    private void refresh() {
        sheet.content.removeCallbacks(update);
        if (!sheet.dialog.isShowing()) return;
        if (!paired()) { sheet.dialog.dismiss(); return; }
        if (host.isInspectorForeground()) {
            long now = System.currentTimeMillis();
            int count = capture.reports.size();
            int status = InspectorRecordingReturn.label(recording, now);
            track.update(now, status == pv_recording_return_active ? pv_recording_running : status,
                    count > 0 ? capture.reports.get(count-1).received : null, count);
            watch.update(now, InspectorBackgroundPage.label(run.state), run.lastReceived, run.total());
        }
        sheet.content.postDelayed(update, 1000);
    }

    private final class Row {
        final TextView status, receipt, count;
        final Ticks ticks;

        Row(boolean activeTrack, Runnable target) {
            LinearLayout row = ui.row(), body = ui.column(), title = ui.row(), foot = ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0,ui.dp(15),0,ui.dp(15));
            layout.flexible(row,body);
            LinearLayout.LayoutParams arrow = ui.square(14);
            arrow.leftMargin = ui.dp(12);
            row.addView(ui.icon(R.drawable.pv_chevron, ui.sub),arrow);
            body.addView(title);
            TextView name = layout.text(ui.s(activeTrack ? pv_recording_title : pv_provider_services),17,ui.ink,true);
            layout.flexible(title,name);
            status = layout.text("",12,activeTrack ? teal(ui) : blue(ui),true);
            status.setGravity(Gravity.END);
            status.setMaxWidth(ui.context.getResources().getDisplayMetrics().widthPixels/3);
            status.setPadding(ui.dp(8),0,0,0);
            title.addView(status);
            layout.gap(body,5);
            ticks = new Ticks(ui,activeTrack ? recording : null,activeTrack ? null : background);
            body.addView(ticks,layout.lp(-1,28));
            layout.gap(body,5);
            receipt = layout.text("",12,ui.sub,false);
            count = layout.text("",12,ui.sub,false);
            count.setPadding(ui.dp(8),0,0,0);
            layout.flexible(foot,receipt);
            foot.addView(count);
            body.addView(foot);
            layout.tap(row,activeTrack ? "task.recording" : "task.background",() -> {
                if (!sheet.dialog.isShowing()) return;
                sheet.dialog.dismiss();
                if (paired() && host.isInspectorForeground()) target.run();
            });
            sheet.content.addView(row);
        }

        void update(long now, int title, Long time, int total) {
            status.setText(title);
            count.setText(ui.s(pv_history_showing_count,total));
            receipt.setText(time == null ? ui.s(pv_recording_wait_reports)
                    : ui.s(pv_background_last_received)+" "+clock.readingTime(time,false));
            ticks.refresh(now);
        }
    }

    static int teal(InspectorViews ui) { return ui.dark ? 0xff9aeaf3 : 0xff006878; }
    static int blue(InspectorViews ui) { return ui.dark ? 0xff99ceff : 0xff2e5c8f; }

    /** Same minute and same right edge on both rows, including time before the first receipt. */
    @android.annotation.SuppressLint("ViewConstructor") // The view is constructed with live task references, never inflated.
    static final class Ticks extends View {
        private final InspectorViews ui;
        private final InspectorRecording recording;
        private final InspectorBackgroundTask background;
        private final float density;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private long now;
        private float width, height;
        private int[] marks = new int[0];

        Ticks(InspectorViews ui, InspectorRecording recording, InspectorBackgroundTask background) {
            super(ui.context);
            this.ui = ui;
            this.recording = recording;
            this.background = background;
            density = getResources().getDisplayMetrics().density;
            paint.setStrokeCap(Paint.Cap.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void refresh(long time) { now = time; invalidate(); }

        @Override protected void onSizeChanged(int w, int h, int oldWidth, int oldHeight) {
            super.onSizeChanged(w, h, oldWidth, oldHeight);
            width = w/density - 4;
            int bins = Math.max(2, (int)(width/3.2f));
            if (marks.length != bins) marks = new int[bins];
        }

        @Override protected void onDraw(Canvas canvas) {
            if (width <= 0) return;
            boolean track = recording != null && recording.hasTask();
            boolean task = background != null && background.active();
            float row = getHeight()/density/(track && task ? 2 : 1);
            height = Math.min(10, row*0.29f);
            canvas.save();
            canvas.scale(density,density);
            if (track) {
                float y = row/2;
                int ink = recording.running() ? teal(ui) : ui.sub;
                axis(canvas,y,ink);
                InspectorRecording.Capture data = recording.capture;
                for (int i=data.reports.size()-1; i>=0; --i) {
                    InspectorTrackReports.Entry item = data.reports.get(i);
                    if (item.received < now - 60_000) break;
                    tick(canvas,y,ink,item.received,item.category);
                }
            }
            if (task && background.timeline!=null) {
                float y = getHeight()/density-row/2;
                axis(canvas,y,blue(ui));
                for (InspectorBackgroundTimeline.Mark item : background.timeline.recent())
                    tick(canvas,y,blue(ui),item.time,item.category);
            }
            canvas.restore();
        }

        private void line(Canvas c, float x, float y, float end, float bottom, int color, float stroke) {
            paint.setColor(color);
            paint.setStrokeWidth(stroke);
            c.drawLine(x,y,end,bottom,paint);
        }

        private void axis(Canvas c, float y, int color) {
            java.util.Arrays.fill(marks,0);
            int rgb = color & 0xffffff;
            line(c,2,y,width+2,y,rgb | (ui.dark ? 0x7a000000 : 0x66000000),0.8f);
            for (int i=0;i<=4;i++) {
                float x = 2+width*i/4;
                line(c,x,y-1.6f,x,y+1.6f,rgb | 0x87000000,0.8f);
            }
        }

        private void tick(Canvas c, float y, int ink, long time, String category) {
            if (time>now || time<now-60_000) return;
            // One stroke per visible column and outcome. Do not smear dense runs into a block.
            int bin = Math.round((marks.length-1)*(1-(now-time)/60000f));
            int bit = "accepted".equals(category) ? 1 : "discarded".equals(category) ? 2 : 4;
            if ((marks[bin] & bit) != 0) return;
            marks[bin] |= bit;
            float x = 2+width*bin/(marks.length-1);
            if ("accepted".equals(category)) line(c,x,y,x,y-height,ink,1.6f);
            else if ("discarded".equals(category)) line(c,x,y,x,y+height*0.82f,InspectorOptics.etch(ui),1.5f);
            else {
                line(c,x-1.6f,y-1.6f,x+1.6f,y+1.6f,ui.bad,1.4f);
                line(c,x-1.6f,y+1.6f,x+1.6f,y-1.6f,ui.bad,1.4f);
            }
        }
    }
}
