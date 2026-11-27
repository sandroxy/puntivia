package com.sandrox.puntivia.location;

/** A logical location request. Concurrent requests can share one provider attempt. */
public final class LocationRequestSnapshot {
    public enum Origin { CALLER, MAP }
    public enum State { WAITING, ACTIVE, COMPLETED, CANCELLED, FAILED }

    public final long id, startedAtMs, firstFixTimeoutMs, attempt;
    public final boolean single;
    public final Origin origin;
    public final State state;
    public final Long endedAtMs;
    public final int callbackCount, deliveredCount;
    public final ProviderConfiguration configuration;
    public final ProviderObservation lastCallback, lastDelivered;
    public final String errorCode, errorStage;
    public final Integer nativeCode;

    LocationRequestSnapshot(RequestHistory.Entry entry) {
        id = entry.id; startedAtMs = entry.startedAtMs; firstFixTimeoutMs = entry.timeoutMs;
        single = entry.single; origin = entry.origin; state = entry.state; attempt = entry.attempt;
        endedAtMs = entry.endedAtMs; configuration = entry.configuration;
        callbackCount = entry.callbackCount; deliveredCount = entry.deliveredCount;
        lastCallback = entry.lastCallback; lastDelivered = entry.lastDelivered;
        errorCode = entry.errorCode; errorStage = entry.errorStage; nativeCode = entry.nativeCode;
    }
}
