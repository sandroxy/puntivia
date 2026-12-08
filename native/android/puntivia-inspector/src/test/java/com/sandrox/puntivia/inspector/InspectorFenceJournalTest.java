package com.sandrox.puntivia.inspector;

import android.os.Looper;
import com.sandrox.puntivia.location.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public final class InspectorFenceJournalTest {
    private void await(BooleanSupplier done)throws Exception {
        long until=System.nanoTime()+30_000_000_000L;
        while(!done.getAsBoolean()&&System.nanoTime()<until){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.sleep(2);}
        assertTrue("Journal worker completed",done.getAsBoolean());
    }
    private InspectorFenceJournal.Page page(InspectorFenceJournal journal,String region,String id,int offset)throws Exception {
        AtomicReference<InspectorFenceJournal.Page> result=new AtomicReference<>();AtomicReference<Exception> failure=new AtomicReference<>();
        journal.page(region,id,offset,(value,error)->{failure.set(error);result.set(value);});await(()->result.get()!=null);assertNull(failure.get());return result.get();
    }
    @Test public void persistenceKeepsSnapshotAndRestoresAnIncompleteVisit()throws Exception {
        InspectorFenceJournal journal=new InspectorFenceJournal(RuntimeEnvironment.getApplication());
        InspectorFenceRegion region=new InspectorFenceRegion("A","Original",3,Arrays.asList(new InspectorPlace(new GeoPoint(31,121,CoordinateSystem.GCJ02))),125.0,"fence_drawn");
        InspectorFenceProjection.Event event=new InspectorFenceProjection.Event("session","A","enter",1000);
        AtomicBoolean done=new AtomicBoolean();AtomicReference<Exception> failure=new AtomicReference<>();
        journal.append(event,region,error->{failure.set(error);done.set(true);});await(done::get);assertNull(failure.get());
        assertEquals("running",page(journal,"A","session:A",0).selected.status);journal.close();
        InspectorFenceJournal reopened=new InspectorFenceJournal(RuntimeEnvironment.getApplication());
        try {
            InspectorFenceJournal.Page read=page(reopened,"A","session:A",0);
            assertEquals("interrupted",read.selected.status);assertNull(read.selected.finished);
            assertEquals("Original",read.regions.get("session:A").name);assertEquals(Double.valueOf(125),read.regions.get("session:A").radiusMeters);
            assertEquals(2,read.details.size());assertEquals("processEnded",read.details.get(1).evidence.get("reason"));
        }finally{reopened.close();}
    }
    @Test public void retentionAndPagesRemainBoundedAfterLongMonitoring()throws Exception {
        InspectorFenceJournal journal=new InspectorFenceJournal(RuntimeEnvironment.getApplication());
        AtomicInteger completed=new AtomicInteger();AtomicReference<Exception> failure=new AtomicReference<>();
        try {
            for(int i=0;i<10020;i++)journal.append(new InspectorFenceProjection.Event("run-"+i,null,"start",i),null,error->{if(error!=null)failure.set(error);completed.incrementAndGet();});
            await(()->completed.get()==10020);assertNull(failure.get());
            InspectorFenceJournal.Page first=page(journal,null,null,0),second=page(journal,null,null,30);
            assertEquals(30,first.rows.size());assertTrue(first.more);assertEquals(10019,first.rows.get(0).requested.longValue());
            assertNotEquals(first.rows.get(0).id,second.rows.get(0).id);
            assertTrue(page(journal,null,null,10000).rows.isEmpty());
        }finally{journal.close();}
    }
    @Test public void pagesGroupRunsByRegionAndKeepHistoricalSnapshots()throws Exception {
        InspectorFenceJournal journal=new InspectorFenceJournal(RuntimeEnvironment.getApplication());
        AtomicInteger completed=new AtomicInteger();AtomicReference<Exception> failure=new AtomicReference<>();
        try {
            for(int i=0;i<35;i++){
                String session="visit-"+i;long time=i*1000L;
                List<InspectorFenceProjection.Event> events=Arrays.asList(new InspectorFenceProjection.Event(session,null,"start",time),
                    new InspectorFenceProjection.Event(session,"A","registered",time+100),new InspectorFenceProjection.Event(session,"B","registered",time+200),
                    new InspectorFenceProjection.Event(session,null,"stop",time+900));
                for(InspectorFenceProjection.Event event:events){
                    InspectorFenceRegion snapshot=event.region==null?null:new InspectorFenceRegion(event.region,event.region+" name "+i,3,
                        Arrays.asList(new InspectorPlace(new GeoPoint(31,121,CoordinateSystem.GCJ02))),125.0,"fence_drawn");
                    journal.append(event,snapshot,error->{if(error!=null)failure.set(error);completed.incrementAndGet();});
                }
            }
            await(()->completed.get()==140);assertNull(failure.get());
            InspectorFenceJournal.Page first=page(journal,"A",null,0),second=page(journal,"A",null,30);
            assertEquals(30,first.rows.size());assertTrue(first.more);assertEquals(5,second.rows.size());assertFalse(second.more);
            assertEquals("visit-34:A",first.rows.get(0).id);assertEquals("visit-4:A",second.rows.get(0).id);
            assertEquals(2,first.archive.size());for(InspectorFenceJournal.HistoryRegion area:first.archive)assertEquals(35,area.count);
            InspectorFenceJournal.Page selected=page(journal,"A","visit-0:A",0);
            assertEquals("A name 0",selected.regions.get("visit-0:A").name);assertEquals(3,selected.details.size());
            assertEquals(Long.valueOf(800),selected.selected.duration());assertEquals("visit-4:A",page(journal,"A",null,30).rows.get(0).id);
            assertTrue(page(journal,null,null,0).rows.isEmpty());
        }finally{journal.close();}
    }
}
