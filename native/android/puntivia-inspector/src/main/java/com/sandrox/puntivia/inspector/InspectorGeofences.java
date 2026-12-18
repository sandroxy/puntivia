package com.sandrox.puntivia.inspector;

import com.baidu.geofence.GeoFence;
import com.baidu.geofence.model.DPoint;
import com.baidu.location.BDLocation;
import com.sandrox.puntivia.location.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Registrations belong to the explicit task, not to the current tools page. */
final class InspectorGeofences implements AutoCloseable {
    static final class Source {
        final String id;
        final int type;final String name,keyword,category,city;final GeoPoint center;final float radius;final int limit;
        Source(String identity,int type,String name,String keyword,String category,String city,GeoPoint center,float radius,int limit){
            id=identity==null?UUID.randomUUID().toString():identity;this.type=type;this.name=name;this.keyword=keyword;this.category=category;this.city=city;this.center=center;this.radius=radius;this.limit=limit;
        }
        String submit(GeofenceMonitor monitor){
            if(type==pv_district_fence)return monitor.district(name,city);
            if(type==pv_city_fence)return monitor.placesInCity(name,keyword,category,city,limit);
            return monitor.nearbyPlaces(name,keyword,category,center,radius,limit);
        }
    }
    final InspectorFenceJournal journal;
    final List<InspectorFenceRegion> regions=new ArrayList<>();
    final List<Source> sources=new ArrayList<>();
    final Set<String> selected=new LinkedHashSet<>();
    final Map<String,Integer> states=new LinkedHashMap<>();
    final Map<String,InspectorFenceProjection.Event> latest=new HashMap<>();
    final Map<String,InspectorFenceRegion> active=new LinkedHashMap<>();
    private final Map<String,String> requests=new HashMap<>();
    private final Map<String,Source> sourceRequests=new HashMap<>();
    private final PuntiviaInspectorActivity host;
    private GeofenceMonitor monitor;
    private final Map<String,String> observations=new HashMap<>();
    private final Map<String,List<Long>> transitions=new HashMap<>();
    private int generation;
    String session="",error,locationError;
    boolean running;
    Runnable changed;
    InspectorGeofences(PuntiviaInspectorActivity host){this.host=host;journal=new InspectorFenceJournal(host);}
    int statusTitle() {
        if(!running)return pv_fence_stopped;
        if(states.containsValue(pv_fence_starting)||states.containsValue(pv_fence_source_pending))return pv_fence_starting;
        if(states.containsValue(pv_fence_failed))return states.containsValue(pv_fence_registered)?pv_fence_partial:pv_fence_no_registration;
        return pv_fence_running;
    }
    boolean protects(String id){return running&&active.containsKey(id);}
    private void changed(){if(changed!=null)changed.run();}
    void reload(Runnable done){
        host.stars().snapshot((items,failure)->{
            if(failure!=null){error=failure.getMessage();done.run();return;}
            Map<String,InspectorFenceRegion> all=new LinkedHashMap<>();
            for(InspectorFenceRegion region:host.drawingRegions())all.put(region.id,region);
            for(InspectorStars.Item item:items)if(item.kind==2 || item.kind==3 || (item.kind==0 && item.display.rangeMeters!=null)){
                String id=item.regionId==null?item.id:item.regionId;
                Double radius = item.kind == 0 ? Double.valueOf(item.display.rangeMeters) : item.radiusMeters;
                all.put(id,new InspectorFenceRegion(id,item.title(),item.kind==0?3:item.kind,item.points,radius,"fence_starred"));
            }
            regions.clear();regions.addAll(all.values());
            if(!running){Set<String> valid=new HashSet<>(all.keySet());for(Source source:sources)valid.add(source.id);selected.retainAll(valid);}
            done.run();
        });
    }
    void start(){
        if(running||selected.isEmpty())return;
        if(!host.runtime.hasConsent()){host.accessAction();return;}
        generation++;int token=generation;session=UUID.randomUUID().toString();observations.clear();transitions.clear();
        active.clear();requests.clear();sourceRequests.clear();states.clear();latest.clear();error=null;locationError=null;
        for(InspectorFenceRegion region:regions)if(selected.contains(region.id)){active.put(region.id,region);states.put(region.id,pv_fence_starting);}
        for(Source source:sources)if(selected.contains(source.id))
            active.put(source.id,new InspectorFenceRegion(source.id,source.name,-1,Collections.emptyList(),null,"fence_other_sources"));
        long requested=System.currentTimeMillis();
        running=true;record(new InspectorFenceProjection.Event(session,null,"start",requested));
        for(InspectorFenceRegion region:active.values())record(new InspectorFenceProjection.Event(session,region.id,"requested",requested));
        try{
            monitor=host.runtime.openGeofences(event->{if(running&&generation==token)receive(event);});
            monitor.setActions(GeofenceMonitor.Actions.ALL);
            for(InspectorFenceRegion region:new ArrayList<>(active.values())){
                if(region.kind<0)continue;
                try{
                    List<GeoPoint> points=new ArrayList<>();for(InspectorPlace p:region.points)points.add(p.mapPoint(host.runtime));
                    String request;
                    if(region.kind==3){request=monitor.circle(region.name,points.get(0),region.radiusMeters.floatValue());}
                    else {if(!InspectorGeometryValidation.valid(points,true))throw new IllegalArgumentException("Invalid polygon");request=monitor.polygon(region.name,points);}
                    requests.put(request,region.id);
                }catch(RuntimeException failure){states.put(region.id,pv_fence_failed);failure(region.id,failure.getMessage());}
            }
            for(Source source:sources)if(selected.contains(source.id)){
                try{states.put(source.id,pv_fence_source_pending);sourceRequests.put(source.submit(monitor),source);}
                catch(RuntimeException failure){states.put(source.id,pv_fence_failed);failure(source.id,failure.getMessage());}
            }
        }catch(RuntimeException failure){error=failure.getMessage();failure(null,error);if(monitor!=null)monitor.close();monitor=null;running=false;}
        changed();
    }
    private void receive(GeofenceMonitor.Event event){
        String id=requests.get(event.requestId);Source source=sourceRequests.get(event.requestId);
        if(source!=null)id=source.id;
        if(source!=null&&event.fenceId!=null){
            id=source.id+":"+event.fenceId;
            if(!active.containsKey(id)&&event.fence!=null){
                try{active.put(id,fromNative(id,source,event.fence.providerValue));}
                catch(RuntimeException failure){failure(source.id,failure.getMessage());return;}
            }
            states.put(source.id,pv_fence_registered);
        }
        String kind="unknown";
        if(event.stage==GeofenceMonitor.Stage.CREATED){kind="registered";if(id!=null)states.put(id,pv_fence_registered);}
        else if(event.stage==GeofenceMonitor.Stage.FAILED){
            if(event.providerStatus!=null&&event.providerStatus==GeoFence.STATUS_LOCFAIL)kind="interrupted";
            else {kind="failed";if(id!=null)states.put(id,pv_fence_failed);if(source!=null)states.put(source.id,pv_fence_failed);}
        }
        else if(event.providerStatus!=null){
            int status=event.providerStatus;
            if(status==GeoFence.INIT_STATUS_IN)kind="initialInside";
            else if(status==GeoFence.INIT_STATUS_OUT)kind="initialOutside";
            else if(status==GeoFence.STATUS_IN)kind="enter";
            else if(status==GeoFence.STATUS_OUT)kind="exit";
            else if(status==GeoFence.STATUS_STAYED)kind="stay";
            else if(status==GeoFence.STATUS_LOCFAIL||status==GeoFence.STATUS_UNKNOWN)kind="interrupted";
        }
        InspectorFenceProjection.Event value=new InspectorFenceProjection.Event(session,id,kind,event.receivedAtMs);
        value.nativeStatus=event.providerStatus;value.nativeId=event.fenceId;
        if(event.errorCode!=null&&event.errorCode!=0)value.problem=host.ui.s(pv_fence_error)+" · "+event.errorCode;
        if(event.fence!=null){
            GeoFence nativeFence=event.fence.providerValue;
            value.evidence.put("nativeStayTime",Long.toString(nativeFence.getStayTime()));
            value.evidence.put("enterTriggerCount",Integer.toString(nativeFence.getInTriggerCount()));
            value.evidence.put("exitTriggerCount",Integer.toString(nativeFence.getOutTriggerCount()));
            value.evidence.put("stayTriggerCount",Integer.toString(nativeFence.getStayTriggerCount()));
            if(nativeFence.getPoints()!=null&&!nativeFence.getPoints().isEmpty()){
                StringBuilder vertices=new StringBuilder();for(DPoint vertex:nativeFence.getPoints()){
                    if(vertices.length()>0)vertices.append('\n');vertices.append(vertex.getLongitude()).append(',').append(vertex.getLatitude());
                }
                value.evidence.put("nativeGeometry",vertices.toString());
            }else if(nativeFence.getCenter()!=null){
                value.evidence.put("nativeGeometry",nativeFence.getCenter().getLongitude()+","+nativeFence.getCenter().getLatitude());
                value.evidence.put("nativeRadiusMeters",Float.toString(nativeFence.getRadius()));
            }
            BDLocation point=nativeFence.getCurrentLocation();
            if(point!=null){
                value.evidence.put("coordinate",Double.toString(point.getLongitude())+","+point.getLatitude());
                if(point.getCoorType()!=null)value.evidence.put("coordinateSystem",point.getCoorType());
                if(point.hasRadius())value.evidence.put("accuracyMeters",Float.toString(point.getRadius()));
                if(point.getTime()!=null)value.evidence.put("sampledAt",point.getTime());
                value.evidence.put("locationType",Integer.toString(point.getLocType()));
            }
        }
        if(kind.equals("interrupted"))locationError=host.ui.s(pv_fence_interrupted);
        else if(Arrays.asList("enter","exit","stay","initialInside","initialOutside").contains(kind))locationError=null;
        record(value);changed();
    }
    private InspectorFenceRegion fromNative(String id,Source source,GeoFence fence){
        // Generated SDK regions do not declare a coordinate system. Preserve their geometry verbatim.
        int kind=2;Double radius=null;String name=source.name;StringBuilder raw=new StringBuilder();
        if(fence.getCenter()!=null&&(fence.getType()==GeoFence.TYPE_ROUND||fence.getType()==GeoFence.TYPE_BDMAPPOI)){
            DPoint point=fence.getCenter();raw.append(point.getLongitude()).append(',').append(point.getLatitude());kind=3;radius=(double)fence.getRadius();
        }else if(fence.getPoints()!=null)for(DPoint point:fence.getPoints()){
            if(raw.length()>0)raw.append('\n');raw.append(point.getLongitude()).append(',').append(point.getLatitude());
        }
        if(fence.getPoiItem()!=null&&fence.getPoiItem().getPoiName()!=null)name=fence.getPoiItem().getPoiName();
        InspectorFenceRegion region=new InspectorFenceRegion(id,name,kind,Collections.emptyList(),radius,"fence_other_sources");
        region.nativeGeometry=raw.toString();return region;
    }

