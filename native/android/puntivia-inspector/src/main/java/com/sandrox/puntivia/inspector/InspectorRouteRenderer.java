package com.sandrox.puntivia.inspector;

import android.graphics.*;
import com.baidu.mapapi.map.*;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.*;
import com.sandrox.puntivia.map.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorRouteRenderer {
    static final class Segment {
        final int sourceIndex;
        final List<GeoPoint> points;
        final InspectorRoutePlan.Leg leg;
        final boolean walkingConnection;
        Segment(int sourceIndex,List<GeoPoint> points, InspectorRoutePlan.Leg leg, boolean walkingConnection) {
            this.sourceIndex=sourceIndex;this.points=points;this.leg=leg;this.walkingConnection=walkingConnection;
        }
    }
    private static final class Station {
        final GeoPoint point; final Marker marker; final BitmapDescriptor dot,label; final float anchor; boolean labeled;
        Station(GeoPoint point,Marker marker,BitmapDescriptor dot,BitmapDescriptor label,float anchor) {
            this.point=point;this.marker=marker;this.dot=dot;this.label=label;this.anchor=anchor;
        }
    }
    private final List<Station> stations=new ArrayList<>();
    private final List<BitmapDescriptor> images=new ArrayList<>();
    List<Segment> segments(InspectorRoutePlan plan, PuntiviaSearch search) {
        List<Segment> values=new ArrayList<>();
        for (int index=0;index<plan.legs.size();index++) {
            InspectorRoutePlan.Leg leg=plan.legs.get(index);
            List<GeoPoint> points=search.routeCoordinatesOf(leg.step);
            // Provider walking legs use dots only within public transport routes.
            // One-point walking steps remain anchors for their adjoining dotted connectors.
            if (points.size()>=2 || (plan.mode==pv_plan_walk && points.size()==1))
                values.add(new Segment(index,points,leg,plan.mode==pv_plan_transit && leg.walking()));
        }
        return values;
    }
    /** Dotted connectors describe gaps between adjacent walking steps, never a missing step. */
    static List<Segment> walkingConnections(List<Segment> segments) {
        List<Segment> links=new ArrayList<>();
        for(int i=1;i<segments.size();i++) {
            Segment before=segments.get(i-1),after=segments.get(i);
            if(!before.leg.walking()||!after.leg.walking()||before.walkingConnection||after.walkingConnection
                ||after.sourceIndex!=before.sourceIndex+1)continue;
            GeoPoint from=before.points.get(before.points.size()-1),to=after.points.get(0);
            if(from.latitude!=to.latitude||from.longitude!=to.longitude)
                links.add(new Segment(before.sourceIndex,Arrays.asList(from,to),before.leg,true));
        }
        return links;
    }
    void clear(PuntiviaMap map) {
        List<String> names=new ArrayList<>();
        for (String name:map.objects.identifiers()) if (name.equals("puntivia.route")||name.startsWith("puntivia.route.")) names.add(name);
        map.objects.removeAll(names); release();
    }
    void release() { stations.clear(); for (BitmapDescriptor image:images) image.recycle(); images.clear(); }
    void draw(PuntiviaMap map,List<Segment> segments, PuntiviaInspectorActivity host) {
        if (segments.isEmpty()) throw new LocationProblem("missingGeometry","route","No route geometry");
        clear(map);
        float density=host.getResources().getDisplayMetrics().density;
        BitmapDescriptor arrows=arrowTexture();
        List<Segment> rendered=new ArrayList<>(segments);rendered.addAll(walkingConnections(segments));
        for (int i=0;i<rendered.size();i++) {
            Segment part=rendered.get(i); List<LatLng> points=new ArrayList<>();
            if(part.points.size()<2)continue;
            for (GeoPoint point:part.points) points.add(new LatLng(point.latitude,point.longitude));
            if (!part.walkingConnection) {
                for (boolean outline:new boolean[]{true,false}) {
                    PolylineOptions line=new PolylineOptions().points(points).color(outline?host.ui.pane:part.leg.color)
                        .width((outline?12:9)*density).zIndex(outline?4:5)
                        .lineJoinType(PolylineOptions.LineJoinType.LineJoinRound).lineCapType(PolylineOptions.LineCapType.LineCapRound);
                    map.objects.putProviderObject(outline?"puntivia.route.case"+i:i==0?"puntivia.route":"puntivia.route.segment"+i,line);
                }
            }
            BitmapDescriptor texture=part.walkingConnection?walkingTexture(part.leg.color,host.ui.pane):arrows;
            String textureID=part.walkingConnection?(i==0?"puntivia.route":"puntivia.route.segment"+i):"puntivia.route.arrows"+i;
            // Keep connector halos beneath solid-step caps instead of cutting white holes in them.
            int textureOrder=i>=segments.size()?3:part.walkingConnection?5:6;
            // Indexed textures preserve aspect ratio in SDK 9; its single-texture path stretches length.
            map.objects.putProviderObject(textureID,new PolylineOptions().points(points).customTextureList(Collections.singletonList(texture))
                .textureIndex(new ArrayList<>(Collections.nCopies(points.size()-1,0))).keepScale(true)
                .widthType(WidthType.PixelWidth).width((part.walkingConnection?7:9)*density).zIndex(textureOrder)
                .lineJoinType(PolylineOptions.LineJoinType.LineJoinRound).lineCapType(PolylineOptions.LineCapType.LineCapRound));
            if(!part.leg.walking()) {
                if(!part.leg.departure.isEmpty())station(map,"station"+i+".departure",part.points.get(0),part.leg.departure,part.leg.color,host);
                if(!part.leg.arrival.isEmpty())station(map,"station"+i+".arrival",part.points.get(part.points.size()-1),part.leg.arrival,part.leg.color,host);
            }
        }
        marker(map,"start",segments.get(0).points.get(0),host.getString(pv_route_start_marker),0xff31845e,host);
        List<GeoPoint> last=segments.get(segments.size()-1).points;
        marker(map,"end",last.get(last.size()-1),host.getString(pv_route_end_marker),host.ui.bad,host);
    }
    void updateLabels(PuntiviaMap map,PuntiviaInspectorActivity host) {
        java.util.List<RectF> occupied=new ArrayList<>();
        float density=host.getResources().getDisplayMetrics().density;
        for(Station station:stations) {
            Point point=map.screenPosition(station.point);
            RectF bounds=point==null?null:new RectF(point.x+12*density,point.y-14*density,point.x+12*density+station.label.getBitmap().getWidth(),point.y+14*density);
            boolean visible=map.zoomLevel()>=15&&bounds!=null&&RectF.intersects(bounds,new RectF(0,0,host.ui.mapSlot.getWidth(),host.ui.mapSlot.getHeight()));
            if(visible)for(RectF old:occupied)if(RectF.intersects(old,bounds)){visible=false;break;}
            if(visible)occupied.add(bounds);
            if(visible!=station.labeled){station.labeled=visible;station.marker.setIcon(visible?station.label:station.dot);station.marker.setAnchor(visible?station.anchor:.5f,.5f);}
        }
    }
    // Texture aspect ratio controls screen-space pitch: 9 dp × 4 = 36 dp.
    private BitmapDescriptor arrowTexture() {
        Bitmap bitmap=Bitmap.createBitmap(64,256,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(0xf2ffffff);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(7);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
        Path path=new Path();path.moveTo(18,121);path.lineTo(32,135);path.lineTo(46,121);canvas.drawPath(path,paint);
        BitmapDescriptor image=BitmapDescriptorFactory.fromBitmap(bitmap);images.add(image);bitmap.recycle();return image;
    }
    // The halo and dot share one texture so their 14 dp pitch cannot drift apart.
    private BitmapDescriptor walkingTexture(int color,int halo) {
        Bitmap bitmap=Bitmap.createBitmap(64,128,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor(halo);canvas.drawCircle(32,64,32,paint);
        paint.setColor(color);canvas.drawCircle(32,64,32*4.5f/7,paint);
        BitmapDescriptor image=BitmapDescriptorFactory.fromBitmap(bitmap);images.add(image);bitmap.recycle();return image;
    }
    private void station(PuntiviaMap map,String key,GeoPoint point,String name,int color,PuntiviaInspectorActivity host) {
        BitmapDescriptor dot=stationImage("",color,host),label=stationImage(name,color,host);
        String id="puntivia.route."+key;
        map.objects.putProviderObject(id,new MarkerOptions().position(new LatLng(point.latitude,point.longitude)).icon(dot).anchor(.5f,.5f).zIndex(7));
        stations.add(new Station(point,(Marker)map.objects.providerObject(id),dot,label,8*host.getResources().getDisplayMetrics().density/label.getBitmap().getWidth()));
    }
    private BitmapDescriptor stationImage(String title,int color,PuntiviaInspectorActivity host) {
        float scale=host.getResources().getDisplayMetrics().density;
        Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setTextSize(12*Math.min(1.3f,host.getResources().getConfiguration().fontScale));paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        float width=title.isEmpty()?16:Math.min(200,paint.measureText(title)+30);
        Bitmap bitmap=Bitmap.createBitmap(Math.round(width*scale),Math.round(26*scale),Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bitmap);canvas.scale(scale,scale);
        if(!title.isEmpty()) {
            paint.setColor(host.ui.pane);canvas.drawRoundRect(15,0,width,26,5,5,paint);
            paint.setColor(host.ui.ink);String label=android.text.TextUtils.ellipsize(title,new android.text.TextPaint(paint),width-26,android.text.TextUtils.TruncateAt.END).toString();
            canvas.drawText(label,21,13-(paint.ascent()+paint.descent())/2,paint);
        }
        paint.setColor(Color.WHITE);canvas.drawCircle(8,13,6,paint);paint.setColor(color);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);canvas.drawCircle(8,13,6,paint);
        BitmapDescriptor image=BitmapDescriptorFactory.fromBitmap(bitmap);images.add(image);bitmap.recycle();return image;
    }
    private void marker(PuntiviaMap map,String key,GeoPoint point,String label,int color,PuntiviaInspectorActivity host) {
        float scale=host.getResources().getDisplayMetrics().density;
        Bitmap bitmap=Bitmap.createBitmap(Math.round(44*scale),Math.round(48*scale),Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(bitmap); canvas.scale(scale,scale);
        Paint p=new Paint(Paint.ANTI_ALIAS_FLAG); p.setColor(Color.WHITE); canvas.drawCircle(22,21,19,p);
        p.setColor(color); canvas.drawCircle(22,21,16,p);
        Path tail=new Path(); tail.moveTo(16,37);tail.lineTo(22,47);tail.lineTo(28,37);tail.close();canvas.drawPath(tail,p);
        p.setColor(Color.WHITE);p.setTextSize(label.length()>2?11:16);p.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));p.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(label,22,21-(p.ascent()+p.descent())/2,p);
        BitmapDescriptor image=BitmapDescriptorFactory.fromBitmap(bitmap); images.add(image); bitmap.recycle();
        map.objects.putProviderObject("puntivia.route."+key,new MarkerOptions().position(new LatLng(point.latitude,point.longitude)).icon(image).anchor(.5f,1).zIndex(8));
    }
}
