package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** One worker owns this connection. Payload quotas exclude SQLite's bounded page and transaction overhead. */
final class InspectorHistoryDatabase implements AutoCloseable {
    static final class Record {
        final String id, outcome;
        final long receivedAtMs;
        final Map<String, String> fields, arguments, actual;
        Record(String id, long receivedAtMs, String outcome, Map<String,String> fields,
                Map<String,String> arguments, Map<String,String> actual) {
            this.id = id; this.receivedAtMs = receivedAtMs; this.outcome = outcome;
            this.fields = new LinkedHashMap<>(fields); this.arguments = new LinkedHashMap<>(arguments);
            this.actual = new LinkedHashMap<>(actual);
        }
        boolean sameContents(Record other) {
            return other!=null && receivedAtMs==other.receivedAtMs && id.equals(other.id)
                    && outcome.equals(other.outcome) && fields.equals(other.fields)
                    && arguments.equals(other.arguments) && actual.equals(other.actual);
        }
        boolean isRequest() { return "request".equals(fields.get("recordKind")); }
        String category() {
            if (isRequest()) return outcome;
            return observationCategory(outcome);
        }
        static String observationCategory(String outcome) {
            if (outcome.equals("fixAccepted")) return "accepted";
            return java.util.Arrays.asList("coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder").contains(outcome)
                    ? "discarded" : "error";
        }
        String json() throws JSONException {
            return new JSONObject().put("id", id).put("receivedAtMs", receivedAtMs).put("outcome", outcome)
                    .put("fields", new JSONObject(fields)).put("arguments", new JSONObject(arguments))
                    .put("actual", new JSONObject(actual)).toString();
        }
        static Record parse(String json) throws JSONException {
            JSONObject value = new JSONObject(json);
            return new Record(value.getString("id"), value.getLong("receivedAtMs"), value.getString("outcome"),
                    map(value.getJSONObject("fields")), map(value.getJSONObject("arguments")), map(value.getJSONObject("actual")));
        }
        private static Map<String,String> map(JSONObject object) throws JSONException {
            Map<String,String> values = new LinkedHashMap<>();
            java.util.Iterator<String> keys = object.keys();
            while (keys.hasNext()) { String key = keys.next(); values.put(key, object.getString(key)); }
            return values;
        }
    }
    static final class Page {
        final List<Record> records;
        final Map<String,Integer> counts;
        final long bytes;
        InspectorRequestReading reading;
        ObservationDistribution distribution;
        boolean selectionExpired;
        long retentionRevision;
        long ceiling, earliest, latest; int newer, journalRevision;
        Page(List<Record> records, Map<String,Integer> counts, long bytes) {
            this.records = records; this.counts = counts; this.bytes = bytes;
        }
        int total() { int total = 0; for (int count : counts.values()) total += count; return total; }
    }
    private final SQLiteDatabase database;
    private final int maxCount;
    private final long maxBytes, ageMs;
    private Map<String,Integer> counts = new LinkedHashMap<>();
    private long retainedBytes, oldest = Long.MAX_VALUE;
    private int retainedCount, journalRevision;
    // Serialized on the history worker. No payloads or locations survive in the chart cache.
    private ObservationDistribution overview;
    private long retentionRevision, observationSequence;
    private void invalidateOverview() { overview=null;retentionRevision++; }
    InspectorHistoryDatabase(File file) { this(file, 10000, 32 * 1024 * 1024, 7L * 24 * 60 * 60 * 1000); }
    InspectorHistoryDatabase(File file, int count, long bytes, long ageMs) {
        if (count <= 0 || bytes <= 0 || ageMs <= 0) throw new IllegalArgumentException("Invalid history quota");
        maxCount = count; maxBytes = bytes; this.ageMs = ageMs;
        if (file != null && !file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
            throw new IllegalStateException("Unable to create history directory");
        database = file == null ? SQLiteDatabase.create(null) : SQLiteDatabase.openOrCreateDatabase(file, null);
        try {
        database.execSQL("PRAGMA auto_vacuum=INCREMENTAL");
        database.setMaximumSize(96 * 1024 * 1024);
        database.execSQL("CREATE TABLE IF NOT EXISTS observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)");
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_order ON observations(received DESC, id DESC)");
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_category_order ON observations(category, received DESC, id DESC)");
        boolean hasTask = false;
        try (Cursor columns = database.rawQuery("PRAGMA table_info(observations)", null)) {
            while (columns.moveToNext())
                if (columns.getString(1).equals("task"))
                    hasTask = true;
        }
        if (!hasTask)
            database.execSQL("ALTER TABLE observations ADD COLUMN task TEXT");
        database.execSQL(
            "CREATE INDEX IF NOT EXISTS observation_task_order ON observations(task,received DESC,id DESC)");
        if (database.getVersion() < 1) {
            database.beginTransaction();
            try {
                java.util.Set<String> names = new java.util.HashSet<>();
                try (Cursor columns = database.rawQuery("PRAGMA table_info(observations)", null)) {
                    while (columns.moveToNext()) names.add(columns.getString(1));
                }
                for (String name : new String[]{"source", "outcome"}) {
                    if (!names.contains(name)) database.execSQL("ALTER TABLE observations ADD COLUMN " + name + " TEXT");
                }
                // Recover incomplete indexes atomically; the original payload remains authoritative.
                try (Cursor rows = database.rawQuery("SELECT id,payload FROM observations", null)) {
                    while (rows.moveToNext()) {
                        Record record = Record.parse(rows.getString(1));
                        String source = record.fields.get("source");
                        database.execSQL("UPDATE observations SET source=?,outcome=? WHERE id=?", new Object[]{
                            source == null ? null : source.toLowerCase(java.util.Locale.ROOT), record.outcome, rows.getString(0)});
                    }
                } catch (JSONException error) { throw new IllegalStateException("Unable to index existing history", error); }
                database.setVersion(1);
                database.setTransactionSuccessful();
            } finally { database.endTransaction(); }
        }
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_source_order ON observations(source,received DESC,id DESC)");
        database.execSQL("CREATE TABLE IF NOT EXISTS observation_requests (observation TEXT NOT NULL, request TEXT NOT NULL, PRIMARY KEY(observation,request))");
        database.execSQL("CREATE INDEX IF NOT EXISTS observation_request_scope ON observation_requests(request,observation)");
        database.execSQL("CREATE TABLE IF NOT EXISTS requests (id TEXT PRIMARY KEY,received INTEGER NOT NULL,category TEXT NOT NULL,bytes INTEGER NOT NULL,payload TEXT NOT NULL)");
        database.execSQL("CREATE INDEX IF NOT EXISTS request_order ON requests(received DESC,id DESC)");
        database.execSQL("CREATE TABLE IF NOT EXISTS request_events (id TEXT PRIMARY KEY,attempt TEXT NOT NULL,received INTEGER NOT NULL,payload TEXT NOT NULL,bytes INTEGER NOT NULL)");
        database.execSQL("CREATE INDEX IF NOT EXISTS request_event_attempt ON request_events(attempt,received)");
        observationSequence=android.database.DatabaseUtils.longForQuery(database,"SELECT COALESCE(MAX(rowid),0) FROM observations",null);
        try (Cursor cursor = database.rawQuery("SELECT category, COUNT(*), SUM(bytes), MIN(received) FROM observations GROUP BY category", null)) {
            while (cursor.moveToNext()) {
                counts.put(cursor.getString(0), cursor.getInt(1)); retainedCount += cursor.getInt(1);
                retainedBytes += cursor.getLong(2); oldest = Math.min(oldest, cursor.getLong(3));
            }
        }
        } catch (RuntimeException error) { database.close(); throw error; }
    }
    private interface Transaction { void run() throws JSONException; }
    private void transaction(Transaction work) throws JSONException {
        Map<String,Integer> before = new LinkedHashMap<>(counts);
        int count = retainedCount; long bytes = retainedBytes, time = oldest, revision = retentionRevision;
        database.beginTransaction();
        boolean committed = false;
        try {
            try { work.run(); database.setTransactionSuccessful(); }
            finally { database.endTransaction(); }
            committed = true;
        } finally {
            if (!committed) { counts = before; retainedCount = count; retainedBytes = bytes; oldest = time; retentionRevision = revision; }
        }
    }
    private boolean needsPruning(long now) {
        return retainedCount > maxCount || retainedBytes > maxBytes || oldest < now - ageMs;
    }
    /** Scan only the expired/over-quota prefix, never payloads or the whole retained window. */
    private void prune(long now) {
        if (!needsPruning(now)) return;
        List<String> removed = new ArrayList<>();
        oldest = Long.MAX_VALUE;
        try (Cursor cursor = database.rawQuery("SELECT id, category, bytes, received FROM observations ORDER BY received, id", null)) {
            while (cursor.moveToNext()) {
                long time = cursor.getLong(3);
                if (retainedCount <= maxCount && retainedBytes <= maxBytes && time >= now - ageMs) { oldest = time; break; }
                removed.add(cursor.getString(0));
                String category = cursor.getString(1); int count = counts.get(category) - 1;
                if (count == 0) counts.remove(category); else counts.put(category, count);
                retainedCount--; retainedBytes -= cursor.getLong(2);
            }
        }
        if(!removed.isEmpty())invalidateOverview();
        try (SQLiteStatement delete = database.compileStatement("DELETE FROM observations WHERE id = ?")) {
            for (String id : removed) { delete.bindString(1, id); delete.executeUpdateDelete(); database.delete("observation_requests","observation=?",new String[]{id}); }
        }
    }
    void append(Record record, long now) throws JSONException { append(java.util.Collections.singletonList(record), now); }
    void append(List<Record> records, long now) throws JSONException {
        transaction(() -> {
            prune(now);
            try (
                SQLiteStatement insert = database.compileStatement(
                    "INSERT OR IGNORE INTO observations (id, received, category, bytes, payload, task, source, outcome, rowid) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, MAX(?,(SELECT COALESCE(MAX(rowid),0) FROM observations))+1)")) {
                for (Record record : records) {
                    if (record.receivedAtMs < now - ageMs) continue;
                    String payload = record.json(); int bytes = payload.getBytes(StandardCharsets.UTF_8).length;
                    if (bytes > maxBytes) throw new IllegalArgumentException("Observation exceeds the history quota");
                    insert.bindString(1, record.id); insert.bindLong(2, record.receivedAtMs); insert.bindString(3, record.category());
                    insert.bindLong(4, bytes); insert.bindString(5, payload);
                    String task = record.fields.get("backgroundTaskID");
                    if (task == null)
                        insert.bindNull(6);
                    else
                        insert.bindString(6, task);
                    String source=record.fields.get("source");
                    if(source==null) insert.bindNull(7); else insert.bindString(7,source.toLowerCase(java.util.Locale.ROOT));
                    insert.bindString(8,record.outcome);
                    // An empty retained window must not recycle IDs visible to a frozen reader.
                    insert.bindLong(9, observationSequence);
                    long inserted = insert.executeInsert();
                    if (inserted == -1) continue;
                    observationSequence = inserted;
                    String requests=record.fields.get("requestIDs");
                    if(requests!=null) for(String request:requests.split("\\n"))
                        database.execSQL("INSERT OR IGNORE INTO observation_requests(observation,request) VALUES(?,?)",new Object[]{record.id,request});
                    counts.put(record.category(), counts.getOrDefault(record.category(), 0) + 1);
                    retainedCount++; retainedBytes += bytes; oldest = Math.min(oldest, record.receivedAtMs);
                    prune(now);
                }
            }
        });
    }
    Page read(String category,int limit,long now) throws JSONException { return read(category,limit,0,now,null); }
    InspectorHistoryActivity activity(String category, String source, String outcome, long now) throws JSONException {
        if (needsPruning(now)) transaction(() -> prune(now));
        expireJournal("requests",now);
        List<String> args=new ArrayList<>();
        String sql="SELECT o.received,group_concat(r.request,char(10)) FROM observations o"
                + " LEFT JOIN observation_requests r ON r.observation=o.id WHERE 1";
        if (category!=null) { sql+=" AND o.category=?"; args.add(category); }
        if (source!=null) { sql+=" AND o.source=?"; args.add(source); }
        if (outcome!=null) { sql+=" AND o.outcome=?"; args.add(outcome); }
        InspectorHistoryActivity result=new InspectorHistoryActivity(now,ageMs,!args.isEmpty());
        try (Cursor c=database.rawQuery("SELECT payload FROM requests",null)) {
            while(c.moveToNext()) result.request(Record.parse(c.getString(0)));
        }
        try (Cursor c=database.rawQuery(sql+" GROUP BY o.rowid ORDER BY o.received",args.toArray(new String[0]))) {
            while(c.moveToNext()) result.receipt(c.getLong(0),c.getString(1));
        }
        result.finish();
        return result;
    }

    // Shared by the home page, request evidence and the scoped log.
    private static void conditions(InspectorHistoryFilter filter,List<String> clauses,List<String> args) {
        if(filter.task!=null&&!filter.requests){clauses.add("task=?");args.add(filter.task);}
        if(filter.source!=null&&!filter.requests){clauses.add("source=?");args.add(filter.source);}
        if(filter.request!=null&&!filter.requests){clauses.add("id IN (SELECT observation FROM observation_requests WHERE request=?)");args.add(filter.request);}
        if(filter.from!=null){clauses.add("received>=?");args.add(filter.from.toString());}
        if(filter.until!=null){clauses.add("received<?");args.add(filter.until.toString());}
    }
    private static void selection(InspectorHistoryFilter filter,List<String> clauses,List<String> args) {
        if(filter.focus!=null && !filter.requests) {
            if(filter.focus.source!=null){
                if(filter.focus.source.isEmpty()) clauses.add("(source IS NULL OR source='')");
                else { clauses.add("source=?");args.add(filter.focus.source); }
            } else {
                clauses.add("received>=? AND received<?");
                args.add(Long.toString(filter.focus.from));args.add(Long.toString(filter.focus.until));
            }
        }
        if(filter.outcome!=null&&!filter.requests){clauses.add("outcome=?");args.add(filter.outcome);}
    }

    Page read(String category,int limit,int offset,long now) throws JSONException { return read(category,limit,offset,now,null); }
    Page read(String category,int limit,int offset,long now,String task) throws JSONException {
        return read(new InspectorHistoryFilter(category,null,null,task,null,null,null,null,false),limit,offset,now,false);
    }
    Page read(InspectorHistoryFilter filter,int limit,int offset,long now,boolean metadataOnly) throws JSONException {
        return read(filter,limit,offset,now,metadataOnly,null,null);
    }
    Page read(InspectorHistoryFilter filter,int limit,int offset,long now,boolean metadataOnly,
              Integer requestOffset,InspectorRequestReading previous) throws JSONException {
        if(needsPruning(now)) transaction(()->prune(now));
        if(filter.requests || requestOffset != null && !metadataOnly)expireJournal("requests",now);
        String table=filter.requests?"requests":"observations";
        long ceiling=filter.ceiling==null?android.database.DatabaseUtils.longForQuery(database,"SELECT COALESCE(MAX(rowid),0) FROM "+table,null):filter.ceiling;
        List<String> clauses=new ArrayList<>(),args=new ArrayList<>();
        conditions(filter,clauses,args);
        ObservationDistribution chart=null;
        boolean selectionExpired=false;
        if(!metadataOnly && !filter.requests && filter.request==null && filter.task==null) {
            ObservationDistribution.Scope scope=new ObservationDistribution.Scope(filter,ceiling);
            if(overview==null||!overview.scope.matches(scope)) {
                ObservationDistribution next=new ObservationDistribution(scope);
                String where=clauses.isEmpty()?"1":String.join(" AND ",clauses);
                try(Cursor r=database.rawQuery("SELECT received,category,outcome,source FROM observations WHERE "+where+" AND rowid<="+ceiling+" ORDER BY received",args.toArray(new String[0]))) {
                    while (r.moveToNext()) next.add(r.getLong(0),r.getString(1),r.getString(2),r.getString(3));
                }
                next.finish();
                overview=next;
            }
            selectionExpired=overview.detail(filter.focus)==null;
            if(!selectionExpired)chart=overview;
        }
        selection(filter,clauses,args);
        String scope=clauses.isEmpty()?"1":String.join(" AND ",clauses);
        String[] bindings=args.toArray(new String[0]);
        Map<String,Integer> totals=new LinkedHashMap<>(); long bytes=0,earliest=0,latest=0;
        try(Cursor cursor=database.rawQuery("SELECT category,COUNT(*),SUM(bytes),MIN(received),MAX(received) FROM "+table+" WHERE "+scope+" AND rowid<="+ceiling+" GROUP BY category",bindings)) {
            while(cursor.moveToNext()) { totals.put(cursor.getString(0),cursor.getInt(1));bytes+=cursor.getLong(2);
                earliest=earliest==0?cursor.getLong(3):Math.min(earliest,cursor.getLong(3)); latest=Math.max(latest,cursor.getLong(4)); }
        }
        if(filter.category!=null){clauses.add("category=?");args.add(filter.category);}
        String predicate=clauses.isEmpty()?"1":String.join(" AND ",clauses);
        bindings=args.toArray(new String[0]);
        int newer=(int)android.database.DatabaseUtils.longForQuery(database,"SELECT COUNT(*) FROM "+table+" WHERE "+predicate+" AND rowid>"+ceiling,bindings);
        List<Record> records=new ArrayList<>();
        if(!metadataOnly) try(Cursor cursor=database.rawQuery("SELECT payload FROM "+table+" WHERE "+predicate+" AND rowid<="+ceiling+" ORDER BY received DESC,id DESC LIMIT "+Math.min(50,Math.max(1,limit))+" OFFSET "+Math.max(0,offset),bindings)) {
            while(cursor.moveToNext()) records.add(Record.parse(cursor.getString(0)));
        }
        Page page=new Page(records,totals,bytes);
        if (requestOffset != null && !metadataOnly) {
            Record latestReport = records.isEmpty() ? null : records.get(0);
            if (offset > 0) {
                try (Cursor c = database.rawQuery("SELECT payload FROM observations WHERE "+predicate
                        +" AND rowid<="+ceiling+" ORDER BY received DESC,id DESC LIMIT 1", bindings)) {
                    latestReport = c.moveToFirst() ? Record.parse(c.getString(0)) : null;
                }
            }
            page.reading = new InspectorRequestReading(database,filter,predicate,bindings,ceiling,
                    Math.min(50,Math.max(1,limit)),requestOffset,maxCount,now,journalRevision,retentionRevision,
                    filter.ceiling == null ? null : previous,latestReport);
        }
        page.selectionExpired=selectionExpired;
        page.retentionRevision=retentionRevision;
        page.distribution=chart;page.ceiling=ceiling;page.newer=newer;page.earliest=earliest;page.latest=latest;page.journalRevision=journalRevision;return page;
    }
    void saveRequests(List<Record> records,List<Record> events,long now) throws JSONException {
        transaction(()->{
            for(Record record:records){
                String json=record.json();android.content.ContentValues values=new android.content.ContentValues();
                values.put("received",record.receivedAtMs);values.put("category",record.outcome);values.put("payload",json);values.put("bytes",json.getBytes(StandardCharsets.UTF_8).length);
                if(database.update("requests",values,"id=?",new String[]{record.id})==0){values.put("id",record.id);if(database.insertOrThrow("requests",null,values)<0)throw new IllegalStateException("Unable to save request");}
            }
            for(Record event:events){String json=event.json();database.execSQL("INSERT OR IGNORE INTO request_events(id,attempt,received,payload,bytes) VALUES(?,?,?,?,?)",new Object[]{event.id,event.fields.get("attemptKey"),event.receivedAtMs,json,json.getBytes(StandardCharsets.UTF_8).length});}
            pruneJournal("requests",1000,8*1024*1024,now);pruneJournal("request_events",2000,4*1024*1024,now);
        });
        journalRevision++;
    }
    private void expireJournal(String table,long now){
        database.delete(table,"received<?",new String[]{Long.toString(now-ageMs)});
    }
    private void pruneJournal(String table,int count,long bytes,long now){
        expireJournal(table,now);
        long total=android.database.DatabaseUtils.longForQuery(database,"SELECT COALESCE(SUM(bytes),0) FROM "+table,null);
        long rows=android.database.DatabaseUtils.queryNumEntries(database,table);
        if(rows<=count&&total<=bytes)return;
        List<String> remove=new ArrayList<>();
        try(Cursor cursor=database.rawQuery("SELECT id,bytes FROM "+table+" ORDER BY received,id",null)){
            while(cursor.moveToNext()&&(rows>count||total>bytes)){remove.add(cursor.getString(0));rows--;total-=cursor.getLong(1);}
        }
        for(String id:remove)database.delete(table,"id=?",new String[]{id});
    }
    Record requestSummary(String id,long now) throws JSONException {
        try(Cursor c=database.rawQuery("SELECT payload FROM requests WHERE id=? AND received>=?",
                new String[]{id,Long.toString(now-ageMs)})) {
            return c.moveToFirst() ? Record.parse(c.getString(0)) : null;
        }
    }

    // Resolve only this immutable observation. A list offset can change during playback.
    Record observation(String id, long now) throws JSONException {
        try (Cursor rows = database.rawQuery("SELECT payload FROM observations WHERE id=? AND received>=?",
                new String[]{id,Long.toString(now-ageMs)})) {
            return rows.moveToFirst() ? Record.parse(rows.getString(0)) : null;
        }
    }

    InspectorBackgroundSnapshot backgroundSnapshot(InspectorBackgroundTask.Run run, long captured)
            throws JSONException {
        return backgroundSnapshots(java.util.Collections.singletonList(run), captured).get(run.id);
    }

    // One read for all visible task summaries. Never decode coordinates for a thumbnail.
    Map<String, InspectorBackgroundSnapshot> backgroundSnapshots(List<InspectorBackgroundTask.Run> runs, long captured) {
        Map<String, InspectorBackgroundSnapshot> result = new LinkedHashMap<>();
        if (runs.isEmpty()) return result;
        Map<String, List<InspectorBackgroundSnapshot.Receipt>> groups = new LinkedHashMap<>();
        String[] args = new String[runs.size() + 1];
        args[0] = Long.toString(captured - ageMs);
        for (int i = 0; i < runs.size(); i++) {
            args[i + 1] = runs.get(i).id;
            groups.put(args[i + 1], new ArrayList<>());
        }
        String slots = android.text.TextUtils.join(",", java.util.Collections.nCopies(runs.size(), "?"));
        try (Cursor cursor = database.rawQuery("SELECT task,id,received,category FROM observations "
                + "WHERE received>=? AND task IN (" + slots + ") ORDER BY rowid", args)) {
            while (cursor.moveToNext())
                groups.get(cursor.getString(0)).add(new InspectorBackgroundSnapshot.Receipt(
                        cursor.getString(1), cursor.getLong(2), cursor.getString(3)));
        }
        for (InspectorBackgroundTask.Run run : runs)
            result.put(run.id, new InspectorBackgroundSnapshot(run, captured, groups.get(run.id)));
        return result;
    }

    static final class ReceiptsChanged extends Exception {}
    // Check immutable identities on the history queue. Later callbacks are outside the displayed ceiling.
    InspectorSavedHistory.Batch collect(InspectorSavedHistory.Draft draft,long now) throws JSONException,ReceiptsChanged {
        Record row=draft.record;
        InspectorSavedHistory.Batch batch=new InspectorSavedHistory.Batch(draft);
        if(!row.isRequest()) {
            Record stored=observation(row.id,now);
            if(!row.sameContents(stored)) throw new ReceiptsChanged();
            return batch;
        }
        InspectorRequestEvidence source=draft.evidence;
        if(source==null || !row.sameContents(source.request) || source.link.filter.ceiling==null
                || source.identities.size()!=draft.summary.count || requestSummary(row.id,now)==null)
            throw new ReceiptsChanged();
        try(Cursor c=database.rawQuery("SELECT o.id,o.payload FROM observations o JOIN observation_requests r "
                +"ON r.observation=o.id WHERE r.request=? AND o.received>=? AND o.rowid<=? ORDER BY o.rowid",
                new String[]{row.id,Long.toString(now-ageMs),Long.toString(source.link.filter.ceiling)})) {
            while(c.moveToNext()) {
                int i=batch.reports.size();
                if(i>=source.identities.size() || !source.identities.get(i).equals(c.getString(0))) throw new ReceiptsChanged();
                batch.reports.add(c.getString(1));
            }
        }
        if(batch.reports.size()!=source.identities.size()) throw new ReceiptsChanged();
        // Revalidate the exact event identities from the same read as the displayed reports.
        // A later stop or a new peer must not rewrite what was visible before confirmation.
        Map<String,Record> current=new HashMap<>();
        for(InspectorServiceRun live:runs(row,source.link.open,now))
            for(Record event:live.events) current.put(event.id,event);
        for(InspectorServiceRun run:source.runs) {
            for(Record event:run.events) {
                if(!event.sameContents(current.get(event.id))) throw new ReceiptsChanged();
                Map<String,String> safe=new LinkedHashMap<>(event.fields);
                safe.keySet().retainAll(java.util.Arrays.asList("attemptKey","attempt","elapsedMs","failure","nativeCode","errorCode"));
                batch.events.add(new Record(event.id,event.receivedAtMs,event.outcome,safe,
                        java.util.Collections.emptyMap(),java.util.Collections.emptyMap()));
            }
            if(run.requests.size()>1) batch.shared.add(run.key);
        }
        return batch;
    }


    // Resolve both boundaries by identity, then verify every row, even when the timestamps tie.
    InspectorTrack backgroundTrack(InspectorBackgroundSnapshot data, InspectorBackgroundSnapshot.Period scope,
            long now) throws JSONException, ReceiptsChanged {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(maxCount);
        if (scope.count() == 0) return reader.finish();
        String[] args = {data.id, Long.toString(now - ageMs), data.rows.get(scope.first).id, data.rows.get(scope.limit - 1).id};
        int next = scope.first;
        try (Cursor rows = database.rawQuery("SELECT payload FROM observations WHERE task=? AND received>=?"
                + " AND rowid BETWEEN (SELECT rowid FROM observations WHERE id=?)"
                + " AND (SELECT rowid FROM observations WHERE id=?) ORDER BY rowid", args)) {
            Record previous = null;
            while (rows.moveToNext()) {
                Record row = Record.parse(rows.getString(0));
                if (next >= scope.limit) throw new ReceiptsChanged();
                InspectorBackgroundSnapshot.Receipt expected = data.rows.get(next++);
                if (!expected.id.equals(row.id) || expected.time != row.receivedAtMs
                        || !expected.category.equals(row.category())) throw new ReceiptsChanged();
                reader.accept(row, previous != null && recoveredBetween(previous, row));
                previous = row;
            }
        }
        if (next != scope.limit) throw new ReceiptsChanged();
        return reader.finish();
    }

    List<InspectorRequestEvidence> evidence(Record record, InspectorRequestEvidence.Link link, long now) throws JSONException {
        if(needsPruning(now)) transaction(()->prune(now));
        expireJournal("requests",now);
        InspectorHistoryFilter f=link.filter;
        if(f.ceiling==null) {
            long ceiling=android.database.DatabaseUtils.longForQuery(database,"SELECT COALESCE(MAX(rowid),0) FROM observations",null);
            f=new InspectorHistoryFilter(f.category,f.source,f.outcome,f.task,null,f.from,f.until,ceiling,false,f.range,f.focus);
            link=new InspectorRequestEvidence.Link(f,link.open,link.anchor);
        }
        List<Record> requests=new ArrayList<>();
        if(record.isRequest()) requests.add(record);
        else try(Cursor c=database.rawQuery("SELECT id,payload FROM requests WHERE id IN "
                +"(SELECT request FROM observation_requests WHERE observation=?) ORDER BY received DESC,id DESC",
                new String[]{record.id})) {
            while(c.moveToNext()) {
                Record open=link.open.get(c.getString(0));
                requests.add(open==null ? Record.parse(c.getString(1)) : open);
            }
        }
        List<String> terms=new ArrayList<>(), args=new ArrayList<>();
        conditions(f,terms,args);
        selection(f,terms,args);
        if(f.category!=null) { terms.add("category=?"); args.add(f.category); }
        String predicate=terms.isEmpty() ? "1" : String.join(" AND ",terms);
        // A reverse lookup draws small distributions from indexed fields. Decode position data only for the open request.
        String sql="SELECT o.received,o.category,o.id,("+predicate+")"+(record.isRequest() ? ",o.payload" : "")
                +" FROM observations o JOIN observation_requests r ON r.observation=o.id"
                +" WHERE r.request=? AND o.rowid<=? ORDER BY o.rowid";
        String[] bindings=args.toArray(new String[args.size()+2]);
        bindings[args.size()+1]=f.ceiling.toString();
        String anchor=record.isRequest() ? link.anchor : record.id;
        List<InspectorRequestEvidence> result=new ArrayList<>();
        for(Record request:requests) {
            bindings[args.size()]=request.id;
            List<InspectorRequestEvidence.Receipt> receipts=new ArrayList<>();
            List<String> identities=new ArrayList<>();
            List<InspectorTrack.Vertex> path=new ArrayList<>();
            InspectorTrack.Reader reader=record.isRequest() ? new InspectorTrack.Reader(maxCount) : null;
            try(Cursor c=database.rawQuery(sql,bindings)) {
                while(c.moveToNext()) {
                    receipts.add(new InspectorRequestEvidence.Receipt(c.getLong(0),c.getString(1),
                            c.getInt(3)==1,c.getString(2).equals(anchor)));
                    if(reader!=null) {
                        identities.add(c.getString(2));
                        reader.append(Record.parse(c.getString(4)),path,false);
                    }
                }
            }
            result.add(new InspectorRequestEvidence(request,link,receipts,
                    reader==null ? null : new InspectorRequestReading.Card(request,reader,path),identities,
                    record.isRequest() ? runs(request,link.open,now) : Collections.emptyList()));
        }
        return result;
    }

    InspectorTrack track(InspectorRequestEvidence evidence, long now) throws JSONException, ReceiptsChanged {
        InspectorTrack track=track(evidence.request.id,now,evidence.link.filter.ceiling);
        if(track.retained!=evidence.identities.size()) throw new ReceiptsChanged();
        for (int i=0;i<track.retained;i++)
            if (!track.reports.at(i+1).id.equals(evidence.identities.get(i))) throw new ReceiptsChanged();
        return track;
    }

    InspectorTrack track(String request, long now) throws JSONException {
        return track(request,now,null);
    }
    InspectorTrack track(String request, long now, Long ceiling) throws JSONException {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(maxCount);
        try (Cursor rows = database.rawQuery("SELECT o.payload FROM observations o JOIN observation_requests r"
                + " ON r.observation=o.id WHERE r.request=? AND o.received>=? AND o.rowid<=? ORDER BY o.rowid",
                new String[]{request, Long.toString(now - ageMs),Long.toString(ceiling==null ? Long.MAX_VALUE : ceiling)})) {
            Record last = null;
            while (rows.moveToNext()) {
                Record row = Record.parse(rows.getString(0));
                reader.accept(row, last != null && recoveredBetween(last, row));
                last = row;
            }
        }
        return reader.finish();
    }

    // Automatic recovery is logged on the outgoing attempt. A new attempt alone proves nothing.
    private boolean recoveredBetween(Record before, Record after) throws JSONException {
        String session = before.fields.get("session");
        String run = before.fields.get("attempt"), next = after.fields.get("attempt");
        if (session == null || !session.equals(after.fields.get("session")) || run == null || next == null
                || run.equals(next) || Long.parseLong(next) - 1 != Long.parseLong(run)) return false;
        try (Cursor events = database.rawQuery("SELECT payload FROM request_events WHERE attempt=? AND received BETWEEN ? AND ?",
                new String[]{session + ":" + run, Long.toString(before.receivedAtMs), Long.toString(after.receivedAtMs)})) {
            while (events.moveToNext()) {
                if ("recoveryRestart".equals(Record.parse(events.getString(0)).outcome)) return true;
            }
        }
        return false;
    }

    // Processes reuse attempt numbers. Limit the reverse lookup to this journal namespace,
    // then require an explicit binding; neither time overlap nor the numeric suffix establishes a link.
    List<InspectorServiceRun> runs(Record request, Map<String,Record> open, long now) throws JSONException {
        List<String> keys=InspectorServiceRun.keys(request);
        if(keys.isEmpty()) return new ArrayList<>();
        expireJournal("requests",now);
        expireJournal("request_events",now);
        String session=request.fields.get("session");
        List<Record> peers=new ArrayList<>(), log=new ArrayList<>();
        try(Cursor rows=database.rawQuery("SELECT id,payload FROM requests WHERE id>=? AND id<?",
                new String[]{session+":",session+";"})) {
            while(rows.moveToNext()) {
                String id=rows.getString(0);
                if(!request.id.equals(id)) peers.add(open.containsKey(id) ? open.get(id) : Record.parse(rows.getString(1)));
            }
        }
        for(int i=0;i<keys.size();i+=256) {
            List<String> slice=keys.subList(i,Math.min(i+256,keys.size()));
            String slots=String.join(",",java.util.Collections.nCopies(slice.size(),"?"));
            try(Cursor rows=database.rawQuery("SELECT payload FROM request_events WHERE attempt IN ("+slots
                    +") ORDER BY received,rowid",slice.toArray(new String[0]))) {
                while(rows.moveToNext()) log.add(Record.parse(rows.getString(0)));
            }
        }
        return InspectorServiceRun.group(request,peers,log);
    }

    InspectorEventJournal journal(long now) throws JSONException {
        expireJournal("requests",now);
        List<Record> requests=new ArrayList<>();
        try(Cursor rows=database.rawQuery("SELECT payload FROM requests",null)) {
            while(rows.moveToNext()) requests.add(Record.parse(rows.getString(0)));
        }
        return new InspectorEventJournal(events(null,now),requests,now,ageMs);
    }

    List<Record> events(String attemptKey,long now) throws JSONException {
        expireJournal("request_events",now);
        List<Record> result=new ArrayList<>();
        try(Cursor rows=database.rawQuery("SELECT payload FROM request_events"+(attemptKey==null?"":" WHERE attempt=?")+" ORDER BY received DESC,id DESC LIMIT 2000",attemptKey==null?null:new String[]{attemptKey})){
            while(rows.moveToNext())result.add(Record.parse(rows.getString(0)));
        }return result;
    }

    void clear() {
        database.beginTransaction();
        try {
        database.delete("observations", null, null);
        database.delete("observation_requests",null,null);
        database.delete("requests",null,null);
        database.delete("request_events",null,null);
        database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
        invalidateOverview();
        counts.clear(); retainedCount = 0; retainedBytes = 0; oldest = Long.MAX_VALUE;
        // Each reclaimed page can yield SQLITE_ROW. Android rejects those results on execSQL.
        try (Cursor pages = database.rawQuery("PRAGMA incremental_vacuum", null)) {
            pages.getCount();
        }
    }
    @Override public void close() { database.close(); }
}
