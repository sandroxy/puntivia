package com.sandrox.puntivia.inspector;

import android.graphics.Point;
import android.graphics.Rect;
import java.util.List;

/** The map extends behind the player. Only the overview camera avoids the controls. */
final class InspectorTrackFraming {
    final Rect area, follow, available;
    private final int radius;

    InspectorTrackFraming(Rect area, int controlsBottom, Rect follow, boolean landscape, float density) {
        this.area = new Rect(area);
        this.follow = new Rect(follow);
        int side = Math.min(Math.round(32 * density), area.width() / 6);
        int top = Math.min(controlsBottom - area.top + Math.round(26 * density), area.height() / 3);
        // The native scale sits higher when it shares the left edge with the logo.
        int bottom = Math.min(Math.round((landscape ? 80 : 56) * density), area.height() / 4);
        available = new Rect(area.left + side, area.top + top, area.right - side, area.bottom - bottom);
        radius = Math.max(follow.width(), follow.height()) / 2 + Math.round(28 * density);
    }

    static boolean aligned(Point projection, Point anchor) {
        return projection != null && anchor != null && Math.abs((long)projection.x-anchor.x) <= 1
                && Math.abs((long)projection.y-anchor.y) <= 1;
    }

    /** Test each continuous edge. A cursor can cross the control between two unobstructed samples. */
    Rect adjustment(Point[] points, List<InspectorTrack.Stop> stops) {
        return adjustment(points,i -> stops.get(i).section == stops.get(i - 1).section);
    }

    Rect adjustment(Point[] points, java.util.function.IntPredicate connected) {
        if (points.length == 0) return null;
        int x = follow.centerX(), y = follow.centerY();
        int minX = points[0].x, maxX = minX, minY = points[0].y, maxY = minY;
        boolean blocked = false;
        for (int i = 0; i < points.length; i++) {
            Point point = points[i];
            minX = Math.min(minX, point.x);
            maxX = Math.max(maxX, point.x);
            minY = Math.min(minY, point.y);
            maxY = Math.max(maxY, point.y);
            if (blocked) continue;
            Point from = i > 0 && connected.test(i) ? points[i - 1] : point;
            if (Math.max(from.x, point.x) < x - radius || Math.max(from.y, point.y) < y - radius) continue;
            double dx = (double) point.x - from.x, dy = (double) point.y - from.y;
            double lengthSquared = dx * dx + dy * dy;
            double t = lengthSquared > 0 ? Math.max(0, Math.min(1,
                    (((double) x - from.x) * dx + ((double) y - from.y) * dy) / lengthSquared)) : 0;
            blocked = Math.hypot(from.x + t * dx - x, from.y + t * dy - y) < radius;
        }
        if (!blocked) return null;
        // Keep the scale if either rectangle has enough room. Otherwise minimize zoom loss.
        int width = x - radius - available.left, height = y - radius - available.top;
        if (width <= 0 && height <= 0) return null;
        double horizontal = Math.min(1, width / Math.max(1, (double) maxX - minX));
        double vertical = Math.min(1, height / Math.max(1, (double) maxY - minY));
        Rect result = new Rect(available);
        if (horizontal > vertical || (horizontal == vertical && available.width() - width <= available.height() - height))
            result.right = x - radius;
        else result.bottom = y - radius;
        return result;
    }
}
