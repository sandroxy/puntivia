package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.PuntiviaMap;

/** One card context; recorded coordinates and accuracy remain independent of live device observations. */
final class InspectorMapContext {
    enum Kind { DEVICE, POINT, HISTORY, ROUTE, DRAWING }
    final Kind kind;
    final GeoPoint point, original;
    final String name, identifier, address, summary;
    final PuntiviaMap.BasemapPlace place;
    final InspectorHistoryDatabase.Record record;
    InspectorStars.Item star;
    InspectorRoutePlan route;
    InspectorDrawing drawing;
    InspectorDrawing.Shape shape;
    String objectID;
    String readingIdentity() {
        if (record != null) return "record:" + record.id;
        if (shape != null) return "object:" + objectID;
        if (point != null) return "point:" + point.coordinateSystem + ":" + point.longitude + "," + point.latitude;
        return kind.name();
    }
    private InspectorMapContext(Kind kind, GeoPoint point, GeoPoint original, String name, String identifier,
            String address, String summary, PuntiviaMap.BasemapPlace place, InspectorHistoryDatabase.Record record) {
        this.kind = kind; this.point = point; this.original = original; this.name = name; this.identifier = identifier;
        this.address = address; this.summary = summary; this.place = place; this.record = record;
    }
    static InspectorMapContext device() { return new InspectorMapContext(Kind.DEVICE, null, null, null, null, null, null, null, null); }
    static InspectorMapContext point(GeoPoint point, String name, String identifier, String address, PuntiviaMap.BasemapPlace place) {
        return new InspectorMapContext(Kind.POINT, point, null, name, identifier, address, null, place, null);
    }
    static InspectorMapContext starred(GeoPoint point, InspectorStars.Item item) {
        InspectorPlace source = item.points.get(0);
        InspectorMapContext context = new InspectorMapContext(Kind.POINT, point, source.point, item.title(), source.uid,
                item.detail().isEmpty() ? null : item.detail(), null, null, null);
        context.star = item; return context;
    }
    static InspectorMapContext drawing(InspectorDrawing source,String id,InspectorDrawing.Shape shape) {
        InspectorPlace place=shape.star==null?null:shape.star.points.get(0);
        InspectorMapContext context=new InspectorMapContext(Kind.DRAWING,shape.type==0?shape.points.get(0):null,
            place==null?null:place.point,shape.name,place==null?null:place.uid,place==null||place.address.isEmpty()?null:place.address,null,null,null);
        context.drawing=source;context.shape=shape;context.objectID=id;context.star=shape.star;return context;
    }
    static InspectorMapContext route(String title, String summary, InspectorRoutePlan plan) {
        InspectorMapContext context = new InspectorMapContext(Kind.ROUTE, null, null, title, null, null, summary, null, null);
        context.route = plan; return context;
    }
    static GeoPoint coordinate(InspectorHistoryDatabase.Record record) {
        String system = record.fields.get("coordinateSystem"), latitude = record.fields.get("latitude"), longitude = record.fields.get("longitude");
        if (latitude == null || longitude == null || system == null) throw new LocationProblem("missingCoordinate", "history", "This record has no coordinate");
        CoordinateSystem crs = null;
        for (CoordinateSystem value : CoordinateSystem.values()) if (value.identifier.equals(system)) crs = value;
        if (crs == null) throw new LocationProblem("invalidCoordinateSystem", "history", "Unknown recorded coordinate system");
        try { return new GeoPoint(Double.parseDouble(latitude), Double.parseDouble(longitude), crs); }
        catch (NumberFormatException e) { throw new LocationProblem("invalidCoordinate", "history", "Invalid recorded coordinate"); }
    }
    static InspectorMapContext history(InspectorHistoryDatabase.Record record, PuntiviaLocation runtime) {
        GeoPoint original = coordinate(record);
        return new InspectorMapContext(Kind.HISTORY, historyCoordinate(original, runtime), original,
                null, null, null, null, null, record);
    }
    static GeoPoint historyCoordinate(GeoPoint original, PuntiviaLocation runtime) {
        GeoPoint display = original;
        try { runtime.requireSupportedPoint(original); }
        catch (LocationProblem error) {
            if (!"coordinateSystemMismatch".equals(error.code) || original.coordinateSystem == runtime.coordinateSystem || !runtime.operations.covers(original)) throw error;
            display = CoordinateTransforms.convert(original, runtime.coordinateSystem, CoordinateTransforms.Region.DOMESTIC);
            runtime.requireSupportedPoint(display);
        }
        return display;
    }
}
