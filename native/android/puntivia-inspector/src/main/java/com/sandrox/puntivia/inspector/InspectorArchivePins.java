package com.sandrox.puntivia.inspector;

import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;

/** Home links stay in the file that owns their target. Never duplicate the journal or snapshot. */
final class InspectorArchivePins {
    private final SQLiteDatabase db;
    private final InspectorSavedStore snapshots;

    InspectorArchivePins(SQLiteDatabase db,InspectorSavedStore snapshots) {
        this.db=db;
        this.snapshots=snapshots;
    }

    private static String schema(boolean recording) { return recording ? "main." : "saved."; }

    // Do not allocate even an empty index when opening an older full store.
    static boolean exists(SQLiteDatabase db,boolean recording) {
        return DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+schema(recording)
                +"sqlite_master WHERE type='table' AND name='home_pins'",null)>0;
    }

    static boolean contains(SQLiteDatabase db,String id,boolean recording) {
        return DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+schema(recording)
                +"home_pins WHERE target=?",new String[]{id})>0;
    }

    boolean pinned(String id,boolean recording) {
        if(!recording) snapshots.attach();
        return exists(db,recording) && contains(db,id,recording);
    }

    void mark(List<Item> items) {
        if(items.isEmpty()) return;
        boolean records=exists(db,true),files=exists(db,false);
        for(Item item:items) if(item.saved==null ? records : files)
            item.pinned=contains(db,item.id,item.saved==null);
    }

    static void remove(SQLiteDatabase db,String id,boolean recording) {
        if(exists(db,recording)) db.delete(schema(recording)+"home_pins","target=?",new String[]{id});
    }

    private static long latest(SQLiteDatabase db,boolean recording) {
        return exists(db,recording) ? DatabaseUtils.longForQuery(db,"SELECT coalesce(max(position),0) FROM "
                +schema(recording)+"home_pins",null) : 0;
    }

    // Inside the same transaction as the target write, including reuse of an identical copy.
    static void add(SQLiteDatabase db,String id,boolean recording) {
        String table=schema(recording)+"home_pins";
        db.execSQL("CREATE TABLE IF NOT EXISTS "+table+"(position INTEGER PRIMARY KEY,target TEXT NOT NULL UNIQUE)");
        if(contains(db,id,recording)) return;
        long position=Math.addExact(Math.max(latest(db,true),latest(db,false)),1L);
        db.execSQL("INSERT INTO "+table+"(position,target) VALUES(?,?)",new Object[]{position,id});
    }

    void set(String id,boolean recording,boolean pin,String active) throws IOException {
        if(recording && id.equals(active)) throw new IOException("Recording still active");
        snapshots.attach();
        db.beginTransaction();
        try {
            if(DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+(recording?"recordings":"saved.files")+
                    " WHERE id=?",new String[]{id})!=1) throw new FileNotFoundException("Archive entry unavailable");
            if(pin) add(db,id,recording);
            else remove(db,id,recording);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static final class Page {
        final int index,pages,total;
        final List<Item> items=new ArrayList<>();
        Page(int page,int total) {
            this.total=total;
            pages=(total+2)/3;
            index=Math.max(0,Math.min(page,pages-1));
        }
    }

    // Page over references before decoding headers. No observations or track geometry are scanned.
    Page page(int page,String active) throws IOException {
        snapshots.attach();
        String refs="";
        boolean recordings=exists(db,true);
        if(recordings) refs="SELECT position,target,1 AS recording FROM main.home_pins WHERE target<>?";
        if(exists(db,false)) refs+=(refs.isEmpty() ? "" : " UNION ALL ")+
                "SELECT position,target,0 AS recording FROM saved.home_pins";
        if(refs.isEmpty()) return new Page(0,0);
        String[] args=recordings ? new String[]{active==null?"":active}:null;
        int count=(int)DatabaseUtils.longForQuery(db,"SELECT count(*) FROM ("+refs+")",args);
        Page result=new Page(page,count);
        try(Cursor pins=db.rawQuery(refs+" ORDER BY position DESC LIMIT 3 OFFSET "+result.index*3,args)) {
            while(pins.moveToNext()) {
                boolean recording=pins.getInt(2)!=0;
                String sql=recording ? "SELECT id,started,updated,active,name,state,entries,NULL FROM recordings WHERE id=?"
                        : "SELECT id,started,stored,0,name,NULL,entries,summary FROM saved.files WHERE id=?";
                try(Cursor row=db.rawQuery(sql,new String[]{pins.getString(1)})) {
                    if(!row.moveToFirst()) throw new FileNotFoundException("Archive entry unavailable");
                    Item item=new Item(row);
                    item.pinned=true;
                    result.items.add(item);
                }
            }
        }
        return result;
    }
}
