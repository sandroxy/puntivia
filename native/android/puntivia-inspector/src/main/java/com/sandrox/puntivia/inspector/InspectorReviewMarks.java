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

    static void clear(SQLiteDatabase db,String id,boolean recording) {
        String file=recording ? "main." : "saved.";
        if(exists(db,file)) db.delete(file+"review_marks","target=?",new String[]{id});
    }

    List<InspectorReviewMark> read(Target target) throws IOException {
        if(!target.recording) snapshots.attach();
        String file=target.recording ? "main." : "saved.";
        List<InspectorReviewMark> items=new ArrayList<>();
        if(!exists(db,file)) return items;
        String sql="SELECT id,reading,first,last,start_id,end_id,frame,name FROM "+file+
                "review_marks WHERE target=? ORDER BY first,last,rowid";
        try(Cursor c=db.rawQuery(sql,new String[]{target.id})) {
            while(c.moveToNext()) {
                InspectorReviewMark.Reading reading;
                try { reading=InspectorReviewMark.Reading.valueOf(c.getString(1)); }
                catch(IllegalArgumentException e) { throw new IOException("Unrecognized review mark",e); }
                items.add(new InspectorReviewMark(c.getString(0),reading,c.getInt(2),c.getInt(3),
                        c.getString(4),c.getString(5),c.getLong(6),c.getString(7)));
            }
        }
        return items;
    }

    /** The caller owns the transaction, including the snapshot when it is new. */
    static void insert(SQLiteDatabase db,Target target,InspectorReviewMark mark,String name) {
        String table=(target.recording ? "main." : "saved.")+"review_marks";
        db.execSQL("CREATE TABLE IF NOT EXISTS "+table+"(target TEXT NOT NULL,id TEXT PRIMARY KEY,"+
                "reading TEXT NOT NULL,first INTEGER NOT NULL,last INTEGER NOT NULL,start_id TEXT NOT NULL,"+
                "end_id TEXT NOT NULL,frame INTEGER NOT NULL,name TEXT NOT NULL,UNIQUE(target,first,last,reading,frame))");
        db.execSQL("INSERT INTO "+table+" VALUES(?,?,?,?,?,?,?,?,?)",new Object[]{target.id,mark.id,mark.reading.name(),
                mark.first,mark.last,mark.startID,mark.endID,mark.frame,name.trim()});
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
                if(name==null) db.execSQL("DELETE FROM "+table+where,new Object[]{target.id,previous.id,previous.name});
                else db.execSQL("UPDATE "+table+" SET name=?"+where,new Object[]{name.trim(),target.id,previous.id,previous.name});
                if(DatabaseUtils.longForQuery(db,"SELECT changes()",null)!=1) throw new IOException("Review mark changed");
            }
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
}
