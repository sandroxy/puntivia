package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;
import com.baidu.mapapi.map.MapStatus;
import com.baidu.mapapi.map.Overlay;
import com.baidu.mapapi.map.LogoPosition;
import android.widget.FrameLayout;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.PuntiviaMap;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Temporarily displays the main surface with a playback camera and no live workspace. */
final class InspectorTrackMap extends FrameLayout {
    private final PuntiviaInspectorActivity host;
    private final InspectorTrack track;
    private final List<GeoPoint> points = new ArrayList<>();
    private final Consumer<LocationProblem> failure;
    private final Runnable gesture;
    private final Trace trace;
    private PuntiviaMap map;
    private GeoPoint current;
    private MapStatus savedCamera;
    private final java.util.Map<String,Overlay> hidden = new java.util.HashMap<>();
    private final Rect viewport = new Rect();
    private final Point anchor = new Point();
    private boolean following, fitted, active;

    InspectorTrackMap(PuntiviaInspectorActivity host, InspectorTrack track, Runnable gesture, Consumer<LocationProblem> failure) {
        super(host.ui.context);
        this.host = host;
        this.track = track;
        this.failure = failure;
        this.gesture = gesture;
        trace = new Trace();
        setTag("puntivia.trackMap");
    }

    void open() {
        try {
            for (int i=0;i<track.measured;i++) {
                InspectorTrack.Repeat group = track.repeatedAt(i,false);
                points.add(group != null && group.first != i ? points.get(group.first)
                        : InspectorMapContext.historyCoordinate(track.stops.get(i).coordinate,host.runtime));
            }
            current = points.get(0);
            map = host.beginTrackReview(this);
            if (map.isReady()) savedCamera = map.cameraStatus();
            map.clearLocation();
            for (String id : map.objects.identifiers()) {
                Overlay item = map.objects.providerObject(id);
                if (item != null && item.isVisible()) {
                    hidden.put(id,item);
                    item.setVisible(false);
                }
            }
            addView(map.view(),new LayoutParams(-1,-1));
            addView(trace,new LayoutParams(-1,-1));
            resume();
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    void resume() {
        if (map != null && !active) { active = true; map.onResume(); }
    }
    void pause() {
        if (map != null && active) { active = false; map.onPause(); }
    }
    void close() {
        if (map == null) return;
        PuntiviaMap borrowed = map;
        if (host.runtime.hasConsent()) {
            try {
                for (java.util.Map.Entry<String,Overlay> entry : hidden.entrySet()) {
                    if (borrowed.objects.providerObject(entry.getKey()) == entry.getValue()) entry.getValue().setVisible(true);
                }
                if (savedCamera != null) borrowed.cameraStatus(savedCamera,0);
            } catch (LocationProblem problem) { host.reviewRestoreFailed(problem); }
        }
        hidden.clear();
        pause();
        removeAllViews();
        map = null;
        host.endTrackReview(this,borrowed);
    }

    void onError(LocationProblem error) { failure.accept(error); }
    void onReady() {
        if (map != null && savedCamera == null) savedCamera = map.cameraStatus();
        fitIfNeeded();
    }
    void onCameraChanged() { trace.reproject(); }
    void onCameraGesture() {
        if (following) { following = false; gesture.run(); }
    }

    // The map fills the window. Only its camera, SDK attribution and controls avoid the panel.
    void viewport(Rect area) {
        if (area.isEmpty() || area.equals(viewport)) return;
        viewport.set(area);
        fitted = false;
        post(this::fitIfNeeded);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        fitted = false;
        post(this::fitIfNeeded);
    }

    void overview() {
        following = false;
        fitted = false;
        fitIfNeeded();
    }

    private void fitIfNeeded() {
        if (fitted || map == null || !map.isReady() || viewport.isEmpty() ||
                map.view().getWidth() == 0 || getHeight() == 0) return;
        fitted = true;
        try {
            if (savedCamera == null) savedCamera = map.cameraStatus();
            int side = Math.min(host.ui.dp(32),viewport.width()/6);
            int top = Math.min(host.ui.dp(84),viewport.height()/3);
            int bottom = Math.min(host.ui.dp(56),viewport.height()/4);
            int footer = Math.max(0,getHeight()-viewport.bottom);
            boolean landscape = viewport.right < getWidth()-host.ui.dp(120);
            map.positionControlsAbove(footer+host.ui.dp(8));
            map.layers.logo(landscape ? LogoPosition.logoPostionleftBottom : LogoPosition.logoPostionRightBottom);
            map.layers.scalePosition(new Point(viewport.left+host.ui.dp(16),
                    Math.max(0,viewport.bottom-host.ui.dp(landscape ? 53 : 28))));
            anchor.set(viewport.centerX(), (viewport.top+top+viewport.bottom-bottom)/2);
            MapStatus camera = map.cameraStatus();
            if (camera.rotate != 0 || camera.overlook != 0)
                map.cameraStatus(new MapStatus.Builder(camera).rotate(0).overlook(0).build(),0);
            if (following || track.singlePlace) map.moveCamera(following ? current : points.get(0),19f,anchor,false);
            else map.fit(points, new Rect(viewport.left+side,viewport.top+top,
                    Math.max(0,getWidth()-viewport.right)+side,footer+bottom));
            trace.reproject();
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    void follow(boolean enabled) {
        following = enabled;
        if (enabled && map != null && map.isReady()) {
            try { map.moveCamera(current,null,anchor,false); }
            catch (LocationProblem problem) { failure.accept(problem); }
        }
    }

    void display(GeoPoint point, int index, boolean interpolated) {
        if (map == null) return;
        try {
            InspectorTrack.Repeat group = track.repeatedAt(index,interpolated);
            if (group != null) {
                if (trace.index == group.first && !trace.estimated) return;
                index = group.first;
                interpolated = false;
            }
            current = interpolated ? InspectorMapContext.historyCoordinate(point,host.runtime) : points.get(index);
            trace.index = index;
            trace.estimated = interpolated;
            trace.invalidate();
            if (following && map.isReady()) {
                Point p = map.screenPosition(current);
                if (p != null && (Math.abs(p.x-anchor.x) > viewport.width()/5 || Math.abs(p.y-anchor.y) > viewport.height()/5))
                    map.moveCamera(current,null,anchor,false);
            }
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    /** Cache projected section paths until the camera moves. A tick adds only the active edge. */
    private final class Trace extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path whole = new Path(), past = new Path();
        final Point[] projected = new Point[track.measured];
        final float d;
        final int edge, line, ink;
        boolean dirty = true, estimated;
        int index, through = -1;

        Trace() {
            super(host.ui.context);
            d = getResources().getDisplayMetrics().density;
            edge = host.ui.dark ? 0xff102632 : 0xfff9fff9;
            line = host.ui.dark ? 0xff698d9f : 0xff628197;
            ink = host.ui.dark ? 0xffa2edf0 : 0xff00606e;
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void reproject() { dirty = true; postInvalidateOnAnimation(); }

        private void append(Path path, int i) {
            Point p = projected[i];
            if (i == 0 || track.stops.get(i).section != track.stops.get(i-1).section)
                path.moveTo(p.x,p.y);
            else if (projected[i] != projected[i-1]) path.lineTo(p.x,p.y);
        }

        private void stroke(Canvas c, Path path, int color, float size) {
            paint.setColor(color); paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(size*d);
            c.drawPath(path,paint);
        }

        private void dot(Canvas c, Point p, float radius, int color) {
            paint.setColor(color); paint.setStyle(Paint.Style.FILL);
            c.drawCircle(p.x,p.y,radius*d,paint);
        }

        @Override protected void onDraw(Canvas c) {
            if (map == null || !map.isReady()) return;
            Point cursor;
            try {
                if (dirty) {
                    whole.rewind();
                    for (int i=0;i<projected.length;i++) {
                        projected[i] = i > 0 && points.get(i) == points.get(i-1)
                                ? projected[i-1] : map.screenPosition(points.get(i));
                        if (projected[i] == null) return;
                        append(whole,i);
                    }
                    dirty = false;
                    through = -1;
                }
                cursor = estimated ? map.screenPosition(current) : projected[index];
                if (cursor == null) return;
            } catch (LocationProblem error) { post(() -> failure.accept(error)); return; }
            if (track.singlePlace) {
                dot(c,cursor,20,(ink & 0xffffff) | 0x33000000);
                dot(c,cursor,12,ink); dot(c,cursor,10,edge); dot(c,cursor,6,ink);
                return;
            }
            if (through < 0 || index < through) { past.rewind(); through = -1; }
            while (through < index) append(past,++through);
            stroke(c,whole,edge,6);
            stroke(c,whole,line,3.1f);
            stroke(c,past,ink,4);
            Point last = projected[index];
            if (estimated) c.drawLine(last.x,last.y,cursor.x,cursor.y,paint);
            Point first = projected[0], end = projected[projected.length-1];
            dot(c,first,6,edge); dot(c,first,4,ink);
            paint.setColor(edge);
            c.drawRoundRect(end.x-6*d,end.y-6*d,end.x+6*d,end.y+6*d,2*d,2*d,paint);
            paint.setColor(line);
            c.drawRoundRect(end.x-4*d,end.y-4*d,end.x+4*d,end.y+4*d,d,d,paint);
            dot(c,cursor,18,(ink & 0xffffff) | 0x33000000);
            dot(c,cursor,11,ink); dot(c,cursor,9,edge);
            if (estimated) {
                paint.setColor(ink);
                c.save(); c.rotate(45,cursor.x,cursor.y);
                c.drawRect(cursor.x-4*d,cursor.y-4*d,cursor.x+4*d,cursor.y+4*d,paint);
                c.restore();
            } else dot(c,cursor,6,ink);
        }
    }
}
