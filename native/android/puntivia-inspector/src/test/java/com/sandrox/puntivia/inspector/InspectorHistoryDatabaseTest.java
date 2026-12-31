package com.sandrox.puntivia.inspector;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorHistoryDatabaseTest {
    @Test public void clearReclaimsMultiplePagesAndTheLogRemainsWritable() throws Exception {
        File file = new File(directory.newFolder(), "history.sqlite");
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            List<InspectorHistoryDatabase.Record> rows = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                rows.add(record("old-" + i, 100, "fixAccepted",
                        Collections.singletonMap("address", String.join("", Collections.nCopies(80, "湖滨路")))));
            }
            database.append(rows, 100);
            assertEquals(rows.size(), database.read(null, 50, 101).total());
            database.clear();
            assertEquals(0, database.read(null, 50, 102).total());
            database.clear();
            database.append(record("new", 103), 103);
        }
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            assertEquals(Collections.singletonList("new"), ids(database.read(null, 50, 104)));
        }
    }

    @Test public void reviewKeepsRepeatedFixesAtTheirOriginalTimes() {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(10);
        String[] longitude = {"0","0","0","0.001","0.001","0","0","0","0","0.000000001"};
        int[] time = {0,30,60,70,130,140,200,220,225,235};
        for (int n=0;n<time.length;n++) {
            Map<String,String> f = new HashMap<>();
            f.put("attempt",n<7 ? "1" : "2"); f.put("session","a"); f.put("sequence",String.valueOf(n+1));
            f.put("latitude","0"); f.put("longitude",longitude[n]); f.put("coordinateSystem","wgs84");
            f.put("sampledAtMs",String.valueOf(time[n]*1000));
            reader.accept(record("f"+n,n,"fixAccepted",f));
        }
        InspectorTrack track = reader.finish();
        assertFalse(track.singlePlace);
        assertEquals(10,track.measured);
        assertEquals(215000,track.playback.durationMs);
        assertEquals(2,track.repeatedAt(0,false).last);
        assertEquals(0,track.repeatedAt(2,false).first);
        assertNull(track.repeatedAt(2,true));
        assertEquals(0,track.playback.frameAt(59000).coordinate.longitude,0);
        assertEquals(0.0005,track.playback.frameAt(65000).coordinate.longitude,1e-9);
        assertEquals(3,track.repeatedAt(3,true).first);
        assertEquals(6,track.repeatedAt(5,false).last);
        assertEquals(7,track.repeatedAt(7,false).first);
        assertEquals(8,track.repeatedAt(7,false).last);
        assertNull(track.repeatedAt(9,false));
        assertTrue(track.distanceMeters > 200);
    }

    private InspectorHistoryDatabase.Record observation(int seq, long received, String... options) {
        Map<String,String> f = new HashMap<>();
        f.put("session","a"); f.put("attempt","1"); f.put("sequence",String.valueOf(seq));
        f.put("latitude","0"); f.put("longitude","0"); f.put("coordinateSystem","wgs84");
        for (int i = 0; i < options.length; i += 2) f.put(options[i],options[i + 1]);
        String outcome = f.remove("outcome");
        return record("fix" + seq, received, outcome == null ? "fixAccepted" : outcome, f);
    }

    private InspectorTrack review(InspectorHistoryDatabase.Record... rows) {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(rows.length);
        for (InspectorHistoryDatabase.Record row : rows) reader.accept(row);
        return reader.finish();
    }

    @Test public void reviewAccountsForReplayCallbacksWithoutBreakingOrChangingTheClock() {
        InspectorTrack track = review(observation(1, 1000, "sampledAtMs","100"),
                observation(2, 1001, "outcome","sampleOutOfOrder"),
                observation(3, 1002, "outcome","networkCacheReplay"),
                observation(4, 1003, "outcome","sampleTimeRepeated"),
                observation(5, 3200, "sampledAtMs","1600","longitude","0.02","source","GNSS"));
        assertFalse(track.receiptTimeline);
        assertEquals(5,track.retained);
        assertEquals(2,track.measured);
        assertEquals(1500,track.playback.durationMs);
        assertTrue(track.playback.frameAt(750).interpolated);
        assertNull(review(observation(1,0), observation(3,1,"outcome","sampleTimeRepeated"),
                observation(4,2)).playback);
    }

    @Test public void reviewSharesOneInstantOnlyForCoincidentObservations() {
        InspectorTrack track = review(observation(1,0,"sampledAtMs","50"),
                observation(2,500,"source","GNSS"), observation(3,500,"source","NETWORK"),
                observation(4,60000,"longitude","0.02"));
        assertTrue(track.receiptTimeline);
        assertEquals(4,track.measured);
        assertEquals(60000,track.playback.durationMs);
        assertEquals(2,track.lastStop(500));
        assertEquals("GNSS",track.stops.get(1).source);
        assertEquals("NETWORK",track.stops.get(2).source);
        assertNull(review(observation(1,500),observation(2,500,"longitude","0.005")).playback);
        InspectorTrack reversed = review(observation(1,0,"sampledAtMs","300"),
                observation(2,100),observation(3,200,"sampledAtMs","100"),observation(4,300));
        assertEquals(2,reversed.sections);
        assertEquals(200,reversed.playback.durationMs);
    }

    @Test public void reviewClassifiesGaps() {
        InspectorTrack track = review(observation(1,0), observation(2,1000),
                observation(3,1500,"outcome","providerUnavailable"),
                observation(4,3000,"longitude","0.01"), observation(5,4000,"longitude","0.01"));
        assertEquals(2,track.sections);
        assertEquals(4,track.measured);
        assertTrue(track.stops.get(2).gapBefore);
        assertEquals(Double.valueOf(0),track.distanceMeters);
        assertEquals(2000,track.playback.durationMs);
        assertEquals(3000,track.playback.frameAt(1000).sampledAtMs);
        assertFalse(track.playback.frameAt(1000).interpolated);
        assertTrue(review(observation(1,0),observation(2,1),observation(4,2,"outcome","sampleOutOfOrder"),
                observation(5,3),observation(6,4)).stops.get(2).gapBefore);
        assertFalse(review(observation(1,0),observation(2,1),observation(3,2,"outcome","providerFailed"),
                observation(5,3),observation(6,4)).stops.get(2).gapBefore);
        assertFalse(review(observation(1,0),observation(2,1),observation(4,1),
                observation(5,2)).stops.get(2).gapBefore);
        assertFalse(review(observation(1,0),observation(2,1),observation(4,2),
                observation(6,4),observation(7,5)).stops.get(2).gapBefore);
    }

    @Test public void reviewVerifiesFloorContinuity() {
        InspectorHistoryDatabase.Record a = observation(1,0,"buildingID","a","floor","1");
        InspectorHistoryDatabase.Record b = observation(2,1,"buildingID","a","floor","1");
        InspectorHistoryDatabase.Record c = observation(3,2,"buildingID","a");
        assertEquals(1,review(a,b,c,observation(4,3,"buildingID","a","floor","1")).sections);
        InspectorTrack change = review(a,b,c,observation(4,3,"buildingID","a","floor","2"),
                observation(5,4,"buildingID","a","floor","2"));
        assertEquals(2,change.sections);
        assertFalse(change.stops.get(2).gapBefore);
        assertFalse(review(a,b,observation(4,3,"buildingID","b","floor","1"),
                observation(5,4,"buildingID","b","floor","1")).stops.get(2).gapBefore);
    }

    @Test public void reviewRequiresRecoveryEvent() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null)) {
            db.append(Arrays.asList(observation(1,0,"requestIDs","r"),observation(2,10,"requestIDs","r"),
                    observation(3,30,"attempt","2","requestIDs","r"),
                    observation(4,40,"attempt","2","requestIDs","r")),40);
            assertFalse(db.track("r",40).stops.get(2).gapBefore);
            db.saveRequests(Collections.emptyList(),Arrays.asList(
                    record("early",5,"recoveryRestart",Collections.singletonMap("attemptKey","a:1")),
                    record("other",15,"recoveryRestart",Collections.singletonMap("attemptKey","b:1"))),40);
            assertFalse(db.track("r",40).stops.get(2).gapBefore);
            db.saveRequests(Collections.emptyList(),Collections.singletonList(
                    record("match",20,"recoveryRestart",Collections.singletonMap("attemptKey","a:1"))),40);
            assertTrue(db.track("r",40).stops.get(2).gapBefore);
        }
    }

    @Test public void reviewSeparatesReceiptTimesFromSamplingTimes() {
        InspectorTrack.Reader reader = new InspectorTrack.Reader(8);
        for (int n=1;n<=6;n++) {
            Map<String,String> f = new HashMap<>();
            f.put("attempt","1"); f.put("session","a"); f.put("sequence",String.valueOf(n));
            f.put("latitude","0"); f.put("longitude","0"); f.put("coordinateSystem","wgs84");
            if (n==3 || n>=5) f.put("sampledAtMs",String.valueOf(n*10));
            reader.accept(record("r"+n,n*200,"fixAccepted",f));
            if (n==2) {
                InspectorTrack received = reader.finish();
                assertTrue(received.receiptTimeline);
                assertTrue(received.singlePlace);
                assertEquals(2,received.measured);
                assertEquals(0,received.distanceMeters,0);
                assertEquals(200,received.playback.durationMs);
            }
        }
        InspectorTrack timed = reader.finish();
        assertTrue(timed.receiptTimeline);
        assertEquals(6,timed.retained);
        assertEquals(6,timed.measured);
        assertEquals(200,timed.stops.get(0).timeMs);
        assertEquals(1000,timed.playback.durationMs);
    }

    @Test public void playbackUsesRetainedRequestOrderAcrossPagesAndCutsMissingEdges() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null)) {
            List<InspectorHistoryDatabase.Record> rows = new ArrayList<>();
            for (int i = 0; i < 60; i++) {
                Map<String,String> f = new HashMap<>();
                f.put("attempt",i < 5 ? "1" : "2");
                f.put("sequence",String.valueOf(i < 8 ? i + 1 : i + 2));
                f.put("session","a");
                f.put("requestIDs","a:request:1");
                f.put("sampledAtMs",String.valueOf(i * 1000));
                f.put("coordinateSystem","wgs84");
                f.put("latitude","0");
                f.put("longitude","0");
                f.put("accuracyMeters","0");
                f.put("source","GNSS");
                f.put("floor",i < 10 ? "1" : "2");
                rows.add(record("row"+i,100,i == 2 ? "coordinateRejected" : "fixAccepted",f));
            }
            database.append(rows,100);
            InspectorTrack result = database.track("a:request:1",101);
            assertEquals(60,result.retained);
            assertEquals(59,result.measured);
            assertEquals(5,result.sections);
            assertEquals(54000,result.playback.durationMs);
            assertEquals(3000,result.playback.frameAt(1000).sampledAtMs);
            assertEquals(1000,result.stops.get(1).timeMs);
            assertEquals(result.stops.get(1).progressMs,result.stops.get(2).progressMs);
            assertEquals(0,result.stops.get(1).section);
            assertEquals(1,result.stops.get(2).section);
            assertEquals(0,result.lastStop(999));
            assertEquals(2,result.lastStop(1000));
            assertEquals(result.playback.durationMs,result.stops.get(result.measured - 1).progressMs);
            assertEquals(Double.valueOf(0),result.stops.get(0).accuracy);
            assertEquals("GNSS",result.stops.get(0).source);
            assertEquals(Double.valueOf(0),result.distanceMeters);
            assertNull(database.track("b:request:1",101).playback);
            assertNull(database.track("a:request:1",700000000).playback);
            assertEquals(60,database.track("a:request:1",101).retained);
        }
    }
    @Test public void journalKeepsAttemptsIntactAcrossPagesAndNeverJoinsIndependentFailures() throws Exception {
        try(var db=new InspectorHistoryDatabase(new File(directory.newFolder(),"history.sqlite"))) {
            var a=record("a:request:1",100,"cancelled",Map.of("recordKind","request","session","a","attemptKeys","a:1\na:2"));
            var b=record("a:request:2",120,"failed",Map.of("recordKind","request","session","a","attemptKeys","a:1","callbackCount","0"));
            var events=new ArrayList<InspectorHistoryDatabase.Record>();
            Map<String,String> key=Map.of("attemptKey","a:1","attempt","1");
            events.add(record("start",100,"initializing",key));
            for(int i=0;i<52;i++) events.add(record("retry"+i,130+i,"recoveryRequest",key));
            events.add(record("timeout",200,"firstFixTimeout",Map.of("attemptKey","a:1","attempt","1","failure","true","nativeCode","506")));
            events.add(record("restart",240,"recoveryRestart",key));
            events.add(record("stop",240,"providerStopped",key));
            events.add(record("again",250,"initializing",Map.of("attemptKey","a:2","attempt","2")));
            events.add(record("stale",300,"watchStale",Map.of("attemptKey","b:1","attempt","1")));
            for(int i=0;i<2;i++) events.add(record("geo"+i,301+i,"mapAuthentication",
                    Map.of("attemptKey","a:0","attempt","0","nativeCode","1506","failure","true")));
            db.saveRequests(List.of(a,b),events,310);
            var journal=db.journal(320);
            var f=new InspectorEventJournal.Filter();
            var all=journal.select(f,e->e.outcome);
            assertEquals(5,all.groups.size());
            assertEquals(2,all.independent);
            assertEquals(3,all.failures);
            assertNull(InspectorServiceRun.eventKey(record("bad",100,"initializing",Map.of("attemptKey","a:1","attempt","2"))));
            assertEquals(60,all.events.size());
            assertTrue(all.groups.get(2).entry.run.requests.isEmpty());
            var run=all.groups.get(4).entry.run;
            assertEquals(56,run.events.size());
            assertEquals(-1,run.current);
            assertTrue(run.simultaneous(55));
            assertEquals("restart",run.events.get(54).id);
            assertEquals(2,run.requests.size());
            assertEquals(all.groupByEvent.get("start"),all.groupByEvent.get("stop"));
            f.kind=InspectorEventJournal.Kind.SHARED;
            assertEquals(1,journal.select(f,e->e.outcome).groups.size());
            f.kind=InspectorEventJournal.Kind.RETRY;
            assertEquals(53,journal.select(f,e->e.outcome).events.size());
            f.kind=InspectorEventJournal.Kind.INCOMPLETE;
            assertEquals(2,journal.select(f,e->e.outcome).groups.size());
            f.kind=InspectorEventJournal.Kind.STALE;
            assertEquals(1,journal.select(f,e->e.outcome).events.size());
            f.kind=InspectorEventJournal.Kind.FAILURE;
            f.search="506";
            var found=journal.select(f,e->e.outcome);
            assertEquals(1,found.events.size());
            assertEquals(56,found.groups.get(0).entry.events.size());
            f.kind=InspectorEventJournal.Kind.ALL;
            f.search="FiRsTFiX";
            assertEquals("timeout",journal.select(f,e->e.outcome).events.get(0).id);
            f.search="";
            f.dates=new InspectorHistoryActivity.Span(190,200);
            var gap=journal.select(f,e->e.outcome);
            assertEquals(1,gap.groups.size());
            assertTrue(gap.events.isEmpty());
            assertEquals(1,journal.activity.count(f.dates).requests);
            f.kind=InspectorEventJournal.Kind.FAILURE;
            assertTrue(journal.select(f,e->e.outcome).groups.isEmpty());
            f.dates=new InspectorHistoryActivity.Span(200,240);
            assertEquals(1,journal.select(f,e->e.outcome).events.size());
            assertTrue(db.journal(800000000).entries.isEmpty());
            assertEquals(5,journal.entries.size());
        }
    }

    @Test public void serviceEventsBelongToTheExactRunAcrossSharedAndRestartedRequests() throws Exception {
        try (var db = new InspectorHistoryDatabase(new File(directory.newFolder(),"history.sqlite"))) {
            var current = record("a:request:2",125,"completed",Map.of("recordKind","request","session","a",
                    "attemptKeys","a:1","startedAtMs","125","endedAtMs","126"));
            var restarting = record("a:request:1",99,"cancelled",Map.of("recordKind","request","session","a",
                    "attemptKeys","a:11\na:1\na:1","startedAtMs","99","endedAtMs","251"));
            var other = record("b:request:2",125,"completed",Map.of("recordKind","request","session","b","attemptKeys","b:1"));
            var wrong = record("a:request:9",125,"completed",Map.of("recordKind","request","session","a","attemptKeys","a:10"));
            var start = record("start",100,"initializing",Map.of("attemptKey","a:1","failure","false"));
            var stop = record("stop",200,"providerStopped",Map.of("attemptKey","a:1"));
            var failure = record("problem",120,"firstFixTimeout",Map.of("attemptKey","a:1","failure","true"));
            var independent = record("global",125,"authenticationFailed",Map.of("attemptKey","a:0","failure","true"));
            var retry = record("retry",250,"providerStopped",Map.of("attemptKey","a:11"));
            db.saveRequests(Arrays.asList(other,wrong,current,restarting),Arrays.asList(stop,failure,start,independent,retry),260);
            var runs = db.runs(current,Collections.emptyMap(),261);
            assertEquals(1,runs.size());
            var run = runs.get(0);
            assertEquals(2,run.requests.size());
            assertEquals(1,run.current);
            assertEquals(3,run.events.size());
            assertEquals("start",run.events.get(0).id);
            assertEquals("stop",run.events.get(2).id);
            assertEquals(1,run.failures);
            assertEquals(.25,run.span(current).from,.00001);
            assertEquals(.26,run.span(current).to,.00001);
            assertNull(run.span(restarting));
            assertEquals(5,db.events(null,261).size());
            runs=db.runs(restarting,Collections.emptyMap(),261);
            assertEquals(2,runs.size());
            assertEquals("a:1",runs.get(0).key);
            assertEquals("a:11",runs.get(1).key);
            assertFalse(runs.get(1).timed());
            assertEquals(1,runs.get(1).events.size());
            assertTrue(db.runs(independent,Collections.emptyMap(),261).isEmpty());
            var known = db.runs(current,Map.of(restarting.id,record(restarting.id,99,"active",
                    Map.of("recordKind","request","session","a","attemptKeys","a:1","startedAtMs","99"))),261).get(0);
            assertEquals("active",known.requests.get(0).outcome);
            assertNull(known.span(known.requests.get(0)));
            var expired = db.runs(current,Collections.emptyMap(),800000000).get(0);
            assertFalse(expired.timed());
            assertEquals(1,expired.requests.size());
            assertTrue(expired.events.isEmpty());
        }
    }

    @Test public void recoveryAttemptsStaySeparateAcrossBatchesAndAmbiguousClocksAreNotScaled() throws Exception {
        try (var db = new InspectorHistoryDatabase(null)) {
            var keys = new ArrayList<String>();
            for(int i=257;i>=1;i--) keys.add("a:"+i);
            keys.addAll(List.of("a:0","a:01","b:1","a:1"));
            var request = record("a:request:1",1,"cancelled",Map.of("session","a","recordKind","request",
                    "startedAtMs","1","endedAtMs","400","attemptKeys",String.join("\n",keys)));
            var peer = record("a:request:2",100,"completed",Map.of("session","a","recordKind","request",
                    "startedAtMs","100","endedAtMs","120","attemptKeys","a:257"));
            var events = new ArrayList<InspectorHistoryDatabase.Record>();
            for(int i=0;i<16;i++) {
                String stage=i<2 ? "initializing" : i==15 ? "providerStopped" : "joinedProvider";
                events.add(record("step"+i,90+3*i,stage,Map.of("attemptKey","a:257","failure","false")));
            }
            db.saveRequests(List.of(request,peer),events,401);
            var runs=db.runs(request,Map.of(),402);
            assertEquals(257,runs.size());
            assertEquals("a:1",runs.get(0).key);
            assertTrue(runs.get(0).events.isEmpty());
            var last=runs.get(256);
            assertEquals("a:257",last.key);
            assertEquals(16,last.events.size());
            assertEquals("step15",last.events.get(15).id);
            assertEquals(2,last.requests.size());
            assertNull(last.start);
            assertNull(last.span(peer));
        }
    }

    @Rule public TemporaryFolder directory = new TemporaryFolder();
    private InspectorHistoryDatabase.Record record(String id, long time, String outcome, Map<String,String> fields) {
        return new InspectorHistoryDatabase.Record(id, time, outcome, fields,
                Collections.singletonMap("fixture", "requested"), Collections.singletonMap("fixture", "readback"));
    }
    private InspectorHistoryDatabase.Record record(String id, long time) { return record(id, time, "fixAccepted", Collections.emptyMap()); }
    private List<String> ids(InspectorHistoryDatabase.Page page) {
        List<String> values = new ArrayList<>(); for (InspectorHistoryDatabase.Record record : page.records) values.add(record.id); return values;
    }
    @Test
    public void taskScopeKeepsCountsAndPagingIsolatedWithoutDuplicatingRecords() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null)) {
            database.append(record("outside", 100), 100);
            database.append(
                record("a1", 101, "fixAccepted", Collections.singletonMap("backgroundTaskID", "a")), 101);
            database.append(
                record("a2", 102, "sampleOutOfOrder", Collections.singletonMap("backgroundTaskID", "a")),
                102);
            database.append(
                record("b1", 103, "fixAccepted", Collections.singletonMap("backgroundTaskID", "b")), 103);
            InspectorHistoryDatabase.Page page = database.read(null, 1, 0, 103, "a");
            assertEquals(2, page.total());
            assertEquals(Collections.singletonList("a2"), ids(page));
            assertEquals(Collections.singletonList("a1"), ids(database.read(null, 1, 1, 103, "a")));
            assertEquals(Collections.singletonList("a2"), ids(database.read("discarded", 50, 0, 103, "a")));
            assertEquals(0, database.read(null, 50, 0, 103, "missing").total());
            assertEquals(4, database.read(null, 50, 103).total());
        }
    }
    @Test
    public void addingTaskIndexPreservesLegacyHistory() throws Exception {
        File file = new File(directory.newFolder(), "legacy.sqlite");
        android.database.sqlite.SQLiteDatabase legacy =
            android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file, null);
        legacy.execSQL(
            "CREATE TABLE observations (id TEXT PRIMARY KEY, received INTEGER NOT NULL, category TEXT NOT NULL, bytes INTEGER NOT NULL, payload TEXT NOT NULL)");
        String payload = record("legacy", 100).json();
        legacy.execSQL("INSERT INTO observations VALUES (?,?,?,?,?)",
            new Object[] {
                "legacy", 100, "accepted", payload.getBytes(StandardCharsets.UTF_8).length, payload});
        legacy.close();
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            database.append(
                record("task", 101, "fixAccepted", Collections.singletonMap("backgroundTaskID", "a")), 101);
            assertEquals(Arrays.asList("task", "legacy"), ids(database.read(null, 50, 101)));
            assertEquals(Collections.singletonList("task"), ids(database.read(null, 50, 0, 101, "a")));
        }
    }
    @Test public void reopeningPreservesRejectedSamplesMeasuredZeroAndActualConfiguration() throws Exception {
        File file = new File(directory.newFolder(), "history.sqlite");
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            database.append(record("zero", 100, "fixAccepted", Collections.singletonMap("accuracyMeters", "0")), 100);
            database.append(record("rejected", 101, "sampleOutOfOrder", Collections.emptyMap()), 101);
        }
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            InspectorHistoryDatabase.Page page = database.read(null, 50, 101);
            assertEquals(2, page.total()); assertEquals(Integer.valueOf(1), page.counts.get("discarded"));
            assertNull(page.records.get(0).fields.get("accuracyMeters"));
            assertEquals("0", page.records.get(1).fields.get("accuracyMeters"));
            assertEquals("readback", page.records.get(0).actual.get("fixture"));
            assertEquals("requested", page.records.get(0).arguments.get("fixture"));
            assertEquals(Collections.singletonList("rejected"), ids(database.read("discarded", 50, 101)));
        }
    }
    @Test public void originalReportLookupUsesIdentityAndHonorsRetention() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null,2,4096,100)) {
            db.append(record("older",50,"sampleOutOfOrder",Collections.singletonMap("sampledAtMs","0")),50);
            db.append(record("other",51),51);
            InspectorHistoryDatabase.Record row = db.observation("older",150);
            assertEquals("sampleOutOfOrder",row.outcome);
            assertEquals("0",row.fields.get("sampledAtMs"));
            assertEquals("readback",row.actual.get("fixture"));
            assertNull(db.observation("older",151));
            assertNull(db.observation("not-saved",151));
            db.append(record("new",151),151);
            assertNull(db.observation("older",151));
            assertEquals("other",db.observation("other",151).id);
            db.clear();
            assertNull(db.observation("other",151));
        }
    }
    @Test public void countAgeDeduplicationAndPagingStayBounded() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null, 3, 4096, 100)) {
            for (int i = 1; i <= 5; i++) database.append(record("" + i, i * 10), 50);
            database.append(record("5", 50), 50);
            InspectorHistoryDatabase.Page page = database.read(null, 2, 50);
            assertEquals(3, page.total()); assertEquals(Arrays.asList("5", "4"), ids(page));
            assertEquals(Collections.singletonList("3"), ids(database.read(null, 2, 2, 50)));
            database.append(record("expired", -1000), 50);
            assertEquals(Collections.singletonList("5"), ids(database.read(null, 50, 145)));
            assertEquals(0, database.read(null, 50, 151).total());
        }
    }
    @Test public void missingIndoorCodesRemainDistinctFromStoredZeroAfterReopen() throws Exception {
        File file = new File(directory.newFolder(), "indoor.sqlite");
        Map<String,String> values = new LinkedHashMap<>();
        values.put("provider.indoorCoverage", "0");
        values.put("provider.indoorSource", "0");
        values.put("satellites", "0");
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            database.append(record("older", 100), 100);
            database.append(record("current", 101, "fixAccepted", values), 101);
        }
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            List<InspectorHistoryDatabase.Record> rows = database.read(null, 10, 102).records;
            assertEquals(values, rows.get(0).fields);
            assertFalse(rows.get(1).fields.containsKey("provider.indoorCoverage"));
        }
    }

    @Test public void byteQuotaKeepsNewestAndOversizedRecordDoesNotDestroyHistory() throws Exception {
        Map<String,String> payload = Collections.singletonMap("payload", String.join("", Collections.nCopies(100, "x")));
        InspectorHistoryDatabase.Record sample = record("1", 100, "fixAccepted", payload);
        int quota = sample.json().getBytes(StandardCharsets.UTF_8).length * 2;
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null, 10, quota, 1000)) {
            database.append(sample, 100);
            database.append(record("2", 101, "fixAccepted", payload), 101);
            database.append(record("3", 102, "fixAccepted", payload), 102);
            database.append(record("0", 99, "fixAccepted", payload), 102);
            assertEquals(Arrays.asList("3", "2"), ids(database.read(null, 50, 102)));
            Map<String,String> huge = Collections.singletonMap("payload", String.join("", Collections.nCopies(4096, "x")));
            assertThrows(IllegalArgumentException.class, () -> database.append(record("huge", 103, "fixAccepted", huge), 103));
            assertEquals(2, database.read(null, 50, 103).total());
            assertTrue(database.read(null, 50, 103).bytes <= quota);
            database.clear(); assertEquals(0, database.read(null, 50, 103).total());
        }
    }
    @Test public void tenThousandRecordsKeepFilteredPagesBoundedAcrossReopen() throws Exception {
        File file = new File(directory.newFolder(), "history.sqlite");
        List<InspectorHistoryDatabase.Record> batch = new ArrayList<>();
        Map<String,String> fields = Collections.singletonMap("payload", String.join("", Collections.nCopies(1200, "x")));
        for (int i = 0; i < 10080; i++) batch.add(record(String.format(Locale.ROOT, "%05d", i), 100000 + i / 2,
                i % 3 == 0 ? "sampleOutOfOrder" : "fixAccepted", fields));
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) { database.append(batch, 110000); }
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(file)) {
            long start = System.nanoTime();
            InspectorHistoryDatabase.Page page = database.read(null, 50, 110000);
            assertEquals(10000, page.total()); assertEquals(50, page.records.size()); assertEquals("10079", page.records.get(0).id);
            assertEquals("00080", database.read(null, 50, 9950, 110000).records.get(49).id);
            InspectorHistoryDatabase.Page filtered = database.read("discarded", 50, 3000, 110000);
            assertEquals(50, filtered.records.size());
            for (InspectorHistoryDatabase.Record record : filtered.records) assertEquals("discarded", record.category());
            database.append(batch.subList(10000, 10080), 110000);
            InspectorHistoryDatabase.Page repeated = database.read(null, 50, 110000);
            assertEquals(page.counts, repeated.counts); assertEquals(page.bytes, repeated.bytes);
            System.out.println("History 10k: reopen/read/deep-page/filter/deduplicate checks ms=" + (System.nanoTime() - start) / 1000000);
        }
    }
    @Test public void failedBatchRollsBackEvictionsAndCachedSummary() throws Exception {
        try (InspectorHistoryDatabase database = new InspectorHistoryDatabase(null, 2, 2048, 100)) {
            database.append(Arrays.asList(record("1", 100), record("2", 101)), 101);
            InspectorHistoryDatabase.Page before = database.read(null, 50, 101);
            InspectorHistoryDatabase.Record huge = record("huge", 102, "fixAccepted",
                    Collections.singletonMap("payload", String.join("", Collections.nCopies(4096, "x"))));
            assertThrows(IllegalArgumentException.class, () -> database.append(Arrays.asList(record("3", 102), huge), 102));
            InspectorHistoryDatabase.Page after = database.read(null, 50, 102);
            assertEquals(ids(before), ids(after)); assertEquals(before.counts, after.counts); assertEquals(before.bytes, after.bytes);
            assertEquals(before.retentionRevision, after.retentionRevision);
            assertArrayEquals(before.distribution.counts, after.distribution.counts);
            database.append(record("3", 102), 102);
            assertEquals(Arrays.asList("3", "2"), ids(database.read(null, 50, 102)));
        }
    }

    @Test public void partialIndexesRecoverWithoutChangingPayload() throws Exception {
        File file = new File(directory.newFolder(), "partial.sqlite");
        InspectorHistoryDatabase.Record sample=record("old",100,"fixAccepted",Collections.singletonMap("source","GNSS"));
        try(android.database.sqlite.SQLiteDatabase old=android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(file,null)) {
            old.execSQL("CREATE TABLE observations(id TEXT PRIMARY KEY,received INTEGER NOT NULL,category TEXT NOT NULL,bytes INTEGER NOT NULL,payload TEXT NOT NULL,source TEXT,outcome TEXT)");
            String json=sample.json();
            old.execSQL("INSERT INTO observations(id,received,category,bytes,payload) VALUES(?,?,?,?,?)",new Object[]{sample.id,100,"accepted",json.getBytes(StandardCharsets.UTF_8).length,json});
        }
        try(InspectorHistoryDatabase db=new InspectorHistoryDatabase(file)) {
            InspectorHistoryDatabase.Page page=db.read(new InspectorHistoryFilter(null,"gnss","fixAccepted",null,null,null,null,null,false),50,0,100,false);
            assertEquals(Collections.singletonList("old"),ids(page));
            assertEquals(sample.fields,page.records.get(0).fields);
        }
    }

    @Test public void calendarPreviewKeepsTheSameEvidenceAsBothReaderModes() throws Exception {
        long midnight=InspectorHistoryFilter.Range.TODAY.start(1_765_789_000_000L);
        long now=midnight+3_600_000;
        try (InspectorHistoryDatabase db=new InspectorHistoryDatabase(null)) {
            List<InspectorHistoryDatabase.Record> runs=new ArrayList<>();
            for (String id:Arrays.asList("overnight","receipt","stale","open","empty","after")) {
                Map<String,String> fields=new HashMap<>();
                fields.put("recordKind","request");
                if(id.equals("overnight")) fields.put("endedAtMs",Long.toString(now));
                if(id.equals("open")) fields.put("session",InspectorHistory.SESSION);
                long time=id.equals("empty") ? midnight : id.equals("after") ? now : midnight-60_000;
                runs.add(record(id,time,"active",fields));
            }
            db.saveRequests(runs,Collections.emptyList(),now);
            Map<String,String> fields=new HashMap<>();
            fields.put("requestIDs","overnight\nreceipt");
            fields.put("source","wifi");
            db.append(Arrays.asList(record("outside",midnight-1),record("shared",midnight,"sampleOutOfOrder",fields),
                    record("solo",midnight+1),record("exclusive",now)),now);
            for(boolean filtered:new boolean[]{false,true}) {
                String category=filtered ? "discarded" : null, source=filtered ? "wifi" : null;
                InspectorHistoryActivity activity=db.activity(category,source,null,now);
                InspectorHistoryActivity.Span span=new InspectorHistoryActivity.Span(midnight,now);
                InspectorHistoryActivity.Count count=activity.count(span);
                InspectorHistoryFilter query=new InspectorHistoryFilter(category,source,null,null,null,midnight,now,null,false);
                InspectorHistoryDatabase.Page page=db.read(query,50,0,now,false,0,null);
                assertEquals(filtered ? 2 : 4,count.requests);
                assertEquals(filtered ? 1 : 2,count.reports);
                assertEquals(page.reading.total,count.requests);
                assertEquals(page.records.size(),count.reports);
                assertFalse(page.reading.cards.containsKey("stale"));
                assertEquals(midnight,activity.days.get(0).bounds.from);
                assertEquals(count.reports,activity.strip(span).reports);
                assertEquals(now,query.refreshed(now+60_000).until.longValue());
            }
        }
        assertEquals(now-300_000,InspectorHistoryFilter.Range.FIVE_MINUTES.start(now).longValue());
        assertEquals(now-1_800_000,InspectorHistoryFilter.Range.HALF_HOUR.start(now).longValue());
    }

    @Test public void shortChartPeriodsOpenWithContextWithoutChangingTheSelection() {
        InspectorHistoryActivity.Span day=new InspectorHistoryActivity.Span(0,86_400_000);
        for(long start:new long[]{0,47_033_000,86_399_000}) {
            InspectorHistoryActivity.Span focus=new InspectorHistoryActivity.Span(start,start+1000);
            InspectorHistoryActivity.Span visible=day.context(focus);
            assertTrue(visible.from>=day.from && visible.from<=focus.from);
            assertTrue(visible.until<=day.until && visible.until>=focus.until);
            assertEquals(8000,visible.until-visible.from);
            assertEquals(1000,visible.snap());
            assertEquals(start,focus.from);
        }
        long midnight=InspectorHistoryFilter.Range.TODAY.start(1_765_789_000_000L);
        InspectorHistoryActivity.Span lastSecond=new InspectorHistoryActivity.Span(midnight-1000,midnight);
        assertEquals("23:59:59",lastSecond.clock(true));
        assertEquals("24:00:00",lastSecond.clock(false));
        assertEquals("24:00",new InspectorHistoryActivity.Span(midnight-60_000,midnight).clock(false));
        assertSame(day,day.context(day));
    }

    @Test public void dayRailsUseLocalMidnightsAndCarryOnlyUnambiguousHours() {
        TimeZone old=TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
            for (int month:new int[]{Calendar.MARCH,Calendar.NOVEMBER}) {
                Calendar date=Calendar.getInstance();
                date.clear();
                date.set(2026,month,month==Calendar.MARCH ? 8 : 1,12,0);
                InspectorHistoryActivity data=new InspectorHistoryActivity(date.getTimeInMillis(),604_800_000,false);
                data.finish();
                InspectorHistoryActivity.Span today=data.days.get(0).bounds;
                assertEquals((month==Calendar.MARCH ? 23 : 25)*3_600_000L,today.until-today.from);
                InspectorHistoryActivity.Span yesterday=data.days.get(1).bounds, prior=data.days.get(2).bounds;
                InspectorHistoryActivity.Span slice=yesterday.adjust(true,yesterday.from+60_000,yesterday.unit());
                assertEquals(today.from,today.selectingDay(yesterday,slice,false).from);
                assertEquals(prior.from+60_000,prior.selectingDay(yesterday,slice,false).from);
                assertEquals(yesterday.from,today.selectingDay(yesterday,slice,true).from);
                assertEquals(today.until,yesterday.selectingDay(today,today,true).until);
            }
        } finally { TimeZone.setDefault(old); }
    }

    @Test public void requestReadingCountsSharedReportsOnceAndPreservesContext() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null)) {
            List<InspectorHistoryDatabase.Record> directory = new ArrayList<>();
            for (int i=1;i<=4;i++) {
                Map<String,String> fields = new HashMap<>();
                fields.put("recordKind","request");
                fields.put("callbackCount",i==1 ? "3" : i==2 ? "1" : "0");
                if (i!=1) fields.put("endedAtMs",i==4 ? "97" : "101");
                directory.add(record("r"+i,90+i,i==1 ? "active" : "failed",fields));
            }
            db.saveRequests(directory,Collections.emptyList(),102);
            List<InspectorHistoryDatabase.Record> reports = new ArrayList<>();
            for (int i=1;i<=3;i++) {
                Map<String,String> fields = new HashMap<>();
                fields.put("session","test"); fields.put("attempt","1"); fields.put("sequence",""+i);
                fields.put("latitude","0"); fields.put("longitude","0"); fields.put("coordinateSystem","wgs84");
                fields.put("requestIDs",i==2 ? "r1\nr2" : "r1");
                fields.put("source",i==2 ? "wifi" : "gnss");
                reports.add(record("sample"+i,99+i,i==2 ? "sampleOutOfOrder" : "fixAccepted",fields));
            }
            reports.add(record("unlinked",103));
            db.append(reports,103);
            InspectorHistoryFilter all = new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            InspectorHistoryDatabase.Page page = db.read(all,50,0,104,false,0,null);
            assertEquals(4,page.total());
            assertEquals(4,page.reading.total);
            assertEquals("unlinked",page.reading.latest.id);
            assertEquals(0,page.reading.cards.get("r3").retained);
            assertTrue(page.reading.cards.get("r1").samePosition);
            assertEquals(1,page.reading.cards.get("r1").preview.points());
            db.saveRequests(Arrays.asList(record("r1",91,"completed",directory.get(0).fields),
                    record("new",104,"active",directory.get(0).fields)),Collections.emptyList(),104);
            db.append(record("later",104,"fixAccepted",reports.get(0).fields),104);
            InspectorHistoryFilter selected = new InspectorHistoryFilter("discarded",null,"sampleOutOfOrder",null,null,
                    null,null,page.ceiling,false,null,new ObservationDistribution.Focus("wifi"));
            InspectorHistoryDatabase.Page focused = db.read(selected,50,0,105,false,0,page.reading);
            assertEquals(1,focused.total());
            assertEquals(2,focused.reading.total);
            assertEquals("sample2",focused.reading.latest.id);
            InspectorRequestReading.Card card = focused.reading.cards.get("r1");
            assertEquals("active",card.request.outcome);
            assertEquals(3,card.retained);
            assertEquals(2,card.accepted);
            assertEquals(Integer.valueOf(1),focused.reading.matches.get("r1"));
            InspectorRequestEvidence.Link link=new InspectorRequestEvidence.Link(selected,page.reading.openRequests(),"sample2");
            List<InspectorRequestEvidence> parents=db.evidence(reports.get(1),link,105);
            assertEquals(2,parents.size());
            assertEquals("r2",parents.get(0).request.id);
            assertEquals("r1",parents.get(1).request.id);
            assertEquals("active",parents.get(1).request.outcome);
            assertEquals(1,parents.get(0).total.count());
            assertEquals(3,parents.get(1).total.count());
            for(InspectorRequestEvidence parent:parents) assertEquals(101,parent.anchorTime);
            InspectorRequestEvidence detail=db.evidence(card.request,link,105).get(0);
            assertEquals("discarded",detail.anchorKind);
            assertEquals(Long.valueOf(101),parents.get(0).onlyTime);
            assertTrue(detail.hasDistribution());
            var single=new InspectorRequestEvidence(card.request,link,
                    Collections.singletonList(new InspectorRequestEvidence.Receipt(101,"discarded",true,true)),null);
            assertFalse(single.hasDistribution());
            assertEquals(Long.valueOf(101),single.onlyTime);
            assertEquals(3,detail.card.retained);
            assertEquals(1,detail.hits.count());
            assertEquals(1,detail.hits.skipped);
            assertEquals(1,Arrays.stream(detail.matches).mapToInt(bin->bin.count()).sum());
            assertEquals(Collections.singletonList("sample2"),ids(db.read(link.reports("r1",true),50,0,105,false)));
            assertEquals(3,db.read(link.reports("r1",false),50,0,105,false).total());
            assertEquals(3,db.track("r1",105,page.ceiling).retained);
            assertTrue(db.evidence(reports.get(3),link,105).isEmpty());
            assertEquals(0,db.evidence(directory.get(2),link,105).get(0).total.count());
            InspectorHistoryFilter segment=new InspectorHistoryFilter(null,null,null,null,null,101L,104L,page.ceiling,
                    false,null,new ObservationDistribution.Focus(100L,102L));
            InspectorRequestEvidence.Link period=new InspectorRequestEvidence.Link(segment,Collections.emptyMap(),null);
            assertEquals(1,db.evidence(card.request,period,105).get(0).hits.count());
            assertEquals(Collections.singletonList("sample2"),ids(db.read(period.reports("r1",true),50,0,105,false)));

            InspectorHistoryFilter resume = new InspectorHistoryFilter(null,null,null,null,null,null,null,page.ceiling,false);
            InspectorHistoryDatabase.Page next = db.read(resume,2,2,105,false,2,focused.reading);
            assertEquals("unlinked",next.reading.latest.id);
            assertEquals("r2",next.reading.rows.get(0).id);
            assertEquals(4,next.reading.total);
            assertEquals(1,next.newer);
            assertNull(db.read(resume,50,0,105,true,0,next.reading).reading);
            InspectorHistoryFilter range = new InspectorHistoryFilter(null,null,null,null,null,100L,102L,null,false);
            InspectorRequestReading scoped = db.read(range,50,0,105,false,0,null).reading;
            assertEquals(3,scoped.total);
            assertTrue(scoped.cards.containsKey("r1"));
            assertTrue(scoped.cards.containsKey("r3"));
            assertFalse(scoped.cards.containsKey("r4"));
            assertEquals(3,db.track(detail,105).retained);
            assertEquals("completed",db.requestSummary("r1",105).outcome);
            assertNull(db.requestSummary("r1",2_000_000_000L));
            db.clear();
            assertNull(db.requestSummary("r1",105));
            assertThrows(InspectorHistoryDatabase.ReceiptsChanged.class,()->db.track(detail,105));
        }
    }

    @Test public void singleArrivalNeedsAnObservedIntervalAndUpdatesAfterRetention() throws Exception {
        try (InspectorHistoryDatabase db = new InspectorHistoryDatabase(null,1,8192,1000)) {
            List<InspectorHistoryDatabase.Record> requests = new ArrayList<>();
            for (String end : new String[]{"100","180",null}) {
                Map<String,String> fields = new HashMap<>();
                fields.put("recordKind","request");
                fields.put("callbackCount","1");
                if (end!=null) fields.put("endedAtMs",end);
                requests.add(record("r"+requests.size(),100,end==null ? "waiting" : "completed",fields));
            }
            db.saveRequests(requests,Collections.emptyList(),180);
            db.append(record("one",120,"fixAccepted",Collections.singletonMap("requestIDs","r0\nr1\nr2")),180);
            InspectorHistoryFilter all = new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            InspectorHistoryDatabase.Page page = db.read(all,50,0,180,false,0,null);
            assertNull(page.reading.cards.get("r0").arrival);
            assertEquals(Double.valueOf(0.25),page.reading.cards.get("r1").arrival);
            assertNull(page.reading.cards.get("r2").arrival);
            db.append(record("two",181),181);
            InspectorHistoryFilter resume = new InspectorHistoryFilter(null,null,null,null,null,null,null,page.ceiling,false);
            InspectorRequestReading updated = db.read(resume,50,0,181,false,0,page.reading).reading;
            InspectorRequestReading.Card card = updated.cards.get("r1");
            assertEquals("1",card.request.fields.get("callbackCount"));
            assertEquals(0,card.retained);
            assertNull(card.arrival);
            assertNull(updated.latest);
        }
    }

    @Test public void frozenBoundaryFiltersAndRequestMembership() throws Exception {
        try(InspectorHistoryDatabase db=new InspectorHistoryDatabase(null)) {
            Map<String,String> fields=new HashMap<>();fields.put("source","system");fields.put("requestIDs","r1\nr2");fields.put("address","captured");
            db.append(Arrays.asList(record("a",100,"fixAccepted",fields),record("b",101,"sampleOutOfOrder",Collections.singletonMap("source","system")),record("c",102)),102);
            InspectorHistoryDatabase.Page first=db.read(null,50,102);db.append(record("d",103),103);
            InspectorHistoryDatabase.Page frozen=db.read(new InspectorHistoryFilter(null,null,null,null,null,null,null,first.ceiling,false),50,0,103,false);
            assertEquals(Arrays.asList("c","b","a"),ids(frozen));assertEquals(1,frozen.newer);
            InspectorHistoryDatabase.Page linked=db.read(new InspectorHistoryFilter(null,null,null,null,"r1",null,null,null,false),50,0,103,false);
            assertEquals(Collections.singletonList("a"),ids(linked));assertEquals("captured",linked.records.get(0).fields.get("address"));
            assertEquals(Collections.singletonList("b"),ids(db.read(new InspectorHistoryFilter("discarded","system","sampleOutOfOrder",null,null,101L,102L,null,false),50,0,103,false)));
        }
    }
    @Test public void requestUpdateKeepsBoundaryAndTimeoutWithoutCallback() throws Exception {
        try(InspectorHistoryDatabase db=new InspectorHistoryDatabase(null)) {
            Map<String,String> fields=new HashMap<>();fields.put("recordKind","request");fields.put("callbackCount","0");fields.put("errorCode","firstFixTimeout");
            db.saveRequests(Collections.singletonList(record("r",100,"waiting",fields)),Collections.emptyList(),100);
            InspectorHistoryFilter filter=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,true);
            InspectorHistoryDatabase.Page first=db.read(filter,50,0,100,false);
            db.saveRequests(Collections.singletonList(record("r",100,"failed",fields)),Collections.singletonList(record("event",102,"firstFixTimeout",Collections.singletonMap("attemptKey","a"))),102);
            InspectorHistoryDatabase.Page last=db.read(new InspectorHistoryFilter(null,null,null,null,null,null,null,first.ceiling,true),50,0,102,false);
            assertEquals("failed",last.records.get(0).outcome);assertEquals(0,last.newer);assertEquals("0",last.records.get(0).fields.get("callbackCount"));
            assertEquals(1,db.events("a",102).size());assertEquals(0,db.read(null,50,102).total());
            long expired=103+7L*24*60*60*1000;
            assertEquals(0,db.read(filter,50,0,expired,false).total());
            assertTrue(db.events(null,expired).isEmpty());
        }
    }
}
