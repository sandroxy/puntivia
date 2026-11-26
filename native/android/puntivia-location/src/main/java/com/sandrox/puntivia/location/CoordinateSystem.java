package com.sandrox.puntivia.location;

public enum CoordinateSystem {
    GCJ02("gcj02"), BD09LL("bd09ll");

    public final String identifier;

    CoordinateSystem(String identifier) {
        this.identifier = identifier;
    }
}
