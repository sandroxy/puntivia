package com.sandrox.puntivia.location;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class DiagnosticJournalTest {
    @Test public void longWatchesRetainFirstFixAndAuthenticationEvidence() {
        DiagnosticJournal journal = new DiagnosticJournal();
        journal.record(new DiagnosticEvent("authenticationResult", 1, 12, 10, 505, true));
        for (int i = 0; i < 200; i++) {
            journal.record(new DiagnosticEvent("fixAccepted", 2, i + 30, 20 + i, 61, false));
        }
        List<DiagnosticEvent> events = journal.snapshot();
        assertEquals(Integer.valueOf(505), events.get(0).nativeCode);
        assertEquals(30, events.get(1).elapsedMs);
        assertEquals(34, events.size());
        events.clear();
        assertEquals(34, journal.snapshot().size());
    }
}
