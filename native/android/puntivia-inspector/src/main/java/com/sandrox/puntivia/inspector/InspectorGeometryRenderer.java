package com.sandrox.puntivia.inspector;

import android.graphics.*;
import com.baidu.mapapi.map.*;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.*;

/** Inspector-owned symbols keep their geographic anchor through selection and scaling. */
final class InspectorGeometryRenderer {
    static final String SELECTION = "puntivia.selection", DRAFT = "puntivia.editor.preview";
    private final PuntiviaInspectorActivity host;
    private final Map<String, BitmapDescriptor> images = new HashMap<>();
    InspectorGeometryRenderer(PuntiviaInspectorActivity host) { this.host = host; }
    private float density() { return host.getResources().getDisplayMetrics().density; }
    private void replaceImage(String id, BitmapDescriptor image) {
        BitmapDescriptor old = images.put(id, image);
        if (old != null) old.recycle();
    }
    private void putImage(PuntiviaMap map, String id, OverlayOptions options, BitmapDescriptor image) {
        try { map.objects.putProviderObject(id, options); }
        catch(RuntimeException error) { image.recycle(); throw error; }
        replaceImage(id, image);
    }
    void remove(PuntiviaMap map, String id) {
        map.objects.remove(id);
        map.objects.remove(id + ".range");
        BitmapDescriptor image = images.remove(id);
        if (image != null) image.recycle();
    }
    void close() { for (BitmapDescriptor image : images.values()) image.recycle(); images.clear(); }
    void marker(PuntiviaMap map, String id, GeoPoint point, boolean starred, boolean selected, String title) {
        Bitmap bitmap = symbol(starred, selected);
        BitmapDescriptor image = BitmapDescriptorFactory.fromBitmap(bitmap); bitmap.recycle();
        putImage(map, id, new MarkerOptions().position(new LatLng(point.latitude, point.longitude))
            .icon(image).anchor(.5f, starred ? .5f : 34f / 36f).clickable(true).zIndex(selected ? 12 : 10), image);
    }
    private Bitmap symbol(boolean starred, boolean selected) {
        float factor = selected ? 1.18f : 1f, scale = density() * factor;
        Bitmap bitmap = Bitmap.createBitmap(Math.round((starred ? 30 : 26) * scale), Math.round((starred ? 30 : 36) * scale), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap); canvas.scale(scale, scale);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG); Path path = new Path();
        if (starred) {
            for (int i = 0; i < 10; i++) {
                double angle = i * Math.PI / 5 - Math.PI / 2;
                float radius = i % 2 == 0 ? 12 : 5.5f;
                float x = 15 + (float)Math.cos(angle) * radius, y = 15 + (float)Math.sin(angle) * radius;
                if (i == 0) path.moveTo(x,y); else path.lineTo(x,y);
            }
            paint.setColor(selected ? 0xffffc91f : 0xffffb814);
        } else {
            path.moveTo(13,34); path.cubicTo(13,34,22,22,22,15);
            path.arcTo(new RectF(4,6,22,24),0,-180); path.cubicTo(4,22,13,34,13,34);
            paint.setColor(selected ? 0xffa6382c : host.ui.accent);
        }
        path.close(); canvas.drawPath(path,paint);
        paint.setColor(starred && selected ? 0xffd17a08 : Color.WHITE); paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(starred && selected ? 1.8f : 1.3f); paint.setStrokeJoin(Paint.Join.ROUND); canvas.drawPath(path,paint);
        if (!starred) { paint.setStyle(Paint.Style.FILL); paint.setColor(Color.WHITE); canvas.drawCircle(13,15,3,paint); }
        return bitmap;
    }
    Bitmap crosshair() {
        float scale = density(); Bitmap bitmap = Bitmap.createBitmap(Math.round(28*scale),Math.round(28*scale),Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap); canvas.scale(scale,scale); Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setStyle(Paint.Style.STROKE); paint.setColor(Color.WHITE); paint.setStrokeWidth(4); canvas.drawCircle(14,14,9,paint);
        paint.setColor(host.ui.accent); paint.setStrokeWidth(1.5f); canvas.drawCircle(14,14,9,paint);
        paint.setStyle(Paint.Style.FILL); canvas.drawCircle(14,14,2.5f,paint); return bitmap;
    }
    void draw(PuntiviaMap map, String id, int kind, String name, List<GeoPoint> points, boolean starred, boolean selected, Double radiusMeters) {
        if (kind == 0) marker(map,id,points.get(0),starred,selected,name);
        else if (kind == 1) map.objects.line(id,points,host.ui.accent,selected?5:3,selected?9:7);
        else if(kind==3) map.objects.circle(id,points.get(0),radiusMeters,(host.ui.accent & 0x00ffffff)|0x24000000,host.ui.accent,selected?3.5f:2,selected?4:3);
        else map.objects.polygon(id,points,(host.ui.accent & 0x00ffffff) | 0x24000000,host.ui.accent,selected?3.5f:2,selected?4:3);
    }
    void range(PuntiviaMap map, String id, GeoPoint point, Integer meters, boolean selected) {
        String key = id + ".range";
        if (meters == null) { map.objects.remove(key); return; }
        // The ring is contextual information. Never intercept taps meant for the map or another object.
        int edge = host.ui.dark ? (selected ? 0xf4f5ba61 : 0xbed7b17a)
                               : (selected ? 0xe9b17a1d : 0xa68f7136);
        int width = Math.max(1, Math.round(density() * (selected ? 1.8f : 1.2f)));
        map.objects.putProviderObject(key, new CircleOptions().center(new LatLng(point.latitude, point.longitude))
            .radius(meters).setClickable(false).zIndex(1).stroke(new Stroke(width, edge))
            .fillColor(selected ? 0x18eca728 : 0x09eca728));
    }
    /** Geometry updates run on edit commands, not map-camera or natural-location frames. */
    void draft(PuntiviaMap map, List<GeoPoint> points, int kind, int active, Double radiusMeters) {
        clearDraft(map);
        if (kind == 0 || points.isEmpty()) return;
        if(kind==3){if(radiusMeters!=null)map.objects.circle(DRAFT,points.get(0),radiusMeters,(host.ui.accent & 0x00ffffff)|0x14000000,host.ui.accent,2,9);return;}
        if (points.size() >= 2) map.objects.line(DRAFT,points,host.ui.accent,3,9);
        if (kind == 2 && points.size() >= 3) {
            GeoPoint a=points.get(points.size()-1),b=points.get(0);
            Bitmap bitmap=Bitmap.createBitmap(16,80,Bitmap.Config.ARGB_8888); Canvas canvas=new Canvas(bitmap);
            Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);paint.setColor((host.ui.accent & 0x00ffffff)|0xa6000000);canvas.drawRect(0,16,16,64,paint);
            BitmapDescriptor texture=BitmapDescriptorFactory.fromBitmap(bitmap);bitmap.recycle();
            putImage(map,DRAFT+".closing",new PolylineOptions().points(Arrays.asList(new LatLng(a.latitude,a.longitude),new LatLng(b.latitude,b.longitude)))
                .customTextureList(Collections.singletonList(texture)).textureIndex(Collections.singletonList(0)).keepScale(true)
                .widthType(WidthType.PixelWidth).width(2*density()).zIndex(8),texture);
        }
        for (int i=0;i<points.size();i++) {
            float scale=density();Bitmap bitmap=Bitmap.createBitmap(Math.round(26*scale),Math.round(26*scale),Bitmap.Config.ARGB_8888);
            Canvas canvas=new Canvas(bitmap);canvas.scale(scale,scale);Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(i==active?0xffa6382c:host.ui.accent);canvas.drawCircle(13,13,11,paint);
            paint.setColor(Color.WHITE);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2);canvas.drawCircle(13,13,11,paint);
            paint.setStyle(Paint.Style.FILL);paint.setTextSize(11);paint.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText(Integer.toString(i+1),13,13-(paint.ascent()+paint.descent())/2,paint);
            BitmapDescriptor image=BitmapDescriptorFactory.fromBitmap(bitmap);bitmap.recycle();GeoPoint point=points.get(i);String id=DRAFT+".vertex."+i;
            putImage(map,id,new MarkerOptions().position(new LatLng(point.latitude,point.longitude)).icon(image).anchor(.5f,.5f).clickable(true).zIndex(13),image);
        }
    }
    void clearDraft(PuntiviaMap map) {
        for (String id : new ArrayList<>(map.objects.identifiers())) if (id.equals(DRAFT)||id.startsWith(DRAFT+".")) remove(map,id);
    }
}
