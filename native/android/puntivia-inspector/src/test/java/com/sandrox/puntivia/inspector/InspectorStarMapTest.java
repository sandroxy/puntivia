package com.sandrox.puntivia.inspector;

import android.os.Looper;
import com.sandrox.puntivia.location.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public final class InspectorStarMapTest {
    private InspectorStarMap.Bounds bounds(boolean viewport,double... xy) {
        List<GeoPoint> points=new ArrayList<>();
        for(int i=0;i<xy.length;i+=2)points.add(new GeoPoint(xy[i+1],xy[i],CoordinateSystem.WGS84));
        return new InspectorStarMap.Bounds(points,viewport);
    }
    @Test public void viewportKeepsCrossingLinesAndEnclosingPolygonsWithoutVisibleVertices() {
        InspectorStarMap.Bounds view=bounds(true,0,0,2,2);
        assertTrue(bounds(false,-1,1,3,1).intersects(view));
        assertTrue(bounds(false,-1,-1,3,-1,3,3,-1,3).intersects(view));
        assertTrue(bounds(false,2,2).intersects(view));
        assertFalse(bounds(false,3,3).intersects(view));
        InspectorStarMap.Bounds dateline=bounds(true,179,-2,-179,2);
        assertTrue(bounds(false,179.5,0).intersects(dateline));
        assertTrue(bounds(false,-179.5,0).intersects(dateline));
        assertFalse(bounds(false,0,0).intersects(dateline));
    }
    @Test public void mapSnapshotIncludesEveryKindBeyondTheFirstPageAndIgnoresListSearch() throws Exception {
        InspectorStars store=new InspectorStars(RuntimeEnvironment.getApplication());
        try {
            AtomicReference<Exception> failure=new AtomicReference<>();
            java.util.concurrent.atomic.AtomicInteger writes=new java.util.concurrent.atomic.AtomicInteger();
            for(int i=0;i<65;i++) {
                int kind=i%3;List<InspectorPlace> points=new ArrayList<>();
                for(int p=0;p<=kind;p++)points.add(new InspectorPlace(new GeoPoint(31+p*.01,121+i*.001,CoordinateSystem.GCJ02)));
                store.save(new InspectorStars.Item("fixture-"+i,"Saved "+i,kind,points),error->{if(error!=null)failure.set(error);writes.incrementAndGet();});
            }
            waitFor(()->writes.get()==65);assertNull(failure.get());
            AtomicReference<List<InspectorStars.Item>> page=new AtomicReference<>();
            store.load("Saved 0",0,true,(items,error)->{failure.set(error);page.set(items);});
            waitFor(()->page.get()!=null||failure.get()!=null);assertNull(failure.get());assertEquals(1,page.get().size());
            AtomicReference<List<InspectorStars.Item>> snapshot=new AtomicReference<>();
            store.snapshot((items,error)->{failure.set(error);snapshot.set(items);});
            waitFor(()->snapshot.get()!=null||failure.get()!=null);assertNull(failure.get());assertEquals(65,snapshot.get().size());
            assertEquals(3,snapshot.get().stream().map(item->item.kind).distinct().count());
        }finally{store.close();}
    }
    @Test public void changingDisplayKeepsTheLatestNameAndNeverResurrectsADeletedStar() throws Exception {
        InspectorPlace point = new InspectorPlace(new GeoPoint(31, 121, CoordinateSystem.GCJ02));
        InspectorStars.Item saved = new InspectorStars.Item("home", "Renamed", 0, Collections.singletonList(point));
        InspectorObjectDisplay hidden = new InspectorObjectDisplay(true, 125, true);
        InspectorStars store = new InspectorStars(RuntimeEnvironment.getApplication());
        AtomicReference<InspectorStars.Item> result = new AtomicReference<>();
        AtomicReference<Exception> failure = new AtomicReference<>();
        try {
            store.save(saved, failure::set);
            store.updateDisplay(saved.id, hidden, (item, error) -> {
                if (error != null) failure.set(error);
                result.set(item);
            });
            waitFor(() -> result.get() != null || failure.get() != null);
            assertNull(failure.get());
            assertEquals("Renamed", result.get().name);
            assertEquals(hidden, result.get().display);
            AtomicReference<List<InspectorStars.Item>> page = new AtomicReference<>();
            store.load("Renamed", 0, true, (items, error) -> { page.set(items); failure.set(error); });
            waitFor(() -> page.get() != null || failure.get() != null);
            assertNull(failure.get());
            assertEquals(hidden, page.get().get(0).display);
            store.remove(saved, failure::set);
            store.updateDisplay(saved.id, hidden.toggleHidden(), (item, error) -> failure.set(error));
            waitFor(() -> failure.get() != null);
            assertTrue(failure.get() instanceof android.database.sqlite.SQLiteException);
        } finally { store.close(); }
    }

    @Test public void repeatedAddPreservesSavedNameAndPayload() throws Exception {
        InspectorStars store=new InspectorStars(RuntimeEnvironment.getApplication());
        InspectorPlace point=new InspectorPlace(new GeoPoint(31,121,CoordinateSystem.GCJ02),"","Saved address","");
        InspectorStars.Item original=new InspectorStars.Item("repeated-add","My place",0,Collections.singletonList(point));
        AtomicReference<InspectorStars.Item> result=new AtomicReference<>();
        AtomicReference<Exception> failure=new AtomicReference<>();
        try {
            store.add(original,(item,error)->{result.set(item);failure.set(error);});
            waitFor(()->result.get()!=null||failure.get()!=null);assertNull(failure.get());result.set(null);
            store.add(new InspectorStars.Item(original.id,"",0,Collections.singletonList(new InspectorPlace(point.point))),
                (item,error)->{result.set(item);failure.set(error);});
            waitFor(()->result.get()!=null||failure.get()!=null);assertNull(failure.get());
            assertEquals("My place",result.get().name);assertEquals("Saved address",result.get().detail());
            AtomicReference<List<InspectorStars.Item>> saved=new AtomicReference<>();
            store.snapshot((items,error)->{saved.set(items);failure.set(error);});
            waitFor(()->saved.get()!=null||failure.get()!=null);assertNull(failure.get());
            assertEquals(1,saved.get().size());assertEquals(original.json(),saved.get().get(0).json());
        }finally{store.close();}
    }
    private void waitFor(java.util.function.BooleanSupplier complete) throws Exception {
        long end=System.nanoTime()+5_000_000_000L;
        while(!complete.getAsBoolean()&&System.nanoTime()<end){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(2);}
        assertTrue("Background operation completed",complete.getAsBoolean());
    }
}
