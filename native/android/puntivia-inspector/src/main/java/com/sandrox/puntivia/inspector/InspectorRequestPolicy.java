package com.sandrox.puntivia.inspector;

/** Presentation-owned timing. Each new request captures its values without changing other subscribers. */
final class InspectorRequestPolicy {
    long firstFixTimeoutMs = 90_000;
    Long staleAfterMs = 30_000L;

    boolean acceptsAge(long seconds) {
        return staleAfterMs == null || seconds * 1_000 < staleAfterMs;
    }
}
