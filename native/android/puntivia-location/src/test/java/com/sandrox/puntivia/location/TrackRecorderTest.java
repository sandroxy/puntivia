package com.sandrox.puntivia.location;

import com.sandrox.puntivia.location.TrackAnalysis.*;
import static java.util.Arrays.asList;
import org.junit.Test;
import static org.junit.Assert.*;

public final class TrackRecorderTest {
    private static Sample fix(long time, double lon) {
        return new Sample(new GeoPoint(0, lon, CoordinateSystem.WGS84), time, 1.0, false);
    }
    private static final Policy raw = new Policy(null, null, null);

    @Test public void streamingCorrectsOnlyAnIsolatedJumpAndSnapshotsStayFrozen() {
        Policy policy = new Policy(3000L, 5.0, 10.0);
        TrackRecorder stream = new TrackRecorder(policy, 5);
        stream.append(fix(100, 0));
        assertEquals(Decision.SPEED_BREAK, stream.append(fix(1100, 1)).decision);
        TrackAnalysis before = stream.snapshot();
        TrackRecorder.Update update = stream.append(fix(2100, .0001));
        assertEquals(Integer.valueOf(1), update.isolatedSpikeIndex);
        assertEquals(5.56, update.edgeSpeedMetersPerSecond, .01);
        assertEquals(Decision.REPEATED_TIME, stream.append(fix(2100, 1)).decision);
        assertEquals(Decision.OUT_OF_ORDER, stream.append(fix(2000, 1)).decision);
        TrackAnalysis after = stream.finish();
        assertEquals(asList(asList(0), asList(1)), before.segments);
        assertEquals(asList(asList(0,2)), after.segments);
        assertEquals(Decision.ISOLATED_SPIKE, after.decisions.get(1));
        assertEquals(after.decisions, new TrackAnalysis(after.samples, policy).decisions);
        assertEquals(update.edgeSpeedMetersPerSecond, stream.averageSpeedMetersPerSecond());
    }

    @Test public void noBridgeAcrossPauseAndNoSilentEviction() {
        TrackRecorder stream = new TrackRecorder(raw, 3);
        stream.append(fix(400, 1));
        stream.pause();
        assertThrows(LocationProblem.class, () -> stream.append(fix(401, 2)));
        stream.resume();
        assertThrows(LocationProblem.class, () -> stream.append(new Sample(new GeoPoint(0,0,CoordinateSystem.GCJ02),1L,null,false)));
        stream.append(fix(1, 11));
        stream.append(fix(1001, 11));
        assertEquals("capacityReached", assertThrows(LocationProblem.class, () -> stream.append(fix(2001, 12))).code);
        assertEquals(Double.valueOf(0), stream.averageSpeedMetersPerSecond());
        assertEquals(Long.valueOf(1000), stream.durationMs());
        assertTrue(stream.finish().samples.get(1).startsSegment);
        assertThrows(LocationProblem.class, stream::resume);
        assertThrows(LocationProblem.class, () -> stream.append(fix(100, 1)));
    }

    @Test public void playbackUsesMeasuredTimeAndNeverInterpolatesAcrossPause() {
        TrackRecorder stream = new TrackRecorder(raw, 4);
        stream.append(fix(1000,179)); stream.append(fix(2000,-179));
        stream.pause(); stream.resume();
        stream.append(fix(9000,10)); stream.append(fix(9500,11));
        TrackPlayback player = new TrackPlayback(stream.finish());
        assertEquals(1500, player.durationMs);
        TrackPlayback.Frame mid = player.advance(0, 250, 2);
        assertTrue(mid.interpolated);
        assertEquals(180, Math.abs(mid.coordinate.longitude), .0001);
        assertEquals(9000, player.frameAt(1000).sampledAtMs);
        assertEquals(1, player.frameAt(1000).segmentIndex);
        assertEquals(9500, player.advance(500,Long.MAX_VALUE,2).sampledAtMs);
        assertThrows(LocationProblem.class, () -> player.frameAt(-1));
        assertThrows(LocationProblem.class, () -> player.advance(0, 10, Double.NaN));
        assertThrows(LocationProblem.class, () -> new TrackPlayback(new TrackAnalysis(asList(fix(1,1)))));
    }

    @Test public void longInputKeepsStreamingAndBulkDecisionsIdentical() {
        TrackRecorder stream = new TrackRecorder(raw, 10001);
        for (int i = 0; i <= 10000; i++) stream.append(fix(i, i * .00001));
        TrackAnalysis result = stream.finish();
        assertEquals(10001, stream.sampleCount());
        assertEquals(11119.508, result.distanceMeters, .001);
        assertEquals(5000, new TrackPlayback(result).frameAt(5000).fromIndex);
    }
}
