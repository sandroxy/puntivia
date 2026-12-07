package com.sandrox.puntivia.inspector;

import android.view.KeyEvent;
import android.widget.*;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

final class InspectorDrawing {
    private static final String DRAFT = "puntivia.editor.preview";
    private static final int[] TYPES = {pv_point_shape, pv_line_shape, pv_polygon_shape};
    private static final int STROKE = 0xff427d68, FILL = 0x334b9678;
    private static final class Shape {
        final int type;
        final String name;
        final List<GeoPoint> points;
        InspectorStars.Item star;
        Shape(int type, String name, List<GeoPoint> points) {
            this.type = type;
            this.name = name;
            this.points = new ArrayList<>(points);
        }
    }
    private final Map<String, Shape> objects = new LinkedHashMap<>();
    private final List<GeoPoint> vertices = new ArrayList<>();
    private String id, removedID;
    private int sequence, type;
    private Shape removed;
    private InspectorStars.Item star;
    private boolean saving;
    private EditText name;
    private String draftName = "";
    private TextView submit;
    private final PuntiviaInspectorActivity host;
    private TextView count;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    InspectorDrawing(PuntiviaInspectorActivity host, InspectorTools tools, InspectorToolLayout layout) {
        this.host = host;
        this.tools = tools;
        this.layout = layout;
    }
    void begin(String existing) {
        id = existing;
        Shape shape = objects.get(existing);
        star = shape == null ? null : shape.star;
        type = shape == null ? 0 : shape.type;
        draftName = shape == null ? "" : shape.name;
        vertices.clear();
        if (shape != null)
            vertices.addAll(shape.points);
        tools.open(InspectorTools.Page.DRAW);
    }
    void list(PuntiviaMap map) {
        LinearLayout group = layout.panel();
        layout.row(group, "drawNew", layout.u.s(pv_new_object), "", R.drawable.pv_chevron, () -> begin(null));
        for (Map.Entry<String, Shape> item : objects.entrySet()) {
            String key = item.getKey();
            Shape shape = item.getValue();
            layout.row(group, "object." + key, shape.name, layout.u.s(TYPES[shape.type]) + " · " + host.getString(pv_geometry_point_count, shape.points.size()),
                    R.drawable.pv_chevron, () -> begin(key));
        }
        if (removed != null)
            layout.command(group, "restoreObject", layout.u.s(pv_restore_object), removed.name, R.drawable.pv_back, false, () -> {
                plot(map, removedID, removed.type, removed.name, removed.points, false);
                objects.put(removedID, removed);
                removed = null;
                tools.open(tools.page);
            });
    }
    void editor(PuntiviaMap map) {
        layout.note(layout.u.s(pv_geometry_notice));
        InspectorInputField field = new InspectorInputField(layout.u, layout.u.s(pv_object_name), layout.u.s(pv_object_name_placeholder));
        name = field.edit;
        name.setText(draftName);
        name.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            public void onTextChanged(CharSequence s, int start, int before, int count) { draftName = s.toString(); host.refreshDrawing(); }
            public void afterTextChanged(android.text.Editable s) {}
        });
        name.setTag("puntivia.objectName");
        layout.page.addView(field);
        InspectorChoiceField choices =
                layout.choice(pv_geometry_kind, "shapeChoice", new String[] {layout.u.s(TYPES[0]), layout.u.s(TYPES[1]), layout.u.s(TYPES[2])},
                        new String[] {"shape0", "shape1", "shape2"}, type, i -> {
                            type = i;
                            if (i == 0 && vertices.size() > 1)
                                vertices.subList(1, vertices.size()).clear();
                            refresh(map);
                        });
        segments = choices;
        count = layout.note("");
        count.setTag("puntivia.vertexCount");
        LinearLayout actions = layout.panel();
        layout.command(actions, "drawOnMap", layout.u.s(pv_draw_on_map), "", R.drawable.pv_map, false, () -> {
            host.beginDrawing(this); if (id != null) map.objects.remove(id); refresh(map);
        });
        layout.command(actions, "undoVertex", layout.u.s(pv_undo_vertex), "", R.drawable.pv_back, false, () -> undo(map));
        if (id != null)
            layout.command(actions, "removeObject", layout.u.s(pv_remove_object), "", R.drawable.pv_stop, true, () -> {
                removedID = id;
                removed = objects.remove(id);
                map.objects.remove(id);
                tools.back();
            });
        if (id != null) layout.row(layout.panel(), "objectIdentifier", layout.u.s(pv_object_id), "", 0, null).value(id);
        if (star == null) {
            layout.gap(layout.page, 14);
            layout.button(layout.page, pv_star, "starGeometry", 0, () -> persist(map), false);
        }
        submit = layout.submit(star == null ? pv_drawing_done : pv_save, "saveGeometry", () -> save(map));
        map.view().setFocusable(true);
        map.view().setOnKeyListener((v, key, event) -> {
            if (event.getAction() != KeyEvent.ACTION_DOWN)
                return false;
            if (key == KeyEvent.KEYCODE_ENTER || key == KeyEvent.KEYCODE_DPAD_CENTER) {
                add(map, map.centerPoint());
                return true;
            }
            if (key == KeyEvent.KEYCODE_DEL) {
                undo(map);
                return true;
            }
            return false;
        });
        refresh(map);
    }
    private InspectorChoiceField segments;
    void add(PuntiviaMap map, GeoPoint point) {
        if (point == null)
            return;
        if (type == 0)
            vertices.clear();
        vertices.add(point);
        refresh(map);
    }
    void undo(PuntiviaMap map) {
        if (!vertices.isEmpty())
            vertices.remove(vertices.size() - 1);
        refresh(map);
    }
    private void refresh(PuntiviaMap map) {
        if (segments != null) segments.select(type);
        if (count != null) count.setText(layout.u.s(pv_choose_vertices) + " · " + vertices.size());
        if (submit != null) submit.setEnabled(canSave());
        host.refreshDrawing();
        if (vertices.isEmpty())
            map.objects.remove(DRAFT);
        else
            plot(map, DRAFT, type, "", vertices, true);
    }
    private void plot(PuntiviaMap map, String key, int type, String name, List<GeoPoint> points, boolean preview) {
        int actual = preview ? Math.min(type, points.size() - 1) : type;
        if (actual == 0)
            map.objects.marker(key, points.get(0), name, 8);
        else if (actual == 1)
            map.objects.line(key, points, STROKE, 3, 7);
        else
            map.objects.polygon(key, points, FILL, STROKE, 2, 6);
    }
    boolean canSave() { return vertices.size() >= type + 1; }
    boolean hasObjects() { return !objects.isEmpty(); }
    boolean hasVertices() { return !vertices.isEmpty(); }
    String title() { return draftName.isEmpty() ? layout.u.s(pv_new_object) : draftName; }
    String detail() { return layout.u.s(TYPES[type]) + " · " + layout.u.s(pv_choose_vertices) + " " + vertices.size() + "\n" + layout.u.s(pv_drawing_map_hint); }
    String objectName(String key) { Shape shape = objects.get(key); return shape == null ? null : shape.name; }
    void importStar(PuntiviaMap map, InspectorStars.Item item) {
        List<GeoPoint> points = new ArrayList<>(); for (InspectorPlace place : item.points) points.add(place.mapPoint(host.runtime));
        Shape shape = new Shape(item.kind, item.title(), points); shape.star = item;
        String key = "star." + item.id; plot(map, key, item.kind, item.title(), points, false); objects.put(key, shape);
    }
    void detachStar(String id) { if (removed != null && removed.star != null && removed.star.id.equals(id)) removed.star = null; for (Shape shape : objects.values()) if (shape.star != null && shape.star.id.equals(id)) shape.star = null; }
    private void persist(PuntiviaMap map) {
        if (!canSave() || saving) return;
        saving = true;
        List<InspectorPlace> points = new ArrayList<>();
        for (int i = 0; i < vertices.size(); i++) {
            GeoPoint vertex = vertices.get(i);
            InspectorPlace old = star != null && i < star.points.size() ? star.points.get(i) : null;
            GeoPoint previous = old == null ? null : old.mapPoint(host.runtime);
            points.add(previous != null && previous.latitude == vertex.latitude && previous.longitude == vertex.longitude ? old : new InspectorPlace(vertex));
        }
        InspectorStars.Item item = new InspectorStars.Item(star == null ? UUID.randomUUID().toString() : star.id,
                draftName.trim().isEmpty() ? layout.u.s(TYPES[type]) : draftName.trim(), type, points);
        host.stars().save(item, error -> {
            saving = false;
            if (error != null) host.notification.show(layout.surface.navigation, InspectorNotification.Kind.ERROR, error.getMessage());
            else { star = item; tools.places.updatedStar(item); finish(map); }
        });
    }
    void save(PuntiviaMap map) {
        if (saving) return;
        if (star != null) persist(map); else finish(map);
    }
    private void finish(PuntiviaMap map) {
        if (!canSave()) return;
        String key = star != null ? "star." + star.id : id == null ? "shape-" + (++sequence) : id;
        if (id != null && !id.equals(key)) { map.objects.remove(id); objects.remove(id); }
        Shape shape = new Shape(type, draftName.trim().isEmpty() ? star != null ? star.title() : layout.u.s(TYPES[type]) + " " + sequence : draftName.trim(), vertices);
        shape.star = star; plot(map, key, type, shape.name, vertices, false); objects.put(key, shape);
        map.objects.remove(DRAFT); host.endDrawing(this); tools.back();
    }
    void cancel(PuntiviaMap map) { hideDraft(map); host.endDrawing(this); tools.back(); }
    void hideDraft(PuntiviaMap map) {
        if (map == null) return;
        map.objects.remove(DRAFT);
        Shape original = objects.get(id);
        if (original != null) plot(map, id, original.type, original.name, original.points, false);
    }
    void renderAll(PuntiviaMap map) { for (Map.Entry<String,Shape> entry : objects.entrySet()) { Shape shape = entry.getValue(); plot(map, entry.getKey(), shape.type, shape.name, shape.points, false); } }
    void removeAll(PuntiviaMap map) { for (String key : objects.keySet()) map.objects.remove(key); clear(); }
    void leave(PuntiviaMap map) {
        if (map != null) {
            hideDraft(map);
            map.view().setOnKeyListener(null);
        }
        count = null; name = null; submit = null; segments = null;
    }
    void clear() {
        objects.clear();
        vertices.clear();
        removed = null;
        id = null;
    }
}
