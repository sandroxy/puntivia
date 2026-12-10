package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.*;

/** Public sample fields only. Opaque vendor extras stay in memory, outside persistent history. */
final class InspectorHistorySnapshot {
    static void put(Map<String,String> fields,String key,Object value){if(value!=null)fields.put(key,value.toString());}
    static void sample(Map<String,String> fields,ProviderObservation sample,String session){
        fields.put("snapshotVersion","1");fields.put("session",session);
        List<String> requests=new ArrayList<>();for(long id:sample.requestIDs)requests.add(session+":request:"+id);
        fields.put("requestIDs",String.join("\n",requests));
        LocationDetails d=sample.details;if(d==null)return;
        put(fields,"address",d.address());put(fields,"description",d.description());put(fields,"environment",d.environment.name().toLowerCase(Locale.ROOT));
        put(fields,"altitudeMeters",d.altitudeMeters);put(fields,"speedMetersPerSecond",d.speedMetersPerSecond);put(fields,"courseDegrees",d.courseDegrees);
        put(fields,"satellites",d.satellites);put(fields,"satelliteSignal",d.satelliteSignal.name().toLowerCase(Locale.ROOT));
        LocationSupplement extra=d.supplement();if(extra==null)return;
        put(fields,"locationID",extra.locationId);
        extra.address.forEach((key,value)->put(fields,"address."+key,value));
        extra.region.forEach((key,value)->put(fields,"region."+key,value));
        extra.providerFields.forEach((key,value)->put(fields,"provider."+key,value));
        for(int i=0;i<extra.places.size();i++){
            LocationSupplement.Place p=extra.places.get(i);String prefix="poi."+i+".";
            put(fields,prefix+"name",p.name);put(fields,prefix+"id",p.id);put(fields,prefix+"address",p.address);put(fields,prefix+"tags",p.tags);put(fields,prefix+"rank",p.rank);
        }
    }
    static InspectorHistoryDatabase.Record request(LocationRequestSnapshot request,String session,Long first,Set<Long> attempts){
        Map<String,String> fields=new LinkedHashMap<>(),arguments=new LinkedHashMap<>(),actual=new LinkedHashMap<>();
        fields.put("recordKind","request");fields.put("session",session);
        put(fields,"requestID",request.id);put(fields,"attempt",request.attempt);put(fields,"profile",request.single?"single":"watch");put(fields,"origin",request.origin.name().toLowerCase(Locale.ROOT));
        put(fields,"startedAtMs",request.startedAtMs);put(fields,"endedAtMs",request.endedAtMs);put(fields,"firstAcceptedAtMs",first);
        put(fields,"firstFixTimeoutMs",request.firstFixTimeoutMs);put(fields,"callbackCount",request.callbackCount);put(fields,"deliveredCount",request.deliveredCount);
        put(fields,"errorCode",request.errorCode);put(fields,"errorStage",request.errorStage);put(fields,"nativeCode",request.nativeCode);
        List<String> keys=new ArrayList<>();for(long attempt:attempts)keys.add(session+":"+attempt);put(fields,"attemptKeys",String.join("\n",keys));
        ProviderConfiguration c=request.configuration;
        if(c!=null){put(fields,"configurationSystem",c.coordinateSystem.identifier);put(fields,"configuredAtMs",c.configuredAtMs);put(fields,"providerVersion",c.providerVersion);put(fields,"processID",c.processId);
            c.arguments.forEach((key,value)->arguments.put(key.name(),value));c.values.forEach((key,value)->actual.put(key.name(),value));}
        return new InspectorHistoryDatabase.Record(session+":request:"+request.id,request.startedAtMs,request.state.name().toLowerCase(Locale.ROOT),fields,arguments,actual);
    }
    static InspectorHistoryDatabase.Record event(DiagnosticEvent event,String session){
        Map<String,String> fields=new LinkedHashMap<>();put(fields,"attemptKey",session+":"+event.attempt);put(fields,"attempt",event.attempt);
        put(fields,"elapsedMs",event.elapsedMs);put(fields,"nativeCode",event.nativeCode);put(fields,"failure",event.failure);
        put(fields,"diagnosticType",event.diagnosticType);put(fields,"diagnosticMessage",event.diagnosticMessage);
        String id=session+":"+event.attempt+":"+event.recordedAtMs+":"+event.elapsedMs+":"+event.stage+":"+event.nativeCode;
        return new InspectorHistoryDatabase.Record(id,event.recordedAtMs,event.stage,fields,Collections.emptyMap(),Collections.emptyMap());
    }
}
