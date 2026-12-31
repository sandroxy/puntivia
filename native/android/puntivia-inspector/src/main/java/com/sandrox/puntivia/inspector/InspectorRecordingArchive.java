package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.io.File;
import java.io.IOException;
import java.util.*;
import org.json.JSONException;

/** One recording owns its observations even after the ordinary history expires. Worker thread only. */
final class InspectorRecordingArchive implements AutoCloseable {
    static final long MAX_BYTES = 128L * 1024 * 1024;
    enum Kind { OPEN, REPORT, PAUSE, BACKGROUND, ENTER_BACKGROUND, RETURN_FOREGROUND, FAILURE, FULL, END }

    static final class Event {
        final Kind kind;
        final long wall, active;
        final Record row;
        final boolean recovered;

        Event(Kind kind, long wall, long active, Record row, boolean recovered) {
            this.kind = kind;
            this.wall = wall;
            this.active = active;
            this.row = row;
            this.recovered = recovered;
        }
    }

    private final SQLiteDatabase database;
    private final long maxBytes;
    final InspectorSavedStore snapshots;
    final InspectorArchivePins pins;
    final InspectorReviewMarks marks;

    InspectorRecordingArchive(File file, long bytes) throws IOException {
        if (file != null && !file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
            throw new IOException("Cannot create recording directory");
        database = file == null ? SQLiteDatabase.create(null) : SQLiteDatabase.openOrCreateDatabase(file,null);
        try {
            snapshots = new InspectorSavedStore(database,file);
            marks = new InspectorReviewMarks(database,snapshots);
            pins = new InspectorArchivePins(database,snapshots,marks);
            maxBytes = database.setMaximumSize(bytes);
            database.execSQL("PRAGMA auto_vacuum=INCREMENTAL");
            database.execSQL("CREATE TABLE IF NOT EXISTS recordings(id TEXT PRIMARY KEY,started INTEGER NOT NULL,name TEXT," +
                    "state TEXT NOT NULL,updated INTEGER NOT NULL,active INTEGER NOT NULL,entries INTEGER NOT NULL)");
            database.execSQL("CREATE TABLE IF NOT EXISTS events(recording TEXT NOT NULL,ordinal INTEGER NOT NULL," +
                    "kind TEXT NOT NULL,wall INTEGER NOT NULL,active INTEGER NOT NULL,payload TEXT,recovered INTEGER NOT NULL," +
                    "inherited INTEGER NOT NULL,PRIMARY KEY(recording,ordinal))");
        } catch (RuntimeException e) { database.close(); throw e; }
    }

    long usedBytes() {
        return (DatabaseUtils.longForQuery(database,"PRAGMA page_count",null) -
                DatabaseUtils.longForQuery(database,"PRAGMA freelist_count",null)) * database.getPageSize();
    }

    boolean nearLimit() { return usedBytes() >= maxBytes * 9 / 10; }

    // An unchanged configuration refers to the previous report, never to a mutable live setting.
    private Record lastReport;
    private String lastID;

    // Measure after writing, inside the transaction. A failed measurement must
    // never make the caller retry a batch that has already committed.
    boolean append(String id, List<Event> batch) throws JSONException {
        if (batch.isEmpty()) return nearLimit();
        boolean near;
        Record previous = id.equals(lastID) ? lastReport : null;
        database.beginTransaction();
        try (SQLiteStatement insert=database.compileStatement("INSERT INTO events VALUES(?,?,?,?,?,?,?,?)")) {
            Event first = batch.get(0);
            if (first.kind == Kind.OPEN) {
                database.execSQL("INSERT OR IGNORE INTO recordings VALUES(?,?,NULL,?,?,0,0)",
                        new Object[]{id,first.wall,first.kind.name(),first.wall});
            }
            int ordinal;
            try (Cursor c = database.rawQuery("SELECT entries,state FROM recordings WHERE id=?",new String[]{id})) {
                if (!c.moveToFirst()) throw new IllegalStateException("Missing recording");
                ordinal = c.getInt(0);
                Kind state=Kind.valueOf(c.getString(1));
                if (state==Kind.END || state==Kind.FULL) throw new IllegalStateException("Closed recording");
            }
            for (Event change : batch) {
                insert.clearBindings();
                insert.bindString(1,id);
                insert.bindLong(2,++ordinal);
                insert.bindString(3,change.kind.name());
                insert.bindLong(4,change.wall);
                insert.bindLong(5,change.active);
                Record row = change.row;
                boolean inherit = false;
                if (change.kind == Kind.REPORT) {
                    inherit = previous != null && row.arguments.equals(previous.arguments) && row.actual.equals(previous.actual);
                    previous = row;
                    if (inherit) row = new Record(row.id,row.receivedAtMs,row.outcome,row.fields,
                            Collections.emptyMap(),Collections.emptyMap());
                }
                if (row != null) insert.bindString(6,row.json());
                insert.bindLong(7,change.recovered ? 1 : 0);
                insert.bindLong(8,inherit ? 1 : 0);
                insert.executeInsert();
            }
            Event last=batch.get(batch.size()-1);
            database.execSQL("UPDATE recordings SET updated=?,active=?,state=?,entries=? WHERE id=?",
                    new Object[]{last.wall,last.active,last.kind.name(),ordinal,id});
            near = nearLimit();
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
        lastReport = previous;
        lastID = id;
        return near;
    }

    void rename(String id, String name) {
        try (SQLiteStatement write = database.compileStatement("UPDATE recordings SET name=? WHERE id=?")) {
            write.bindString(1,name);
            write.bindString(2,id);
            if (write.executeUpdateDelete()!=1) throw new IllegalStateException("Missing recording");
        }
    }

    static final int PAGE_SIZE=24;

    static final class Item {
        final String id;
        String name, match;
        boolean pinned;
        long pinPosition;
        InspectorPinFocus shortcut;
        boolean showSavedTime, showMilliseconds;
        final long started, updated, active;
        final int entries;
        final Kind kind;
        final InspectorSavedHistory.Summary saved;
        Item(Cursor row) {
            id=row.getString(0);
            started=row.getLong(1);
            updated=row.getLong(2);
            active=row.getLong(3);
            name=row.getString(4);
            kind=row.isNull(5) ? null : Kind.valueOf(row.getString(5));
            try {
                saved=kind==null ? new InspectorSavedHistory.Summary(row.getString(7)) : null;
            } catch(JSONException | IOException e) { throw new IllegalStateException("Invalid archive entry",e); }
            entries=row.getInt(6);
        }
    }

    static final class Page {
        final List<Item> items=new ArrayList<>();
        final long used, capacity, savedBytes;
        final int index, pages;
        Page(int requested,int count,long used,long capacity,long savedBytes) {
            this.savedBytes=savedBytes;
            pages=(count+PAGE_SIZE-1)/PAGE_SIZE;
            index=Math.max(0,Math.min(requested,pages-1));
            this.used=used;
            this.capacity=capacity;
        }
    }

    // Only headers are searched. Omit the current writer's unfinished or uncommitted recording.
    Page page(String excluded,String search,long from,long until,int requested) {
        return page(excluded,search,from,until,requested,InspectorSavedHistory.Section.ALL);
    }

    Page page(String excluded,String search,long from,long until,int requested,InspectorSavedHistory.Section section) {
        return page(excluded,search,from,until,requested,section,null);
    }

    Page page(String excluded,String search,long from,long until,int requested,InspectorSavedHistory.Section section,
              InspectorFormat format) {
        snapshots.attach();
        String where=" FROM (SELECT id,started,updated,active,name,state,entries,NULL AS summary,1 AS section,rowid AS ordinal "
                +"FROM recordings UNION ALL SELECT id,started,stored,0,name,NULL,entries,summary,section,rowid FROM saved.files) "
                +"WHERE id<>? AND started>=? AND started<? AND ("+section.code+"=0 OR section="+section.code+")";
        String[] args={excluded==null ? "" : excluded,Long.toString(from),Long.toString(until)};
        String query="SELECT id,started,updated,active,name,state,entries,summary"+where+
                " ORDER BY started DESC,ordinal DESC,id DESC";
        if(!search.trim().isEmpty()) {
            InspectorArchiveSearch match=new InspectorArchiveSearch(format,search.trim());
            List<Item> chosen=new ArrayList<>(), tail=new ArrayList<>();
            int count=0,target=Math.max(0,requested);
            try(Cursor c=database.rawQuery(query,args)) {
                while(c.moveToNext()) {
                    Item item=new Item(c);
                    if(!match.matches(item)) continue;
                    if(count%PAGE_SIZE==0) tail.clear();
                    tail.add(item);
                    if(count/PAGE_SIZE==target) chosen.add(item);
                    count++;
                }
            }
            Page result=new Page(target,count,usedBytes(),maxBytes,snapshots.usage());
            result.items.addAll(target==result.index ? chosen : tail);
            pins.mark(result.items);
            return result;
        }
        int count=(int)DatabaseUtils.longForQuery(database,"SELECT count(*)"+where,args);
        Page page=new Page(requested,count,usedBytes(),maxBytes,snapshots.usage());
        try (Cursor c=database.rawQuery(query+" LIMIT "+PAGE_SIZE+" OFFSET "+page.index*PAGE_SIZE,args)) {
            while (c.moveToNext()) page.items.add(new Item(c));
        }
        pins.mark(page.items);
        return page;
    }

    private final Map<String,InspectorCaptureLinks.Index> boundaries=new HashMap<>();

    private InspectorCaptureLinks captureLinks(Item item) throws IOException, JSONException {
        InspectorCaptureLinks.Index index=boundaries.get(item.id);
        if(index==null || index.checked>item.entries) index=new InspectorCaptureLinks.Index();
        if(index.checked<item.entries) {
            // Rebuild after a failed query instead of publishing a partially decoded suffix.
            boundaries.remove(item.id);
            try(Cursor c=database.rawQuery("SELECT ordinal,kind,wall,payload FROM events WHERE recording=? " +
                    "AND ordinal>? AND kind<>'REPORT' ORDER BY ordinal",new String[]{item.id,Integer.toString(index.checked)})) {
                while(c.moveToNext()) {
                    Kind kind=Kind.valueOf(c.getString(1));
                    String key=kind==Kind.OPEN && !c.isNull(3) ? Record.parse(c.getString(3)).fields.get("request") : null;
                    index.add(kind,key,c.getInt(0),c.getLong(2));
                }
            }
            index.checked=item.entries;
            boundaries.put(item.id,index);
        }
        return index.snapshot(item);
    }

    private static final String HEADERS="SELECT id,started,updated,active,name,state,entries FROM recordings";
    InspectorCaptureLinks captureLinks(String id) throws IOException, JSONException {
        try(Cursor c=database.rawQuery(HEADERS+" WHERE id=?",new String[]{id})) {
            if(!c.moveToFirst()) throw new IOException("Recording missing");
            return captureLinks(new Item(c));
        }
    }

    Map<String,InspectorCaptureLinks.Match> associations(Set<String> requests,String receipt) throws IOException,JSONException {
        Map<String,InspectorCaptureLinks.Match> result=new HashMap<>();
        if(requests.isEmpty()) return result;
        try(Cursor c=database.rawQuery(HEADERS,null)) {
            while(c.moveToNext()) {
                InspectorCaptureLinks links=captureLinks(new Item(c));
                for(int i=0;i<links.parts.size();i++) {
                    InspectorCaptureLinks.Part p=links.parts.get(i);
                    if(p.request==null || !requests.contains(p.request)) continue;
                    if(result.containsKey(p.request)) throw new IOException("Duplicate recording subscription");
                    boolean retained=receipt!=null && contains(links.item.id,p,receipt);
                    result.put(p.request,new InspectorCaptureLinks.Match(links,i,retained));
                }
            }
        }
        return result;
    }

    private boolean contains(String id,InspectorCaptureLinks.Part part,String receipt) throws JSONException {
        // The substring test only limits decoding. Verify the full identity and membership on the saved row.
        try(Cursor c=database.rawQuery("SELECT payload FROM events WHERE recording=? AND ordinal>? AND ordinal<? " +
                "AND kind='REPORT' AND instr(payload,?)>0",new String[]{id,Integer.toString(part.ordinal),
                Integer.toString(part.limit),receipt})) {
            while(c.moveToNext()) {
                Record row=Record.parse(c.getString(0));
                String keys=row.fields.get("requestIDs");
                if(row.id.equals(receipt) && keys!=null && Arrays.asList(keys.split("\n")).contains(part.request)) return true;
            }
        }
        return false;
    }

    // An older, full archive must still open and allow deletion without allocating an index.
    private boolean indexed;
    private boolean hasIndex() {
        if (!indexed) indexed=DatabaseUtils.longForQuery(database,
                "SELECT count(*) FROM sqlite_master WHERE type='table' AND name='previews'",null)>0;
        return indexed;
    }

    InspectorRecordingPreview preview(Item item) throws IOException, JSONException {
        InspectorRecordingPreview cached=cachedPreview(item);
        return cached!=null ? cached : index(read(item.id));
    }

    InspectorRecordingPreview cachedPreview(Item item) throws IOException {
        if (hasIndex()) {
            try (Cursor c=database.rawQuery("SELECT distance,marks FROM previews WHERE id=? AND entries=?",
                    new String[]{item.id,Integer.toString(item.entries)})) {
                if (c.moveToFirst()) return new InspectorRecordingPreview(c.isNull(0)?null:c.getDouble(0),c.getBlob(1));
            }
        }
        return null;
    }

    InspectorRecordingPreview index(InspectorRecording.Capture capture) {
        InspectorRecordingPreview preview=new InspectorRecordingPreview(capture);
        if (nearLimit()) return preview;
        if (!hasIndex()) {
            database.execSQL("CREATE TABLE previews(id TEXT PRIMARY KEY,entries INTEGER NOT NULL,distance REAL,marks BLOB NOT NULL)");
            indexed=true;
        }
        database.execSQL("INSERT OR REPLACE INTO previews SELECT id,entries,?,? FROM recordings WHERE id=?",
                new Object[]{preview.distance,preview.data,capture.id});
        return preview;
    }

    // Compare the event count in the same transaction as the delete. A stale selection must not remove a newer prefix.
    boolean delete(String id,int entries,String protectedID) throws IOException {
        boolean near;
        if (id.equals(protectedID)) throw new IllegalStateException("Active recording");
        database.beginTransaction();
        try {
            if (database.delete("recordings","id=? AND entries=?",new String[]{id,Integer.toString(entries)})!=1)
                throw new IOException("Recording missing or changed");
            InspectorArchivePins.remove(database,id,true);
            InspectorReviewMarks.clear(database,id,true);
            database.delete("events","recording=?",new String[]{id});
            if (hasIndex()) database.delete("previews","id=?",new String[]{id});
            near = nearLimit();
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
        boundaries.remove(id);
        if (id.equals(lastID)) { lastID=null; lastReport=null; }
        return near;
    }

    InspectorRecording.Capture latest() throws JSONException, IOException {
        try (Cursor header = database.rawQuery("SELECT id FROM recordings ORDER BY rowid DESC LIMIT 1",null)) {
            return header.moveToFirst() ? read(header.getString(0)) : null;
        }
    }

    InspectorRecording.Capture read(String id) throws JSONException, IOException {
        InspectorRecording.Capture capture = new InspectorRecording.Capture(id);
        int count;
        try (Cursor header = database.rawQuery("SELECT name,entries FROM recordings WHERE id=?",new String[]{id})) {
            if (!header.moveToFirst()) throw new IOException("Missing recording");
            capture.name = header.getString(0);
            count = header.getInt(1);
        }
        final int[] index = {0};
        visit(id,event -> {
            if (index[0]++==0 && event.kind!=Kind.OPEN) throw new IOException("Missing start");
            capture.restore(event);
        });
        if (count == 0 || count != index[0]) throw new IOException("Incomplete recording journal");
        return capture;
    }

    void verify(InspectorRecordingIndex index) throws IOException {
        try (Cursor header=database.rawQuery("SELECT entries FROM recordings WHERE id=?",new String[]{index.id})) {
            if (!header.moveToFirst() || header.getInt(0)!=index.count()) throw new IOException("Recording changed");
        }
    }

    private Record report(String id,int ordinal,boolean requireSettings) throws JSONException, IOException {
        try (Cursor c=database.rawQuery("SELECT payload,inherited FROM events WHERE recording=? AND ordinal=? AND kind='REPORT'",
                new String[]{id,Integer.toString(ordinal)})) {
            if (!c.moveToFirst() || c.isNull(0) || (requireSettings && c.getInt(1)!=0))
                throw new IOException("Missing recording observation or configuration");
            return Record.parse(c.getString(0));
        }
    }

    Record observation(InspectorRecordingIndex index,int number,String expected) throws JSONException, IOException {
        InspectorRecordingIndex.Address address=index.address(number);
        Record row=report(index.id,address.ordinal,address.ordinal==address.settings);
        if (!row.id.equals(expected)) throw new IOException("Recording observation changed");
        if (address.ordinal==address.settings) return row;
        Record settings=report(index.id,address.settings,true);
        return new Record(row.id,row.receivedAtMs,row.outcome,row.fields,settings.arguments,settings.actual);
    }

    interface Visitor { void accept(Event event) throws IOException; }

    void visit(String id, Visitor visitor) throws JSONException, IOException {
        Record previous=null;
        try (Cursor c=database.rawQuery("SELECT ordinal,kind,wall,active,payload,recovered,inherited FROM events " +
                "WHERE recording=? ORDER BY ordinal",new String[]{id})) {
            int number=0;
            while (c.moveToNext()) {
                if (c.getInt(0)!=++number) throw new IOException("Missing event");
                Kind kind=Kind.valueOf(c.getString(1));
                Record row=c.isNull(4) ? null : Record.parse(c.getString(4));
                if (kind==Kind.REPORT) {
                    if (row==null) throw new IOException("Missing observation");
                    if (c.getInt(6)!=0) {
                        if (previous==null) throw new IOException("Missing configuration");
                        row = new Record(row.id,row.receivedAtMs,row.outcome,row.fields,previous.arguments,previous.actual);
                    }
                    previous=row;
                }
                visitor.accept(new Event(kind,c.getLong(2),c.getLong(3),row,c.getInt(5)!=0));
            }
        }
    }

    @Override public void close() { database.close(); }
}
