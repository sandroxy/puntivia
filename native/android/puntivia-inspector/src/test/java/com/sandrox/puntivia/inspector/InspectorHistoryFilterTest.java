package com.sandrox.puntivia.inspector;

import java.util.Calendar;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorHistoryFilterTest {
    @Test public void relativeChoicesSurviveReopeningAndAdvanceOnlyOnRefresh() {
        long now = 1_765_789_000_000L;
        InspectorHistoryFilter snapshot = new InspectorHistoryFilter(null, null, null, null, null,
                now - 3_600_000L, null, 19L, true, InspectorHistoryFilter.Range.HOUR);
        InspectorHistoryFilter refreshed = snapshot.refreshed(now + 62_000L);
        assertEquals(InspectorHistoryFilter.Range.HOUR, refreshed.range);
        assertEquals(Long.valueOf(now - 3_600_000L + 62_000L), refreshed.from);
        assertTrue(refreshed.requests);
        assertNull(refreshed.ceiling);
        assertEquals(Long.valueOf(19L), snapshot.ceiling);
        assertEquals(Long.valueOf(now - 3_600_000L), snapshot.from);
        InspectorHistoryFilter fixed = new InspectorHistoryFilter("accepted", null, null, null, null,
                100L, 500L, 9L, false).refreshed(now);
        assertEquals(Long.valueOf(100L), fixed.from);
        assertEquals(Long.valueOf(500L), fixed.until);
    }

    @Test public void todayFollowsLocalMidnightWhileLastDayRemainsTwentyFourHours() {
        Calendar date = Calendar.getInstance();
        date.clear();
        date.set(2026, Calendar.DECEMBER, 16, 0, 0, 0);
        long midnight = date.getTimeInMillis();
        assertEquals(Long.valueOf(midnight), InspectorHistoryFilter.Range.TODAY.start(midnight + 1234L));
        assertTrue(InspectorHistoryFilter.Range.TODAY.start(midnight - 1) < midnight);
        assertEquals(Long.valueOf(midnight - 86_400_000L), InspectorHistoryFilter.Range.DAY.start(midnight));
        assertNull(InspectorHistoryFilter.Range.ALL.start(midnight));
    }
}
