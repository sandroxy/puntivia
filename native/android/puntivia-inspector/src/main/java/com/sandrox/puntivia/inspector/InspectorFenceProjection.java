package com.sandrox.puntivia.inspector;

import java.util.*;
import org.json.*;

/** Retains every event; only the reading projection pairs visits. Regions never exclude one another. */
final class InspectorFenceProjection {
    static final class Event {
        final String id,session,region,kind;
        final long received;
        String nativeId,problem;
        Integer nativeStatus;
        Double providerTime;
        final Map<String,String> evidence=new LinkedHashMap<>();
        Event(String session,String region,String kind,long received){this(UUID.randomUUID().toString(),session,region,kind,received);}
        Event(String id,String session,String region,String kind,long received){this.id=id;this.session=session;this.region=region;this.kind=kind;this.received=received;}
        String json() throws JSONException {
            return new JSONObject().put("id",id).put("session",session).put("region",region).put("kind",kind).put("received",received)
                .put("nativeId",nativeId).put("problem",problem).put("status",nativeStatus).put("providerTime",providerTime).put("evidence",new JSONObject(evidence)).toString();
        }
        static Event read(String text)throws JSONException{
            JSONObject v=new JSONObject(text);Event e=new Event(v.getString("id"),v.getString("session"),v.has("region")?v.getString("region"):null,v.getString("kind"),v.getLong("received"));
            e.nativeId=v.has("nativeId")?v.getString("nativeId"):null;e.problem=v.has("problem")?v.getString("problem"):null;
            e.nativeStatus=v.has("status")?v.getInt("status"):null;e.providerTime=v.has("providerTime")?v.getDouble("providerTime"):null;
            JSONObject fields=v.getJSONObject("evidence");Iterator<String> keys=fields.keys();while(keys.hasNext()){String key=keys.next();e.evidence.put(key,fields.getString(key));}return e;
        }
    }
    static final class Record {
        final String id,session,region; final long started; long updated; Long ended;
        // Observation completion is independent of an SDK departure.
        Long observationEnded; String endReason;
        final boolean arrivalKnown;String status;final List<String> events=new ArrayList<>();
        Record(Event e,String status,boolean known){id=e.id;session=e.session;region=e.region;started=e.received;updated=e.received;arrivalKnown=known;this.status=status;events.add(e.id);}
        Record(Record r){id=r.id;session=r.session;region=r.region;started=r.started;updated=r.updated;ended=r.ended;observationEnded=r.observationEnded;endReason=r.endReason;arrivalKnown=r.arrivalKnown;status=r.status;events.addAll(r.events);}
        Long duration(){return arrivalKnown&&ended!=null&&ended>=started?ended-started:null;}
        Long observationDuration(){return observationEnded!=null&&observationEnded>=started?observationEnded-started:null;}
    }
    final List<Record> records=new ArrayList<>();
    final Map<String,Event> events=new LinkedHashMap<>();
    // A retained duplicate enter is not proof of arrival after older events were pruned.
    boolean historyStartsMidSession;
    private final Set<String> completeSessions=new HashSet<>();
    private final Map<String,Record> open=new HashMap<>();
    private final Map<String,Record> lastVisit=new HashMap<>();
    private final Map<String,String> last=new HashMap<>();
    private final Map<String,List<Long>> transitions=new HashMap<>();
    void consume(Event e){
        if(events.putIfAbsent(e.id,e)!=null)return;
        if(e.kind.equals("start"))completeSessions.add(e.session);
        String key=e.session+":"+Objects.toString(e.region,"");
        if(e.region!=null&&Arrays.asList("enter","exit","stay","initialInside","initialOutside").contains(e.kind)){
            boolean isOutside=e.kind.equals("exit")||e.kind.equals("initialOutside");
            String state=isOutside?"outside":"inside",before=last.put(key,state);
            if(before!=null&&!before.equals(state))transitions.computeIfAbsent(key,k->new ArrayList<>()).add(e.received);
            if(isOutside){
                Record r=open.remove(key);
                if(r!=null){r.events.add(e.id);r.ended=e.received;r.observationEnded=e.received;r.updated=e.received;r.status="left";}
                else if("outside".equals(before)&&lastVisit.containsKey(key)){r=lastVisit.get(key);r.events.add(e.id);}
                else {r=new Record(e,e.kind.equals("initialOutside")?"outside":"left",false);if(e.kind.equals("exit"))r.ended=e.received;records.add(r);}
                lastVisit.put(key,r);
            }else{
                Record r=open.get(key);
                if(r==null){r=new Record(e,"inside",e.kind.equals("enter")&&(!historyStartsMidSession||completeSessions.contains(e.session)||"outside".equals(before)));records.add(r);open.put(key,r);lastVisit.put(key,r);}
                else {r.updated=e.received;r.events.add(e.id);}
            }return;
        }
        if(e.kind.equals("stop")||e.kind.equals("failed")||e.kind.equals("interrupted")){
            Iterator<Map.Entry<String,Record>> iterator=open.entrySet().iterator();
            while(iterator.hasNext()){
                Map.Entry<String,Record> item=iterator.next();Record r=item.getValue();
                if(r.session.equals(e.session)&&(e.region==null||Objects.equals(r.region,e.region))){
                    r.status=e.kind.equals("stop")?"stopped":"interrupted";
                    r.observationEnded=e.kind.equals("stop")?e.received:null;
                    r.endReason=e.evidence.getOrDefault("reason",e.kind.equals("failed")?"providerFailure":null);
                    r.updated=e.received;r.events.add(e.id);lastVisit.remove(item.getKey());last.remove(item.getKey());iterator.remove();
                }
            }
        }
        records.add(new Record(e,e.kind,false));
    }
    List<Event> restorationEvents(){
        Map<String,Long> sessions=new LinkedHashMap<>();
        for(Record r:open.values())sessions.merge(r.session,r.updated,Math::max);
        List<Event> result=new ArrayList<>();
        for(Map.Entry<String,Long> item:sessions.entrySet()){
            Event e=new Event(item.getKey(),null,"interrupted",item.getValue());e.evidence.put("reason","processEnded");result.add(e);
        }
        return result;
    }
    int transitions(String session,String region,long now){int n=0;for(long time:transitions.getOrDefault(session+":"+region,Collections.emptyList()))if(time<=now&&time>=now-60000)n++;return n;}
}
