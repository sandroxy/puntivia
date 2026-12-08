package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorDrawingCatalogTest {
    private final GeoPoint point=new GeoPoint(31,121,CoordinateSystem.GCJ02);
    private InspectorDrawing.Shape drawing(String identity){
        InspectorDrawing.Shape shape=new InspectorDrawing.Shape(0,identity,Arrays.asList(point));shape.regionId=identity;return shape;
    }
    private InspectorStars.Item star(String id,String identity){return new InspectorStars.Item(id,id,0,Arrays.asList(new InspectorPlace(point)),null,identity);}
    @Test public void includesOffscreenAndTemporaryPointStarsWithoutDuplicatingRenderedObjects(){
        InspectorDrawingCatalog catalog=new InspectorDrawingCatalog();
        Map<String,InspectorDrawing.Shape> rendered=new LinkedHashMap<>();
        rendered.put("shape-1",drawing("session"));
        InspectorStars.Item visible=star("visible","region-visible"),offscreen=star("offscreen","region-offscreen"),temporary=star("point:temporary",null);
        InspectorDrawing.Shape shape=drawing("region-visible");shape.star=visible;rendered.put("star.visible",shape);
        List<InspectorDrawingCatalog.Entry> rows=catalog.entries(rendered,Arrays.asList(visible,offscreen,temporary));
        assertEquals(4,rows.size());
        assertEquals("star.offscreen",rows.get(2).key);assertEquals("point:temporary",rows.get(3).identity);
        rendered.remove("star.visible");
        assertEquals(4,catalog.entries(rendered,Arrays.asList(visible,offscreen,temporary)).size());
    }
    @Test public void starTransitionsKeepOneIdentityAndListPositionThenDeleteOnce(){
        InspectorDrawingCatalog catalog=new InspectorDrawingCatalog();
        Map<String,InspectorDrawing.Shape> drawings=new LinkedHashMap<>();
        drawings.put("shape-1",drawing("first"));drawings.put("shape-2",drawing("second"));
        assertEquals("first",catalog.entries(drawings,Collections.emptyList()).get(0).identity);
        InspectorStars.Item saved=star("saved","first");
        assertEquals(2,catalog.entries(drawings,Arrays.asList(saved)).size());
        drawings.remove("shape-1");
        List<InspectorDrawingCatalog.Entry> rows=catalog.entries(drawings,Arrays.asList(saved));
        assertEquals("first",rows.get(0).identity);assertSame(saved,rows.get(0).star);
        drawings.put("star.saved",drawing("first"));
        rows=catalog.entries(drawings,Collections.emptyList());
        assertEquals(2,rows.size());assertEquals("first",rows.get(0).identity);assertNull(rows.get(0).star);
        drawings.remove("star.saved");
        assertEquals(1,catalog.entries(drawings,Collections.emptyList()).size());
    }
}
