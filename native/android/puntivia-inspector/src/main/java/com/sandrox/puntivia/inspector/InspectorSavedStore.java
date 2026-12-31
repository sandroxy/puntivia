package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteStatement;
import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.io.*;
import java.util.*;
import org.json.JSONException;

/** The recorder worker owns both files. A full snapshot store cannot use the recorder's reserved pages. */
final class InspectorSavedStore {
    static final long CAPACITY=64L*1024*1024;
    private final SQLiteDatabase db;
    private final String path;
    private boolean attached;

    InspectorSavedStore(SQLiteDatabase db,File file) {
        this.db=db;
        path=file==null ? ":memory:" : file.getPath()+".saved";
    }

    void attach() {
        if(attached) return;
        db.execSQL("ATTACH DATABASE ? AS saved",new Object[]{path});
        try {
            db.execSQL("PRAGMA saved.auto_vacuum=INCREMENTAL");
            long size=DatabaseUtils.longForQuery(db,"PRAGMA saved.page_size",null);
            DatabaseUtils.longForQuery(db,"PRAGMA saved.max_page_count="+(CAPACITY/size),null);
            db.execSQL("CREATE TABLE IF NOT EXISTS saved.files(id TEXT PRIMARY KEY,source TEXT NOT NULL,"
                    +"section INTEGER NOT NULL,started INTEGER NOT NULL,stored INTEGER NOT NULL,name TEXT,"
                    +"entries INTEGER NOT NULL,summary TEXT NOT NULL,root TEXT NOT NULL,shared TEXT NOT NULL,events INTEGER NOT NULL)");
            db.execSQL("CREATE INDEX IF NOT EXISTS saved.source ON files(source)");
            db.execSQL("CREATE TABLE IF NOT EXISTS saved.receipts(file TEXT NOT NULL,ordinal INTEGER NOT NULL,"
                    +"payload TEXT NOT NULL,PRIMARY KEY(file,ordinal))");
            attached=true;
        } catch(RuntimeException error) {
            db.execSQL("DETACH DATABASE saved");
            throw error;
        }
    }

    long usage() {
        attach();
        return (DatabaseUtils.longForQuery(db,"PRAGMA saved.page_count",null) -
                DatabaseUtils.longForQuery(db,"PRAGMA saved.freelist_count",null)) *
                DatabaseUtils.longForQuery(db,"PRAGMA saved.page_size",null);
    }

    static final class Result {
        final String id;
        final boolean created;
        Result(String id,boolean created) { this.id=id; this.created=created; }
    }

    // Negative ordinals hold attempt events, never player samples. One payload per row keeps reads bounded.
    private boolean matches(String id,InspectorSavedHistory.Batch batch) throws IOException,JSONException {
        try(Cursor c=db.rawQuery("SELECT ordinal,payload FROM saved.receipts WHERE file=? ORDER BY ordinal",new String[]{id})) {
            for(int i=-batch.events.size();i<=batch.reports.size();i++) {
                if(i==0) continue;
                if(!c.moveToNext() || c.getInt(0)!=i) throw new IOException("Incomplete snapshot");
                String payload=i<0 ? batch.events.get(batch.events.size()+i).json() : batch.reports.get(i-1);
                if(!payload.equals(c.getString(1))) return false;
            }
            if(c.moveToNext()) throw new IOException("Unexpected snapshot rows");
            return true;
        }
    }

