package com.sandrox.puntivia.inspector;

import android.graphics.Point;
import android.os.Handler;
import android.os.Looper;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.*;
import java.util.concurrent.*;

/** Persistent map contents have no ownership of camera, selection or list pagination. */
final class InspectorStarMap implements AutoCloseable {
    static final class Bounds {
        final double south,north,west,east;
        Bounds(List<GeoPoint> points,boolean viewport) {
            double s=90,n=-90,w=180,e=-180;
            for(GeoPoint point:points){s=Math.min(s,point.latitude);n=Math.max(n,point.latitude);w=Math.min(w,point.longitude);e=Math.max(e,point.longitude);}
            south=s;north=n;west=viewport&&e-w>180?e:w;east=viewport&&e-w>180?w:e;
        }
        boolean intersects(Bounds viewport) {
            if(north<viewport.south||south>viewport.north)return false;
            return viewport.west>viewport.east ? east>=viewport.west||west<=viewport.east : east>=viewport.west&&west<=viewport.east;
        }
    }
    private static final class Entry {
        final InspectorStars.Item item;
        final List<GeoPoint> points;
        final Bounds bounds;
        Entry(InspectorStars.Item item,List<GeoPoint> points){this.item=item;this.points=points;bounds=new Bounds(item.kind==3?InspectorGeometryValidation.circleBounds(points.get(0),item.radiusMeters)
            : item.kind==0 && item.display.rangeEnabled ? InspectorGeometryValidation.circleBounds(points.get(0),item.display.rangeMeters) : points,false);}
    }
    private static final class Preparation {
        final InspectorStars.Item item;
        final List<InspectorPlace.MapConversion> points;
        Preparation(InspectorStars.Item item,List<InspectorPlace.MapConversion> points){this.item=item;this.points=points;}
        Entry convert(){List<GeoPoint> result=new ArrayList<>();for(InspectorPlace.MapConversion point:points)result.add(point.convert());return new Entry(item,result);}
    }
    private final PuntiviaInspectorActivity host;
    private final InspectorMapLab workspace;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private PuntiviaMap map;
    private List<Entry> entries=Collections.emptyList();
    private long generation,viewRevision;
    private boolean loaded,closed;
    private Runnable pending;
    private String lastError;

