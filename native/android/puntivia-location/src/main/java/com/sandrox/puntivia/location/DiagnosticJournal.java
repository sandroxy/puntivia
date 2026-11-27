package com.sandrox.puntivia.location;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

final class DiagnosticJournal {
    private final ArrayDeque<DiagnosticEvent> recent = new ArrayDeque<>();
    private DiagnosticEvent firstFailure, lastFailure, last505, firstFix;

    void record(DiagnosticEvent event) {
        if (event.failure) {
            if (firstFailure == null)
                firstFailure = event;
            lastFailure = event;
            if (Integer.valueOf(505).equals(event.nativeCode))
                last505 = event;
        }
        if ("fixAccepted".equals(event.stage) && (firstFix == null || event.attempt != firstFix.attempt))
            firstFix = event;
        if (recent.size() == 32)
            recent.removeFirst();
        recent.addLast(event);
    }

    void clear() {
        recent.clear();
        firstFailure = lastFailure = last505 = firstFix = null;
    }
    List<DiagnosticEvent> snapshot() {
        List<DiagnosticEvent> result = new ArrayList<>(recent);
        for (DiagnosticEvent event : new DiagnosticEvent[] {firstFailure, lastFailure, last505, firstFix}) {
            if (event != null && !result.contains(event))
                result.add(event);
        }
        result.sort(java.util.Comparator.comparingLong(e -> e.recordedAtMs));
        return result;
    }
}
