package com.sandrox.puntivia.map;

import android.content.Context;
import com.baidu.mapapi.map.*;
import com.baidu.mapapi.model.LatLng;
import com.sandrox.puntivia.location.*;
import java.util.*;

/** Named, host-owned drawings. Reference pins, location accuracy and the device layer are independent. */
public final class MapObjects {
    private final PuntiviaMap owner;
    private final PuntiviaLocation runtime;
    private final MapView surface;
    private final Map<String, Overlay> byId = new LinkedHashMap<>();
    private final Map<Overlay, String> ids = new IdentityHashMap<>();
    private BitmapDescriptor icon;
    MapObjects(PuntiviaMap owner, PuntiviaLocation runtime, MapView surface) {
        this.owner = owner; this.runtime = runtime; this.surface = surface;
    }
    public List<String> identifiers() { owner.requireOpen(); return Collections.unmodifiableList(new ArrayList<>(byId.keySet())); }
    String id(Overlay nativeObject) { return ids.get(nativeObject); }
    private LatLng coordinate(GeoPoint point) {
        runtime.requireSupportedPoint(point);
        return new LatLng(point.latitude, point.longitude);
    }
    private List<LatLng> coordinates(List<GeoPoint> points, int minimum) {
        if (points.size() < minimum) throw new IllegalArgumentException("Too few points for the geometry");
        List<LatLng> values = new ArrayList<>(points.size());
        for (GeoPoint point : points) values.add(coordinate(point));
        return values;
    }
    private int pixels(float dp) {
        if (!Float.isFinite(dp) || dp <= 0) throw new IllegalArgumentException("A positive width is required");
        return Math.max(1, Math.round(dp * surface.getResources().getDisplayMetrics().density));
    }
    /** Adds any documented native option including supplied 3D models and road names. The caller owns its source assets. */
    public void putProviderObject(String id, OverlayOptions options) { put(id, Objects.requireNonNull(options)); }

    /** Provides the concrete handle for provider-specific animation, style or collision controls. */
    public Overlay providerObject(String id) { owner.requireOpen(); return byId.get(id); }

    private void put(String id, OverlayOptions options) {
        owner.requireOpen();
        if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("A drawing identifier is required");
        Overlay next = surface.getMap().addOverlay(options);
        if (next == null) throw new LocationProblem("providerFailed", "mapObject", "The map did not create the drawing");
        Overlay previous = byId.put(id, next);
        ids.put(next, id);
        if (previous != null) { ids.remove(previous); previous.remove(); }
    }
    public void marker(String id, GeoPoint point, String title, int zIndex) {
        owner.requireOpen();
        LatLng position = coordinate(point);
        if (icon == null) icon = MapSymbols.selection(surface.getContext());
        put(id, new MarkerOptions().position(position).icon(icon).anchor(.5f, 1f).title(title).zIndex(zIndex).clickable(true));
    }
    public void line(String id, List<GeoPoint> points, int color, float widthDp, int zIndex) {
        put(id, new PolylineOptions().points(coordinates(points, 2)).color(color).width(pixels(widthDp)).clickable(true).zIndex(zIndex));
    }
    public void polygon(String id, List<GeoPoint> points, int fill, int stroke, float widthDp, int zIndex) {
        put(id, new PolygonOptions().points(coordinates(points, 3)).fillColor(fill).stroke(new Stroke(pixels(widthDp), stroke)).setClickable(true).zIndex(zIndex));
    }
    public void circle(String id, GeoPoint point, double radiusMeters, int fill, int stroke, float widthDp, int zIndex) {
        if (!Double.isFinite(radiusMeters) || radiusMeters <= 0 || radiusMeters > Integer.MAX_VALUE) throw new IllegalArgumentException("Invalid radius");
        put(id, new CircleOptions().setClickable(true).center(coordinate(point)).radius(Math.max(1, (int)Math.round(radiusMeters)))
                .fillColor(fill).stroke(new Stroke(pixels(widthDp), stroke)).zIndex(zIndex));
    }
    public void arc(String id, GeoPoint start, GeoPoint middle, GeoPoint end, int color, float widthDp, int zIndex) {
        put(id, new ArcOptions().setClickable(true).points(coordinate(start), coordinate(middle), coordinate(end)).color(color).width(pixels(widthDp)).zIndex(zIndex));
    }
    public void text(String id, GeoPoint point, String text, int color, float sizeDp, int zIndex) {
        if (text == null || text.isEmpty()) throw new IllegalArgumentException("Non-empty text is required");
        put(id, new TextOptions().setClickable(true).position(coordinate(point)).text(text).fontColor(color).fontSize(pixels(sizeDp)).zIndex(zIndex));
    }
    public boolean remove(String id) {
        owner.requireOpen();
        Overlay value = byId.remove(id);
        if (value == null) return false;
        ids.remove(value); value.remove();
        return true;
    }
    public void clear() { owner.requireOpen(); dispose(); }
    void dispose() {
        for (Overlay value : byId.values()) value.remove();
        byId.clear(); ids.clear();
        if (icon != null) { icon.recycle(); icon = null; }
    }
}
