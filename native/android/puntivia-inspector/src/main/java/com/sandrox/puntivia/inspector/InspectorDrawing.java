package com.sandrox.puntivia.inspector;

import android.widget.*;
import com.sandrox.puntivia.location.GeoPoint;
import com.sandrox.puntivia.map.PuntiviaMap;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The list manages visible objects; geometry is edited only on the shared main map. */
final class InspectorDrawing {
    private static final String DRAFT="puntivia.editor.preview";
    private static final int[] TYPES={pv_point_shape,pv_line_shape,pv_polygon_shape};
    private static final int STROKE=0xff427d68,FILL=0x334b9678;
    private static final class Shape {
        final int type; final String name; final List<GeoPoint> points;
        InspectorStars.Item star;
        Shape(int type,String name,List<GeoPoint> points) { this.type=type;this.name=name;this.points=new ArrayList<>(points); }
    }
    private final Map<String,Shape> objects=new LinkedHashMap<>();
    private final List<GeoPoint> vertices=new ArrayList<>();
    private final Deque<List<GeoPoint>> undo=new ArrayDeque<>();
    private String id,removedID,draftName="";
    private int sequence,type,editingVertex=-1;
    private Shape removed;
    private InspectorStars.Item star;
    private boolean saving,editing;
    private PuntiviaMap map;
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    InspectorDrawing(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout) { this.host=host;this.tools=tools;this.layout=layout; }
    void begin(String existing) { begin(existing,0); }
    private void begin(String existing,int selectedType) {
        if (editing) { host.beginDrawing(this); host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,layout.u.s(pv_drawing_finish_first)); return; }
        id=existing; Shape shape=objects.get(existing);
        star=shape==null?null:shape.star;type=shape==null?selectedType:shape.type;draftName=shape==null?"":shape.name;
        vertices.clear();if(shape!=null) vertices.addAll(shape.points);undo.clear();editingVertex=-1;editing=true;
        map=host.toolSurface(tools.maps);
        if(id!=null) map.objects.remove(id);
        host.beginDrawing(this);refresh(map);tools.replace(tools.page);
    }
    private void chooseKind() {
        InspectorSheet sheet=new InspectorSheet(layout.u,layout.u.s(pv_geometry_kind));
        sheet.content.addView(new InspectorChoiceOptions(layout,new String[]{layout.u.s(TYPES[0]),layout.u.s(TYPES[1]),layout.u.s(TYPES[2])},new String[]{"shape0","shape1","shape2"},null,-1,index -> {sheet.dialog.dismiss();begin(null,index);}));
        sheet.show();
    }
    void list(PuntiviaMap map) {
        this.map=map;
        if(editing) { layout.button(layout.page,pv_drawing_resume,"resumeDrawing",R.drawable.pv_map,() -> host.beginDrawing(this),false);layout.gap(layout.page,12); }
        layout.primary(layout.page,pv_new_object,"drawNew",this::chooseKind).setEnabled(!editing);
        if(!objects.isEmpty()) layout.section(pv_drawn_objects);
        LinearLayout group=layout.panel();
        for(Map.Entry<String,Shape> item:objects.entrySet()) {
            String key=item.getKey();Shape shape=item.getValue();
            InspectorToolLayout.Row row=layout.row(group,"object."+key,shape.name,layout.u.s(TYPES[shape.type]),R.drawable.pv_map,() -> show(key,shape));
            TextView more=layout.u.button(pv_drawing_options,"objectActions."+key,() -> options(key,shape));
            more.setText("•••");more.setContentDescription(layout.u.s(pv_drawing_options));
            row.view.addView(more,layout.lp(44,44));
        }
        if(removed!=null) layout.command(group,"restoreObject",layout.u.s(pv_restore_object),removed.name,R.drawable.pv_back,false,() -> {
            plot(map,removedID,removed.type,removed.name,removed.points,false);objects.put(removedID,removed);removed=null;tools.replace(tools.page);
        });
    }
    private void show(String key,Shape shape) {
        if(shape.star!=null) host.showStar(shape.star,true);
        else { plot(map,key,shape.type,shape.name,shape.points,false);host.fitWorkspace(shape.points,shape.name,layout.u.s(TYPES[shape.type])); }
    }
    private void options(String key,Shape shape) {
        InspectorSheet sheet=new InspectorSheet(layout.u,shape.name);
        layout.command(sheet.content,"editObject",layout.u.s(shape.type==0?pv_star_edit_point:pv_drawing_edit),"",R.drawable.pv_map,false,() -> {sheet.dialog.dismiss();begin(key);});
        layout.command(sheet.content,"renameObject",layout.u.s(pv_drawing_rename),"",0,false,() -> {
            sheet.dialog.dismiss();layout.form(pv_drawing_rename,new int[]{pv_object_name},new String[]{shape.name},values -> rename(key,shape,values[0]));
        });
        if(shape.star==null) layout.command(sheet.content,"starGeometry",layout.u.s(pv_star),"",R.drawable.pv_pin,false,() -> {sheet.dialog.dismiss();star(key,shape);});
        layout.command(sheet.content,"removeObject",layout.u.s(pv_remove_object),"",R.drawable.pv_stop,true,() -> {
            sheet.dialog.dismiss();removedID=key;removed=objects.remove(key);map.objects.remove(key);tools.replace(tools.page);
        });
        sheet.show();
    }
    private void rename(String key,Shape shape,String value) {
        String name=value.trim().isEmpty()?layout.u.s(TYPES[shape.type]):value.trim();
        Shape updated=new Shape(shape.type,name,shape.points);updated.star=shape.star;
        if(shape.star!=null) {
            InspectorStars.Item saved=new InspectorStars.Item(shape.star.id,name,shape.type,shape.star.points);
            host.stars().save(saved,error -> {
                if(error!=null) notice(error);else {importStar(map,saved);tools.replace(tools.page);}
            });
        } else {objects.put(key,updated);plot(map,key,updated.type,updated.name,updated.points,false);tools.replace(tools.page);}
    }
    private void star(String key,Shape shape) {
        List<InspectorPlace> points=new ArrayList<>();for(GeoPoint point:shape.points) points.add(new InspectorPlace(point));
        InspectorStars.Item saved=new InspectorStars.Item(UUID.randomUUID().toString(),shape.name,shape.type,points);
        host.stars().save(saved,error -> {
            if(error!=null) notice(error);else {map.objects.remove(key);objects.remove(key);importStar(map,saved);tools.replace(tools.page);host.notification.show(layout.surface.navigation,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_star_saved));}
        });
    }
    void renameDraft() {
        if(saving) return;
        layout.form(pv_drawing_rename,new int[]{pv_object_name},new String[]{draftName},values -> {draftName=values[0];host.refreshDrawing();});
    }
    void editVertices() {
        if(saving) return;
        InspectorSheet sheet=new InspectorSheet(layout.u,layout.u.s(pv_drawing_adjust_vertex));
        for(int i=0;i<vertices.size();i++) {
            final int index=i;
            InspectorToolLayout.Row row=layout.row(sheet.content,"vertex"+i,host.getString(pv_drawing_vertex,i+1),InspectorCoordinateText.format(vertices.get(i)),R.drawable.pv_map,() -> {
                editingVertex=index;sheet.dialog.dismiss();host.stageWorkspace(vertices.get(index),map.zoomLevel());host.refreshDrawing();
            });
            TextView remove=layout.u.button(pv_remove_object,"removeVertex"+i,() -> {undo.push(new ArrayList<>(vertices));vertices.remove(index);editingVertex=-1;sheet.dialog.dismiss();refresh(map);});
            remove.setText("×");remove.setContentDescription(layout.u.s(pv_remove_object));row.view.addView(remove,layout.lp(44,44));
        }
        sheet.show();
    }
    void add(PuntiviaMap map,GeoPoint point) {
        if(saving || point==null) return;
        undo.push(new ArrayList<>(vertices));
        if(editingVertex>=0 && editingVertex<vertices.size()) {vertices.set(editingVertex,point);editingVertex=-1;}
        else {if(type==0) vertices.clear();vertices.add(point);}refresh(map);
    }
    void undo(PuntiviaMap map) {if(!saving && !undo.isEmpty()){vertices.clear();vertices.addAll(undo.pop());editingVertex=-1;refresh(map);}}
    private void refresh(PuntiviaMap map) {
        host.refreshDrawing();
        if(vertices.isEmpty()) map.objects.remove(DRAFT);else plot(map,DRAFT,type,"",vertices,true);
    }
    private void plot(PuntiviaMap map,String key,int type,String name,List<GeoPoint> points,boolean preview) {
        int actual=preview?Math.min(type,points.size()-1):type;
        if(actual==0) map.objects.marker(key,points.get(0),name,8);
        else if(actual==1) map.objects.line(key,points,STROKE,3,7);
        else map.objects.polygon(key,points,FILL,STROKE,2,6);
    }
    boolean canSave(){return !saving && vertices.size()>=type+1;}
    boolean hasObjects(){return !objects.isEmpty();}
    boolean hasVertices(){return !vertices.isEmpty();}
    boolean canUndo(){return !saving && !undo.isEmpty();}
    boolean canEdit(){return !saving;}
    boolean editsStar(){return star!=null;}
    boolean replacingVertex(){return editingVertex>=0;}
    String title(){return draftName.isEmpty()?layout.u.s(TYPES[type]):draftName;}
    String detail(){return layout.u.s(TYPES[type])+" · "+host.getString(pv_geometry_point_count,vertices.size())+"\n"+layout.u.s(pv_drawing_map_hint);}
    String objectName(String key){Shape shape=objects.get(key);return shape==null?null:shape.name;}
    void importStar(PuntiviaMap map,InspectorStars.Item item){
        List<GeoPoint> points=new ArrayList<>();for(InspectorPlace place:item.points)points.add(place.mapPoint(host.runtime));
        Shape shape=new Shape(item.kind,item.title(),points);shape.star=item;String key="star."+item.id;plot(map,key,item.kind,item.title(),points,false);objects.put(key,shape);
    }
    boolean containsStar(String id){for(Shape shape:objects.values()) if(shape.star!=null&&shape.star.id.equals(id))return true;return false;}
    void detachStar(String id){if(removed!=null&&removed.star!=null&&removed.star.id.equals(id))removed.star=null;for(Shape shape:objects.values())if(shape.star!=null&&shape.star.id.equals(id))shape.star=null;}
    void save(PuntiviaMap map){
        if(!canSave())return;
        if(star==null){finish(map);return;}
        saving=true;host.refreshDrawing();List<InspectorPlace> points=new ArrayList<>();
        for(int i=0;i<vertices.size();i++){
            GeoPoint vertex=vertices.get(i);InspectorPlace old=i<star.points.size()?star.points.get(i):null;GeoPoint previous=old==null?null:old.mapPoint(host.runtime);
            points.add(previous!=null&&previous.latitude==vertex.latitude&&previous.longitude==vertex.longitude?old:new InspectorPlace(vertex));
        }
        InspectorStars.Item value=new InspectorStars.Item(star.id,draftName.trim().isEmpty()?layout.u.s(TYPES[type]):draftName.trim(),type,points);
        host.stars().save(value,error -> {saving=false;host.refreshDrawing();if(error!=null)notice(error);else{star=value;finish(map);}});
    }
    private void finish(PuntiviaMap map){
        String key=star!=null?"star."+star.id:id==null?"shape-"+(++sequence):id;
        Shape shape=new Shape(type,star!=null?star.title():draftName.trim().isEmpty()?layout.u.s(TYPES[type])+" "+sequence:draftName.trim(),vertices);shape.star=star;
        plot(map,key,type,shape.name,vertices,false);objects.put(key,shape);map.objects.remove(DRAFT);editing=false;undo.clear();host.endDrawing(this);
        tools.replace(tools.page);host.notification.show(host.ui.root,InspectorNotification.Kind.SUCCESS,layout.u.s(pv_drawing_saved));
    }
    void cancel(PuntiviaMap map){if(saving)return;hideDraft(map);editing=false;undo.clear();host.endDrawing(this);tools.replace(tools.page);}
    void hideDraft(PuntiviaMap map){if(map==null)return;map.objects.remove(DRAFT);Shape original=objects.get(id);if(original!=null)plot(map,id,original.type,original.name,original.points,false);}
    void renderAll(PuntiviaMap map){for(Map.Entry<String,Shape> entry:objects.entrySet()){Shape shape=entry.getValue();plot(map,entry.getKey(),shape.type,shape.name,shape.points,false);}}
    void removeAll(PuntiviaMap map){for(String key:objects.keySet())map.objects.remove(key);clear();}
    void clear(){objects.clear();vertices.clear();removed=null;id=null;editing=false;undo.clear();}
    private void notice(Exception error){host.notification.show(host.ui.root,InspectorNotification.Kind.ERROR,error.getMessage());}
}
