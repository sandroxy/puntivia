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
    private EditText name;
    private TextView count;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    InspectorDrawing(InspectorTools tools, InspectorToolLayout layout) {
        this.tools = tools;
        this.layout = layout;
    }
    void begin(String existing) {
        id = existing;
        Shape shape = objects.get(existing);
        type = shape == null ? 0 : shape.type;
        vertices.clear();
        if (shape != null)
            vertices.addAll(shape.points);
        tools.open(InspectorTools.Page.DRAW);
    }
    void list(PuntiviaMap map) {
        LinearLayout group = layout.panel();
        layout.row(group, "drawNew", layout.u.s(pv_new_object), "", R.drawable.pv_pin, () -> begin(null));
        for (Map.Entry<String, Shape> item : objects.entrySet()) {
            String key = item.getKey();
            Shape shape = item.getValue();
            layout.row(group, "object." + key, shape.name, key + " · " + layout.u.s(TYPES[shape.type]),
                    R.drawable.pv_chevron, () -> begin(key));
        }
        if (removed != null)
            layout.row(group, "restoreObject", layout.u.s(pv_restore_object), removed.name, R.drawable.pv_back, () -> {
                plot(map, removedID, removed.type, removed.name, removed.points, false);
                objects.put(removedID, removed);
                removed = null;
                tools.open(tools.page);
            });
    }
    void editor(PuntiviaMap map) {
        layout.note(layout.u.s(pv_geometry_notice));
        name = new EditText(layout.u.context);
        name.setSingleLine();
        name.setHint(pv_object_name);
        name.setText(id == null ? "" : objects.get(id).name);
        name.setTag("puntivia.objectName");
        layout.page.addView(name);
        TextView[] choices =
                layout.segments(new String[] {layout.u.s(TYPES[0]), layout.u.s(TYPES[1]), layout.u.s(TYPES[2])},
                        new String[] {"shape0", "shape1", "shape2"}, i -> {
                            type = i;
                            if (i == 0 && vertices.size() > 1)
                                vertices.subList(1, vertices.size()).clear();
                            refresh(map);
                        });
        segments = choices;
        count = layout.note("");
        count.setTag("puntivia.vertexCount");
        LinearLayout actions = layout.panel();
        layout.row(actions, "addCenter", layout.u.s(pv_add_center), "", R.drawable.pv_target,
                () -> add(map, map.centerPoint()));
        layout.row(actions, "undoVertex", layout.u.s(pv_undo_vertex), "", R.drawable.pv_back, () -> undo(map));
        if (id != null)
            layout.row(actions, "removeObject", layout.u.s(pv_remove_object), id, R.drawable.pv_stop, () -> {
                removedID = id;
                removed = objects.remove(id);
                map.objects.remove(id);
                tools.back();
            });
        layout.button(layout.u.shelf, pv_save_geometry, "saveGeometry", R.drawable.pv_pin, () -> {
            if (vertices.size() < type + 1) {
                count.setText(layout.u.s(pv_choose_vertices) + " · " + vertices.size() + " / " + (type + 1));
                return;
            }
            String key = id == null ? "shape-" + (++sequence) : id, label = name.getText().toString().trim();
            Shape shape = new Shape(type, label.isEmpty() ? key : label, vertices);
            plot(map, key, type, shape.name, vertices, false);
            objects.put(key, shape);
            tools.back();
        }, false);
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
    private TextView[] segments;
    void add(PuntiviaMap map, GeoPoint point) {
        if (point == null)
            return;
        if (type == 0)
            vertices.clear();
        vertices.add(point);
        refresh(map);
    }
    private void undo(PuntiviaMap map) {
        if (!vertices.isEmpty())
            vertices.remove(vertices.size() - 1);
        refresh(map);
    }
    private void refresh(PuntiviaMap map) {
        layout.selected(segments, type);
        count.setText(layout.u.s(pv_choose_vertices) + " · " + vertices.size());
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
    void leave(PuntiviaMap map) {
        if (map != null) {
            map.objects.remove(DRAFT);
            map.view().setOnKeyListener(null);
        }
        count = null;
        name = null;
    }
    void clear() {
        objects.clear();
        vertices.clear();
        removed = null;
        id = null;
    }
}
