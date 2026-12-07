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
        final List<GeoPoint> points;
        final InspectorRoutePlan.Leg leg;
        Segment(List<GeoPoint> points, InspectorRoutePlan.Leg leg) { this.points=points;this.leg=leg; }
    }
    private final List<BitmapDescriptor> images=new ArrayList<>();
    List<Segment> segments(InspectorRoutePlan plan, PuntiviaSearch search) {
        List<Segment> values=new ArrayList<>();
        for (InspectorRoutePlan.Leg leg:plan.legs) {
            List<LatLng> nativePoints=leg.step.getWayPoints();
            if (nativePoints==null || nativePoints.size()<2) continue;
            List<GeoPoint> points=new ArrayList<>();
            for (LatLng point:nativePoints) if (point!=null) points.add(search.coordinateOf(point));
            if (points.size()>=2) values.add(new Segment(points,leg));
        }
        return values;
    }
    void clear(PuntiviaMap map) {
        List<String> names=new ArrayList<>();
        for (String name:map.objects.identifiers()) if (name.equals("puntivia.route")||name.startsWith("puntivia.route.")) names.add(name);
        map.objects.removeAll(names); release();
    }
    void release() { for (BitmapDescriptor image:images) image.recycle(); images.clear(); }
    void draw(PuntiviaMap map,List<Segment> segments, PuntiviaInspectorActivity host) {
        if (segments.isEmpty()) throw new LocationProblem("missingGeometry","route","No route geometry");
        clear(map);
        float density=host.getResources().getDisplayMetrics().density;
        for (int i=0;i<segments.size();i++) {
            Segment part=segments.get(i); List<LatLng> points=new ArrayList<>();
            for (GeoPoint point:part.points) points.add(new LatLng(point.latitude,point.longitude));
            map.objects.line("puntivia.route.case"+i,part.points,host.ui.pane,9,4);
            map.objects.putProviderObject(i==0?"puntivia.route":"puntivia.route.segment"+i,
                new PolylineOptions().points(points).color(part.leg.color).width(Math.round((part.leg.walking()?4:6)*density)).dottedLine(part.leg.walking()).zIndex(5));
        }
        marker(map,"start",segments.get(0).points.get(0),host.getString(pv_route_start_marker),0xff31845e,host);
        List<GeoPoint> last=segments.get(segments.size()-1).points;
        marker(map,"end",last.get(last.size()-1),host.getString(pv_route_end_marker),host.ui.bad,host);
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
