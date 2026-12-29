package com.sandrox.puntivia.inspector;

import android.content.SharedPreferences;
import com.sandrox.puntivia.location.*;
import java.util.*;
import org.json.*;

/** Host-owned collection. Pages never own or stop this subscription. */
final class InspectorBackgroundTask {
    static final class Run {
        String id = UUID.randomUUID().toString(), state = "background_preparing", problem;
        long started = System.currentTimeMillis();
        Long ended, lastReceived;
        int accepted, discarded, errors, background;
        String request;
        InspectorBackgroundTimeline.Visibility visibility;

        static Run owner(List<Run> runs, String session, List<Long> requests) {
            if (runs.isEmpty() || requests.isEmpty()) return null;
            List<String> keys = new ArrayList<>(requests.size());
            for (long id : requests) keys.add(session + ":request:" + id);
            for (Run run : runs)
                if (run.request != null && keys.contains(run.request)) return run;
            return null;
        }

        String receive(long receipt, String outcome) {
            lastReceived = lastReceived == null ? receipt : Math.max(lastReceived, receipt);
            String category = InspectorHistoryDatabase.Record.observationCategory(outcome);
            switch (category) {
                case "accepted": accepted++; break;
                case "discarded": discarded++; break;
                default: errors++;
            }
            if (visibility != null && visibility.hidden(receipt)) background++;
            return category;
        }
        int total() {
            return accepted + discarded + errors;
        }
        Run() { visibility = new InspectorBackgroundTimeline.Visibility(started); }
        Run(JSONObject json) throws JSONException {
            id = json.getString("id");
            state = json.getString("state");
            request = json.has("request") ? json.getString("request") : null;
            if (json.has("visibility"))
                visibility = new InspectorBackgroundTimeline.Visibility(json.getJSONObject("visibility"));
            started = json.getLong("started");
            ended = json.has("ended") ? json.getLong("ended") : null;
            lastReceived = json.has("lastReceived") ? json.getLong("lastReceived") : null;
            problem = json.has("problem") ? json.getString("problem") : null;
            accepted = json.getInt("accepted");
            discarded = json.getInt("discarded");
            errors = json.getInt("errors");
            background = json.getInt("background");
        }
        JSONObject json() throws JSONException {
            return new JSONObject()
                .put("id", id)
                .put("state", state)
                .put("request", request)
                .put("visibility", visibility == null ? null : visibility.json())
                .put("started", started)
                .put("ended", ended)
                .put("lastReceived", lastReceived)
                .put("problem", problem)
                .put("accepted", accepted)
                .put("discarded", discarded)
                .put("errors", errors)
                .put("background", background);
        }
    }
    private PuntiviaInspectorActivity host;
    final PuntiviaLocation runtime;
    InspectorBackgroundTimeline timeline;
    private final SharedPreferences storage;
    final List<Run> runs = new ArrayList<>();
    String storageError;
    private Subscription watch, lease;
    final InspectorBackgroundDelivery delivery = new InspectorBackgroundDelivery(this::startService);
    private int generation;
    private long lastSaved;
    private boolean storageReadable = true;
    InspectorBackgroundTask(PuntiviaInspectorActivity host) {
        this.host = host;
        runtime = host.runtime;
        storage = host.standaloneMap() ? host.getSharedPreferences("puntivia-background-tasks", 0) : null;
        if (storage != null)
            try {
                JSONArray values = new JSONArray(storage.getString("runs", "[]"));
                for (int i = 0; i < values.length(); i++)
                    runs.add(new Run(values.getJSONObject(i)));
            } catch (JSONException error) {
                storageError = error.getMessage();
                storageReadable = false;
                runs.clear();
            }
        int previousCount = runs.size();
        runs.removeIf(run -> run.started < System.currentTimeMillis() - 7L * 86400000);
        while (runs.size() > 100)
            runs.remove(runs.size() - 1);
        if (previousCount != runs.size())
            save(true);
        if (!runs.isEmpty()
            && (runs.get(0).state.equals("background_running")
                || runs.get(0).state.equals("background_preparing"))) {
            runs.get(0).state = "background_process_ended";
            runs.get(0).ended = null;
            save(true);
        }
    }
    void detach() {
        host = null;
        delivery.detach();
    }
    void attach(PuntiviaInspectorActivity next) {
        host = next;
        delivery.attach(runtime);
    }
    private final Set<Runnable> observers = new LinkedHashSet<>();
    private boolean reportedActive;
    void observeStatus(Runnable observer) { observers.add(observer); }
    void removeStatusObserver(Runnable observer) { observers.remove(observer); }

