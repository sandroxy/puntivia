package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.View;
import com.baidu.mapapi.map.MapStatus;
import com.baidu.mapapi.map.MapView;
import com.baidu.mapapi.map.Projection;
import com.baidu.mapapi.map.TextureMapView;
import com.baidu.mapapi.map.Overlay;
import com.baidu.mapapi.map.LogoPosition;
import com.baidu.mapapi.model.LatLng;
import android.widget.FrameLayout;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.location.LocationDetails.Source;
import com.sandrox.puntivia.map.PuntiviaMap;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Temporarily displays the main surface for playback or active recording. */
final class InspectorTrackMap extends FrameLayout {
    private final PuntiviaInspectorActivity host;
    private InspectorTrack track;
    private List<GeoPoint> points = new ArrayList<>();
    private List<GeoPoint> summaryPoints;
    private Camera summaryCamera;
    private InspectorTrackFraming summaryFrame;
    private final Consumer<LocationProblem> failure;
    private final Runnable gesture;
    private Trace trace;
    private PuntiviaMap map;
    private GeoPoint current;
    private MapStatus savedCamera;
    private final java.util.Map<String,Overlay> hidden = new java.util.HashMap<>();
    private InspectorTrackFraming framing;
    private boolean checkOverview;
    private final Runnable checkProjection = this::checkProjection;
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

    private boolean manual;
    private Camera pending;
    static final class Camera {
        final MapStatus home, view;
        final LatLng center;
        Camera(MapStatus home,MapStatus view,LatLng center) {
            this.home=home;
            this.view=view;
            this.center=center;
        }
    }

    Camera camera() {
        if (pending!=null) return pending;
        if (map!=null && map.isReady() && fitted && (manual || following)) {
            try {
                MapStatus view=map.cameraStatus();
                if (!following && anchor.equals(view.targetScreen) && view.target!=null)
                    return new Camera(savedCamera,view,view.target);
                GeoPoint center=following ? current : map.coordinateAt(anchor);
                return new Camera(savedCamera,view,new LatLng(center.latitude,center.longitude));
            } catch (LocationProblem problem) { failure.accept(problem); }
        }
        return new Camera(savedCamera,null,null);
    }

