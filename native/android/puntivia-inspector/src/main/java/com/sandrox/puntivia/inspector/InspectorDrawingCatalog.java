package com.sandrox.puntivia.inspector;

import java.util.*;

/** Lists all managed geometry independently of the map's viewport-limited render collection. */
final class InspectorDrawingCatalog {
    static final class Entry {
        final String identity, key;
        final InspectorDrawing.Shape drawing;
        final InspectorStars.Item star;
        Entry(String key,InspectorDrawing.Shape drawing){this.key=key;this.drawing=drawing;star=null;identity=drawing.regionId;}
        Entry(InspectorStars.Item star){this.star=star;drawing=null;key="star."+star.id;identity=star.regionId==null?star.id:star.regionId;}
        String title(){return star==null?drawing.name:star.title();}
        int kind(){return star==null?drawing.type:star.kind;}
    }
    private final Map<String,Integer> order=new HashMap<>();
    private int sequence;
    List<Entry> entries(Map<String,InspectorDrawing.Shape> drawings,List<InspectorStars.Item> stars){
        Map<String,Entry> unique=new LinkedHashMap<>();
        for(Map.Entry<String,InspectorDrawing.Shape> drawing:drawings.entrySet())if(drawing.getValue().star==null){
            Entry entry=new Entry(drawing.getKey(),drawing.getValue());unique.put(entry.identity,entry);
        }
        for(InspectorStars.Item star:stars){Entry entry=new Entry(star);unique.put(entry.identity,entry);}
        order.keySet().retainAll(unique.keySet());
        for(String id:unique.keySet())if(!order.containsKey(id))order.put(id,sequence++);
        List<Entry> result=new ArrayList<>(unique.values());
        result.sort(Comparator.comparingInt(entry->order.get(entry.identity)));
        return result;
    }
    void clear(){order.clear();sequence=0;}
}
