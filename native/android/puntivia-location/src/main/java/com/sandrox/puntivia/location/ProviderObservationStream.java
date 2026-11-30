package com.sandrox.puntivia.location;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** Captures immutable payloads before dispatch. All operations belong to the runtime's main thread. */
final class ProviderObservationStream {
    private final Map<Object, BiConsumer<ProviderObservation, ProviderConfiguration>> observers = new LinkedHashMap<>();
    private final Consumer<Runnable> enqueue;
    private long revision;
    ProviderObservationStream(Consumer<Runnable> enqueue) { this.enqueue = enqueue; }
    Subscription observe(BiConsumer<ProviderObservation, ProviderConfiguration> observer) {
        Object key = new Object(); observers.put(key, Objects.requireNonNull(observer));
        return () -> observers.remove(key);
    }
    void publish(ProviderObservation observation, ProviderConfiguration configuration) {
        long token = revision;
        for (Object key : new ArrayList<>(observers.keySet())) enqueue.accept(() -> {
            if (revision != token) return;
            BiConsumer<ProviderObservation, ProviderConfiguration> active = observers.get(key);
            if (active != null) active.accept(observation, configuration);
        });
    }
    /** Keep registrations; queued values from a withdrawn privacy grant can no longer be delivered. */
    void invalidate() { revision++; }
}
