package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.LocationProblem;
import com.sandrox.puntivia.location.ProviderConfiguration;
import com.sandrox.puntivia.location.PuntiviaLocation;
import com.sandrox.puntivia.location.Subscription;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** One foreground service for this host. Each consumer still owns its own location watch. */
final class InspectorBackgroundDelivery {
    private final Supplier<Subscription> start;
    private final Set<Lease> leases = new LinkedHashSet<>();
    private Subscription service, diagnostics;
    private long attempt;
    private boolean hidden, detached;

    InspectorBackgroundDelivery(Supplier<Subscription> start) { this.start = start; }

    final class Lease implements Subscription {
        final Consumer<LocationProblem> result;
        boolean granted;
        Lease(Consumer<LocationProblem> result) { this.result = result; }

        @Override public void close() {
            if (!leases.remove(this) || !leases.isEmpty()) return;
            if (diagnostics != null) diagnostics.close();
            diagnostics = null;
            release();
        }
    }

    Lease join(Consumer<LocationProblem> result) {
        Lease lease = new Lease(result);
        leases.add(lease);
        return lease;
    }

    // Register the caller's lease before a synchronous error can end its watch.
    void activate(PuntiviaLocation runtime) {
        if (leases.isEmpty()) return;
        if (diagnostics == null) diagnostics = runtime.observeDiagnostics(() -> check(runtime));
        check(runtime);
    }

    private void check(PuntiviaLocation runtime) {
        ProviderConfiguration config = runtime.lastConfiguration();
        if (runtime.hasConsent() && config != null && !config.single) ready(config.attempt);
    }

    // A configuration change temporarily removes the notification factory, not the watch.
    void detach() { detached = true; }
    void attach(PuntiviaLocation runtime) {
        detached = false;
        if (!leases.isEmpty()) check(runtime);
    }

    void visibility(boolean hidden) {
        this.hidden = hidden;
        if (hidden && service == null && !leases.isEmpty()) unavailable();
    }

    private void unavailable() {
        fail(new LocationProblem("foregroundRequired","background","Return to the app to enable background location"));
    }

    void ready(long current) {
        if (leases.isEmpty() || detached) return;
        // A provider restart closes resources bound to the old client, including its service.
        if (service != null && current == attempt) {
            boolean waiting = false;
            for (Lease lease : leases) if (!lease.granted) { waiting = true; break; }
            if (!waiting) return;
        } else if (service != null) release();
        if (service == null) {
            if (hidden) { unavailable(); return; }
            try {
                service = start.get();
                attempt = current;
            } catch (LocationProblem problem) {
                fail(problem);
                return;
            } catch (RuntimeException error) {
                LocationProblem problem = new LocationProblem(error.getClass().getSimpleName(),"background",error.getMessage());
                problem.initCause(error);
                fail(problem);
                return;
            }
        }
        for (Lease lease : new ArrayList<>(leases)) {
            if (!lease.granted && leases.contains(lease)) {
                lease.granted = true;
                lease.result.accept(null);
            }
        }
    }

    private void fail(LocationProblem problem) {
        for (Lease lease : new ArrayList<>(leases)) {
            if (!leases.contains(lease)) continue;
            lease.close();
            lease.result.accept(problem);
        }
    }

    private void release() {
        Subscription previous = service;
        service = null;
        if (previous != null) previous.close();
    }
}
