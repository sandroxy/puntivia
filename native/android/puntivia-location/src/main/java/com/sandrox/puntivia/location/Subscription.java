package com.sandrox.puntivia.location;

/** Release on the main thread. Closing twice has no effect. */
public interface Subscription extends AutoCloseable {
    @Override void close();
    /** Null for handles that do not acquire a position. */
    default Long requestId() { return null; }
    default ProviderConfiguration configuration() { return null; }
}
