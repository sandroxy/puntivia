package com.sandrox.puntivia.location;

/** Timings are measured within a provider attempt. No coordinates or access keys are retained. */
public final class DiagnosticEvent {
    public final String stage;
    public final long attempt, elapsedMs, recordedAtMs;
    public final Integer nativeCode;
    public final boolean failure;

    public final Integer diagnosticType;
    public final String diagnosticMessage;

    DiagnosticEvent(String stage, long attempt, long elapsedMs, long recordedAtMs, Integer code, boolean failure) {
        this(stage, attempt, elapsedMs, recordedAtMs, code, failure, null, null);
    }
    DiagnosticEvent(String stage, long attempt, long elapsedMs, long recordedAtMs, Integer code, boolean failure,
                    Integer type, String message) {
        diagnosticType = type;
        diagnosticMessage = message;
        this.stage = stage;
        this.attempt = attempt;
        this.elapsedMs = elapsedMs;
        this.recordedAtMs = recordedAtMs;
        this.nativeCode = code;
        this.failure = failure;
    }
}
