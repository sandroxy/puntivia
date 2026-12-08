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
        int total() {
            return accepted + discarded + errors;
        }
        Run() {}
        Run(JSONObject json) throws JSONException {
            id = json.getString("id");
            state = json.getString("state");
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
    private final PuntiviaInspectorActivity host;
    private final SharedPreferences storage;
    final List<Run> runs = new ArrayList<>();
    String storageError;
    final Runnable changed;
    private Subscription watch, service, readiness;
    private int generation;
    private long lastSaved;
    private boolean storageReadable = true;
    InspectorBackgroundTask(PuntiviaInspectorActivity host) {
        this.host = host;
        changed = host::refreshTaskPages;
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
        runs.add(0, new Run());
        runs.removeIf(run -> run.started < System.currentTimeMillis() - 7L * 86400000);
        while (runs.size() > 100)
            runs.remove(runs.size() - 1);
        int token = ++generation;
        try {
            Subscription created =
                host.runtime.watch(host.requestPolicy.firstFixTimeoutMs, new PuntiviaLocation.Listener() {
                    @Override
                    public void onFix(LocationFix fix) {}
                    @Override
                    public void onError(LocationProblem error) {
                        if (token == generation)
                            stop("background_failed", host.fmt.problem(error));
                    }
                });
            if (token != generation) {
                created.close();
                return;
            }
            watch = created;
            readiness = host.runtime.observeDiagnostics(() -> activate(token));
            activate(token);
        } catch (RuntimeException error) {
            stop("background_failed", error.getMessage());
        }
        save(true);
        changed.run();
    }
    private void activate(int token) {
        if (token != generation || watch == null || service != null
            || (host.runtime.lastConfiguration() == null || host.runtime.lastConfiguration().single))
            return;
        try {
            android.app.Notification notification = host.locationServiceNotification();
            if (notification == null)
                throw new IllegalStateException(host.getString(R.string.pv_services_unavailable));
            service = host.runtime.operations.startBackground(2268, notification);
            if (readiness != null)
                readiness.close();
            readiness = null;
            runs.get(0).state = "background_running";
            save(true);
            changed.run();
        } catch (RuntimeException error) {
            stop("background_failed", error.getMessage());
        }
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
        if (readiness != null)
            readiness.close();
        readiness = null;
        if (service != null)
            service.close();
        service = null;
        if (watch != null)
            watch.close();
        watch = null;
        save(true);
        changed.run();
    }
    String observe(ProviderObservation sample, ProviderConfiguration configuration) {
        if (configuration == null || configuration.single || runs.isEmpty())
            return null;
        Run run = runs.get(0);
        if (sample.receivedAtMs < run.started
            || !active() && (run.ended == null || sample.receivedAtMs > run.ended))
            return null;
        run.lastReceived = sample.receivedAtMs;
        if (sample.outcome.equals("fixAccepted"))
            run.accepted++;
        else if (Arrays
                     .asList(
                         "coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder")
                     .contains(sample.outcome))
            run.discarded++;
        else
            run.errors++;
        if (!host.isInspectorForeground())
            run.background++;
        save(false);
        changed.run();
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
