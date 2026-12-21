package com.sandrox.puntivia.inspector;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Point;
import android.graphics.Rect;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, manifest = Config.NONE)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class InspectorTrackCursorTest {
    private final Point[] path = {new Point(0, 0), new Point(100, 0), new Point(100, -100),
            new Point(100, -100), new Point(200, -100), new Point(100, -100),
            new Point(300, 20), new Point(300, 120)};

    private InspectorTrack track() {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(path.length);
        for (int i = 0; i < path.length; i++) {
            Map<String, String> fields = new HashMap<>();
            fields.put("session", "a");
            fields.put("attempt", i < 6 ? "1" : "2");
            fields.put("sequence", String.valueOf(i + 1));
            fields.put("coordinateSystem", "wgs84");
            fields.put("latitude", String.valueOf(-path[i].y / 100000.0));
            fields.put("longitude", String.valueOf(path[i].x / 100000.0));
            fields.put("sampledAtMs", String.valueOf(i * 1000));
            reader.accept(new InspectorHistoryDatabase.Record("f" + i, i * 1000L, "fixAccepted",
                    fields, Collections.emptyMap(), Collections.emptyMap()));
        }
        return reader.finish();
    }

    private InspectorTrackFraming framing() {
        return new InspectorTrackFraming(new Rect(0, 0, 390, 500), 60, new Rect(330, 392, 378, 440), false, 1);
    }

    @Test public void overviewProtectsTheCursorAlongAnEdgeButNotAcrossAGap() {
        InspectorTrackFraming frame = framing();
        InspectorTrack data = track();
        // Both samples clear the button. Only a cursor between them would hit it.
        Point[] crossing = {new Point(270, 430), new Point(355, 344)};
        assertEquals(new Rect(32, 86, 302, 444), frame.adjustment(crossing, data.stops.subList(0, 2)));
        assertNull(frame.adjustment(crossing, data.stops.subList(5, 7)));
        // An empty corner of the bounding box needs no additional inset.
        Point[] clear = {new Point(32, 444), new Point(358, 86)};
        assertNull(frame.adjustment(clear, data.stops.subList(0, 2)));
    }

    @Test public void overviewKeepsTheLongAxisWhenTheCursorWouldOverlapFollow() {
        InspectorTrackFraming frame = framing();
        InspectorTrack data = track();
        assertEquals(new Rect(32, 86, 358, 444), frame.available);
        Point[] wide = {new Point(32, 416), new Point(354, 416)};
        Point[] tall = {new Point(354, 86), new Point(354, 416)};
        assertEquals(new Rect(32, 86, 358, 364), frame.adjustment(wide, data.stops.subList(0, 2)));
        assertEquals(new Rect(32, 86, 302, 444), frame.adjustment(tall, data.stops.subList(0, 2)));
        assertEquals(new Rect(32, 86, 358, 444), frame.available);
    }

    @Test public void turnsUseRecordedOrderAndStayWithinOneSection() {
        InspectorTrackCursor.Pose pose = new InspectorTrackCursor.Pose(track(), 1);
        pose.resolve(path, 0, 920);
        assertEquals(Math.PI / 4, pose.angle, 0.001);
        pose.resolve(path, 1, 1920);
        assertEquals(0.5, pose.reach, 0.001);
        pose.resolve(path, 2, 2500);
        assertEquals(0, pose.reach, 0);
        pose.resolve(path, 3, 3080);
        assertEquals(0.5, pose.reach, 0.001);
        pose.resolve(path, 4, 4000);
        assertEquals(0, pose.reach, 0);
        // The last sample and the next section's first sample share a playback time.
        pose.resolve(path, 5, 5000);
        assertEquals(-Math.PI / 2, pose.angle, 0.001);
        pose.resolve(path, 6, 5000);
        assertEquals(Math.PI, Math.abs(pose.angle), 0.001);
        pose.resolve(path, 0, 920);
        assertEquals(Math.PI / 4, pose.angle, 0.001);
        pose.resolve(new Point[]{new Point(0, 0), new Point(1, 0)}, 0, 500);
        assertEquals(0, pose.reach, 0);
    }

    @Test public void centerStaysRoundAtSamplesBetweenFixesAndDuringReversal() {
        InspectorTrack track = track();
        Bitmap frame = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(frame);
        Point center = new Point(100, 100);
        for (boolean dark : new boolean[]{false, true}) {
            int ink = dark ? Color.WHITE : Color.BLACK;
            int edge = dark ? Color.BLACK : Color.WHITE;
            InspectorTrackCursor cursor = new InspectorTrackCursor(track, 4, ink, edge, dark);
            for (int ms : new int[]{0, 500, 920, 1000, 2500, 4000, 4500, 5000, 6000}) {
                frame.eraseColor(Color.TRANSPARENT);
                cursor.draw(canvas, center, path, track.lastStop(ms), ms);
                // Sample both sides of the diagonal boundary to catch a diamond or square.
                assertEquals(ink, frame.getPixel(100, 100));
                assertEquals(ink, frame.getPixel(112, 112));
                assertEquals(edge, frame.getPixel(115, 115));
            }
        }
        frame.recycle();
    }
}
