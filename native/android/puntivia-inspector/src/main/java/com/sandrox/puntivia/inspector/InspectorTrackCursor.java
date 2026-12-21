package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Point;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import java.util.List;

/** The tip follows the recorded path. The center stays on the projected coordinate. */
final class InspectorTrackCursor {
    /** Reused on the drawing thread. A seek and normal playback at the same time must agree. */
    static final class Pose {
        private final List<InspectorTrack.Stop> stops;
        private final float density;
        float angle, reach;

        Pose(InspectorTrack track, float density) {
            stops = track.stops;
            this.density = density;
        }

        private boolean connected(int i) {
            return i >= 0 && i + 1 < stops.size() && stops.get(i).section == stops.get(i + 1).section;
        }

        private static float ease(float fraction) {
            float k = Math.min(1, Math.max(0, fraction));
            return k * k * (3 - 2 * k);
        }

        private float length(Point[] points, int i) {
            Point a = points[i], b = points[i + 1];
            return (float) Math.hypot((double) b.x - a.x, (double) b.y - a.y) / density;
        }

        private static float direction(Point[] points, int i) {
            Point a = points[i], b = points[i + 1];
            return (float) Math.atan2((double) b.x - a.x, (double) a.y - b.y);
        }

        private float turn(Point[] points, int i) {
            float delta = direction(points, i) - angle;
            return (float) Math.atan2(Math.sin(delta), Math.cos(delta));
        }

        void resolve(Point[] points, int index, long progressMs) {
            angle = reach = 0;
            // At a section end use its incoming edge. Never point across a gap.
            int i = connected(index) ? index : index - 1;
            if (!connected(i)) return;
            float distance = length(points, i);
            // Only the silhouette responds to screen distance. Keep every recorded point.
            reach = ease((distance - 2) / 6);
            if (reach == 0) return;
            float span = stops.get(i + 1).progressMs - stops.get(i).progressMs;
            float elapsed = progressMs - stops.get(i).progressMs;
            // Limit turns to 160 ms, a third of the edge and 16 dp of travel.
            float window = Math.min(160, Math.min(span * 0.32f, span * 16 / distance));
            angle = direction(points, i);
            if (elapsed < window && connected(i - 1)) {
                if (length(points, i - 1) <= 2 || Math.abs(turn(points, i - 1)) > 2.65f)
                    reach *= ease(elapsed / window);
            }
            if (span - elapsed < window && connected(i + 1)) {
                float phase = ease(1 - (span - elapsed) / window);
                float delta = turn(points, i + 1);
                // A stop or near reversal has no unambiguous side to turn through.
                if (length(points, i + 1) <= 2 || Math.abs(delta) > 2.65f) reach *= 1 - phase;
                else angle += delta * phase;
            }
        }
    }

    // Fade within measured time only. A paused frame or manual step always shows the full marker.
    static float visibility(InspectorTrack track, int index, long progress, int rate) {
        if (rate == 0 || !track.hasGaps) return 1;
        int section = track.stops.get(index).section;
        int left = section == 0 ? -1 : track.cuts[section-1];
        int right = section == track.cuts.length ? -1 : track.cuts[section];
        long start = left < 0 ? 0 : track.stops.get(left).progressMs;
        long end = right < 0 ? track.playback.durationMs : track.stops.get(right).progressMs;
        float window = Math.min(165 * rate, (end-start) * 0.3f);
        if (progress-start < window && left >= 0 && track.displacesAcrossGap(left))
            return Pose.ease((progress-start) / window);
        if (end-progress < window && right >= 0 && track.displacesAcrossGap(right))
            return Pose.ease((end-progress) / window);
        return 1;
    }

    private final Pose pose;
    private final float density;
    private final int ink, edge;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path outline = new Path();
    private final Shader halo, surface;
    private float lastReach = -1;

    InspectorTrackCursor(InspectorTrack track, float density, int ink, int edge, boolean dark) {
        pose = new Pose(track, density);
        this.density = density;
        this.ink = ink;
        this.edge = edge;
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(3.6f);
        int glow = dark ? 0x45edff : 0x00667d;
        halo = new RadialGradient(0, 0, 23, new int[]{0x3d000000 | glow, 0x2e000000 | glow, glow},
                new float[]{0, 0.47f, 1}, Shader.TileMode.CLAMP);
        int[] palette = dark ? new int[]{0xffc7ffff, 0xff73e8ed, 0xff36afbe}
                             : new int[]{0xff1098a4, 0xff006b79, 0xff004256};
        surface = new LinearGradient(-4, -18, 4, 11, palette, new float[]{0, 0.54f, 1}, Shader.TileMode.CLAMP);
    }

    // Extend the upper half of the circle, keeping its other half anchored at the sample.
    private void updateOutline(float reach) {
        if (lastReach == reach) return;
        lastReach = reach;
        float tip = -11 - 10 * reach;
        float shoulder = 6.075f - 3.875f * reach;
        float side = -6.075f + 0.875f * reach;
        outline.rewind();
        outline.moveTo(0, tip);
        outline.cubicTo(shoulder, tip, 11, side, 11, 0);
        outline.cubicTo(11, 6.075f, 6.075f, 11, 0, 11);
        outline.cubicTo(-6.075f, 11, -11, 6.075f, -11, 0);
        outline.cubicTo(-11, side, -shoulder, tip, 0, tip);
        outline.close();
    }

    void draw(Canvas canvas, Point center, Point[] points, int index, long progressMs, float visibility) {
        if (visibility <= 0) return;
        pose.resolve(points, index, progressMs);
        updateOutline(pose.reach * Pose.ease((visibility - .34f) / .66f));
        canvas.save();
        canvas.translate(center.x, center.y);
        canvas.scale(density, density);
        if (visibility < 1) canvas.saveLayerAlpha(-24,-24,24,24,Math.round(255 * visibility));
        paint.setShader(halo);
        canvas.drawCircle(0, 0, 23, paint);
        paint.setShader(null);
        canvas.save();
        canvas.rotate((float) Math.toDegrees(pose.angle));
        paint.setColor(edge);
        paint.setStyle(Paint.Style.STROKE);
        canvas.drawPath(outline, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(surface);
        canvas.drawPath(outline, paint);
        canvas.restore();
        paint.setShader(null);
        paint.setColor(edge);
        canvas.drawCircle(0, 0, 8.2f, paint);
        paint.setColor(ink);
        canvas.drawCircle(0, 0, 5, paint);
        if (visibility < 1) canvas.restore();
        canvas.restore();
    }
}
