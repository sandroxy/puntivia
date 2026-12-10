package com.sandrox.puntivia.inspector;

import android.content.*;
import android.database.Cursor;
import android.database.sqlite.*;
import android.os.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Bounded append journal. A single worker owns SQL, replay and pagination. */
final class InspectorFenceJournal implements AutoCloseable {
    static final class Page {
        final List<InspectorFenceRun> rows=new ArrayList<>();
        final Map<String,InspectorFenceRegion> regions=new HashMap<>();
        final List<InspectorFenceProjection.Event> details=new ArrayList<>();
        final List<InspectorFenceProjection.Record> visits=new ArrayList<>();
        final List<HistoryRegion> archive=new ArrayList<>();
        boolean more;
        int total;
        InspectorFenceRun selected;
    }
    static final class HistoryRegion {
        final String id;
        final InspectorFenceRegion snapshot;
        final long updated;
        int count=1;
        HistoryRegion(InspectorFenceRun run,InspectorFenceRegion snapshot){id=run.region;this.snapshot=snapshot;updated=run.updated;}
    }
    private final SQLiteOpenHelper database;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private InspectorFenceProjection projection;
    private final Map<String,InspectorFenceRegion> regions=new HashMap<>();
    private boolean closed;
    private int count;
    InspectorFenceJournal(Context context){
        database=new SQLiteOpenHelper(context.getApplicationContext(),"puntivia-fences.sqlite",null,1){
            public void onCreate(SQLiteDatabase db){db.execSQL("CREATE TABLE regions(id TEXT PRIMARY KEY,payload TEXT NOT NULL)");db.execSQL("CREATE TABLE events(seq INTEGER PRIMARY KEY AUTOINCREMENT,id TEXT UNIQUE NOT NULL,region TEXT,payload TEXT NOT NULL)");}
            public void onUpgrade(SQLiteDatabase db,int before,int after){throw new IllegalStateException("Unsupported fence journal schema");}
        };
    }
    private void load()throws Exception{
        if(projection!=null)return;
        replay();
        for(InspectorFenceProjection.Event e:projection.restorationEvents())insert(e,null);
    }
    private void insert(InspectorFenceProjection.Event event,InspectorFenceRegion region)throws Exception {
        if(projection.events.containsKey(event.id))return;
        SQLiteDatabase db=database.getWritableDatabase();
        if(region!=null){String key=event.session+":"+region.id;if(!regions.containsKey(key)){ContentValues v=new ContentValues();v.put("id",key);v.put("payload",region.json().toString());db.insertOrThrow("regions",null,v);regions.put(key,region);}}
        ContentValues v=new ContentValues();v.put("id",event.id);v.put("region",event.region==null?null:event.session+":"+event.region);v.put("payload",event.json());db.insertOrThrow("events",null,v);
        projection.consume(event);count++;
        if(count>10000){db.execSQL("DELETE FROM events WHERE seq NOT IN (SELECT seq FROM events ORDER BY seq DESC LIMIT 9500)");db.execSQL("DELETE FROM regions WHERE id NOT IN (SELECT region FROM events WHERE region IS NOT NULL)");replay();}
    }
    private void replay()throws Exception{
        InspectorFenceProjection next=new InspectorFenceProjection();Map<String,InspectorFenceRegion> snapshots=new HashMap<>();
        SQLiteDatabase db=database.getReadableDatabase();
        try(Cursor c=db.rawQuery("SELECT id,payload FROM regions",null)){while(c.moveToNext())snapshots.put(c.getString(0),InspectorFenceRegion.read(c.getString(1)));}
        int total=0;try(Cursor c=db.rawQuery("SELECT payload,seq FROM events ORDER BY seq",null)){while(c.moveToNext()){if(total==0)next.historyStartsMidSession=c.getLong(1)>1;next.consume(InspectorFenceProjection.Event.read(c.getString(0)));total++;}}
        projection=next;regions.clear();regions.putAll(snapshots);count=total;
    }
    void append(InspectorFenceProjection.Event event,InspectorFenceRegion region,Consumer<Exception> done){
        worker.execute(()->{
            Exception error=null;
            try{
                load();insert(event,region);
            }catch(Exception failure){error=failure;}
            Exception failure=error;main.post(()->{if(!closed)done.accept(failure);});
        });
    }
    void page(String region,String record,int offset,BiConsumer<Page,Exception> done){
        worker.execute(()->{
            Page page=new Page();Exception error=null;
            try{
                load();int matched=0;
                List<InspectorFenceRun> runs=projection.runs.records();
                Map<String,HistoryRegion> archive=new LinkedHashMap<>();
                for(int i=runs.size()-1;i>=0;i--){
                    InspectorFenceRun row=runs.get(i);
                    if(archive.containsKey(row.region))archive.get(row.region).count++;
                    else archive.put(row.region,new HistoryRegion(row,regions.get(row.session+":"+row.region)));
                    if(Objects.equals(row.id,record)){
                        page.selected=new InspectorFenceRun(row);for(String id:row.events)page.details.add(projection.events.get(id));
                        String key=row.session+":"+row.region;if(regions.containsKey(key))page.regions.put(key,regions.get(key));
                    }
                    if(!Objects.equals(region,row.region))continue;
                    page.total++;
                    if(matched++<offset)continue;
                    if(page.rows.size()==30){page.more=true;continue;}
                    page.rows.add(new InspectorFenceRun(row));
                    String key=row.session+":"+row.region;if(regions.containsKey(key))page.regions.put(key,regions.get(key));
                }
                if(page.selected!=null)for(InspectorFenceProjection.Record visit:projection.records){
                    InspectorFenceProjection.Event first=projection.events.get(visit.id);
                    if(visit.session.equals(page.selected.session)&&Objects.equals(visit.region,page.selected.region)
                        &&Arrays.asList("enter","initialInside","stay").contains(first.kind))page.visits.add(new InspectorFenceProjection.Record(visit));
                }
                page.archive.addAll(archive.values());page.archive.sort(Comparator.comparingLong((HistoryRegion r)->r.updated).reversed().thenComparing(r->Objects.toString(r.id,"")));
            }catch(Exception failure){error=failure;}
            Exception failure=error;main.post(()->{if(!closed)done.accept(page,failure);});
        });
    }
    public void close(){closed=true;worker.execute(database::close);worker.shutdown();}
}