    InspectorStarMap(PuntiviaInspectorActivity host,InspectorMapLab workspace) {
        this.host=host;this.workspace=workspace;
        host.stars().mapChanged=this::reload;
    }
    void connect(PuntiviaMap map) {
        if(this.map==map){update();return;}
        this.map=map;host.toolSurface(workspace);workspace.onReady();reload();
    }
    void disconnect() {
        generation++;viewRevision++;if(pending!=null)main.removeCallbacks(pending);
        pending=null;map=null;entries=Collections.emptyList();loaded=false;
    }
    public void close(){disconnect();closed=true;host.stars().mapChanged=null;worker.shutdown();}
    private void reload() {
        generation++;viewRevision++;loaded=false;
        if(map==null||closed||!host.runtime.hasConsent())return;
        long token=generation;
        host.stars().snapshot((items,error) -> {
            if(map==null||token!=generation||closed)return;
            if(error!=null){report(error);return;}
            prepare(items,0,new ArrayList<>(),null,token);
        });
    }
    private void prepare(List<InspectorStars.Item> items,int offset,List<Entry> result,Exception previousError,long token) {
        if(token!=generation||closed||map==null)return;
        List<Preparation> batch=new ArrayList<>();Exception failure=previousError;
        long start=System.nanoTime();int index=offset;
        while(index<items.size()) {
            InspectorStars.Item item=items.get(index++);
            try {
                List<InspectorPlace.MapConversion> conversions=new ArrayList<>();
                for(InspectorPlace point:item.points)conversions.add(point.mapConversion(host.runtime));
                batch.add(new Preparation(item,conversions));
            } catch(RuntimeException error){failure=error;}
            if(batch.size()>=32||System.nanoTime()-start>=4_000_000)break;
        }
        int next=index;Exception prior=failure;
        worker.execute(() -> {
            Exception error=prior;
            for(Preparation value:batch)try{result.add(value.convert());}catch(RuntimeException problem){error=problem;}
            Exception finalError=error;
            main.post(() -> {
                if(token!=generation||closed||map==null)return;
                if(next<items.size()){prepare(items,next,result,finalError,token);return;}
                entries=result;loaded=true;lastError=null;
                if(finalError!=null)report(finalError);
                update();
            });
        });
    }
    void update() {
        long revision=++viewRevision;
        if(pending!=null)main.removeCallbacks(pending);
        if(!loaded||map==null||!map.isReady()||closed)return;
        long token=generation;List<Entry> snapshot=entries;
        pending=() -> {
            if(closed||token!=generation||revision!=viewRevision||map==null)return;
            int width=map.view().getWidth(),height=map.view().getHeight();if(width==0||height==0)return;
            int inset=host.ui.dp(48);
            final Bounds viewport;
            // Read projection after the camera callback; the provider may commit its transform on the next frame.
            try {
                viewport=new Bounds(Arrays.asList(map.coordinateAt(new Point(-inset,-inset)),map.coordinateAt(new Point(width+inset,-inset)),
                    map.coordinateAt(new Point(-inset,height+inset)),map.coordinateAt(new Point(width+inset,height+inset))),true);
            }catch(RuntimeException error){report(error);return;}
            worker.execute(() -> {
                List<Entry> visible=new ArrayList<>();for(Entry entry:snapshot)if(entry.bounds.intersects(viewport))visible.add(entry);
                main.post(() -> {
                    if(closed||token!=generation||revision!=viewRevision||map==null)return;
                    Set<String> wanted=new HashSet<>();for(Entry entry:visible)wanted.add("star."+entry.item.id);
                    List<String> removals=new ArrayList<>(workspace.drawings.displayedStars());removals.removeAll(wanted);
                    apply(visible,removals,0,new HashSet<>(map.objects.identifiers()),token,revision);
                });
            });
        };
        main.postDelayed(pending,60);
    }
    private void apply(List<Entry> visible,List<String> removals,int offset,Set<String> rendered,long token,long revision) {
        if(closed||token!=generation||revision!=viewRevision||map==null)return;
        int end=Math.min(removals.size()+visible.size(),offset+16);
        for(int i=offset;i<end;i++) {
            try {
                if(i<removals.size()) {
                    String key=removals.get(i);if(!workspace.drawings.protectedStar(key))workspace.drawings.hideStar(key);
                }else {
                    Entry entry=visible.get(i-removals.size());String key="star."+entry.item.id;
                    if(workspace.drawings.protectedStar(key))continue;
                    InspectorDrawing.Shape current=workspace.drawings.object(key);
                    if(current==null||current.star==null||!same(current.star,entry.item)||rendered.contains(key)!=workspace.drawings.visible(entry.item.kind,true,entry.item.display))workspace.drawings.importStar(map,entry.item,entry.points);
                }
            }catch(RuntimeException error){report(error);}
        }
        if(end<removals.size()+visible.size())main.post(() -> apply(visible,removals,end,rendered,token,revision));
    }
    private static boolean same(InspectorStars.Item a,InspectorStars.Item b) {
        if(a==b)return true;
        if (!Objects.equals(a.radiusMeters,b.radiusMeters) || !Objects.equals(a.regionId,b.regionId)) return false;
        if(!a.display.equals(b.display)||!a.name.equals(b.name)||a.kind!=b.kind||a.points.size()!=b.points.size())return false;
        for(int i=0;i<a.points.size();i++) {
            InspectorPlace x=a.points.get(i),y=b.points.get(i);
            if(x.point.latitude!=y.point.latitude||x.point.longitude!=y.point.longitude||x.point.coordinateSystem!=y.point.coordinateSystem
                ||!x.name.equals(y.name)||!x.address.equals(y.address)||!x.uid.equals(y.uid))return false;
        }
        return true;
    }
    private void report(Exception error) {
        String message=host.ui.s(R.string.pv_star_map_failed)+" · "+error.getMessage();
        if(!message.equals(lastError)){lastError=message;host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,message);}
    }
}
