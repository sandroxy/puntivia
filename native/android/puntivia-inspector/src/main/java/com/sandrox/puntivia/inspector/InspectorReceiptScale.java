package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A rolling minute of receipt time. Paused spans remain visible and never imply provider silence. */
final class InspectorReceiptScale extends View implements Runnable {
    private final InspectorRecording recording;
    private final InspectorViews u;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String[] labels;
    private final int ink, unused;
    private final String frozen;
    private final float d;
    private final RadialGradient[] lights = new RadialGradient[3];
    private boolean ticking;

    InspectorReceiptScale(InspectorViews u, InspectorRecording recording) {
        super(u.context);
        this.u = u;
        this.recording = recording;
        d = getResources().getDisplayMetrics().density;
        ink = u.dark ? 0xff9aeaf3 : 0xff006878;
        unused = InspectorOptics.etch(u);
        frozen = u.s(pv_recording_edge);
        labels = new String[]{u.s(pv_recording_window),"−45","−30","−15",u.s(pv_recording_now)};
        int[] colors = {ink,unused,u.bad};
        for (int i=0;i<colors.length;i++) {
            int rgb = colors[i] & 0xffffff;
            lights[i] = new RadialGradient(0,0,20*d,(u.dark ? 0xa6000000 : 0x5e000000)|rgb,rgb,Shader.TileMode.CLAMP);
        }
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setTextSize(10.5f*d);
        setContentDescription(u.s(pv_recording_report_hint));
        setTag("puntivia.recordingScale");
    }

    void ticking(boolean enabled) {
        if (enabled != ticking) {
            ticking = enabled;
            removeCallbacks(this);
            if (enabled) postDelayed(this,90);
        }
        invalidate();
    }
    @Override public void run() {
        if (ticking) { invalidate(); postDelayed(this,90); }
    }
    @Override protected void onDetachedFromWindow() { ticking(false); super.onDetachedFromWindow(); }

    private void line(Canvas c,float x,float y,float end,float width,int color) {
        paint.setColor(color); paint.setStrokeWidth(width*d);
        c.drawLine(x,y,x,end,paint);
    }

    @Override protected void onDraw(Canvas c) {
        float inset = u.dp(17), w = getWidth()-2*inset-12*d, y = 30*d;
        if (w <= 0) return;
        // Let the light fade into the panel margins without shifting the time axis.
        c.save();
        c.translate(inset,0);
        int grid = (u.sub & 0xffffff) | 0x46000000;
        paint.setStrokeWidth(d*.8f); paint.setColor(grid);
        c.drawLine(6*d,y,w+6*d,y,paint);
        for (int i=0;i<=60;i++) {
            float x = 6*d+w*i/60;
            float height = (i%15 == 0 ? 6 : i%5 == 0 ? 3 : 1)*d;
            line(c,x,y-height,y+height,.85f,grid);
            if (i%15 == 0) {
                paint.setTextAlign(i==0 ? Paint.Align.LEFT : i==60 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                paint.setColor(u.sub);
                boolean held = i==60 && !recording.running() && recording.state!=InspectorRecording.State.READY;
                c.drawText(held ? frozen : labels[i/15],i==0 ? 0 : i==60 ? w+12*d : x,67*d,paint);
            }
        }
        InspectorRecording.Capture data = recording.capture;
        long now = recording.running() ? System.currentTimeMillis() : data.frozen;
        for (long[] span : data.pauses) {
            if (span[1] < now-60_000 || span[0] > now) continue;
            float left = 6*d+w*Math.max(0,1-(now-span[0])/60_000f);
            float right = 6*d+w*Math.min(1,1-(now-span[1])/60_000f);
            paint.setColor((u.sub & 0xffffff) | 0x17000000);
            c.drawRoundRect(left,y-16*d,right,y+16*d,3*d,3*d,paint);
            if (right-left >= 8*d) {
                float x = (left+right)/2;
                line(c,x-1.6f*d,y-4*d,y+4*d,1.4f,u.sub);
                line(c,x+1.6f*d,y-4*d,y+4*d,1.4f,u.sub);
            }
        }
        float lastAccepted = Float.POSITIVE_INFINITY, lastUnused = Float.POSITIVE_INFINITY;
        for (int i=data.reports.size()-1;i>=0;i--) {
            InspectorTrackReports.Entry event = data.reports.get(i);
            long age = now-event.received;
            if (age > 60_000) break;
            if (age < 0) continue;
            float x = 6*d+w*(1-age/60_000f);
            int lane = event.category.equals("accepted") ? 0 : event.category.equals("discarded") ? 1 : 2;
            int color = lane == 0 ? ink : lane == 1 ? unused : u.bad;
            // Close reports keep their receipt times. Only stagger heads within the same lane.
            float head = y-7*d;
            if (lane == 0) {
                if (lastAccepted-x < 3.5f*d) head = y-12*d;
                else { head = y-19*d; lastAccepted = x; }
            } else if (lane == 1) {
                if (lastUnused-x < 3.5f*d) head = y+8*d;
                else { head = y+14*d; lastUnused = x; }
            }
            float energy = ticking && age < 1750 && (android.os.Build.VERSION.SDK_INT < 26
                    || android.animation.ValueAnimator.areAnimatorsEnabled()) ? 1-age/1750f : 0;
            if (energy > 0) {
                c.save();
                c.translate(x,head);
                c.scale(1,.5f);
                paint.setShader(lights[lane]); paint.setAlpha((int)(255*energy));
                c.drawCircle(0,0,20*d,paint);
                paint.setShader(null); paint.setAlpha(255);
                c.restore();
            }
            if (lane == 2) {
                paint.setColor(color); paint.setStrokeWidth(1.6f*d);
                c.drawLine(x-2*d,y-3*d,x+2*d,y+3*d,paint);
                c.drawLine(x-2*d,y+3*d,x+2*d,y-3*d,paint);
            } else {
                line(c,x,y,head,lane==0 ? 1.7f : 1.4f,color);
                c.drawCircle(x,head,(1.65f+energy)*d,paint);
                if (energy > 0) {
                    paint.setColor(Color.WHITE);
                    paint.setAlpha((int)(255*energy));
                    c.drawCircle(x,head,1.2f*d,paint);
                }
            }
        }
        c.restore();
    }
}