    Result save(InspectorSavedHistory.Batch batch,String name) throws IOException,JSONException {
        attach();
        Record row=batch.draft.record;
        String root=row.json(), shared=String.join("\n",batch.shared), summary=batch.draft.summary.json();
        int count=batch.reports.size(), events=batch.events.size();
        if(count!=batch.draft.summary.count) throw new IOException("Incomplete snapshot");
        db.beginTransaction();
        try {
            try(Cursor c=db.rawQuery("SELECT id,root,summary,shared FROM saved.files WHERE source=? AND entries=? AND events=?",
                    new String[]{row.id,Integer.toString(count),Integer.toString(events)})) {
                while(c.moveToNext()) {
                    String id=c.getString(0);
                    if(root.equals(c.getString(1)) && summary.equals(c.getString(2)) && shared.equals(c.getString(3))
                            && matches(id,batch)) {
                        db.setTransactionSuccessful();
                        return new Result(id,false);
                    }
                }
            }
            String id=UUID.randomUUID().toString();
            int section=(row.isRequest() ? InspectorSavedHistory.Section.REQUESTS : InspectorSavedHistory.Section.RECEIPTS).code;
            db.execSQL("INSERT INTO saved.files VALUES(?,?,?,?,?,NULLIF(?,''),?,?,?,?,?)",
                    new Object[]{id,row.id,section,row.receivedAtMs,System.currentTimeMillis(),name.trim(),count,summary,root,shared,events});
            try(SQLiteStatement insert=db.compileStatement("INSERT INTO saved.receipts VALUES(?,?,?)")) {
                insert.bindString(1,id);
                for(int i=-events;i<=count;i++) {
                    if(i==0) continue;
                    insert.bindLong(2,i);
                    insert.bindString(3,i<0 ? batch.events.get(events+i).json() : batch.reports.get(i-1));
                    insert.executeInsert();
                }
            }
            db.setTransactionSuccessful();
            return new Result(id,true);
        } finally { db.endTransaction(); }
    }

    InspectorSavedHistory read(InspectorRecordingArchive.Item item) throws IOException,JSONException {
        attach();
        Record root;
        int eventCount;
        Set<String> shared=new HashSet<>();
        try(Cursor c=db.rawQuery("SELECT root,shared,events FROM saved.files WHERE id=? AND entries=?",
                new String[]{item.id,Integer.toString(item.entries)})) {
            if(!c.moveToFirst()) throw new FileNotFoundException("Snapshot is unavailable");
            root=Record.parse(c.getString(0));
            eventCount=c.getInt(2);
            if(!c.getString(1).isEmpty()) Collections.addAll(shared,c.getString(1).split("\n"));
        }
        if(item.saved==null || root.isRequest()!=item.saved.request || item.saved.count!=item.entries)
            throw new IOException("Inconsistent snapshot");
        List<Record> events=new ArrayList<>();
        InspectorTrack.Reader reader=new InspectorTrack.Reader(Math.max(1,item.entries));
        try(Cursor c=db.rawQuery("SELECT ordinal,payload FROM saved.receipts WHERE file=? ORDER BY ordinal",new String[]{item.id})) {
            for(int i=-eventCount;i<=item.entries;i++) {
                if(i==0) continue;
                if(!c.moveToNext() || c.getInt(0)!=i) throw new IOException("Incomplete snapshot");
                Record r=Record.parse(c.getString(1));
                if(i<0) events.add(r); else reader.accept(r);
            }
            if(c.moveToNext()) throw new IOException("Unexpected snapshot rows");
        }
        return new InspectorSavedHistory(item,root,events,shared,item.entries==0 ? null : reader.finish());
    }

    Record report(String id,int number,String expected) throws IOException,JSONException {
        attach();
        try(Cursor c=db.rawQuery("SELECT payload FROM saved.receipts WHERE file=? AND ordinal=? AND ordinal>0",
                new String[]{id,Integer.toString(number)})) {
            if(!c.moveToFirst()) throw new IOException("Missing saved report");
            Record result=Record.parse(c.getString(0));
            if(!expected.equals(result.id)) throw new IOException("Saved report identity changed");
            return result;
        }
    }

    void delete(String id) throws IOException {
        attach();
        db.beginTransaction();
        try {
            if(db.delete("saved.files","id=?",new String[]{id})!=1) throw new IOException("Missing snapshot");
            db.delete("saved.receipts","file=?",new String[]{id});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
}
