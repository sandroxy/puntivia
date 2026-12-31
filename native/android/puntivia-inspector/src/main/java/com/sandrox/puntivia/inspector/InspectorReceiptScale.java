package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.animation.ValueAnimator;
import java.text.SimpleDateFormat;
import java.util.*;
import android.view.MotionEvent;
import android.view.View;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Receipt time expands from the rolling minute to the full recording on finish. Paused spans remain visible and never imply provider silence. */
final class InspectorReceiptScale extends View implements Runnable {
    private final InspectorRecording recording;
    private final InspectorViews u;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final String[] labels;
    private final int ink, unused;
    private final String frozen;
    private final float d;
    private final LinearGradient backgroundBand;
    private final RadialGradient returnLight;
    private final RadialGradient[] lights = new RadialGradient[3];
    private boolean ticking;
    private final String[] summary = new String[3];
    private final float[] last = new float[3];
    private int[] columns = new int[0];
    private String displayed;
    private ValueAnimator transition;
    private float fraction;

    private Long tapped;
    private float downX, downY;
    private boolean cancelled;
    private final int touchSlop;

    // View owns the click, including keyboard activation. Only a tap inside the plot supplies a time.
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelled = false;
            tapped = null;
            downX = event.getX();
            downY = event.getY();
        } else if (cancelled) {
            return false;
        } else if (action == MotionEvent.ACTION_CANCEL) {
            tapped = null;
        } else if (isClickable()) {
            if (event.getPointerCount() > 1 || Math.abs(event.getX()-downX) > touchSlop
                    || Math.abs(event.getY()-downY) > touchSlop) {
                // Cancel the pending press without turning a swipe into an interval selection.
                cancelled = true;
                int original = event.getAction();
                event.setAction(MotionEvent.ACTION_CANCEL);
                try { return super.dispatchTouchEvent(event); }
                finally { event.setAction(original); }
            }
            if (action == MotionEvent.ACTION_UP && event.getY() < 54*d && fraction >= 0.99f) {
                InspectorRecording.Capture capture = recording.capture;
                double x = (event.getX() - 23*d) / Math.max(1, getWidth() - 46*d);
                tapped = capture.started + (long)(x * Math.max(1, capture.frozen - capture.started));
            }
        }
        return super.dispatchTouchEvent(event);
    }

    Long consumeTime() {
        Long time = tapped;
        tapped = null;
        return time;
    }

    InspectorReceiptScale(InspectorViews u, InspectorRecording recording) {
        super(u.context);
        touchSlop = android.view.ViewConfiguration.get(u.context).getScaledTouchSlop();
        this.u = u;
        this.recording = recording;
        d = getResources().getDisplayMetrics().density;
        ink = u.dark ? 0xff9aeaf3 : 0xff006878;
        unused = InspectorOptics.etch(u);
        frozen = u.s(pv_recording_edge);
        labels = new String[]{u.s(pv_recording_window),"−45","−30","−15",u.s(pv_recording_now)};
        int blue = u.dark ? 0x4d94e8 : 0x5482cc;
        backgroundBand = new LinearGradient(0,5*d,0,51*d,
                new int[]{0x54000000|blue,0x22000000|blue,blue},null,Shader.TileMode.CLAMP);
        returnLight = new RadialGradient(0,0,12*d,u.dark ? 0x97b7edff : 0x723378bf,
                u.dark ? 0x00b7edff : 0x003378bf,Shader.TileMode.CLAMP);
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

    // Shift the ticks, not the entire view. All lanes and pause boundaries share this time axis.
    void presentSummary(boolean animate) {
        if (!recording.ended()) {
            String label = u.s(pv_recording_report_hint);
            if (!recording.capture.backgroundSpans.isEmpty())
                label += " " + u.s(pv_recording_scope_legend,recording.capture.lastBackgroundReceipts());
            if (!label.contentEquals(getContentDescription() == null ? "" : getContentDescription())) setContentDescription(label);
            if (displayed!=null) {
                displayed=null;
                stopTransition();
            }
            return;
        }
        InspectorRecording.Capture data=recording.capture;
        if (data.id.equals(displayed)) return;
        displayed=data.id;
        Date start=new Date(data.started), end=new Date(data.frozen);
        SimpleDateFormat day=new SimpleDateFormat("yyyyMMdd",Locale.ROOT);
        boolean crossDay=!day.format(start).equals(day.format(end));
        SimpleDateFormat format=new SimpleDateFormat(crossDay ? "MM/dd HH:mm:ss" : "HH:mm:ss",Locale.ROOT);
        long seconds=Math.max(0,data.frozen-data.started)/1000;
        summary[0]=format.format(start);
        summary[1]=u.s(pv_recording_entire)+String.format(Locale.ROOT,"  %02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60);
        summary[2]=format.format(end);
        String label=u.s(pv_recording_summary_hint)+" "+android.text.TextUtils.join(", ",summary);
        InspectorCaptureLinks.Match source=recording.sourceSection;
        if(source!=null && source.capture.parts.size()>1) label+=", "+source.capture.label(source.index,u);
        setContentDescription(label);
        stopTransition();
        if (animate && isAttachedToWindow() && motion()) {
            fraction=0;
            transition=ValueAnimator.ofFloat(0,1);
            transition.setDuration(960);
            transition.setInterpolator(x -> x*x*(3-2*x));
            transition.addUpdateListener(value -> {
                fraction=(float)value.getAnimatedValue();
                invalidate();
            });
            transition.start();
        }
        invalidate();
    }

    void stopTransition() {
        if (transition!=null) { transition.cancel(); invalidate(); }
        transition=null;
        fraction=displayed==null ? 0 : 1;
    }

    // Use the same receipt column as the finished scale, including density bins.
    PointF position(long received) {
        InspectorRecording.Capture data=recording.capture;
        float width=getWidth()-2*u.dp(17)-12*d;
        if (data==null || data.frozen<=data.started || received<data.started || received>data.frozen || width<=0)
            return null;
        double progress=1-(double)(data.frozen-received)/(data.frozen-data.started);
        if (data.reports.size()>width/(3.5f*d)) {
            int bins=Math.max(1,(int)(width/(4.2f*d)));
            progress=(Math.min(bins-1,(int)(progress*bins))+.5)/bins;
        }
        return new PointF(u.dp(17)+6*d+width*(float)progress,30*d);
    }

    private static boolean motion() {
        return android.os.Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled();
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
    @Override protected void onDetachedFromWindow() { ticking(false); stopTransition(); super.onDetachedFromWindow(); }

    private void line(Canvas c,float x,float y,float end,float width,int color) {
        paint.setColor(color); paint.setStrokeWidth(width*d);
        c.drawLine(x,y,x,end,paint);
    }

    // Use the same minute, lanes and timestamps at every size. Reproject the
    // observations into the changing span so stems never stretch horizontally.
    private boolean miniature;
    private float axisX, axisY, axisWidth, detail = 1;

    void compact() {
        miniature = true;
        setTag(null);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    void placeAxis(float x, float y, float width, float expansion) {
        axisX = x;
        axisY = y;
        axisWidth = width;
        detail = expansion;
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float amount = miniature ? 0 : detail;
        float inset = miniature ? -2*d : axisWidth > 0 ? axisX-6*d : u.dp(17);
        float w = axisWidth > 0 ? axisWidth : getWidth()-2*inset-12*d;
        float y = 30*d;
        float center = miniature ? getHeight()*.5f : axisWidth > 0 ? axisY : y;
        if (w <= 0) return;
        // Let the light fade into the panel margins without shifting the time axis.
        c.save();
        c.translate(inset,center);
        c.scale(1,.58f+.42f*amount);
        c.translate(0,-y);
        InspectorRecording.Capture data=recording.capture;
        long now=recording.running() ? System.currentTimeMillis() : data.frozen;
        long duration=Math.max(1,data.frozen-data.started);
        double window=fraction==1 ? duration : 60_000*Math.pow(duration/60_000d,fraction);
        drawBackgroundSpans(c,data,now,window,w);
        // Recall the source along the bottom. The upper lane still means background time.
        InspectorCaptureLinks.Match source=recording.sourceSection;
        if(fraction==1 && !miniature && source!=null && source.capture.drawable()) {
            InspectorCaptureLinks.Part part=source.capture.parts.get(source.index);
            float left=6*d+w*(float)(1-(now-part.start)/window);
            float right=6*d+w*(float)(1-(now-part.end)/window);
            int blue=InspectorRequestDistribution.blue(u);
            paint.setColor((blue & 0xffffff) | 0xa3000000);
            paint.setStrokeWidth(1.25f*d);
            c.drawLine(left,52*d,right,52*d,paint);
            line(c,left,52*d,49*d,1.75f,blue);
            line(c,right,52*d,49*d,1.75f,blue);
        }
        int grid = (u.sub & 0xffffff) | 0x46000000;
        paint.setStrokeWidth(d*.8f); paint.setColor(grid);
        c.drawLine(6*d,y,w+6*d,y,paint);
        float liveAlpha=Math.max(0,1-fraction*3)*Math.max(0,5*amount-4);
        for (int i=0;i<=60;i+=w<135*d ? 5 : 1) {
            float x = 6*d+w*i/60;
            float height = (i%15 == 0 ? 6 : i%5 == 0 ? 3 : 1)*d;
            line(c,x,y-height,y+height,.85f,grid);
            if (i%15 == 0 && liveAlpha>0) {
                paint.setTextAlign(i==0 ? Paint.Align.LEFT : i==60 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                paint.setColor(u.sub);
                paint.setAlpha((int)(paint.getAlpha()*liveAlpha));
                boolean held = i==60 && !recording.ended() && !recording.running() && recording.state!=InspectorRecording.State.READY;
                c.drawText(held ? frozen : labels[i/15],i==0 ? 0 : i==60 ? w+12*d : x,67*d,paint);
            }
        }
        if (fraction>.45f && displayed!=null) {
            paint.setColor(u.sub);
            paint.setAlpha(Math.min(255,(int)(paint.getAlpha()*(fraction-.45f)/.55f)));
            float edge=paint.measureText(summary[0]);
            for (int i=0;i<3;i++) {
                if (i == 1 && isClickable()) {
                    int color = paint.getColor();
                    paint.setColor(u.accent);
                    paint.setAlpha(color >>> 24);
                    paint.setTextAlign(Paint.Align.CENTER);
                    paint.setTextSize(12*d);
                    paint.setFakeBoldText(true);
                    String label = summary[1] + "  ›";
                    if (paint.measureText(label)+2*edge+16*d > w+12*d) label = u.s(pv_recording_intervals)+"  ›";
                    if (paint.measureText(label)+2*edge+16*d > w+12*d) label = "›";
                    c.drawText(label,w/2+6*d,67*d,paint);
                    paint.setFakeBoldText(false);
                    paint.setTextSize(10.5f*d);
                    paint.setColor(color);
                    continue;
                }
                if (i==1 && paint.measureText(summary[1])+2*edge+16*d > w+12*d) continue;
                paint.setTextAlign(i==0 ? Paint.Align.LEFT : i==2 ? Paint.Align.RIGHT : Paint.Align.CENTER);
                c.drawText(summary[i],i==0 ? 0 : i==2 ? w+12*d : w/2+6*d,67*d,paint);
            }
        }
        for (long[] span : data.pauses) {
            if (now-span[1] > window || span[0] > now) continue;
            float left = 6*d+w*(float)Math.max(0,1-(now-span[0])/window);
            float right = 6*d+w*(float)Math.min(1,1-(now-span[1])/window);
            paint.setColor((u.sub & 0xffffff) | 0x17000000);
            c.drawRoundRect(left,y-16*d,right,y+16*d,3*d,3*d,paint);
            if (right-left >= 8*d) {
                float x = (left+right)/2;
                line(c,x-1.6f*d,y-4*d,y+4*d,1.4f,u.sub);
                line(c,x+1.6f*d,y-4*d,y+4*d,1.4f,u.sub);
            }
        }
        if (fraction>0 && data.reports.size()>w/(3.5f*d)) {
            dense(c,data,now,window,w,y);
            c.restore();
            return;
        }
        float lastAccepted = Float.POSITIVE_INFINITY, lastUnused = Float.POSITIVE_INFINITY;
        // Bound the number of painted stems by screen width, preserving each lane and the source reports.
        Arrays.fill(last,Float.POSITIVE_INFINITY);
        for (int i=data.reports.size()-1;i>=0;i--) {
            InspectorTrackReports.Entry event = data.reports.get(i);
            long age = now-event.received;
            if (age > window) { if (recording.ended()) continue; break; }
            if (age < 0) continue;
            float x = 6*d+w*(float)(1-age/window);
            int lane = event.category.equals("accepted") ? 0 : event.category.equals("discarded") ? 1 : 2;
            if (Math.abs(last[lane]-x)<2.8f*d) continue;
            last[lane]=x;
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
            float energy = (ticking || (miniature || axisWidth>0) && recording.running() || (transition!=null && fraction<1)) && age < 1750 && motion()
                    ? (1-age/1750f)*Math.max(0,1-2*fraction) : 0;
            if (energy > 0) {
                c.save();
                c.translate(x,head);
                c.scale(.6f+.4f*amount,.5f);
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

    // Both the fill and edge use receipt time. A clipped edge is not a new transition.
    private void drawBackgroundSpans(Canvas c, InspectorRecording.Capture data, long now, double window, float w) {
        float top = 5*d;
        int rim = u.dark ? 0xff91caff : 0xff4070a6;
        for (int i=data.backgroundSpans.size()-1;i>=0;i--) {
            long[] span = data.backgroundSpans.get(i);
            long age = now-span[1];
            if (age > window || span[0] >= now) continue;
            float left = 6*d+w*(float)Math.max(0,1-(now-span[0])/window);
            float right = 6*d+w*(float)Math.min(1,1-age/window);
            if (right <= left) continue;
            paint.setShader(backgroundBand);
            paint.setAlpha(255);
            c.drawRect(left,top,right,51*d,paint);
            paint.setShader(null);
            paint.setColor(rim);
            paint.setStrokeWidth(d);
            c.drawLine(left,top,right,top,paint);
            if (now-span[0] <= window) line(c,left,top,top+3*d,1,rim);
            if (age < 0) continue;
            line(c,right,top,top+3*d,1,rim);
            if (i == data.backgroundSpans.size()-1 && ticking && age < 1450 && motion()) {
                float power = 1-age/1450f;
                c.save();
                c.translate(right,top);
                c.scale(1,0.72f);
                paint.setShader(returnLight);
                paint.setAlpha(Math.round(255*power*power));
                c.drawCircle(0,0,12*d,paint);
                paint.setShader(null);
                c.restore();
                paint.setColor(rim);
                paint.setAlpha(Math.round(255*power));
                c.drawLine(right,top,right,top+d*(4+12*power),paint);
                paint.setAlpha(255);
            }
        }
    }

    // Compress local counts so a short burst does not drown out quieter intervals.
    private void dense(Canvas c, InspectorRecording.Capture data, long now, double window, float w, float y) {
        int bins=Math.max(1,(int)(w/(4.2f*d)));
        if (columns.length!=bins*3) columns=new int[bins*3];
        else Arrays.fill(columns,0);
        for (InspectorTrackReports.Entry e:data.reports) {
            long age=now-e.received;
            if (age<0 || age>window) continue;
            int lane="accepted".equals(e.category) ? 0 : "discarded".equals(e.category) ? 1 : 2;
            int index=Math.min(bins-1,(int)((1-age/window)*bins));
            columns[3*index+lane]++;
        }
        for (int i=0;i<bins;i++) {
            float x=6*d+w*(i+.5f)/bins;
            for (int lane=0;lane<2;lane++) {
                int n=columns[3*i+lane];
                if (n==0) continue;
                float extent=(float)Math.min(1,Math.log1p(n)/Math.log(32));
                float height=(lane==0 ? -5-17*extent : 4+13*extent)*d;
                line(c,x,y+Math.signum(height)*d*2,y+height,1.8f,lane==0 ? ink : unused);
            }
        }
        float lastCross=Float.NEGATIVE_INFINITY;
        for (int i=0;i<bins;i++) {
            float x=6*d+w*(i+.5f)/bins;
            if (columns[i*3+2]==0 || x-lastCross<9*d) continue;
            lastCross=x;
            paint.setColor(u.bad);
            paint.setStrokeWidth(1.4f*d);
            c.drawLine(x-1.9f*d,y-2.2f*d,x+1.9f*d,y+2.2f*d,paint);
            c.drawLine(x-1.9f*d,y+2.2f*d,x+1.9f*d,y-2.2f*d,paint);
        }
    }
}
