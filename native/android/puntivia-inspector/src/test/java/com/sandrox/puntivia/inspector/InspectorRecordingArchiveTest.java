package com.sandrox.puntivia.inspector;

import java.io.File;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorRecordingArchiveTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    private Event report(int i, String outcome, String accuracy) {
        Map<String,String> fields = new HashMap<>();
        fields.put("session","s"); fields.put("attempt","1"); fields.put("sequence",Integer.toString(i));
        fields.put("latitude","31"); fields.put("longitude","120"); fields.put("coordinateSystem","wgs84");
        long wall = 1000L*i;
        return new Event(Kind.REPORT,wall,wall-500,new InspectorHistoryDatabase.Record("id"+i,wall,
                outcome,fields,Collections.singletonMap("preference",accuracy),Collections.singletonMap("value","0")),false);
    }

    @Test public void committedPrefixReopensWithPauseAndSettings() throws Exception {
        File file = new File(directory.newFolder(),"archive.sqlite");
        try (InspectorRecordingArchive db = new InspectorRecordingArchive(file,MAX_BYTES)) {
            assertNull(db.latest());
            db.append("a",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),report(1,"fixAccepted","high")));
            db.append("a",Arrays.asList(report(2,"sampleOutOfOrder","high"),report(3,"fixAccepted","high"),
                    new Event(Kind.BACKGROUND,3500,3000,null,false)));
        }
        try (InspectorRecordingArchive db = new InspectorRecordingArchive(file,MAX_BYTES)) {
            InspectorRecording.Capture prefix = db.latest();
            assertEquals(Kind.BACKGROUND,prefix.lastEvent);
            assertEquals(3500,prefix.frozen);
            assertEquals(3000,prefix.accumulated);
            assertEquals(1,prefix.discarded);
            assertEquals(0,prefix.distance(),0);
            List<String> settings = new ArrayList<>();
            db.visit("a",event -> {
                if (event.kind==Kind.REPORT) {
                    settings.add(event.row.arguments.get("preference"));
                    assertEquals("0",event.row.actual.get("value"));
                }
            });
            assertEquals(Arrays.asList("high","high","high"),settings);
            db.append("a",Arrays.asList(new Event(Kind.OPEN,101000,3000,null,false),
                    report(102,"fixAccepted","low"),new Event(Kind.PAUSE,103000,5000,null,false),
                    new Event(Kind.END,104000,5000,null,false)));
            db.rename("a","河岸");
            db.append("b",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),new Event(Kind.END,520,20,null,false)));
            db.rename("b","河岸");
            assertEquals("b",db.latest().id);
            assertNull(db.latest().distance());
            InspectorRecording.Capture saved=db.read("a");
            assertEquals("河岸",saved.name);
            assertEquals(InspectorTrack.Link.SEPARATE,saved.path.get(2).link);
            assertEquals(2,saved.pauseCount);
            assertArrayEquals(new long[]{3500,101000},saved.pauses.get(0));
            assertArrayEquals(new long[]{103000,104000},saved.pauses.get(1));
            assertEquals(5000,saved.accumulated);
            assertThrows(IllegalStateException.class,()->db.append("a",Collections.singletonList(report(4,"fixAccepted","high"))));
        }
    }

    @Test public void historyExpiryDoesNotChangeActiveEvidence() throws Exception {
        try (InspectorRecordingArchive db = new InspectorRecordingArchive(null,MAX_BYTES);
             InspectorHistoryDatabase history = new InspectorHistoryDatabase(null,10,1_000_000,5000)) {
            Event first = report(1,"fixAccepted","high"), second = report(2,"sampleOutOfOrder","low");
            db.append("a",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),first,second,
                    new Event(Kind.END,2500,2000,null,false)));
            history.append(first.row,1000);
            history.append(second.row,2000);
            assertEquals(2,history.read(null,10,2000).total());
            assertEquals(0,history.read(null,10,10000).total());
            List<String> settings = new ArrayList<>();
            db.visit("a",event -> {
                if (event.kind==Kind.REPORT) settings.add(event.row.arguments.get("preference"));
            });
            assertEquals(Arrays.asList("high","low"),settings);
            assertEquals(1,db.latest().discarded);
            assertEquals(2,db.latest().reports.size());
        }
    }

    @Test public void capacityFailurePreservesLastTransaction() throws Exception {
        File file = new File(directory.newFolder(),"archive.sqlite");
        try (InspectorRecordingArchive db = new InspectorRecordingArchive(file,128*1024)) {
            db.append("a",Collections.singletonList(new Event(Kind.OPEN,500,0,null,false)));
            List<Event> rows = new ArrayList<>();
            for (int i=1;i<=1000;i++) rows.add(report(i,"fixAccepted","high"));
            assertThrows(android.database.sqlite.SQLiteException.class,()->db.append("a",rows));
            assertEquals(Kind.OPEN,db.latest().lastEvent);
            db.append("a",Collections.singletonList(rows.get(0)));
            assertEquals(1,db.latest().reports.size());
        }
    }

    @Test public void fullRecordingKeepsAllEvidence() throws Exception {
        try (InspectorRecordingArchive db = new InspectorRecordingArchive(null,MAX_BYTES)) {
            ArrayList<Event> rows = new ArrayList<>();
            rows.add(new Event(Kind.OPEN,500,0,null,false));
            for (int i=1;i<=InspectorRecording.LIMIT;i++) rows.add(report(i,"fixAccepted","high"));
            rows.add(new Event(Kind.FULL,10000000,9999500,null,false));
            db.append("a",rows);
            InspectorRecording.Capture data=db.latest();
            assertEquals(Kind.FULL,data.lastEvent);
            assertEquals(10000,data.path.size());
            assertEquals(1,data.sections());
            assertTrue(db.usedBytes()>0 && !db.nearLimit());
        }
    }
}
