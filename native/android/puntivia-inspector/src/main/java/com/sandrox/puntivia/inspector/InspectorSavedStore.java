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
        return save(batch,name,System.currentTimeMillis(),false);
    }

    Result save(InspectorSavedHistory.Batch batch,String name,long stored) throws IOException,JSONException {
        return save(batch,name,stored,false);
    }

    String matching(InspectorSavedHistory.Batch batch) throws IOException,JSONException {
        attach();
        Record row=batch.draft.record;
        String root=row.json(), shared=String.join("\n",batch.shared), summary=batch.draft.summary.json();
        int count=batch.reports.size(), events=batch.events.size();
        if(count!=batch.draft.summary.count) throw new IOException("Incomplete snapshot");
        try(Cursor c=db.rawQuery("SELECT id,root,summary,shared FROM saved.files WHERE source=? AND entries=? AND events=?",
                new String[]{row.id,Integer.toString(count),Integer.toString(events)})) {
            while(c.moveToNext()) {
                String id=c.getString(0);
                if(root.equals(c.getString(1)) && summary.equals(c.getString(2)) && shared.equals(c.getString(3))
                        && matches(id,batch)) return id;
            }
        }
        return null;
    }

    Result save(InspectorSavedHistory.Batch batch,String name,long stored,boolean pin) throws IOException,JSONException {
        return save(batch,name,stored,pin,null);
    }

    Result saveMarked(InspectorSavedHistory.Batch batch,InspectorReviewMark mark,String title)
            throws IOException,JSONException,InspectorHistoryDatabase.ReceiptsChanged {
        List<String> ids=batch.draft.evidence==null ? Collections.emptyList() : batch.draft.evidence.identities;
        if(mark.first<1 || mark.last<mark.first || mark.last>ids.size() ||
                mark.period!=null || mark.trial!=null && (mark.trial.report<mark.first || mark.trial.report>mark.last ||
                !mark.trial.identity.equals(ids.get(mark.trial.report-1))) ||
                !mark.startID.equals(ids.get(mark.first-1)) || !mark.endID.equals(ids.get(mark.last-1)))
            throw new InspectorHistoryDatabase.ReceiptsChanged();
        InspectorReviewMark named=new InspectorReviewMark(mark.id,mark.reading,mark.first,mark.last,
                mark.startID,mark.endID,mark.frame,title,null,mark.trial);
        return save(batch,"",System.currentTimeMillis(),false,named);
    }

    private Result save(InspectorSavedHistory.Batch batch,String name,long stored,boolean pin,InspectorReviewMark mark)
            throws IOException,JSONException {
        attach();
        db.beginTransaction();
        try {
            String existing=matching(batch);
            String id=existing!=null ? existing : insert(batch,name,stored);
            if(pin) InspectorArchivePins.add(db,id,false);
            if(mark!=null) InspectorReviewMarks.insert(db,new InspectorReviewMark.Target(id,false),mark,mark.name);
            db.setTransactionSuccessful();
            return new Result(id,existing==null);
        } finally { db.endTransaction(); }
    }

    private String insert(InspectorSavedHistory.Batch batch,String name,long stored) throws JSONException {
        Record row=batch.draft.record;
        String root=row.json(), shared=String.join("\n",batch.shared), summary=batch.draft.summary.json();
        int count=batch.reports.size(), events=batch.events.size();
        String id=UUID.randomUUID().toString();
        int section=(row.isRequest() ? InspectorSavedHistory.Section.REQUESTS : InspectorSavedHistory.Section.RECEIPTS).code;
        db.execSQL("INSERT INTO saved.files VALUES(?,?,?,?,?,NULLIF(?,''),?,?,?,?,?)",
                new Object[]{id,row.id,section,row.receivedAtMs,stored,name.trim(),count,summary,root,shared,events});
        try(SQLiteStatement insert=db.compileStatement("INSERT INTO saved.receipts VALUES(?,?,?)")) {
            insert.bindString(1,id);
            for(int i=-events;i<=count;i++) {
                if(i==0) continue;
                insert.bindLong(2,i);
                insert.bindString(3,i<0 ? batch.events.get(events+i).json() : batch.reports.get(i-1));
                insert.executeInsert();
            }
        }
        return id;
    }

    void rename(String id,String name) throws IOException {
        attach();
        try(SQLiteStatement change=db.compileStatement("UPDATE saved.files SET name=NULLIF(?,'') WHERE id=?")) {
            change.bindString(1,name.trim());
            change.bindString(2,id);
            if(change.executeUpdateDelete()!=1) throw new FileNotFoundException("Snapshot is unavailable");
        }
    }

    List<InspectorRecordingArchive.Item> related(Record row) {
        attach();
        int section=(row.isRequest() ? InspectorSavedHistory.Section.REQUESTS : InspectorSavedHistory.Section.RECEIPTS).code;
        List<InspectorRecordingArchive.Item> files=new ArrayList<>();
        try(Cursor c=db.rawQuery("SELECT id,started,stored,0,name,NULL,entries,summary FROM saved.files "
                +"WHERE source=? AND section=? ORDER BY stored DESC,rowid DESC",new String[]{row.id,String.valueOf(section)})) {
            while(c.moveToNext()) files.add(new InspectorRecordingArchive.Item(c));
        }
        if(InspectorArchivePins.exists(db,false)) {
            for(InspectorRecordingArchive.Item item:files) item.pinned=InspectorArchivePins.contains(db,item.id,false);
        }
        return files;
    }

    // Only the visible page is projected. Anonymous ticks never consult today's journal.
    List<InspectorSnapshotTimeline> timelines(List<InspectorRecordingArchive.Item> files) throws IOException,JSONException {
        attach();
        long start=Long.MAX_VALUE,end=Long.MIN_VALUE;
        List<List<InspectorRequestEvidence.Receipt>> groups=new ArrayList<>();
        for(InspectorRecordingArchive.Item item:files) {
            start=Math.min(start,item.started);
            end=Math.max(end,item.saved.end==null ? item.started : Math.max(item.started,item.saved.end));
            List<InspectorRequestEvidence.Receipt> reports=new ArrayList<>();
            try(Cursor c=db.rawQuery("SELECT ordinal,payload FROM saved.receipts WHERE file=? AND ordinal>0 ORDER BY ordinal",
                    new String[]{item.id})) {
                while(c.moveToNext()) {
                    if(c.getInt(0)!=reports.size()+1) throw new IOException("Invalid snapshot ordinal");
                    org.json.JSONObject row=new org.json.JSONObject(c.getString(1));
                    long time=row.getLong("receivedAtMs");
                    start=Math.min(start,time);
                    end=Math.max(end,time);
                    reports.add(new InspectorRequestEvidence.Receipt(time,Record.observationCategory(row.getString("outcome")),false,false));
                }
            }
            if(reports.size()!=item.entries) throw new IOException("Incomplete snapshot");
            groups.add(reports);
        }
        List<InspectorSnapshotTimeline> result=new ArrayList<>();
        for(int i=0;i<files.size();i++) result.add(new InspectorSnapshotTimeline(files.get(i),groups.get(i),start,end));
        return result;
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
        Map<String,List<Record>> restarts=new HashMap<>();
        Record previous=null;
        InspectorTrack.Reader reader=new InspectorTrack.Reader(Math.max(1,item.entries));
        try(Cursor c=db.rawQuery("SELECT ordinal,payload FROM saved.receipts WHERE file=? ORDER BY ordinal",new String[]{item.id})) {
            for(int i=-eventCount;i<=item.entries;i++) {
                if(i==0) continue;
                if(!c.moveToNext() || c.getInt(0)!=i) throw new IOException("Incomplete snapshot");
                Record r=Record.parse(c.getString(1));
                if(i<0) {
                    events.add(r);
                    if("recoveryRestart".equals(r.outcome))
                        restarts.computeIfAbsent(InspectorServiceRun.eventKey(r),k->new ArrayList<>()).add(r);
                    continue;
                }
                String key=InspectorServiceRun.recoveryKey(previous,r);
                boolean recovered=false;
                if(key!=null) for(Record event:restarts.getOrDefault(key,Collections.emptyList())) {
                    if(InspectorServiceRun.confirmsRecovery(key,event,previous,r)) { recovered=true; break; }
                }
                reader.accept(r,recovered);
                previous=r;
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
            InspectorArchivePins.remove(db,id,false);
            InspectorReviewMarks.clear(db,id,false);
            db.delete("saved.receipts","file=?",new String[]{id});
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
}
