package com.sandrox.puntivia.inspector;

import java.util.*;
import org.json.*;

final class InspectorFenceRegion {
    final String id,name,source;
    final int kind;
    final List<InspectorPlace> points;
    final Double radiusMeters;
    String nativeGeometry;
    InspectorFenceRegion(String id,String name,int kind,List<InspectorPlace> points,Double radius,String source){
        this.id=id;this.name=name;this.kind=kind;this.points=new ArrayList<>(points);radiusMeters=radius;this.source=source;
    }
    JSONObject json() throws JSONException {
        JSONArray all=new JSONArray();for(InspectorPlace point:points)all.put(point.json());
        return new JSONObject().put("id",id).put("name",name).put("kind",kind).put("points",all).put("radius",radiusMeters).put("source",source).put("nativeGeometry",nativeGeometry);
    }
    static InspectorFenceRegion read(String text) throws JSONException {
        JSONObject value=new JSONObject(text);List<InspectorPlace> points=new ArrayList<>();JSONArray all=value.getJSONArray("points");
        for(int i=0;i<all.length();i++)points.add(InspectorPlace.read(all.getJSONObject(i)));
        InspectorFenceRegion region=new InspectorFenceRegion(value.getString("id"),value.getString("name"),value.getInt("kind"),points,value.has("radius")?value.getDouble("radius"):null,value.getString("source"));
        region.nativeGeometry=value.has("nativeGeometry")?value.getString("nativeGeometry"):null;return region;
    }
}
