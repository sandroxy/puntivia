package com.sandrox.puntivia.location;

import android.os.Handler;
import android.os.SystemClock;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

/** Main-thread history. It retains all open requests and at most eight briefly inspectable terminal requests. */
final class RequestHistory {
    static final class Entry {
        final long id, timeoutMs, startedAtMs;
        final boolean single;
        final LocationRequestSnapshot.Origin origin;
        long attempt, expiresAt;
        Long endedAtMs;
        LocationRequestSnapshot.State state = LocationRequestSnapshot.State.WAITING;
        int callbackCount, deliveredCount;
        ProviderConfiguration configuration;
        ProviderObservation lastCallback, lastDelivered;
        String errorCode, errorStage;
        Integer nativeCode;
        Entry(long id, boolean single, long timeoutMs, LocationRequestSnapshot.Origin origin) {
            this.id = id; this.single = single; this.timeoutMs = timeoutMs; this.origin = origin;
            startedAtMs = System.currentTimeMillis();
        }
    }
    private final Handler main;
    private final LinkedHashMap<Long, Entry> live = new LinkedHashMap<>();
    private final ArrayDeque<Entry> finished = new ArrayDeque<>();
    private final Runnable expire = this::prune;
    private long scheduledExpiry = -1;
    private final LinkedHashMap<Object, java.util.function.Consumer<LocationRequestSnapshot>> observers = new LinkedHashMap<>();
    private long revision;
    Subscription observe(java.util.function.Consumer<LocationRequestSnapshot> observer) {
        Object token = new Object(); observers.put(token, java.util.Objects.requireNonNull(observer));
        return () -> observers.remove(token);
    }
    private void publish(Entry entry) {
        LocationRequestSnapshot snapshot = new LocationRequestSnapshot(entry); long expected = revision;
        for (Object token : new ArrayList<>(observers.keySet())) main.post(() -> {
            java.util.function.Consumer<LocationRequestSnapshot> observer = observers.get(token);
            if (revision == expected && observer != null) observer.accept(snapshot);
        });
    }
    RequestHistory(Handler main) { this.main = main; }
    void open(long id, boolean single, long timeoutMs, LocationRequestSnapshot.Origin origin) {
        Entry entry = new Entry(id, single, timeoutMs, origin); live.put(id, entry); publish(entry);
    }
    void bind(long id, long attempt, ProviderConfiguration configuration) {
        Entry entry = live.get(id);
        if (entry != null) { entry.attempt = attempt; entry.configuration = configuration; publish(entry); }
    }
    List<Long> activeIDs(long attempt) {
        List<Long> ids=new ArrayList<>(); for(Entry entry:live.values())if(entry.attempt==attempt)ids.add(entry.id); return ids;
    }
    void observed(ProviderObservation sample) {
        for (Entry entry : live.values()) {
            if (entry.attempt == sample.attempt) { entry.lastCallback = sample; entry.callbackCount++; publish(entry); }
        }
    }
    void delivered(long id, ProviderObservation sample) {
        Entry entry = live.get(id);
        if (entry == null) return;
        entry.lastDelivered = sample;
        entry.deliveredCount++;
        entry.state = LocationRequestSnapshot.State.ACTIVE;
        if (entry.single) finish(id, LocationRequestSnapshot.State.COMPLETED, null);
        else publish(entry);
    }
    boolean finish(long id, LocationRequestSnapshot.State state, LocationProblem problem) {
        Entry entry = live.remove(id);
        if (entry == null) return false;
        entry.state = state; entry.endedAtMs = System.currentTimeMillis();
        if (problem != null) { entry.errorCode = problem.code; entry.errorStage = problem.stage; entry.nativeCode = problem.nativeCode; }
        entry.expiresAt = SystemClock.elapsedRealtime() + 300000L;
        publish(entry); finished.addLast(entry);
        if (finished.size() > 8) finished.removeFirst();
        prune();
        return true;
    }
    List<LocationRequestSnapshot> snapshots() {
        prune();
        ArrayList<LocationRequestSnapshot> result = new ArrayList<>(live.size() + finished.size());
        for (Entry entry : live.values()) result.add(new LocationRequestSnapshot(entry));
        for (Entry entry : finished) result.add(new LocationRequestSnapshot(entry));
        result.sort((a, b) -> Long.compare(b.id, a.id));
        return Collections.unmodifiableList(result);
    }
    private void prune() {
        long now = SystemClock.elapsedRealtime();
        while (!finished.isEmpty() && finished.peekFirst().expiresAt <= now) finished.removeFirst();
        long next = finished.isEmpty() ? -1 : finished.peekFirst().expiresAt;
        if (next == scheduledExpiry) return;
        scheduledExpiry = next;
        main.removeCallbacks(expire);
        if (next >= 0) main.postDelayed(expire, Math.max(1L, next - now));
    }
    void clear() { revision++; main.removeCallbacks(expire); scheduledExpiry = -1; live.clear(); finished.clear(); }
}