    private void changed() {
        if (active() != reportedActive) {
            reportedActive = active();
            for (Runnable observer : new ArrayList<>(observers)) observer.run();
        }
        if (host != null) host.refreshTaskPages();
    }
    void visibility(boolean hidden) {
        delivery.visibility(hidden);
        if (!active()) return;
        runs.get(0).visibility.set(hidden, System.currentTimeMillis());
        save(true);
        changed();
    }
    boolean active() {
        return watch != null || !runs.isEmpty() && runs.get(0).state.equals("background_preparing");
    }
    void start() {
        if (active())
            return;
        if (!host.ready()) {
            host.accessAction();
            return;
        }
        Run current = new Run();
        runs.add(0, current);
        timeline = new InspectorBackgroundTimeline(current.started);
        runs.removeIf(run -> run.started < System.currentTimeMillis() - 7L * 86400000);
        while (runs.size() > 100)
            runs.remove(runs.size() - 1);
        int token = ++generation;
        try {
            Subscription created =
                runtime.watch(host.requestPolicy.firstFixTimeoutMs, new PuntiviaLocation.Listener() {
                    @Override
                    public void onFix(LocationFix fix) {}
                    @Override
                    public void onError(LocationProblem error) {
                        if (token == generation) fail(error);
                    }
                });
            if (token != generation) {
                created.close();
                return;
            }
            watch = created;
            if (created.requestId() == null)
                throw new LocationProblem("invalidRequest", "background", "Missing watch identifier");
            current.request = InspectorHistory.SESSION + ":request:" + created.requestId();
            lease = delivery.join(problem -> {
                if (token != generation) return;
                if (problem != null) {
                    fail(problem);
                    return;
                }
                current.state = "background_running";
                save(true);
                changed();
            });
            delivery.activate(runtime);
        } catch (RuntimeException error) {
            fail(error);
        }
        save(true);
        changed();
    }
    // A watch can fail synchronously before the host observes an access change.
    private void fail(RuntimeException error) {
        if (!(error instanceof LocationProblem)) {
            stop("background_failed", error.getMessage());
            return;
        }
        LocationProblem problem = (LocationProblem) error;
        String reason;
        switch (problem.code) {
            case "consentRequired": reason = "background_consent_ended"; break;
            case "servicesDisabled": reason = "background_services_ended"; break;
            case "permissionDenied": reason = "background_access_ended"; break;
            default: reason = "background_failed";
        }
        stop(reason, InspectorFormat.problem(problem));
    }
    private Subscription startService() {
        android.app.Notification notification = host == null ? null : host.locationServiceNotification();
        if (notification == null)
            throw new LocationProblem("missingNotification", "background", "Host notification unavailable");
        return runtime.operations.startBackground(2268, notification);
    }
    void stop() {
        stop("background_finished", null);
    }
    void stop(String reason, String problem) {
        if (!active())
            return;
        ++generation;
        Run run = runs.get(0);
        run.state = reason;
        run.problem = problem;
        run.ended = System.currentTimeMillis();
        if (lease != null) lease.close();
        lease = null;
        if (watch != null)
            watch.close();
        watch = null;
        save(true);
        changed();
    }
    // Keep the old request association for an observation already queued before stop/restart.
    String observe(ProviderObservation sample) {
        if (!runtime.hasConsent()) return null;
        Run run = Run.owner(runs, InspectorHistory.SESSION, sample.requestIDs);
        if (run == null) return null;
        String category = run.receive(sample.receivedAtMs, sample.outcome);
        if (run == runs.get(0) && timeline != null) timeline.append(sample.receivedAtMs, category);
        save(run != runs.get(0) || !active());
        changed();
        return run.id;
    }
    void save(boolean force) {
        if (!storageReadable || !force && System.currentTimeMillis() - lastSaved < 5000)
            return;
        try {
            JSONArray values = new JSONArray();
            for (Run run : runs)
                values.put(run.json());
            if (storage != null)
                storage.edit().putString("runs", values.toString()).apply();
            storageError = null;
            lastSaved = System.currentTimeMillis();
        } catch (JSONException error) {
            storageError = error.getMessage();
        }
    }
}
