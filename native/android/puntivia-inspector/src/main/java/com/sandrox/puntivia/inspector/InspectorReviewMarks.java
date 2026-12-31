package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import com.sandrox.puntivia.inspector.InspectorReviewMark.Target;

/** Marks share the archive file, quota and deletion transaction of the original material. */
final class InspectorReviewMarks {
    private final SQLiteDatabase db;
    private final InspectorSavedStore snapshots;

    InspectorReviewMarks(SQLiteDatabase db,InspectorSavedStore snapshots) {
        this.db=db;
        this.snapshots=snapshots;
    }

    private static boolean exists(SQLiteDatabase db,String file) {
        return DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+file+
                "sqlite_master WHERE type='table' AND name='review_marks'",null)>0;
    }

    private static boolean hasTrial(SQLiteDatabase db,String file) {
        try(Cursor fields=db.rawQuery("PRAGMA "+file+"table_info(review_marks)",null)) {
            while(fields.moveToNext()) if("trial".equals(fields.getString(1))) return true;
        }
        return false;
    }

    static void clear(SQLiteDatabase db,String id,boolean recording) {
        String file=recording ? "main." : "saved.";
        if(exists(db,file)) db.delete(file+"review_marks","target=?",new String[]{id});
    }

    List<InspectorReviewMark> read(Target target) throws IOException { return read(target,null); }

    List<InspectorReviewMark> read(Target target,String id) throws IOException {
        if(!target.recording) snapshots.attach();
        String file=target.recording ? "main." : "saved.";
        List<InspectorReviewMark> items=new ArrayList<>();
        if(!exists(db,file)) return items;
        String sql="SELECT id,reading,first,last,start_id,end_id,frame,name,"+
                (hasTrial(db,file) ? "trial" : "NULL")+" FROM "+file+
                "review_marks WHERE target=?"+(id==null ? " ORDER BY first,last,rowid" : " AND id=?");
        try(Cursor c=db.rawQuery(sql,id==null ? new String[]{target.id} : new String[]{target.id,id})) {
            while(c.moveToNext()) {
                InspectorReviewMark.Reading reading;
                InspectorPeriodKey period;
                try {
                    String[] key=c.getString(1).split("/",2);
                    reading=InspectorReviewMark.Reading.valueOf(key[0].split("@",2)[0]);
                    period=key.length==1 ? null : InspectorPeriodKey.parse(key[1]);
                    if(period!=null && !target.recording || period==null && reading==InspectorReviewMark.Reading.PERIOD)
                        throw new IOException("Invalid recording interval");
                }
                catch(IllegalArgumentException e) { throw new IOException("Unrecognized review mark",e); }
                InspectorTrial trial=c.isNull(8) ? null : InspectorTrial.decode(c.getString(8));
                InspectorReviewMark item=new InspectorReviewMark(c.getString(0),reading,c.getInt(2),c.getInt(3),
                        c.getString(4),c.getString(5),c.getLong(6),c.getString(7),period,trial);
                if(!item.readingKey().equals(c.getString(1)) ||
                        (reading==InspectorReviewMark.Reading.LINE || reading==InspectorReviewMark.Reading.RULES)!=(trial!=null))
                    throw new IOException("Invalid trial identity");
                items.add(item);
            }
        }
        if(target.recording) items.sort(java.util.Comparator.comparingLong(InspectorReviewMark::receiptOffset)
                .thenComparingLong(item->item.reading==InspectorReviewMark.Reading.PERIOD ? item.period.start : Long.MAX_VALUE));
        return items;
    }

    /** The caller owns the transaction, including the snapshot when it is new. */
    static void insert(SQLiteDatabase db,Target target,InspectorReviewMark mark,String name) {
        if(!target.recording && mark.period!=null) throw new IllegalArgumentException("Unexpected recording interval");
        String table=(target.recording ? "main." : "saved.")+"review_marks";
        db.execSQL("CREATE TABLE IF NOT EXISTS "+table+"(target TEXT NOT NULL,id TEXT PRIMARY KEY,"+
                "reading TEXT NOT NULL,first INTEGER NOT NULL,last INTEGER NOT NULL,start_id TEXT NOT NULL,"+
                "end_id TEXT NOT NULL,frame INTEGER NOT NULL,name TEXT NOT NULL,UNIQUE(target,first,last,reading,frame))");
        String fields="target,id,reading,first,last,start_id,end_id,frame,name";
        if(mark.trial!=null && !hasTrial(db,target.recording ? "main." : "saved."))
            db.execSQL("ALTER TABLE "+table+" ADD COLUMN trial TEXT");
        Object[] args={target.id,mark.id,mark.readingKey(),mark.first,mark.last,mark.startID,mark.endID,mark.frame,name.trim()};
        if(mark.trial!=null) {
            args=java.util.Arrays.copyOf(args,10);
            args[9]=mark.trial.encode();
            fields+=",trial";
        }
        db.execSQL("INSERT INTO "+table+"("+fields+") VALUES(?,?,?,?,?,?,?,?,?"+(mark.trial==null ? "" : ",?")+")",args);
    }

    void edit(Target target,InspectorReviewMark mark,InspectorReviewMark previous,String name,String active) throws IOException {
        if(target.recording && target.id.equals(active)) throw new IOException("Recording still active");
        if(!target.recording) snapshots.attach();
        String file=target.recording ? "main." : "saved.",table=file+"review_marks";
        db.beginTransaction();
        try {
            if(DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+(target.recording ? "recordings" : "saved.files")+
                    " WHERE id=?",new String[]{target.id})!=1) throw new FileNotFoundException("Archive entry unavailable");
            if(previous==null) {
                if(name==null) throw new FileNotFoundException("Review mark unavailable");
                insert(db,target,mark,name);
            } else {
                // Compare the old name as well. A stale editor must not replace a newer edit or deletion.
                if(!mark.matches(previous) || !exists(db,file)) throw new FileNotFoundException("Review mark unavailable");
                String where=" WHERE target=? AND id=? AND name=?";
                if(name==null) {
                    InspectorArchivePins.clearFocus(db,target.id,target.recording,previous.id);
                    db.execSQL("DELETE FROM "+table+where,new Object[]{target.id,previous.id,previous.name});
                }
                else db.execSQL("UPDATE "+table+" SET name=?"+where,new Object[]{name.trim(),target.id,previous.id,previous.name});
                if(DatabaseUtils.longForQuery(db,"SELECT changes()",null)!=1) throw new IOException("Review mark changed");
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
}
