package com.sandrox.puntivia.location;

/** The raw code belongs to the component and operation identified by stage. */
public final class LocationProblem extends RuntimeException {
    public final String code;
    public final String stage;
    public final Integer nativeCode;

    public LocationProblem(String code, String stage, Integer nativeCode, String message) {
        super(message);
        this.code = code;
        this.stage = stage;
        this.nativeCode = nativeCode;
    }

    public LocationProblem(String code, String stage, String message) {
        this(code, stage, null, message);
    }
}
