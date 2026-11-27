package com.sandrox.puntivia.location;

/** Release on the main thread. Closing twice has no effect. */
public interface Subscription extends AutoCloseable {
    @Override void close();
    default ProviderConfiguration configuration() { return null; }
}
