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

    enum Change { PROMOTE, UNPIN, RESTORE }

    void change(Item item,Change action,String active) throws IOException {
        if(item.pinPosition<=0) throw new IllegalArgumentException("Missing pin position");
        mutate(item.id,item.saved==null,active,()->{
            String table=schema(item.saved==null)+"home_pins";
            String[] position={Long.toString(item.pinPosition)};
            if(action==Change.RESTORE) {
                for(boolean live:new boolean[]{true,false}) {
                    if(exists(db,live) && DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+
                            schema(live)+"home_pins WHERE position=?",position)!=0)
                        throw new IOException("Pin order changed");
                }
                db.execSQL("INSERT INTO "+table+"(position,target) VALUES(?,?)",new Object[]{item.pinPosition,item.id});
            } else {
                // Compare both fields. A stale row must not remove a newer pin for the same archive.
                if(db.delete(table,"target=? AND position=?",new String[]{item.id,position[0]})!=1)
                    throw new IOException("Pin no longer available at this position");
                if(action==Change.PROMOTE) add(db,item.id,item.saved==null);
            }
        });
    }

    void set(String id,boolean recording,boolean pin,String active) throws IOException {
        mutate(id,recording,active,()->{
            if(pin) add(db,id,recording);
            else remove(db,id,recording);
        });
    }

    private interface Write { void execute() throws IOException; }
    private void mutate(String id,boolean recording,String active,Write write) throws IOException {
        if(recording && id.equals(active)) throw new IOException("Recording still active");
        snapshots.attach();
        db.beginTransaction();
        try {
            if(DatabaseUtils.longForQuery(db,"SELECT count(*) FROM "+(recording?"recordings":"saved.files")+
                    " WHERE id=?",new String[]{id})!=1) throw new FileNotFoundException("Archive entry unavailable");
            write.execute();
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }

    static final class Page {
        final int index,pages,total;
        final List<Item> items=new ArrayList<>();
        Page(int page,int total) {
            this.total=total;
            pages=total==0 ? 0 : Math.max(1,total/2);
            index=Math.max(0,Math.min(page,pages-1));
        }
    }

    Page page(int page,String active) throws IOException {
        return read(page,active,null,2);
    }

    // Home has one stable lead and two neighbours. The sheet reads larger slices of the same order.
    Page read(int page,String active,Item anchor,int neighbours) throws IOException {
        snapshots.attach();
        String refs="";
        boolean recordings=exists(db,true);
        if(recordings) refs="SELECT position,target,1 AS recording FROM main.home_pins WHERE target<>?";
        if(exists(db,false)) refs+=(refs.isEmpty() ? "" : " UNION ALL ")+
                "SELECT position,target,0 AS recording FROM saved.home_pins";
        if(refs.isEmpty()) return new Page(0,0);
        String[] args=recordings ? new String[]{active==null?"":active}:null;
        int count=(int)DatabaseUtils.longForQuery(db,"SELECT count(*) FROM ("+refs+")",args);
        if(count==0) return new Page(0,0);
        if(anchor!=null && pinned(anchor.id,anchor.saved==null)) {
            long position=DatabaseUtils.longForQuery(db,"SELECT position FROM "+schema(anchor.saved==null)
                    +"home_pins WHERE target=?",new String[]{anchor.id});
            long before=DatabaseUtils.longForQuery(db,"SELECT count(*) FROM ("+refs+") WHERE position>"+position,args);
            page=(int)Math.max(0,before-1)/2;
        }
        Page result=new Page(page,count);
        String ordered=refs+" ORDER BY position DESC";
        readHeaders(ordered+" LIMIT 1",args,result);
        readHeaders(ordered+" LIMIT "+neighbours+" OFFSET "+(1+result.index*2),args,result);
        distinguishSnapshots(result);
        return result;
    }

    private void readHeaders(String sqlRows,String[] args,Page result) throws IOException {
        try(Cursor pins=db.rawQuery(sqlRows,args)) {
            while(pins.moveToNext()) {
                boolean recording=pins.getInt(2)!=0;
                String sql=recording ? "SELECT id,started,updated,active,name,state,entries,NULL FROM recordings WHERE id=?"
                        : "SELECT id,started,stored,0,name,NULL,entries,summary FROM saved.files WHERE id=?";
                try(Cursor row=db.rawQuery(sql,new String[]{pins.getString(1)})) {
                    if(!row.moveToFirst()) throw new FileNotFoundException("Archive entry unavailable");
                    Item item=new Item(row);
                    item.pinned=true;
                    item.pinPosition=pins.getLong(0);
                    result.items.add(item);
                }
            }
        }
    }

    // Compare the displayed start second and count across page boundaries without decoding payloads.
    private void distinguishSnapshots(Page result) {
        List<Item> requests=new ArrayList<>();
        for(Item item:result.items) if(item.saved!=null && item.saved.request) requests.add(item);
        if(requests.isEmpty() || result.total<2) return;
        String sql="SELECT f.started/1000,f.entries,f.stored FROM saved.home_pins p CROSS JOIN saved.files f "+
                "WHERE f.id=p.target AND f.section="+InspectorSavedHistory.Section.REQUESTS.code;
        try(Cursor rows=db.rawQuery(sql,null)) {
            while(rows.moveToNext()) {
                long started=rows.getLong(0),stored=rows.getLong(2);
                int count=rows.getInt(1);
                for(Item item:requests) if(item.started/1000==started && item.entries==count && item.updated!=stored) {
                    item.showSavedTime=true;
                    if(stored/1000==item.updated/1000) item.showMilliseconds=true;
                }
            }
        }
    }
}
