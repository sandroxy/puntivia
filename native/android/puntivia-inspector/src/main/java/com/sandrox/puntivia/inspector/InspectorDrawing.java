package com.sandrox.puntivia.inspector;

import android.widget.*;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The catalog owns list ordering; the runtime collection holds session and currently rendered geometry. */
final class InspectorDrawing {
    private static final String DRAFT=InspectorGeometryRenderer.DRAFT;
    private static final int[] TYPES={pv_point_shape,pv_line_shape,pv_polygon_shape,pv_circle_shape};
    static final class Shape {
        final int type; final String name; final List<GeoPoint> points;
        InspectorStars.Item star;
        InspectorObjectDisplay display = InspectorObjectDisplay.DEFAULT;
        List<InspectorPlace> sourcePoints;
        Double radiusMeters; String regionId=UUID.randomUUID().toString();
        List<GeoPoint> bounds(){return type==3?InspectorGeometryValidation.circleBounds(points.get(0),radiusMeters):points;}
        Shape(int type,String name,List<GeoPoint> points) { this.type=type;this.name=name;this.points=new ArrayList<>(points); }
    }
    enum Layer { ALL, STARS, POINTS, LINES, AREAS, RANGES }
    static Layer layer(int kind, boolean starred) {
        if (kind == 0) return starred ? Layer.STARS : Layer.POINTS;
        return kind == 1 ? Layer.LINES : Layer.AREAS;
    }
    boolean visible(int kind, boolean starred, InspectorObjectDisplay display) {
        return !display.hidden && host.layerVisible(layer(kind, starred));
    }
    private final Map<String,Shape> objects=new LinkedHashMap<>();
    private final InspectorDrawingCatalog catalog=new InspectorDrawingCatalog();
    private final Set<String> changing=new HashSet<>();
    private final List<GeoPoint> vertices=new ArrayList<>();
    // Unchanged vertices retain their original coordinate system and place metadata across renumbering.
    private final Map<GeoPoint,InspectorPlace> vertexSources = new IdentityHashMap<>();
    private int insertion = -1;
    private static final class VertexChange {
        enum Kind { INSERT, REMOVE, REPLACE, RADIUS }
        final Kind kind; final int index; final GeoPoint point;
        Double radius;
        VertexChange(Kind kind,int index,GeoPoint point){this.kind=kind;this.index=index;this.point=point;}
    }
    private final Deque<VertexChange> undo=new ArrayDeque<>();
    private String id,removedID,draftName="",selectedID;
    private int sequence,type,editingVertex=-1;
    private Double circleRadius;
    private Shape removed;
    private InspectorStars.Item star;
    private boolean saving,editing,active,movedCursor;
    void cursorMoved(){movedCursor=true;}
    private PuntiviaMap map;
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    InspectorDrawing(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout) { this.host=host;this.tools=tools;this.layout=layout; }
    void begin(String existing) { begin(existing,0); }
    private void begin(String existing,int selectedType) {
        if (editing) { host.beginDrawing(this); host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,layout.u.s(pv_drawing_finish_first)); return; }
        Shape shape=objects.get(existing);
        if(shape!=null&&locked(shape.regionId))return;
        id=existing;
        star=shape==null?null:shape.star;type=shape==null?selectedType:shape.type;draftName=shape==null?"":star==null?shape.name:star.name;
        circleRadius=shape==null?null:shape.radiusMeters;
        vertices.clear();if(shape!=null) vertices.addAll(shape.points);undo.clear();editingVertex=-1;editing=true;movedCursor=false;
        insertion = -1;
        vertexSources.clear();
        if (shape != null && shape.sourcePoints != null) {
            for (int n = 0; n < Math.min(vertices.size(), shape.sourcePoints.size()); n++)
                vertexSources.put(vertices.get(n), shape.sourcePoints.get(n));
        }
        map=host.toolSurface(tools.maps);
        host.beginDrawing(this);tools.replace(tools.page);
        if(shape!=null)host.focusGeometry(shape.bounds());
    }
    private void chooseKind() {
        InspectorSheet sheet=new InspectorSheet(layout.u,layout.u.s(pv_geometry_kind));
        sheet.content.addView(new InspectorChoiceOptions(layout,new String[]{layout.u.s(TYPES[0]),layout.u.s(TYPES[1]),layout.u.s(TYPES[2]),layout.u.s(TYPES[3])},new String[]{"shape0","shape1","shape2","shape3"},null,-1,index -> {sheet.dialog.dismiss();begin(null,index);}));
        sheet.show();
    }
    void list(PuntiviaMap map) {
        this.map=map;
        if(editing) { layout.button(layout.page,pv_drawing_resume,"resumeDrawing",R.drawable.pv_map,() -> host.beginDrawing(this),false);layout.gap(layout.page,12); }
        layout.primary(layout.page,pv_new_object,"drawNew",this::chooseKind).setEnabled(!editing);
        layout.gap(layout.page, 12);
        layersRow(layout.panel());
        TextView count=layout.section(layout.u.s(pv_drawn_objects),"…");
        LinearLayout group=layout.panel();
        layout.row(group,"objectsLoading",layout.u.s(pv_history_loading),"",0,null);
        host.stars().snapshot((stars,error)->{
            if(group.getParent()!=layout.page)return;
            group.removeAllViews();
            if(error!=null){layout.row(group,"objectsError",error.getMessage(),"",0,null);return;}
            List<InspectorDrawingCatalog.Entry> entries=catalog.entries(objects,stars);
            int hidden = 0;
            for (InspectorDrawingCatalog.Entry entry : entries) {
                InspectorObjectDisplay display = entry.star == null ? entry.drawing.display : entry.star.display;
                if (!visible(entry.kind(), entry.star != null, display)) hidden++;
            }
            count.setText(hidden == 0 ? String.valueOf(entries.size()) : layout.u.s(pv_objects_hidden_count, entries.size(), hidden));
            for(InspectorDrawingCatalog.Entry entry:entries){
                String key=entry.key;Shape shape=entry.drawing;InspectorStars.Item saved=entry.star;
                InspectorObjectDisplay display = saved == null ? shape.display : saved.display;
                InspectorToolLayout.Row row = layout.row(group, "object."+key, entry.title(),
                    displayHint(layout.u.s(TYPES[entry.kind()]), display, entry.kind(), saved != null), 0,
                    () -> { if (saved == null) show(key,shape); else host.showStar(saved,true); });
                layout.objectKind(row, entry.kind());
                objectActions(row, key, display, saved, null,
                    () -> tools.replace(tools.page),
                    () -> { if (saved == null) renamePrompt(key,shape); else renameStar(saved, () -> tools.replace(tools.page)); },
                    () -> { if (saved == null) star(key,shape); else unstar(saved, () -> tools.replace(tools.page)); },
                    () -> { if (saved == null) remove(key); else confirmDeleteStar(saved, () -> tools.replace(tools.page)); });
            }
        });
        if(removed!=null) {
            layout.gap(layout.page,12);
            layout.button(layout.page,pv_restore_object,"restoreObject",0,() -> {
                objects.put(removedID,removed);plot(map,removedID,removed.type,removed.name,removed.points);removed=null;tools.replace(tools.page);
            },false).setText(layout.u.s(pv_restore_object)+" · "+removed.name);
        }
    }
    String displayHint(String information, InspectorObjectDisplay display, int kind, boolean starred) {
        String state = display.hidden ? layout.u.s(pv_object_hidden)
            : !host.layerVisible(layer(kind, starred)) ? layout.u.s(pv_object_layer_hidden) : "";
        if (display.rangeMeters != null) information = join(display.rangeMeters + " m", information);
        return join(state, information);
    }
    private static String join(String a, String b) { return a.isEmpty() ? b : b.isEmpty() ? a : a + " · " + b; }

    void objectActions(InspectorToolLayout.Row row, String key, InspectorObjectDisplay display, InspectorStars.Item saved,
                       Integer starIndex, Runnable refresh, Runnable rename, Runnable toggleStar, Runnable delete) {
        String suffix = starIndex == null ? "." + key : starIndex.toString();
        layout.rowAction(row, display.hidden ? R.drawable.pv_input_eye_off : R.drawable.pv_input_eye,
            display.hidden ? pv_object_show : pv_object_hide, (starIndex == null ? "visibilityObject" : "starVisibility") + suffix,
            false, () -> updateDisplay(key, saved, display.toggleHidden(), true, refresh));
        layout.rowAction(row, saved == null ? R.drawable.pv_star : R.drawable.pv_star_filled, saved == null ? pv_star : pv_unstar,
            (starIndex == null ? "starObject" : "starUnsave") + suffix, false, toggleStar);
        layout.rowAction(row, R.drawable.pv_more, pv_more_actions, (starIndex == null ? "moreObject" : "starMore") + suffix, false, () -> {
            InspectorSheet sheet = new InspectorSheet(layout.u, row.name.getText().toString());
            layout.row(sheet.content, (starIndex == null ? "renameObject" : "starRename") + suffix,
                layout.u.s(pv_drawing_rename), "", R.drawable.pv_edit, () -> { sheet.dialog.dismiss(); rename.run(); });
            layout.row(sheet.content, (starIndex == null ? "deleteObject" : "starDelete") + suffix,
                layout.u.s(pv_remove_object), "", R.drawable.pv_trash, () -> { sheet.dialog.dismiss(); delete.run(); })
                .name.setTextColor(layout.u.bad);
            sheet.show();
        });
    }
    private String layerSummary() {
        return layout.u.s(host.hiddenLayers.isEmpty() ? pv_layer_status_all :
            host.hiddenLayers.contains(Layer.ALL) ? pv_layer_status_off : pv_layer_status_some);
    }
    private void setLayerEnabled(Switch control, boolean enabled) {
        control.setEnabled(enabled);
        InspectorToolLayout.Row row = (InspectorToolLayout.Row)control.getTag(R.id.puntivia_row);
        row.view.setEnabled(enabled);
        row.name.setAlpha(enabled ? 1f : 0.45f);
    }
    void layersRow(LinearLayout group) {
        layout.row(group, "objectLayers", layout.u.s(pv_object_layers), layerSummary(), R.drawable.pv_down, () -> {
            InspectorSheet sheet = new InspectorSheet(layout.u, layout.u.s(pv_object_layers));
            int[] names = {pv_layer_all, pv_layer_stars, pv_layer_points, pv_layer_lines, pv_layer_areas, pv_layer_ranges};
            java.util.List<Switch> controls = new ArrayList<>();
            for (Layer layer : Layer.values()) {
                Switch toggle = layout.toggle(sheet.content, layout.u.s(names[layer.ordinal()]), "",
                    "layer_" + layer.name().toLowerCase(Locale.ROOT), !host.hiddenLayers.contains(layer), enabled -> {
                        host.setLayerVisible(layer, enabled);
                        if (layer == Layer.ALL) for (int n = 1; n < controls.size(); n++) setLayerEnabled(controls.get(n), enabled);
                    });
                controls.add(toggle);
                setLayerEnabled(toggle, layer == Layer.ALL || !host.hiddenLayers.contains(Layer.ALL));
            }
            sheet.content.addView(layout.text(layout.u.s(pv_layer_note), 13, layout.u.sub, false));
            sheet.onDismiss(() -> tools.replace(tools.page));
            sheet.show();
        });
    }
    private void show(String key,Shape shape) { host.showDrawing(this,key,shape,true); }
    void show(String key, boolean focus) { Shape shape=objects.get(key); if(shape!=null)host.showDrawing(this,key,shape,focus); }
    Shape object(String key) { return objects.get(key); }
    void select(String key) {
        if(Objects.equals(selectedID,key))return;
        String previous=selectedID;selectedID=key;
        if(map!=null)for(String keyID:new String[]{previous,key}) {Shape shape=objects.get(keyID);if(shape!=null&&(!active||!Objects.equals(id,keyID)))plot(map,keyID,shape.type,shape.name,shape.points);}
    }
    boolean onObject(String key) {
        if(active && key.startsWith(DRAFT+".vertex.")) {
            if (inserting()) host.notification.show(host.ui.root, InspectorNotification.Kind.ERROR, layout.u.s(pv_drawing_duplicate_vertex));
            else selectVertex(Integer.parseInt(key.substring((DRAFT+".vertex.").length())));
            return true;
        }
        if(!active&&objects.containsKey(key)){show(key,false);return true;}
        return false;
    }
    private void renamePrompt(String key,Shape shape) {
        layout.form(pv_drawing_rename,new int[]{pv_object_name},new String[]{shape.star==null?shape.name:shape.star.name},values -> rename(key,shape,values[0]));
    }
    void updateDisplay(String key, InspectorStars.Item star, InspectorObjectDisplay value, boolean dismiss, Runnable finished) {
        if (!changing.add(key)) return;
        if (star == null) {
            Shape shape = objects.get(key);
            if (shape != null) shape.display = value;
            changing.remove(key);
            host.displayChanged(key, dismiss && value.hidden);
            finished.run();
            return;
        }
        host.stars().updateDisplay(star.id, value, (saved, error) -> {
            changing.remove(key);
            if (error != null) notice(error);
            else {
                Shape current = objects.get(key);
                if (current != null && current.star != null) {
                    current.display = saved.display;
                    current.star = saved;
                }
            }
            host.displayChanged(key, error == null && dismiss && value.hidden);
            finished.run();
        });
    }
    void renameStar(InspectorStars.Item item,Runnable finished){
        layout.form(pv_drawing_rename,new int[]{pv_object_name},new String[]{item.name},values->{
            InspectorStars.Item renamed=new InspectorStars.Item(item.id,values[0],item.kind,item.points,item.radiusMeters,item.regionId,item.display);
            host.stars().save(renamed,error->{
                if(error!=null){notice(error);return;}
                if(containsStar(item.id)){importStar(map,renamed);host.refreshDrawingSelection();}
                finished.run();host.notification.show(layout.surface.navigation,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_star_renamed));
            });
        });
    }
    void remove(String key) {
        Shape shape=objects.get(key);if(shape==null||locked(shape.regionId))return;
        if(shape.star!=null){confirmDeleteStar(shape.star,() -> tools.replace(tools.page));return;}
        removeVisible(key,true);tools.replace(tools.page);
        host.notification.show(host.ui.root,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_object_removed));
    }
    private void removeVisible(String key,boolean undoable) {
        Shape shape=objects.get(key);
        if(map!=null)host.geometryRenderer.remove(map,key);
        objects.remove(key);
        if(Objects.equals(selectedID,key))selectedID=null;
        if(undoable){removed=shape;removedID=key;}
        else if(Objects.equals(removedID,key)){removed=null;removedID=null;}
        host.refreshDrawingSelection();
    }
    void confirmDeleteStar(InspectorStars.Item item,Runnable finished) {
        if(locked(item.regionId==null?item.id:item.regionId))return;
        InspectorDialog confirm=new InspectorDialog(layout.u);
        confirm.setTitle(pv_remove_object);confirm.setMessage(layout.u.s(pv_star_delete_confirm));
        confirm.setButton(android.content.DialogInterface.BUTTON_NEGATIVE,layout.u.s(pv_cancel),false,null);
        confirm.setButton(android.content.DialogInterface.BUTTON_POSITIVE,layout.u.s(pv_remove_object),true,(dialog,which) -> {
            String key="star."+item.id;if(!changing.add(key))return;
            host.stars().remove(item,error -> {
                changing.remove(key);
                if(error!=null){notice(error);return;}
                removeVisible(key,false);finished.run();
                host.notification.show(host.ui.root,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_object_removed));
            });
        });confirm.show();
    }
    void unstar(InspectorStars.Item item,Runnable finished) {
        String key="star."+item.id;if(!changing.add(key))return;
        final List<GeoPoint> points=new ArrayList<>();
        try {for(InspectorPlace point:item.points)points.add(point.mapPoint(host.runtime));}
        catch(RuntimeException error){changing.remove(key);notice(error);return;}
        host.stars().remove(item,error -> {
            changing.remove(key);if(error!=null){notice(error);return;}
            Shape shape=new Shape(item.kind,item.title(),points);shape.sourcePoints=item.points;shape.display=item.display;shape.radiusMeters=item.radiusMeters;shape.regionId=item.regionId==null?item.id:item.regionId;
            objects.put(key,shape);
            if(map!=null)plot(map,key,shape.type,shape.name,shape.points);
            host.refreshDrawingSelection();finished.run();
            host.notification.show(host.ui.root,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_star_removed));
        });
    }
    private void rename(String key,Shape shape,String value) {
        String name=value.trim().isEmpty()&&shape.star==null?defaultName(key,shape.type):value.trim();
        Shape updated=new Shape(shape.type,name,shape.points);updated.star=shape.star;updated.display=shape.display;updated.sourcePoints=shape.sourcePoints;updated.radiusMeters=shape.radiusMeters;updated.regionId=shape.regionId;
        if(shape.star!=null) {
            InspectorStars.Item saved=new InspectorStars.Item(shape.star.id,name,shape.type,shape.star.points,shape.radiusMeters,shape.regionId,shape.display);
            host.stars().save(saved,error -> {
                if(error!=null) notice(error);else {importStar(map,saved);host.refreshDrawingSelection();tools.replace(tools.page);}
            });
        } else {objects.put(key,updated);plot(map,key,updated.type,updated.name,updated.points);host.refreshDrawingSelection();tools.replace(tools.page);}
    }
    void star(String key,Shape shape) {
        if(shape.star!=null||!changing.add(key))return;
        List<InspectorPlace> points=new ArrayList<>();
        if(shape.sourcePoints!=null)points.addAll(shape.sourcePoints);else for(GeoPoint point:shape.points)points.add(new InspectorPlace(point));
        String identity=key.startsWith("star.")?key.substring(5):UUID.randomUUID().toString();
        InspectorStars.Item saved=new InspectorStars.Item(identity,shape.name,shape.type,points,shape.radiusMeters,shape.regionId,shape.display);
        host.stars().save(saved,error -> {
            changing.remove(key);
            if(error!=null) notice(error);else {
                boolean selected=Objects.equals(selectedID,key);
                if(map!=null)host.geometryRenderer.remove(map,key);objects.remove(key);
                importStar(map,saved);if(selected)host.replaceDrawingSelection(this,"star."+saved.id,objects.get("star."+saved.id));
                tools.replace(tools.page);host.notification.show(host.ui.root,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_star_saved));
            }
        });
    }
    void renameDraft() {
        if(saving) return;
        layout.form(pv_drawing_rename,new int[]{pv_object_name},new String[]{draftName},values -> {draftName=values[0];host.refreshDrawing();});
    }
    void editVertices() {
        if(saving || inserting()) return;
        if(type==3){
            layout.form(pv_circle_radius,new int[]{pv_radius_metres},new String[]{circleRadius==null?"":circleRadius.toString()},values -> {
                double value=Double.parseDouble(values[0]); if(!Double.isFinite(value)||value<=0)throw new IllegalArgumentException(layout.u.s(pv_input_positive_number));
                if(!Objects.equals(circleRadius,value)){VertexChange change=new VertexChange(VertexChange.Kind.RADIUS,0,null);change.radius=circleRadius;undo.push(change);}
                circleRadius=value;refresh(map);
            });return;
        }
        InspectorSheet sheet=new InspectorSheet(layout.u,layout.u.s(pv_drawing_adjust_vertex));
        renderVertices(sheet);sheet.show();
    }
    private void renderVertices(InspectorSheet sheet) {
        sheet.content.removeAllViews();
        if (type == 1 && !vertices.isEmpty()) insertionRow(sheet, 0);
        for(int i=0;i<vertices.size();i++) {
            final int index=i;
            InspectorToolLayout.Row row=layout.row(sheet.content,"vertex"+i,host.ui.s(pv_drawing_vertex,i+1),InspectorCoordinateText.format(vertices.get(i)),0,() -> {
                sheet.dialog.dismiss();selectVertex(index);
            });
            layout.rowAction(row,R.drawable.pv_trash,pv_remove_object,"removeVertex"+i,true,() -> {
                undo.push(new VertexChange(VertexChange.Kind.INSERT,index,vertices.get(index)));vertices.remove(index);editingVertex=-1;refresh(map);
                if(vertices.isEmpty())sheet.dialog.dismiss();else renderVertices(sheet);
            });
            if (index + 1 < vertices.size() || (type == 2 && vertices.size() >= 3))
                insertionRow(sheet, index + 1);
        }
    }
    private String slotTitle(int slot) {
        return slot == 0 ? layout.u.s(pv_vertex_prepend)
            : host.ui.s(pv_vertex_between, slot, slot == vertices.size() ? 1 : slot + 1);
    }
    private void insertionRow(InspectorSheet sheet, int slot) {
        TextView button = layout.button(sheet.content, pv_vertex_insert, "insertVertex"+slot, 0, () -> {
            sheet.dialog.dismiss();
            if (saving || slot > vertices.size() || vertices.isEmpty()) return;
            insertion = slot;
            editingVertex = -1;
            movedCursor = false;
            refresh(map);
            GeoPoint next = afterInsertion(), previous = beforeInsertion();
            if (previous == null) host.stageWorkspace(next, map.zoomLevel());
            else {
                double delta = (next.longitude - previous.longitude + 540) % 360 - 180;
                double middle = (previous.longitude + delta / 2 + 540) % 360 - 180;
                host.stageWorkspace(new GeoPoint((next.latitude + previous.latitude) / 2, middle, next.coordinateSystem), map.zoomLevel());
            }
        }, false);
        button.setText("＋  " + slotTitle(slot));
    }
    boolean inserting() { return insertion >= 0; }
    GeoPoint beforeInsertion() { return insertion > 0 ? vertices.get(insertion - 1) : null; }
    GeoPoint afterInsertion() { return inserting() ? vertices.get(insertion % vertices.size()) : null; }
    void drawGuide(android.graphics.Canvas canvas, android.graphics.Point anchor, android.graphics.Paint stroke) {
        if (!active || map == null || !map.isReady()) return;
        for (GeoPoint vertex : new GeoPoint[]{beforeInsertion(), afterInsertion()}) {
            if (vertex == null) continue;
            android.graphics.Point end = map.screenPosition(vertex);
            if (end != null) canvas.drawLine(anchor.x, anchor.y, end.x, end.y, stroke);
        }
    }
    private void selectVertex(int index) {
        if(saving||inserting()||index<0||index>=vertices.size())return;
        editingVertex=index;movedCursor=false;refresh(map);host.stageWorkspace(vertices.get(index),map.zoomLevel());
    }
    void add(PuntiviaMap map,GeoPoint point) {
        if(saving || point==null) return;
        if (inserting()) {
            if ((beforeInsertion() != null && InspectorGeometryValidation.same(beforeInsertion(), point))
                    || InspectorGeometryValidation.same(afterInsertion(), point)) {
                host.notification.show(host.ui.root, InspectorNotification.Kind.ERROR, layout.u.s(pv_drawing_duplicate_vertex));
                return;
            }
            undo.push(new VertexChange(VertexChange.Kind.REMOVE, insertion, null));
            vertices.add(insertion, point);
            insertion = -1;
            refresh(map);
            return;
        }
        if(type==3){if(vertices.isEmpty()){undo.push(new VertexChange(VertexChange.Kind.REMOVE,0,null));vertices.add(point);}else{undo.push(new VertexChange(VertexChange.Kind.REPLACE,0,vertices.get(0)));vertices.set(0,point);}refresh(map);return;}
        if(!movedCursor&&editingVertex>=0&&editingVertex<vertices.size())point=vertices.get(editingVertex);
        if(editingVertex>=0&&editingVertex<vertices.size()&&InspectorGeometryValidation.same(vertices.get(editingVertex),point)){editingVertex=-1;refresh(map);return;}
        if(editingVertex<0&&!vertices.isEmpty()&&InspectorGeometryValidation.same(vertices.get(vertices.size()-1),point)){host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,layout.u.s(pv_drawing_duplicate_vertex));return;}
        if(editingVertex>=0 && editingVertex<vertices.size()) {
            undo.push(new VertexChange(VertexChange.Kind.REPLACE,editingVertex,vertices.get(editingVertex)));
            vertices.set(editingVertex,point);editingVertex=-1;
        } else {undo.push(new VertexChange(VertexChange.Kind.REMOVE,vertices.size(),null));vertices.add(point);}refresh(map);
    }
    void undo(PuntiviaMap map) {
        if(saving||inserting()||undo.isEmpty())return;
        VertexChange change=undo.pop();
        switch(change.kind){
            case INSERT: vertices.add(change.index,change.point);break;
            case REMOVE: vertices.remove(change.index);break;
            case REPLACE: vertices.set(change.index,change.point);break;
            case RADIUS: circleRadius=change.radius;break;
        }
        editingVertex=-1;refresh(map);
    }
    private void refresh(PuntiviaMap map) {
        host.refreshDrawing();
        host.geometryRenderer.draft(map,vertices,type,editingVertex,circleRadius);
    }
    void refreshAppearance(){if(map!=null)refresh(map);}
    private void plot(PuntiviaMap map,String key,int type,String name,List<GeoPoint> points) {
        Shape shape=objects.get(key);
        if (shape == null || (active && Objects.equals(id, key))) return;
        boolean selected = Objects.equals(selectedID, key);
        if (!selected && !visible(type, shape.star != null, shape.display)) {
            host.geometryRenderer.remove(map, key);
            return;
        }
        host.geometryRenderer.draw(map,key,type,name,points,shape.star!=null,selected,shape.radiusMeters);
        if (type == 0) host.geometryRenderer.range(map, key, points.get(0),
            shape.display.rangeEnabled && host.layerVisible(Layer.RANGES) ? shape.display.rangeMeters : null, selected);
    }
    boolean canSave(){return !inserting() && !saving && (type==0 ? map!=null&&map.isReady() : vertices.size()>=(type==3?1:type+1)&&(type!=3||circleRadius!=null));}
    boolean isPoint(){return type==0;}
    boolean isCircle(){return type==3;}
    String radiusText(){return layout.u.s(pv_circle_radius)+(circleRadius==null?"":" · "+java.math.BigDecimal.valueOf(circleRadius).stripTrailingZeros().toPlainString());}
    private boolean locked(String id) {
        if(!host.fences().protects(id))return false;
        host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,layout.u.s(pv_fence_locked));return true;
    }
    List<InspectorFenceRegion> regions() {
        List<InspectorFenceRegion> result=new ArrayList<>();
        for(Shape shape:objects.values())if(shape.star==null&&(shape.type==2||shape.type==3||
                (shape.type==0 && shape.display.rangeMeters!=null))) {
            List<InspectorPlace> points=shape.sourcePoints;
            if(points==null){points=new ArrayList<>();for(GeoPoint p:shape.points)points.add(new InspectorPlace(p));}
            result.add(new InspectorFenceRegion(shape.regionId,shape.name,shape.type==0?3:shape.type,points,shape.type==0?Double.valueOf(shape.display.rangeMeters):shape.radiusMeters,"fence_drawn"));
        }
        return result;
    }
    boolean hasObjects(){for(Shape shape:objects.values())if(shape.star==null)return true;return false;}
    boolean hasVertices(){return !vertices.isEmpty();}
    int vertexCount(){return vertices.size();}
    boolean canUndo(){return !inserting() && !saving && !undo.isEmpty();}
    boolean canEdit(){return !saving;}
    boolean editsStar(){return star!=null;}
    boolean replacingVertex(){return editingVertex>=0;}
    private String defaultName(String key,int kind){return layout.u.s(TYPES[kind])+(key==null?" "+(sequence+1):key.startsWith("shape-")?" "+key.substring(6):"");}
    String title(){return draftName.isEmpty()?star==null?defaultName(id,type):star.title():draftName;}
    String detail(){return inserting()?slotTitle(insertion)+"\n"+layout.u.s(pv_vertex_position):type==3?layout.u.s(pv_drawing_circle_hint):type==0?layout.u.s(pv_drawing_point_hint):editingVertex>=0?host.ui.s(pv_drawing_editing_vertex,editingVertex+1)+"\n"+layout.u.s(pv_drawing_point_hint):host.ui.s(pv_geometry_point_count,vertices.size());}
    String objectName(String key){Shape shape=objects.get(key);return shape==null?null:shape.name;}
    void importStar(PuntiviaMap map,InspectorStars.Item item){
        List<GeoPoint> points=new ArrayList<>();for(InspectorPlace place:item.points)points.add(place.mapPoint(host.runtime));
        importStar(map,item,points);
    }
    void importStar(PuntiviaMap map,InspectorStars.Item item,List<GeoPoint> points){
        this.map=map;
        Shape shape=new Shape(item.kind,item.title(),points);shape.star=item;shape.sourcePoints=item.points;shape.display=item.display;shape.radiusMeters=item.radiusMeters;shape.regionId=item.regionId==null?item.id:item.regionId;String key="star."+item.id;objects.put(key,shape);if(map!=null)plot(map,key,item.kind,item.title(),points);
    }
    Set<String> displayedStars(){Set<String> result=new HashSet<>();for(Map.Entry<String,Shape> entry:objects.entrySet())if(entry.getValue().star!=null)result.add(entry.getKey());return result;}
    boolean isChanging(String key) { return changing.contains(key); }
    boolean protectedStar(String key){return Objects.equals(selectedID,key)||(editing&&Objects.equals(id,key))||changing.contains(key);}
    void hideStar(String key){if(map!=null)host.geometryRenderer.remove(map,key);objects.remove(key);}
    boolean containsStar(String id){for(Shape shape:objects.values()) if(shape.star!=null&&shape.star.id.equals(id))return true;return false;}
    void save(PuntiviaMap map){
        Shape original=objects.get(id);if(original!=null&&locked(original.regionId))return;
        if(!canSave())return;
        if(type==0&&(vertices.isEmpty()||movedCursor)){GeoPoint point=host.drawingCoordinate();if(point==null)return;vertices.clear();vertices.add(point);}
        if(type!=0&&editingVertex>=0){GeoPoint point=host.drawingCoordinate();if(point==null)return;add(map,point);}
        if((type==1||type==2)&&!InspectorGeometryValidation.valid(vertices,type==2)){host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,layout.u.s(pv_drawing_invalid_geometry));return;}
        if(star==null){finish(map);return;}
        saving=true;host.refreshDrawing();
        List<InspectorPlace> points=preservedVertices();
        InspectorStars.Item value=new InspectorStars.Item(star.id,draftName.trim(),type,points,circleRadius,star.regionId==null?star.id:star.regionId,original.display);
        host.stars().save(value,error -> {saving=false;host.refreshDrawing();if(error!=null)notice(error);else{star=value;finish(map);}});
    }
    private void finish(PuntiviaMap map){
        String key=star!=null?"star."+star.id:id==null?"shape-"+(++sequence):id;
        Shape shape=new Shape(type,star!=null?star.title():draftName.trim().isEmpty()?defaultName(key,type):draftName.trim(),vertices);shape.star=star;
        Shape previous=objects.get(id);
        if (previous != null) shape.display = previous.display;
        shape.radiusMeters=circleRadius;shape.regionId=star!=null?(star.regionId==null?star.id:star.regionId):previous==null?UUID.randomUUID().toString():previous.regionId;shape.sourcePoints=preservedVertices();
        vertexSources.clear();
        objects.put(key,shape);plot(map,key,type,shape.name,vertices);host.geometryRenderer.clearDraft(map);editing=false;active=false;undo.clear();host.endDrawing(this);show(key,false);
        tools.replace(tools.page);host.notification.show(host.ui.root,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_drawing_saved));
    }
    private List<InspectorPlace> preservedVertices() {
        List<InspectorPlace> places = new ArrayList<>(vertices.size());
        for (GeoPoint vertex : vertices) {
            InspectorPlace source = vertexSources.get(vertex);
            places.add(source != null ? source : new InspectorPlace(vertex));
        }
        return places;
    }
    void cancel(PuntiviaMap map){
        if(saving)return;
        if(inserting()){insertion=-1;refresh(map);return;}
        vertexSources.clear();
        hideDraft(map);editing=false;undo.clear();host.endDrawing(this);tools.replace(tools.page);}
    void showDraft(PuntiviaMap map){this.map=map;active=true;if(id!=null)host.geometryRenderer.remove(map,id);refresh(map);}
    void hideDraft(PuntiviaMap map){active=false;if(map==null)return;host.geometryRenderer.clearDraft(map);Shape original=objects.get(id);if(original!=null)plot(map,id,original.type,original.name,original.points);}
    void surfaceClosed(){map=null;active=false;}
    void renderAll(PuntiviaMap map){this.map=map;if(map==null)return;for(Map.Entry<String,Shape> entry:objects.entrySet()){if(active&&Objects.equals(id,entry.getKey()))continue;Shape shape=entry.getValue();plot(map,entry.getKey(),shape.type,shape.name,shape.points);}}
    void removeAll(PuntiviaMap map){for(Shape shape:objects.values())if(shape.star==null&&locked(shape.regionId))return;for(String key:new ArrayList<>(objects.keySet()))if(objects.get(key).star==null)removeVisible(key,false);removed=null;host.refreshDrawingSelection();}
    void clear(){selectedID=null;objects.clear();catalog.clear();vertices.clear();vertexSources.clear();insertion=-1;removed=null;id=null;editing=false;active=false;undo.clear();}
    private void notice(Exception error){host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,error.getMessage());}
}
