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
    enum Kind { OPEN, REPORT, PAUSE, BACKGROUND, FAILURE, FULL, END }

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

    InspectorRecordingArchive(File file, long bytes) throws IOException {
        if (file != null && !file.getParentFile().isDirectory() && !file.getParentFile().mkdirs())
            throw new IOException("Cannot create recording directory");
        database = file == null ? SQLiteDatabase.create(null) : SQLiteDatabase.openOrCreateDatabase(file,null);
        try {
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

    void append(String id, List<Event> batch) throws JSONException {
        if (batch.isEmpty()) return;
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
            database.setTransactionSuccessful();
        } finally { database.endTransaction(); }
        lastReport = previous;
        lastID = id;
    }

    void rename(String id, String name) {
        try (SQLiteStatement write = database.compileStatement("UPDATE recordings SET name=? WHERE id=?")) {
            write.bindString(1,name);
            write.bindString(2,id);
            if (write.executeUpdateDelete()!=1) throw new IllegalStateException("Missing recording");
        }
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