    void open(Camera prior) {
        if (prior!=null) {
            savedCamera=prior.home;
            if (prior.view!=null) pending=prior;
        }
        try {
            for (int i=0;track!=null && i<track.measured;i++) {
                InspectorTrack.Repeat group = track.repeatedAt(i,false);
                points.add(group != null && group.first != i ? points.get(group.first)
                        : InspectorMapContext.historyCoordinate(track.stops.get(i).coordinate,host.runtime));
            }
            current = points.isEmpty() ? null : points.get(0);
            map = host.beginTrackReview(this);
            if (map.isReady() && savedCamera==null) savedCamera = map.cameraStatus();
            map.clearLocation();
            for (String id : map.objects.identifiers()) {
                Overlay item = map.objects.providerObject(id);
                if (item != null && item.isVisible()) {
                    hidden.put(id,item);
                    item.setVisible(false);
                }
            }
            if (map.view().getParent()!=host.ui.mapSlot) addView(map.view(),new LayoutParams(-1,-1));
            addView(trace,new LayoutParams(-1,-1));
            resume();
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    // Keep the SDK surface, hidden overlays and home camera attached throughout review.
    // Playback stops address the original fix array; rejected callbacks and singletons are not stops.
    Camera summaryCamera() { return summaryCamera; }

    boolean canPlay(InspectorTrack data) {
        return map!=null && !data.stops.isEmpty() && data.stops.get(data.measured-1).vertex<(summaryPoints==null ? points : summaryPoints).size();
    }

    void beginPlayback(InspectorTrack data,Camera previous) {
        // Scope changes replace the playback trace on the same map. Capture the summary once.
        if(summaryPoints==null) {
            summaryCamera = camera();
            summaryFrame = framing;
            summaryPoints = points;
        }
        points = new ArrayList<>(data.measured);
        for (InspectorTrack.Stop stop:data.stops) points.add(summaryPoints.get(stop.vertex));
        switchTrace(data,previous);
    }

    void endPlayback() {
        points = summaryPoints;
        summaryPoints = null;
        switchTrace(null,summaryCamera);
        if (summaryFrame!=null) viewport(summaryFrame);
        summaryFrame = null;
        summaryCamera = null;
    }

    private void switchTrace(InspectorTrack data, Camera camera) {
        removeCallbacks(checkProjection);
        trace.stopChecking();
        removeView(trace);
        track = data;
        current = points.isEmpty() ? null : points.get(track==null ? points.size()-1 : 0);
        following = fitted = manual = checkOverview = false;
        framing = null;
        pending = camera!=null && camera.view!=null ? camera : null;
        trace = new Trace();
        addView(trace,new LayoutParams(-1,-1));
    }

    void resume() {
        if (map != null && !active) {
            active = true;
            map.onResume();
            if (fitted) trace.awaitCamera();
        }
    }
    void pause() {
        removeCallbacks(checkProjection);
        trace.stopChecking();
        if (map != null && active) { active = false; map.onPause(); }
    }
    void close() {
        if (map == null) return;
        PuntiviaMap borrowed = map;
        if (host.runtime.hasConsent()) {
            try {
                if (track == null) { borrowed.setDeviceHeading(null); borrowed.clearLocation(); }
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
    void onCameraChanged(boolean finished) {
        trace.reproject();
        if (finished && active && (manual || track == null)) trace.checkSettled();
    }
    void onCameraGesture() {
        manual = true;
        pending = null;
        checkOverview = false;
        trace.stopChecking();
        if (following) { following = false; gesture.run(); }
    }

    // The map fills the window. Only its camera, SDK attribution and controls avoid the panel.
    void summaryViewport(InspectorTrackFraming next) {
        if (track==null) viewport(next);
        else summaryFrame=next;
    }

    void viewport(InspectorTrackFraming next) {
        if (next.available.isEmpty() || (framing != null && next.area.equals(framing.area)
                && next.follow.equals(framing.follow) && next.available.equals(framing.available))) return;
        framing = next;
        checkOverview = false;
        fitted = false;
        post(this::fitIfNeeded);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w,h,oldW,oldH);
        fitted = false;
        post(this::fitIfNeeded);
    }

    void overview() {
        manual = false;
        pending = null;
        following = false;
        fitted = false;
        fitIfNeeded();
    }

    private void fit(Rect frame) {
        map.fit(points, new Rect(frame.left, frame.top,
                Math.max(0, getWidth() - frame.right), Math.max(0, getHeight() - frame.bottom)));
    }

    // Only automatic overview can schedule a second fit. Never chase a user gesture or a playback tick.
    private void checkProjection() {
        if (!active || !fitted || !checkOverview || trace.dirty || map == null || !map.isReady()) return;
        checkOverview = false;
        try {
            Rect adjusted = track != null ? framing.adjustment(trace.projected, track.stops)
                    : framing.adjustment(trace.livePixels.toArray(new Point[0]),
                            i -> capture.path.get(i).link == InspectorTrack.Link.CONTINUOUS);
            if (adjusted != null) {
                fit(adjusted);
                trace.awaitCamera();
            } else trace.invalidate();
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    private void fitIfNeeded() {
        if (fitted || map == null || !map.isReady() || framing == null ||
                map.view().getWidth() == 0 || getHeight() == 0) return;
        fitted = true;
        try {
            if (savedCamera == null) savedCamera = map.cameraStatus();
            Rect viewport = framing.area;
            int footer = Math.max(0,getHeight()-viewport.bottom);
            boolean landscape = viewport.right < getWidth()-host.ui.dp(120);
            map.positionControlsAbove(footer+host.ui.dp(8));
            map.layers.logo(landscape ? LogoPosition.logoPostionleftBottom : LogoPosition.logoPostionRightBottom);
            map.layers.scalePosition(new Point(viewport.left+host.ui.dp(16),
                    Math.max(0,viewport.bottom-host.ui.dp(landscape ? 53 : 28))));
            anchor.set(framing.available.centerX(), framing.available.centerY());
            if (pending!=null) {
                Camera previous=pending;
                pending=null;
                manual=!following;
                map.cameraStatus(new MapStatus.Builder(previous.view)
                        .target(previous.center)
                        .targetScreen(new Point(anchor)).build(),0);
                trace.awaitCamera();
                return;
            }
            MapStatus camera = map.cameraStatus();
            if (camera.rotate != 0 || camera.overlook != 0)
                map.cameraStatus(new MapStatus.Builder(camera).rotate(0).overlook(0).build(),0);
            if (points.isEmpty()) { fitted = false; return; }
            if (following || (track == null ? !moving : track.singlePlace)) map.moveCamera(following ? current : points.get(0),19f,anchor,false);
            else {
                fit(framing.available);
                checkOverview = true;
            }
            trace.awaitCamera();
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    void follow(boolean enabled) {
        checkOverview = false;
        following = enabled;
        if (enabled) manual=false;
        if (enabled && fitted && current != null && map != null && map.isReady()) {
            try {
                map.moveCamera(current,null,anchor,false);
                trace.awaitCamera();
            }
            catch (LocationProblem problem) { failure.accept(problem); }
        }
    }

    private InspectorRecording.Capture capture;
    private boolean moving, deviceShown, completed;

    void heading(Double degrees) {
        if (map != null && deviceShown && host.runtime.hasConsent()) map.setDeviceHeading(degrees);
    }

    // Convert only new observations. Neither a clock tick nor a compass update refits the camera.
    void record(InspectorRecording.Capture data, boolean fresh, boolean ended) {
        if (track != null || map == null || !host.runtime.hasConsent()) return;
        try {
            if (capture == null || !data.id.equals(capture.id)) {
                capture = data;
                points.clear();
                moving = fitted = deviceShown = false;
                current = null;
                map.clearLocation();
                trace.reproject();
            }
            boolean appended = points.size() < data.path.size();
            while (points.size() < data.path.size()) {
                GeoPoint point = InspectorMapContext.historyCoordinate(data.path.get(points.size()).point,host.runtime);
                if (current != null && point.latitude == current.latitude && point.longitude == current.longitude)
                    point = current;
                else if (current != null) moving = true;
                points.add(point);
                current = point;
            }
            if (current == null || (!appended && deviceShown == fresh && ended == completed)) return;
            completed = ended;
            if (fresh) map.setDevicePoint(current,data.latest.accuracy,false);
            else if (deviceShown) { map.setDeviceHeading(null); map.clearLocation(); }
            deviceShown = fresh;
            if (!fitted) fitIfNeeded();
            else if (appended && following && map.isReady()) {
                Point p = map.screenPosition(current);
                Rect frame = framing.area;
                if (p != null && (Math.abs(p.x-anchor.x)>frame.width()/5 || Math.abs(p.y-anchor.y)>frame.height()/5)) {
                    map.moveCamera(current,null,anchor,false);
                    trace.awaitCamera();
                }
            }
            trace.invalidate();
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    void simplify(InspectorTrackLine line,InspectorTrackProcessing.Layer layer,int point) {
        trace.processing=null;
        if (trace.vertices==null) trace.vertices=new InspectorLineMap(host.ui,trace.d,trace.edge);
        trace.vertices.display(line,layer,point);
        trace.invalidate();
    }

    void processing(InspectorTrackProcessing data, InspectorTrackProcessing.Layer layer, int point) {
        trace.vertices=null;
        if (trace.processing==null || trace.processing.data!=data)
            trace.processing=new InspectorTrackComparisonMap(data,host.ui,trace.d,trace.edge);
        trace.processing.layer=layer;
        trace.processing.point=point;
        trace.invalidate();
    }

    void compare(InspectorTrackProfile.Focus focus) {
        trace.processing=null;
        trace.vertices=null;
        boolean single = focus != null && focus.singlePoint();
        trace.showSources = focus != null && focus.metric == InspectorTrackProfile.Metric.SOURCES;
        trace.isolated = focus != null && focus.isolated;
        trace.showAccuracy = focus != null && focus.metric == InspectorTrackProfile.Metric.ACCURACY;
        InspectorTrackProfile.Filter filter = focus == null ? null :
                focus.metric == InspectorTrackProfile.Metric.SPACING ? focus.filter() : InspectorTrackProfile.Filter.ALL;
        if (trace.filter != filter) trace.refreshMatches = true;
        trace.filter = filter;
        trace.pair = focus == null || single ? null : focus.displayedPair();
        trace.observation = single ? focus.point() : -1;
        trace.invalidate();
    }

    private int playbackRate;
    void setPlaybackRate(int rate) {
        boolean motion = android.os.Build.VERSION.SDK_INT >= 26
                ? android.animation.ValueAnimator.areAnimatorsEnabled()
                : android.provider.Settings.Global.getFloat(getContext().getContentResolver(),
                        android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,1) != 0;
        playbackRate = motion ? rate : 0;
        if (playbackRate == 0 && trace.visibility != 1) {
            trace.visibility = 1;
            trace.invalidate();
        }
    }

    void display(GeoPoint point, int index, boolean interpolated, long progressMs) {
        if (map == null) return;
        try {
            float visibility = InspectorTrackCursor.visibility(track,index,progressMs,playbackRate);
            InspectorTrack.Repeat group = track.repeatedAt(index,interpolated);
            if (group != null) {
                if (trace.index == group.first && !trace.estimated) {
                    if (trace.visibility != visibility) {
                        trace.visibility = visibility;
                        trace.invalidate();
                    }
                    return;
                }
                index = group.first;
                interpolated = false;
            }
            current = interpolated ? InspectorMapContext.historyCoordinate(point,host.runtime) : points.get(index);
            trace.visibility = visibility;
            trace.progress = progressMs;
            trace.index = index;
            trace.estimated = interpolated;
            trace.invalidate();
            if (following && framing != null && map.isReady()) {
                Rect viewport = framing.area;
                Point p = map.screenPosition(current);
                if (p != null && (Math.abs(p.x-anchor.x) > viewport.width()/5 || Math.abs(p.y-anchor.y) > viewport.height()/5))
                    map.moveCamera(current,null,anchor,false);
            }
        } catch (LocationProblem problem) { failure.accept(problem); }
    }

    // Build at camera changes only. Limit the work to the projection of the viewport
    // on the connector, even when a distant endpoint is millions of pixels away.
    static void appendGap(Path path, Point a, Point b, int width, int height, float density) {
        double dx = (double)b.x - a.x, dy = (double)b.y - a.y;
        double length = Math.hypot(dx,dy), step = 14*density, half = 2.7*density;
        int count = (int)(length / step);
        if (count < 2) return;
        dx /= length; dy /= length;
        double first = (length - (count-1)*step)*0.5;
        double center = (0.5*width-a.x)*dx + (0.5*height-a.y)*dy;
        double radius = (Math.abs(dx)*width + Math.abs(dy)*height)*0.5 + step;
        int start = Math.max(0,(int)Math.floor((center-radius-first)/step));
        int end = Math.min(count,(int)Math.ceil((center+radius-first)/step));
        for (int i = start; i < end; i++) {
            double t = first + i*step;
            path.moveTo((float)(a.x+(t-half)*dx),(float)(a.y+(t-half)*dy));
            path.lineTo((float)(a.x+(t+half)*dx),(float)(a.y+(t+half)*dy));
        }
    }

    /** Cache projected section paths until the camera moves. A tick adds only the active edge. */
    private final class Trace extends View {
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        InspectorLineMap vertices;
        InspectorTrackComparisonMap processing;
        final Path whole = new Path(), past = new Path(), gaps = new Path();
        final Point[] projected = new Point[track == null ? 0 : track.measured];
        final float d;
        final int edge, line, ink, endInk;
        boolean dirty = true, estimated;
        private final InspectorTrackCursor pointer;
        float visibility = 1;
        long progress;
        int index, through = -1;

        Trace() {
            super(host.ui.context);
            d = getResources().getDisplayMetrics().density;
            edge = host.ui.dark ? 0xff102632 : 0xfff9fff9;
            line = host.ui.dark ? 0xff698d9f : 0xff628197;
            ink = host.ui.dark ? 0xffa2edf0 : 0xff00606e;
            endInk = host.ui.dark ? 0xffaccce1 : 0xff3d607a;
            pointer = track == null ? null : new InspectorTrackCursor(track, d, ink, edge, host.ui.dark);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        void reproject() { dirty = true; postInvalidateOnAnimation(); }

        private int checksLeft;
        private GeoPoint expectedCenter;
        private final List<Point> livePixels = new ArrayList<>();

        // A gesture finish can precede the last SDK transform. Verify one cached
        // observation after settling, without hiding the trace or polling idle maps.
        private final Runnable settled = () -> {
            if (!active || dirty || !fitted || checksLeft!=0 || map==null || !map.isReady()) return;
            try {
                if (track == null) {
                    if (current == null || livePixels.isEmpty()) return;
                    Point now = map.screenPosition(current);
                    if (now != null && !now.equals(livePixels.get(livePixels.size()-1))) reproject();
                } else if (manual) {
                    Point now=map.screenPosition(points.get(index));
                    if (now!=null && !now.equals(projected[index])) reproject();
                }
            } catch (LocationProblem problem) { failure.accept(problem); }
        };
        void checkSettled() {
            removeCallbacks(settled);
            postOnAnimation(settled);
            // The render thread may still be applying the inertial pan on the next frame.
            postOnAnimationDelayed(settled,300);
        }

        // Validate a single anchor while a newly borrowed map applies its camera.
        private final Runnable verify = this::verifyCamera;

        void awaitCamera() {
            stopChecking();
            dirty = true;
            // The renderer can still report a perfectly aligned *previous* camera.
            expectedCenter = track == null && following ? current : null;
            postInvalidateOnAnimation();
            checksLeft = 9;
            postOnAnimation(verify);
        }

        void stopChecking() {
            removeCallbacks(verify);
            removeCallbacks(settled);
            checksLeft = 0;
        }

        private void verifyCamera() {
            if (!active || !fitted || map == null || !map.isReady()) {
                stopChecking();
                return;
            }
            try {
                MapStatus camera = map.cameraStatus();
                View view = map.view();
                Projection projection = (view instanceof TextureMapView
                        ? ((TextureMapView)view).getMap() : ((MapView)view).getMap()).getProjection();
                Point target = projection == null || camera.target == null ? null
                        : projection.toScreenLocation(camera.target);
                // At a constrained zoom the provider can round or clamp the requested anchor.
                // Back off only for a stale transform, then accept the native viewport.
                boolean aligned = expectedCenter == null ? InspectorTrackFraming.aligned(target,camera.targetScreen)
                        : InspectorTrackFraming.aligned(map.screenPosition(expectedCenter),anchor);
                if (--checksLeft > 0 && !aligned) {
                    postOnAnimationDelayed(verify,checksLeft >= 6 ? 0 : 40L << (5-checksLeft));
                    return;
                }
                checksLeft = 0;
                reproject();
                if (track == null) checkSettled();
            } catch (LocationProblem error) {
                stopChecking();
                failure.accept(error);
            }
        }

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

        // Endpoints are passive. Merge overlapping footprints without moving the cursor.
        private void marker(Canvas c, float x, float y, Point cursor, boolean start, boolean end) {
            float distance = cursor == null ? Float.POSITIVE_INFINITY : (float) Math.hypot(x - cursor.x, y - cursor.y) / d;
            if (distance <= 12) return;
            c.save();
            c.translate(x, y);
            c.scale(d, d);
            if (distance < 26) c.saveLayerAlpha(-10, -10, 10, 10, Math.round(255 * (distance - 12) / 14));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(edge);
            if (end) {
                float size = start ? 9 : 8;
                c.drawRoundRect(-size, -size, size, size, 4.5f, 4.5f, paint);
                size -= 1.6f;
                paint.setColor(endInk);
                c.drawRoundRect(-size, -size, size, size, 3, 3, paint);
                paint.setColor(edge);
                c.drawCircle(0, 0, start ? 5.2f : 2.1f, paint);
            } else {
                c.drawCircle(0, 0, 8, paint);
                paint.setColor(ink);
                c.drawCircle(0, 0, 6.4f, paint);
                paint.setColor(edge);
                c.drawCircle(0, 0, 4.3f, paint);
            }
            if (start) {
                paint.setColor(ink);
                c.drawCircle(0, 0, end ? 2.7f : 1.9f, paint);
            }
            if (distance < 26) c.restore();
            c.restore();
        }

        private void played(Canvas c, Point cursor, int color, float width) {
            stroke(c, past, color, width);
            Point last = projected[index];
            if (estimated) c.drawLine(last.x, last.y, cursor.x, cursor.y, paint);
        }

        private InspectorTrackProfile.Filter filter;
        private InspectorTrackProfile.Pair pair;
        private final Path matches = new Path(), focus = new Path();
        private boolean refreshMatches = true;

        private boolean showSources, isolated;
        private Path[] sourceDots;

        // Reuse the map projection. Overlapping fixes in a row share a single fill.
        private int drawSources(Canvas c) {
            InspectorTrackSources data = track.profile.sources;
            if (sourceDots == null) {
                sourceDots = new Path[data.groups.size()];
                java.util.HashSet<Point> seen = new java.util.HashSet<>();
                for (int i=0;i<sourceDots.length;i++) {
                    Path path = sourceDots[i] = new Path();
                    seen.clear();
                    for (int k : data.groups.get(i).points) {
                        Point p = projected[k];
                        if (seen.add(p)) path.addCircle(p.x,p.y,2.65f*d,Path.Direction.CW);
                    }
                }
            }
            int row = data.row(observation);
            for (int offset=1;offset<=sourceDots.length;offset++) {
                int r = (row+offset)%sourceDots.length;
                Path dots = sourceDots[r];
                Source label = data.groups.get(r).label;
                boolean muted = isolated && r != row;
                if (!muted) stroke(c,dots,edge,2);
                int color = muted ? (host.ui.sub & 0xffffff) | 0x47000000 : InspectorTrackSourcePlot.ink(host.ui,label);
                if (label == Source.UNKNOWN) stroke(c,dots,color,1.2f);
                else {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(color);
                    c.drawPath(dots,paint);
                }
            }
            return InspectorTrackSourcePlot.ink(host.ui,data.groups.get(row).label);
        }

        private boolean showAccuracy;
        private int observation = -1, projectedRadius = -1;
        private final Path radius = new Path();

        // Use the same geographic projection and frame as the fix, including when the camera tilts.
        // Only the selected radius is projected. There is no extra SDK marker or hit target.
        private void drawAccuracy(Canvas c) {
            Point center = projected[observation];
            if (projectedRadius != observation) {
                radius.rewind();
                Double meters = track.stops.get(observation).accuracy;
                if (meters != null && meters > 0) {
                    GeoPoint point = points.get(observation);
                    if (map.cameraStatus().overlook == 0) {
                        // Measure a north-south diameter, not two rounded screen pixels at the rim.
                        // A wider probe keeps sub-metre readings meaningful at high zoom.
                        double probe = Math.max(100,meters);
                        List<GeoPoint> bounds = InspectorGeometryValidation.circleBounds(point,probe);
                        Point north = map.screenPosition(bounds.get(0)), south = map.screenPosition(bounds.get(2));
                        if (north != null && south != null) {
                            double diameter = Math.hypot((double)north.x-south.x,(double)north.y-south.y);
                            radius.addCircle(center.x,center.y,(float)(diameter*0.5*(meters/probe)),Path.Direction.CW);
                        }
                    } else {
                        // Perspective changes the shape. Project just this boundary and smooth
                        // pixel quantization at joins instead of expanding a screen-space circle.
                        List<GeoPoint> rim = InspectorGeometryValidation.circlePoints(point,meters,32);
                        Point first = map.screenPosition(rim.get(0));
                        Point last = map.screenPosition(rim.get(rim.size()-1));
                        if (first != null && last != null) {
                            radius.moveTo((first.x+(float)last.x)/2,(first.y+(float)last.y)/2);
                            Point prev = first;
                            for (int k=1;k<=rim.size();k++) {
                                Point next = k==rim.size() ? first : map.screenPosition(rim.get(k));
                                if (next == null) { radius.rewind(); break; }
                                radius.quadTo(prev.x,prev.y,(prev.x+(float)next.x)/2,(prev.y+(float)next.y)/2);
                                prev = next;
                            }
                            if (!radius.isEmpty()) radius.close();
                        }
                    }
                }
                projectedRadius = observation;
            }
            if (!radius.isEmpty()) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(host.ui.dark ? 0x0ea1d5f2 : 0x0e6699bd);
                c.drawPath(radius,paint);
                stroke(c,radius,host.ui.dark ? 0xad92d7f0 : 0xad235f85,1);
            }
            int tone = InspectorTrackPlot.radiusInk(host.ui);
            // A fixed halo could be mistaken for a second radius at street scale.
            dot(c,center,8,edge);
            dot(c,center,6,tone);
            dot(c,center,2.5f,edge);
        }

        // Paths are projected once per camera/filter change. Moving the needle only paints one edge.
        private void comparison(Canvas c) {
            int background = (line & 0xffffff) | (showSources ? 0x52000000 : 0x99000000);
            stroke(c,whole,showSources ? (edge & 0xffffff) | 0x99000000 : edge,showSources ? 3 : 4);
            stroke(c,whole,background,showSources ? 1.5f : 2);
            if (!gaps.isEmpty()) stroke(c,gaps,background,1.5f);
            if (filter != InspectorTrackProfile.Filter.ALL) {
                if (refreshMatches) {
                    matches.rewind();
                    for (InspectorTrackProfile.Pair p : track.profile.series(filter).pairs) {
                        Point a = projected[p.end-1], b = projected[p.end];
                        if (a.equals(b)) continue;
                        matches.moveTo(a.x,a.y);
                        matches.lineTo(b.x,b.y);
                    }
                    refreshMatches = false;
                }
                int tone = InspectorTrackPlot.tint(host.ui,filter);
                stroke(c,matches,(tone & 0xffffff) | 0x98000000,2.6f);
            }
            if (observation >= 0) {
                if (showAccuracy) drawAccuracy(c);
                else {
                    Point center = projected[observation];
                    int tone = showSources ? drawSources(c) : InspectorTrackSpeedPlot.ink(host.ui,InspectorTrackSpeeds.Mode.REPORTED);
                    dot(c,center,8,edge);
                    dot(c,center,6,tone);
                    dot(c,center,2.5f,edge);
                }
                return;
            }
            if (pair == null) return;
            Point a = projected[pair.end-1], b = projected[pair.end];
            int color = InspectorTrackPlot.tint(host.ui,pair.comparison);
            focus.rewind();
            focus.moveTo(a.x,a.y);
            focus.lineTo(b.x,b.y);
            stroke(c,focus,edge,7);
            stroke(c,focus,color,4);
            if (Math.hypot((double)a.x-b.x,(double)a.y-b.y) > 19*d) {
                dot(c,a,8,edge); dot(c,a,6.5f,color); dot(c,a,4,edge);
            }
            dot(c,b,18,(color & 0xffffff) | 0x34000000);
            dot(c,b,10,edge); dot(c,b,7,color); dot(c,b,3,edge);
        }

        private boolean project() {
            if (processing!=null) processing.invalidate();
            if (vertices!=null) vertices.invalidate();
            sourceDots = null;
            projectedRadius = -1;
            refreshMatches = true;
            dirty = true;
            whole.rewind();
            gaps.rewind();
            for (int i=0;i<projected.length;i++) {
                projected[i] = i > 0 && points.get(i) == points.get(i-1)
                        ? projected[i-1] : map.screenPosition(points.get(i));
                if (projected[i] == null) return false;
                append(whole,i);
                if (track.stops.get(i).gapBefore)
                    appendGap(gaps,projected[i-1],projected[i],getWidth(),getHeight(),d);
            }
            dirty = false;
            through = -1;
            return true;
        }

        private final Path cursorCut = new Path();

        private void endpoints(Canvas c, Point first, Point end, Point cursor) {
            if (Math.hypot((double) first.x - end.x, (double) first.y - end.y) < 20 * d) {
                marker(c, first.x * .5f + end.x * .5f, first.y * .5f + end.y * .5f, cursor, true, true);
            } else {
                marker(c, first.x, first.y, cursor, true, false);
                marker(c, end.x, end.y, cursor, false, true);
            }
        }

        private void recording(Canvas c) {
            if (current == null) return;
            if (dirty) livePixels.clear();
            if (dirty || livePixels.size() != points.size()) {
                whole.rewind();
                gaps.rewind();
                for (int i = 0; i < points.size(); i++) {
                    Point last = i == 0 ? null : livePixels.get(i-1);
                    if (i == livePixels.size()) {
                        Point p = i > 0 && points.get(i) == points.get(i-1) ? last : map.screenPosition(points.get(i));
                        if (p == null) return;
                        livePixels.add(p);
                    }
                    Point p = livePixels.get(i);
                    InspectorTrack.Link link = capture.path.get(i).link;
                    if (last != null && link == InspectorTrack.Link.CONTINUOUS) {
                        if (!p.equals(last)) whole.lineTo(p.x,p.y);
                    } else {
                        whole.moveTo(p.x,p.y);
                        if (last != null && link == InspectorTrack.Link.GAP)
                            appendGap(gaps,last,p,getWidth(),getHeight(),d);
                    }
                }
                dirty = false;
            }
            if (checkOverview) { InspectorTrackMap.this.post(checkProjection); return; }
            Point first = livePixels.get(0), end = livePixels.get(livePixels.size()-1);
            c.save();
            if (deviceShown) {
                Path cut = cursorCut;
                cut.rewind();
                cut.addCircle(end.x,end.y,10*d,Path.Direction.CW);
                c.clipPath(cut,Region.Op.DIFFERENCE);
            }
            stroke(c,gaps,edge,3.4f);
            stroke(c,gaps,line,1.8f);
            stroke(c,whole,edge,5.5f);
            stroke(c,whole,ink,3.3f);
            c.restore();
            if (completed && moving) endpoints(c,first,end,null);
            else {
                marker(c,first.x,first.y,end,true,false);
                if (!deviceShown) { dot(c,end,7,edge); dot(c,end,5,ink); dot(c,end,2,edge); }
            }
        }

        @Override protected void onDraw(Canvas c) {
            if (!active || !fitted || checksLeft > 0 || map == null || !map.isReady()) return;
            Point cursor;
            try {
                if (track == null) { recording(c); return; }
                if (dirty && !project()) return;
                // Wait for a complete projection and never move the camera inside onDraw.
                if (checkOverview) {
                    if (active) InspectorTrackMap.this.post(checkProjection);
                    return;
                }
                if (vertices!=null) { vertices.draw(this,c,projected,gaps); return; }
                if (processing!=null) { processing.draw(c,projected,whole,gaps); return; }
                if (filter != null) { comparison(c); return; }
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
            if (!gaps.isEmpty()) {
                stroke(c,gaps,edge,3.4f);
                stroke(c,gaps,line,1.8f);
            }
            stroke(c,whole,edge,6);
            stroke(c,whole,line,3.1f);
            // Draw the casing of the played prefix and live span before either fill.
            played(c, cursor, edge, 6);
            played(c, cursor, ink, 4);
            Point first = projected[0], end = projected[projected.length-1];
            endpoints(c, first, end, cursor);
            pointer.draw(c, cursor, projected, index, progress, visibility);
        }
    }
}