    private void failure(String region,String message){InspectorFenceProjection.Event e=new InspectorFenceProjection.Event(session,region,"failed",System.currentTimeMillis());e.problem=message;record(e);}
    private void record(InspectorFenceProjection.Event event){
        if(event.region==null&&(event.kind.equals("failed")||event.kind.equals("interrupted")||event.kind.equals("stop")))observations.clear();
        if(event.region!=null){
            latest.put(event.region,event);
            if(Arrays.asList("enter","exit","stay","initialInside","initialOutside").contains(event.kind)){
                String next=event.kind.equals("exit")||event.kind.equals("initialOutside")?"outside":"inside",previous=observations.put(event.region,next);
                List<Long> times=transitions.computeIfAbsent(event.region,key->new ArrayList<>());times.removeIf(time->time<event.received-60000);
                if(previous!=null&&!previous.equals(next))times.add(event.received);
            }else if(event.kind.equals("interrupted")||event.kind.equals("failed"))observations.remove(event.region);
        }
        journal.append(event,active.get(event.region),failure->{if(failure!=null)error=failure.getMessage();changed();});
    }
    void stop(){
        stop("manualStop");
    }
    void stop(String reason){
        if(!running&&monitor==null)return;
        generation++;if(monitor!=null)monitor.close();monitor=null;running=false;
        InspectorFenceProjection.Event event=new InspectorFenceProjection.Event(session,null,reason.equals("manualStop")?"stop":"interrupted",System.currentTimeMillis());
        event.evidence.put("reason",reason);record(event);
        for(String id:states.keySet())states.put(id,pv_fence_stopped);active.clear();requests.clear();sourceRequests.clear();changed();
    }
    int burst(String id){long now=System.currentTimeMillis();int count=0;for(long time:transitions.getOrDefault(id,Collections.emptyList()))if(time<=now&&time>=now-60000)count++;return count;}
    public void close(){stop("hostClosed");changed=null;journal.close();}
}
