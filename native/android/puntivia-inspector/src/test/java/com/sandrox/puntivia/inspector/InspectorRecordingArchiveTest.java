package com.sandrox.puntivia.inspector;

import java.io.File;
import java.io.IOException;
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

    @Test public void backgroundReceiptsFollowTheClockEvenIfDeliveredAfterReturning() {
        InspectorRecording.Capture data = new InspectorRecording.Capture();
        data.begin(0,500,null);
        data.visibility(true,1000);
        data.append(report(1,"fixAccepted","a").row,false);
        data.visibility(false,3000);
        assertEquals(1,data.lastBackgroundReceipts());
        data.append(report(2,"sampleOutOfOrder","a").row,false);
        data.append(report(3,"fixAccepted","a").row,false);
        assertEquals(2,data.lastBackgroundReceipts());
        data.visibility(true,4000);
        data.mark(Kind.FULL,5000,null);
        assertEquals(0,data.lastBackgroundReceipts());
        assertNull(data.hiddenSince);
        assertArrayEquals(new long[]{4000,5000},data.backgroundSpans.get(1));
    }

    @Test public void recordingLinksVerifyTheOwningRequestAndTheExactReceiptSeparately() throws Exception {
        try(InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            String first="s:request:1", other="s:request:10", second="s:request:2";
            Set<String> keys=new HashSet<>(Arrays.asList(first,other,second));
            InspectorHistoryDatabase.Record start=new InspectorHistoryDatabase.Record("r",500,"open",
                    Collections.singletonMap("request",first),Collections.emptyMap(),Collections.emptyMap());
            InspectorHistoryDatabase.Record resume=new InspectorHistoryDatabase.Record("r",2000,"open",
                    Collections.singletonMap("request",second),Collections.emptyMap(),Collections.emptyMap());
            InspectorHistoryDatabase.Record shared=new InspectorHistoryDatabase.Record("same",1000,"fixAccepted",
                    Collections.singletonMap("requestIDs",other+"\n"+first),Collections.emptyMap(),Collections.emptyMap());
            InspectorHistoryDatabase.Record neighbor=new InspectorHistoryDatabase.Record("same2",1000,"sampleOutOfOrder",
                    Collections.singletonMap("requestIDs",other),Collections.emptyMap(),Collections.emptyMap());
            db.append("r",Arrays.asList(new Event(Kind.OPEN,500,0,start,false),
                    new Event(Kind.ENTER_BACKGROUND,600,100,null,false),
                    new Event(Kind.REPORT,1000,500,shared,false)));
            InspectorCaptureLinks open=db.captureLinks("r");
            assertNull(open.parts.get(0).end);
            assertEquals(1,open.parts.get(0).count);
            db.append("r",Arrays.asList(new Event(Kind.REPORT,1000,500,neighbor,false),
                    new Event(Kind.RETURN_FOREGROUND,1000,500,null,false),new Event(Kind.PAUSE,1100,600,null,false),
                    new Event(Kind.OPEN,2000,600,resume,false),new Event(Kind.FAILURE,2000,600,null,false)));
            Map<String,InspectorCaptureLinks.Match> result=db.associations(keys,"same");
            assertEquals(2,result.size());
            assertFalse(result.containsKey(other));
            assertTrue(result.get(first).retained);
            assertFalse(result.get(second).retained);
            assertFalse(db.associations(keys,"same2").get(first).retained);
            assertFalse(db.associations(keys,"sam").get(first).retained);
            assertFalse(db.associations(keys,null).get(first).retained);
            assertEquals(1,result.get(second).index);
            InspectorCaptureLinks links=result.get(first).capture;
            assertEquals(2,links.parts.get(0).count);
            assertEquals(0,links.parts.get(1).count);
            assertTrue(links.parts.get(1).interruption);
            assertNull(open.parts.get(0).end);
            assertTrue(links.drawable());
            db.delete("r",links.item.entries,null);
            assertTrue(db.associations(keys,"same").isEmpty());
            assertThrows(IOException.class,()->db.captureLinks("r"));
        }
    }

    @Test public void clearingHistoryKeepsTheTaskSummaryAndTheIndependentRecording() throws Exception {
        try (InspectorRecordingArchive archive=new InspectorRecordingArchive(null,MAX_BYTES);
             InspectorHistoryDatabase history=new InspectorHistoryDatabase(null)) {
            InspectorBackgroundTask.Run task=new InspectorBackgroundTask.Run();
            task.started=500;
            task.request="s:request:9";
            task.visibility=new InspectorBackgroundTimeline.Visibility(500);
            task.ended=3000L;
            String key="s:request:7";
            var request=new InspectorHistoryDatabase.Record(key,500,"completed",Map.of("recordKind","request"),Map.of(),Map.of());
            history.saveRequests(List.of(request),List.of(),3000);
            var opening=new InspectorHistoryDatabase.Record("r",500,"open",Map.of("request",key),Map.of(),Map.of());
            var events=new ArrayList<Event>();
            events.add(new Event(Kind.OPEN,500,0,opening,false));
            for(int i=1;i<=2;i++) {
                var row=report(i,"fixAccepted","high").row;
                var fields=new HashMap<>(row.fields);
                fields.put("requestIDs",key+"\n"+task.request);
                fields.put("backgroundTaskID",task.id);
                fields.put("sampledAtMs",Long.toString(row.receivedAtMs));
                var shared=new InspectorHistoryDatabase.Record(row.id,row.receivedAtMs,row.outcome,fields,row.arguments,row.actual);
                history.append(shared,3000);
                task.receive(row.receivedAtMs,row.outcome);
                events.add(new Event(Kind.REPORT,row.receivedAtMs,row.receivedAtMs-500,shared,false));
            }
            events.add(new Event(Kind.END,3000,2500,null,false));
            archive.append("r",events);
            var before=history.backgroundSnapshot(task,3000);
            assertEquals(2,before.entire.count());
            assertNotNull(history.requestSummary(key,3000));
            history.clear();
            var after=history.backgroundSnapshot(task,3001);
            assertFalse(after.complete);
            assertEquals(2,after.total);
            assertEquals(0,after.entire.count());
            assertThrows(InspectorHistoryDatabase.ReceiptsChanged.class,()->history.backgroundTrack(before,before.entire,3001));
            assertNull(history.requestSummary(key,3001));
            assertTrue(archive.associations(Set.of(key),"id2").get(key).retained);
            var saved=archive.read("r").review(archive);
            assertEquals(2,saved.retained);
            assertEquals("id2",archive.observation(saved.recording,2,"id2").id);
        }
    }

    @Test public void anIntervalFrameCannotSwitchClocksEvenWithEqualTimestamps() throws Exception {
        try (var db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            var opening=new InspectorHistoryDatabase.Record("r",500,"open",
                    Map.of("continueInBackground","true"),Map.of(),Map.of());
            var events=new ArrayList<Event>();
            events.add(new Event(Kind.OPEN,500,0,opening,false));
            events.add(report(1,"fixAccepted","a"));
            events.add(new Event(Kind.ENTER_BACKGROUND,1500,1000,null,false));
            for(int i=2;i<=3;i++) {
                var row=report(i,"fixAccepted","a").row;
                var fields=new HashMap<>(row.fields);
                fields.put("sampledAtMs",Long.toString(row.receivedAtMs));
                var timed=new InspectorHistoryDatabase.Record(row.id,row.receivedAtMs,row.outcome,fields,row.arguments,row.actual);
                events.add(new Event(Kind.REPORT,row.receivedAtMs,row.receivedAtMs-500,timed,false));
            }
            events.add(new Event(Kind.END,3600,3100,null,false));
            db.append("walk",events);
            var capture=db.read("walk");
            var full=capture.review(db);
            var local=capture.review(db,capture.distribution(db).periods.get(1));
            assertTrue(full.receiptTimeline);
            assertFalse(local.receiptTimeline);
            var frame=InspectorReviewMark.replay(local,0,500);
            assertNotNull(frame.resolve(local));
            assertNull(frame.inRecording(local,full));
            assertEquals(1,InspectorReviewMark.replay(local,0,-1).inRecording(local,full).point);
        }
    }

    @Test public void intervalMarksStayWithinTheirSealedRecording() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            var opening=new InspectorHistoryDatabase.Record("r",500,"open",
                    Map.of("continueInBackground","true"),Map.of(),Map.of());
            db.append("walk",Arrays.asList(new Event(Kind.OPEN,500,0,opening,false),
                    report(1,"fixAccepted","a"),report(2,"fixAccepted","a"),
                    new Event(Kind.ENTER_BACKGROUND,2500,2000,null,false),
                    report(3,"fixAccepted","a"),report(4,"sampleOutOfOrder","a"),
                    report(5,"fixAccepted","a"),new Event(Kind.RETURN_FOREGROUND,6000,5500,null,false),
                    report(6,"fixAccepted","a"),new Event(Kind.ENTER_BACKGROUND,6500,6000,null,false),
                    new Event(Kind.RETURN_FOREGROUND,10500,10000,null,false),
                    report(11,"fixAccepted","a"),new Event(Kind.END,11500,11000,null,false)));
            var target=new InspectorReviewMark.Target("walk",true);
            var capture=db.read("walk");
            var data=capture.distribution(db);
            var full=capture.review(db);
            var front=capture.review(db,data.periods.get(0));
            var local=capture.review(db,data.periods.get(1));
            var focus=new InspectorTrackProfile.Focus(local);
            focus.compare(InspectorTrackProfile.Filter.ALL,1);
            var pair=InspectorReviewMark.analysis(focus);
            assertEquals(1,pair.first);
            assertEquals(3,pair.last);
            assertNull(pair.resolve(full));
            assertNull(pair.resolve(front));
            assertEquals(3,pair.inRecording(local,full).point);
            var frame=InspectorReviewMark.replay(local,0,500);
            assertEquals(2500,frame.inRecording(local,full).frame);
            var gap=InspectorReviewMark.interval(data,3);
            assertNotNull(gap);
            assertEquals(0,gap.period.limit-gap.period.first);
            assertNull(gap.resolve(full));
            var all=List.of(pair,frame,gap,InspectorReviewMark.interval(data,1),
                    InspectorReviewMark.replay(full,0,-1),InspectorReviewMark.replay(front,0,-1),
                    InspectorReviewMark.replay(local,0,-1),InspectorReviewMark.replay(full,2,-1));
            for(var item:all) db.marks.edit(target,item,null,"",null);
            var items=db.marks.read(target);
            assertEquals(all.size(),items.size());
            assertEquals(2,items.get(2).receiptOffset());
            assertEquals(InspectorReviewMark.Reading.PERIOD,items.get(2).reading);
            assertTrue(gap.matches(items.get(items.size()-1)));
            var directory=new InspectorMarkedPeriods(db,db.read("walk"),items);
            for(var item:items) {
                assertTrue(all.stream().anyMatch(item::matches));
                if(item.period==null) assertNotNull(item.resolve(full));
                else if(item.reading==InspectorReviewMark.Reading.PERIOD) assertTrue(directory.index(item)>=0);
                else assertNotNull(item.resolve(directory.track(item)));
            }
            var wrong=new InspectorReviewMark("wrong",pair.reading,1,3,"id3","other",-1,"",pair.period);
            assertNull(wrong.inRecording(local,full));
            assertFalse(db.pins.pinned("walk",true));
            db.marks.edit(target,gap,gap,null,null);
            assertEquals(items.size()-1,db.marks.read(target).size());
            db.delete("walk",13,null);
            assertTrue(db.marks.read(target).isEmpty());
        }
    }

    @Test public void summaryIntervalsKeepReceiptOrderAndArchiveAddresses() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            InspectorHistoryDatabase.Record opening=new InspectorHistoryDatabase.Record("r",500,"open",
                    Collections.singletonMap("continueInBackground","true"),Collections.emptyMap(),Collections.emptyMap());
            db.append("r",Arrays.asList(new Event(Kind.OPEN,500,0,opening,false),
                    report(1,"fixAccepted","a"),new Event(Kind.ENTER_BACKGROUND,2000,1500,null,false),
                    report(2,"fixAccepted","a"),new Event(Kind.RETURN_FOREGROUND,4000,3500,null,false),
                    report(3,"fixAccepted","a"),report(4,"fixAccepted","a"),new Event(Kind.PAUSE,4500,4000,null,false),
                    new Event(Kind.OPEN,93500,4000,opening,false),report(94,"fixAccepted","a"),
                    new Event(Kind.END,94500,5000,null,false)));
            InspectorRecording.Capture capture = db.read("r");
            InspectorBackgroundSnapshot data = capture.distribution(db);
            assertTrue(data.ordered);
            assertEquals(Long.valueOf(2000),data.backgroundDuration);
            assertEquals(1,data.backgroundIndex(2000L));
            assertEquals(-1,data.backgroundIndex(4000L));
            assertEquals(2,data.background);
            assertEquals(Long.valueOf(1000),data.entire.longest);
            assertEquals(5,data.periods.size());
            InspectorTrack selected = capture.review(db,data.periods.get(1));
            assertEquals(1000,selected.playback.durationMs);
            assertEquals(2,selected.measured);
            assertEquals(1,selected.stops.get(0).vertex);
            assertEquals("a",db.observation(selected.recording,1,"id2").arguments.get("preference"));
            assertEquals("id3",db.observation(selected.recording,2,"id3").id);
            assertNull(capture.review(db,data.periods.get(2)).playback);
            assertTrue(data.periods.get(3).phase.idle());
            assertNull(data.periods.get(3).firstWait);
            assertEquals(5,capture.review(db).retained);
        }
    }

    @Test public void incompleteVisibilityAndReversedReceiptsCannotInventWaits() throws Exception {
        try (InspectorRecordingArchive db = new InspectorRecordingArchive(null, MAX_BYTES)) {
            InspectorHistoryDatabase.Record opening = new InspectorHistoryDatabase.Record("r",500,"open",
                    Collections.singletonMap("continueInBackground","true"),Collections.emptyMap(),Collections.emptyMap());
            Event open = new Event(Kind.OPEN,500,0,opening,false);
            Event hidden = new Event(Kind.ENTER_BACKGROUND,1500,1000,null,false);
            db.append("prefix",Arrays.asList(open,report(1,"fixAccepted","a"),hidden,
                    report(2,"providerFailed","a")));
            InspectorRecording.Capture saved = db.read("prefix");
            InspectorBackgroundSnapshot data = saved.distribution(db);
            assertTrue(data.interrupted);
            assertNull(data.backgroundDuration);
            assertNull(data.entire.lastWait);
            assertEquals(1,data.periods.get(1).failed);
            assertNull(data.periods.get(1).lastWait);
            InspectorTrack failed = saved.review(db,data.periods.get(1));
            assertNull(failed.playback);
            assertEquals("providerFailed",db.observation(failed.recording,1,"id2").outcome);

            db.append("reversed",Arrays.asList(open,report(2,"fixAccepted","a"),report(1,"fixAccepted","a"),
                    new Event(Kind.END,3000,2500,null,false)));
            InspectorBackgroundSnapshot reversed = db.read("reversed").distribution(db);
            assertFalse(reversed.ordered);
            assertNull(InspectorReviewMark.interval(reversed,0));
            assertTrue(reversed.periods.isEmpty());
            assertNull(reversed.entire.longest);
            assertEquals(2,reversed.entire.accepted);
        }
    }

    @Test public void backgroundVisibilityPreservesReportIndicesAndContinuousMovement() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            InspectorHistoryDatabase.Record opening=new InspectorHistoryDatabase.Record("r",500,"open",
                    Collections.singletonMap("continueInBackground","true"),Collections.emptyMap(),Collections.emptyMap());
            db.append("r",Arrays.asList(new Event(Kind.OPEN,500,0,opening,false),
                    report(1,"fixAccepted","a"),new Event(Kind.ENTER_BACKGROUND,1500,1000,null,false),
                    report(2,"fixAccepted","a"),new Event(Kind.RETURN_FOREGROUND,2500,2000,null,false),
                    report(3,"fixAccepted","a"),new Event(Kind.ENTER_BACKGROUND,3100,2600,null,false),
                    new Event(Kind.RETURN_FOREGROUND,3800,3300,null,false),
                    new Event(Kind.PAUSE,4000,3500,null,false),new Event(Kind.OPEN,5500,3500,opening,false),
                    report(6,"fixAccepted","a"),new Event(Kind.END,6200,4200,null,false)));
            InspectorRecording.Capture data=db.read("r");
            assertTrue(data.backgroundAllowed);
            assertEquals(1,data.pauseCount);
            assertEquals(2,data.backgroundSpans.size());
            assertArrayEquals(new long[]{1500,2500},data.backgroundSpans.get(0));
            assertArrayEquals(new long[]{3100,3800},data.backgroundSpans.get(1));
            assertEquals(4200,data.accumulated);
            InspectorTrack track=data.review(db);
            // The single fix after the pause is retained, but cannot play as a segment.
            assertEquals(4,track.retained);
            assertEquals(3,track.measured);
            assertEquals(1,track.sections);
            assertNull(track.recording.boundary(1,3));
            assertEquals(Kind.PAUSE,track.recording.boundary(3,4).reason);
            assertEquals(6,track.recording.address(3).ordinal);
            assertEquals(2000,track.playback.durationMs);
            db.append("legacy",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),
                    new Event(Kind.BACKGROUND,1000,500,null,false),new Event(Kind.END,1600,500,null,false)));
            InspectorRecording.Capture old=db.read("legacy");
            InspectorBackgroundSnapshot legacy = old.distribution(db);
            assertNull(legacy.backgroundDuration);
            assertEquals(InspectorBackgroundSnapshot.Phase.UNKNOWN,legacy.periods.get(0).phase);
            assertEquals(InspectorBackgroundSnapshot.Phase.AUTOMATIC_PAUSE,legacy.periods.get(1).phase);
            assertNull(InspectorReviewMark.interval(legacy,0));
            assertNull(InspectorReviewMark.interval(legacy,1));
            assertFalse(old.backgroundAllowed);
            assertTrue(old.backgroundSpans.isEmpty());
            assertEquals(1,old.pauseCount);
        }
    }

    @Test public void retryPreservesFailuresWithoutCountingThemAsReportsOrUserPauses() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            InspectorHistoryDatabase.Record problem=new InspectorHistoryDatabase.Record("r",2500,"unavailable",
                    Collections.singletonMap("nativeCode","506"),Collections.emptyMap(),Collections.emptyMap());
            db.append("r",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),
                    report(1,"fixAccepted","a"),report(2,"fixAccepted","a"),
                    new Event(Kind.FAILURE,2500,2000,problem,false),
                    new Event(Kind.OPEN,4500,2000,null,false),report(5,"fixAccepted","b"),
                    report(6,"fixAccepted","b"),new Event(Kind.END,6500,4000,null,false)));
            InspectorRecording.Capture saved=db.read("r");
            InspectorBackgroundSnapshot timeline = saved.distribution(db);
            assertEquals(InspectorBackgroundSnapshot.Phase.INTERRUPTION,timeline.periods.get(1).phase);
            assertEquals(0,timeline.periods.get(1).count());
            assertEquals(Long.valueOf(1000),timeline.entire.longest);
            assertEquals(1,saved.interruptions.size());
            assertEquals("506",saved.interruptions.get(0).row.fields.get("nativeCode"));
            assertEquals(0,saved.pauseCount);
            assertEquals(0,saved.errors);
            InspectorTrack track=saved.review(db);
            assertEquals(4,track.retained);
            assertEquals(2,track.sections);
            assertEquals(Kind.FAILURE,track.recording.boundary(2,3).reason);
            assertEquals(2000,track.recording.boundary(2,3).elapsed);
            assertEquals(2000,track.playback.durationMs);
            db.append("empty",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),
                    new Event(Kind.FAILURE,2500,2000,problem,false),new Event(Kind.END,3500,2000,null,false)));
            InspectorRecording.Capture empty=db.read("empty");
            assertTrue(empty.reports.isEmpty());
            assertEquals("unavailable",empty.interruptions.get(0).row.outcome);
        }
    }

    @Test public void capacityNoticeReflectsTheCommittedBatchAndRemoval() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,256*1024)) {
            db.append("a",Collections.singletonList(new Event(Kind.OPEN,500,0,null,false)));
            int count=1;
            while (!db.nearLimit() && count<5000) {
                boolean near=db.append("a",Collections.singletonList(report(count++,"fixAccepted","high")));
                assertEquals(db.nearLimit(),near);
            }
            assertTrue(db.nearLimit());
            assertFalse(db.delete("a",count,null));
        }
    }

    @Test public void reviewKeepsEvidenceAndHardRestartsOutsideHistory() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            db.append("walk",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),
                    report(1,"fixAccepted","high"),report(2,"sampleOutOfOrder","high"),report(3,"fixAccepted","high"),
                    new Event(Kind.BACKGROUND,3500,3000,null,false),new Event(Kind.OPEN,6500,3000,null,false),
                    report(7,"fixAccepted","high"),report(8,"fixAccepted","low"),
                    new Event(Kind.PAUSE,8500,5000,null,false),new Event(Kind.OPEN,9500,5000,null,false),
                    report(10,"fixAccepted","low"),new Event(Kind.END,10500,6000,null,false)));
            InspectorRecording.Capture saved=db.read("walk");
            InspectorTrack track=saved.review(db);
            assertEquals(2,track.sections);
            assertEquals(6,track.retained);
            assertEquals(4,track.measured);
            assertEquals(3000,track.playback.durationMs);
            assertEquals(0,track.distanceMeters,0);
            assertFalse(track.hasGaps);
            assertEquals(-1,track.reports.stop(2));
            assertEquals(-1,track.reports.stop(6));
            assertEquals(track.stops.get(1).progressMs,track.stops.get(2).progressMs);
            assertEquals(Kind.BACKGROUND,track.recording.boundary(3,4).reason);
            assertEquals(3000,track.recording.boundary(3,4).elapsed);
            assertNull(track.recording.boundary(4,5));
            assertEquals("high",db.observation(track.recording,4,"id7").arguments.get("preference"));
            assertEquals("low",db.observation(track.recording,6,"id10").arguments.get("preference"));
            assertThrows(IOException.class,() -> db.observation(track.recording,2,"id3"));
        }
    }

    // Fifteen fixes on an arc, one isolated excursion and two unused reports.
    static void appendCurve(InspectorRecordingArchive db) throws Exception {
        List<Event> events=new ArrayList<>();
        var open=new InspectorHistoryDatabase.Record("r",500,"open",Map.of("continueInBackground","true"),Map.of(),Map.of());
        events.add(new Event(Kind.OPEN,500,0,open,false));
        events.add(new Event(Kind.ENTER_BACKGROUND,750,250,null,false));
        for(int i=1;i<=17;i++) {
            long ms=i*1000L;
            double lat=31.23+0.000235*Math.sin(Math.PI*(i-1)/16)+(i==8 ? .002 : 0);
            var row=new InspectorHistoryDatabase.Record("report"+i,ms,
                    i==7 || i==9 ? "sampleOutOfOrder" : "fixAccepted",
                    Map.of("session","walk","attempt","1","sequence",""+i,"sampledAtMs",""+ms,"accuracyMeters","12",
                            "coordinateSystem","wgs84","latitude",""+lat,"longitude",""+(121.47+i*.000076)),
                    Map.of(),Map.of());
            events.add(new Event(Kind.REPORT,ms,ms-500,row,false));
        }
        events.add(new Event(Kind.RETURN_FOREGROUND,17250,16750,null,false));
        events.add(new Event(Kind.END,17500,17000,null,false));
        db.append("walk",events);
    }

    @Test public void shortcutRestoresOneReadingWithoutReorderingOrApplyingATrial() throws Exception {
        File file=new File(directory.newFolder(),"shortcut.sqlite");
        var target=new InspectorReviewMark.Target("walk",true);
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            appendCurve(db);
            var capture=db.read("walk");
            var track=capture.review(db);
            var trial=InspectorTrial.mark(new InspectorTrackProcessing(track,
                    new InspectorTrackProcessing.Rules("","","30")),null,6);
            db.marks.edit(target,trial,null,"jump",null);
            var old=db.pins.selection(target);
            var choice=InspectorPinFocus.from(trial,trial.resolve(track));
            assertThrows(IOException.class,()->db.pins.choose(target,old,choice,"walk"));
            db.pins.choose(target,old,choice,null);
            assertThrows(IOException.class,()->db.pins.choose(target,old,null,null));
            var pin=db.pins.page(0,null).items.get(0);
            assertNull(InspectorPinDestination.read(db,pin).start.calculation);
            var local=capture.review(db,capture.distribution(db).periods.get(1));
            var replay=InspectorReviewMark.replay(local,1,-1);
            db.marks.edit(target,replay,null,"local",null);
            db.pins.choose(target,db.pins.selection(target),InspectorPinFocus.from(replay,replay.resolve(local)),null);
            assertThrows(IOException.class,()->db.pins.change(pin,InspectorArchivePins.Change.UNPIN,null));
            var current=db.pins.page(0,null).items.get(0);
            db.pins.change(current,InspectorArchivePins.Change.PROMOTE,null);
            assertEquals(replay.id,db.pins.selection(target).markID());
        }
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            var pin=db.pins.page(0,null).items.get(0);
            var dest=InspectorPinDestination.read(db,pin);
            assertEquals(1,dest.index);
            assertEquals(1,dest.start.point);
            db.pins.change(pin,InspectorArchivePins.Change.UNPIN,null);
            assertNull(InspectorPinDestination.read(db,pin));
            db.pins.change(pin,InspectorArchivePins.Change.RESTORE,null);
            var mark=dest.mark;
            db.marks.edit(target,mark,mark,"new",null);
            assertEquals("new",db.pins.selection(target).focus.mark.name);
            var renamed=db.pins.selection(target).focus.mark;
            db.pins.change(pin,InspectorArchivePins.Change.UNPIN,null);
            db.marks.edit(target,renamed,renamed,null,null);
            db.pins.change(pin,InspectorArchivePins.Change.RESTORE,null);
            assertNull(db.pins.selection(target).focus);
            var remaining=db.marks.read(target).get(0);
            db.pins.choose(target,db.pins.selection(target),InspectorPinFocus.from(remaining,
                    remaining.resolve(db.read("walk").review(db))),null);
            db.marks.edit(target,remaining,remaining,null,null);
            assertTrue(db.pins.pinned("walk",true));
            assertNull(db.pins.selection(target).focus);
        }
    }

    @Test public void failedShortcutWritesPreserveThePinAndMissingMarksKeepTheArchiveAccessible() throws Exception {
        File file=new File(directory.newFolder(),"links.sqlite");
        var target=new InspectorReviewMark.Target("walk",true);
        InspectorPinFocus first,other;
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            appendCurve(db);
            var track=db.read("walk").review(db);
            var a=InspectorReviewMark.replay(track,1,-1);
            var b=InspectorReviewMark.replay(track,2,-1);
            db.marks.edit(target,a,null,"first",null);
            db.marks.edit(target,b,null,"other",null);
            first=InspectorPinFocus.from(a,a.resolve(track));
            other=InspectorPinFocus.from(b,b.resolve(track));
            db.pins.choose(target,db.pins.selection(target),first,null);
        }
        try(var sql=android.database.sqlite.SQLiteDatabase.openDatabase(file.getPath(),null,0)) {
            sql.execSQL("CREATE TRIGGER reject_link BEFORE INSERT ON pin_focus BEGIN SELECT RAISE(ABORT,'busy'); END");
        }
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            var old=db.pins.selection(target);
            assertThrows(android.database.SQLException.class,()->db.pins.choose(target,old,other,null));
            assertEquals(first.mark.id,db.pins.selection(target).markID());
            db.pins.set(target.id,true,false,null);
            var plain=db.pins.selection(target);
            assertThrows(android.database.SQLException.class,()->db.pins.choose(target,plain,first,null));
            assertFalse(db.pins.selection(target).pinned);
        }
        try(var sql=android.database.sqlite.SQLiteDatabase.openDatabase(file.getPath(),null,0)) {
            sql.execSQL("DROP TRIGGER reject_link");
        }
        Item previous;
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            db.pins.choose(target,db.pins.selection(target),first,null);
            previous=db.pins.page(0,null).items.get(0);
        }
        try(var sql=android.database.sqlite.SQLiteDatabase.openDatabase(file.getPath(),null,0)) {
            sql.execSQL("DELETE FROM review_marks WHERE id=?",new Object[]{first.mark.id});
        }
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            assertNull(InspectorPinDestination.read(db,previous));
            assertNull(db.pins.page(0,null).items.get(0).shortcut);
            assertEquals(other.mark.id,db.marks.read(target).get(0).id);
            db.pins.choose(target,db.pins.selection(target),other,null);
            assertEquals(other.mark.id,db.pins.selection(target).markID());
        }
    }

    @Test public void trialFocusAndRecipeSurviveReopeningWithoutChangingTheArchive() throws Exception {
        File file=new File(directory.newFolder(),"curve.sqlite");
        var target=new InspectorReviewMark.Target("walk",true);
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            appendCurve(db);
            var capture=db.read("walk");
            var track=capture.review(db);
            var playback=InspectorReviewMark.replay(track,6,-1);
            db.marks.edit(target,playback,null,"original",null);
            assertNull(InspectorTrial.mark(new InspectorTrackProcessing(track),null,6));
            var data=new InspectorTrackProcessing(track,new InspectorTrackProcessing.Rules("","","30"));
            var jump=InspectorTrial.mark(data,null,6);
            var join=InspectorTrial.mark(data,null,7);
            assertEquals(6,jump.first);
            assertEquals(10,jump.last);
            assertEquals(jump.first,join.first);
            assertEquals(jump.last,join.last);
            assertEquals(InspectorTrial.Decision.SPIKE,jump.trial.decision);
            assertEquals(InspectorTrial.Decision.JOIN,join.trial.decision);
            assertFalse(jump.matches(join));
            var same=new InspectorTrackProcessing(track,new InspectorTrackProcessing.Rules("","","30.00"));
            assertTrue(jump.matches(InspectorTrial.mark(same,null,6)));
            db.marks.edit(target,jump,null,"excluded",null);
            db.marks.edit(target,join,null,"link",null);
            var edge=new InspectorTrackLine.Engine(new InspectorTrackLine.Source(data,true),track).render(36);
            var sketch=InspectorTrial.mark(data,edge,7);
            assertEquals(14,sketch.trial.baseline);
            assertEquals(2,sketch.trial.result);
            assertEquals(12,sketch.trial.skipped);
            assertEquals(1,sketch.first);
            assertEquals(17,sketch.last);
            assertTrue(Arrays.binarySearch(sketch.trial.samples,8)<0);
            db.marks.edit(target,sketch,null,"arc",null);
            var local=capture.review(db,capture.distribution(db).periods.get(1));
            var part=InspectorTrial.mark(new InspectorTrackProcessing(local,data.rules),null,6);
            assertNull(part.resolve(track));
            assertNull(part.inRecording(local,track));
            db.marks.edit(target,part,null,"local",null);
        }
        try(var db=new InspectorRecordingArchive(file,MAX_BYTES)) {
            var marks=db.marks.read(target);
            assertEquals(5,marks.size());
            var capture=db.read("walk");
            var directory=new InspectorMarkedPeriods(db,capture,marks);
            var full=capture.review(db);
            for(var mark:marks) {
                var track=mark.period==null ? full : directory.track(mark);
                var position=mark.resolve(track);
                assertNotNull(position);
                if(mark.trial==null) continue;
                assertEquals("report"+mark.trial.report,mark.trial.identity);
                assertEquals(mark.trial.report,track.stops.get(position.point).report);
                var current=mark.trial.calculate(track).current;
                assertTrue(mark.matches(current));
                assertTrue(mark.trial.sameResult(current.trial));
                db.marks.edit(target,mark,mark,null,null);
            }
            assertEquals(1,db.marks.read(target).size());
            assertFalse(db.pins.pinned("walk",true));
        }
    }

    @Test public void marksOnCoincidentStopsPreserveBothSidesOfAPause() throws Exception {
        try(var db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            var target=new InspectorReviewMark.Target("walk",true);
            db.append("walk",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),
                    report(1,"fixAccepted","high"),report(2,"fixAccepted","high"),new Event(Kind.PAUSE,2500,2000,null,false),
                    new Event(Kind.OPEN,3500,2000,null,false),report(4,"fixAccepted","high"),report(5,"fixAccepted","high"),
                    new Event(Kind.END,5500,4000,null,false)));
            var track=db.read("walk").review(db);
            assertTrue(track.singlePlace);
            assertEquals(track.stops.get(1).progressMs,track.stops.get(2).progressMs);
            assertNull(InspectorReviewMark.replay(track,1,1500));
            assertEquals(500,InspectorReviewMark.replay(track,0,500).resolve(track).frame);
            for(int i=1;i<=2;i++) {
                var point=InspectorReviewMark.replay(track,i,-1);
                assertThrows(java.io.IOException.class,()->db.marks.edit(target,point,null,"","walk"));
                db.marks.edit(target,point,null,"",null);
            }
            assertEquals(1,db.marks.read(target).get(0).resolve(track).point);
            assertEquals(2,db.marks.read(target).get(1).resolve(track).point);
            assertFalse(db.pins.pinned("walk",true));
            var wrong=new InspectorReviewMark("id",InspectorReviewMark.Reading.SPACING,2,3,"id2","id4",-1,"");
            assertNull(wrong.resolve(track));
            db.delete("walk",8,null);
            assertTrue(db.marks.read(target).isEmpty());
        }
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
            InspectorTrack review=db.read("a").review(db);
            assertNull(review.playback);
            assertEquals(2,review.retained);
            assertEquals("low",db.observation(review.recording,2,"id2").arguments.get("preference"));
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
            InspectorBackgroundSnapshot timeline = data.distribution(db);
            assertEquals(10000,timeline.entire.count());
            assertEquals(1,timeline.periods.size());
            assertEquals(Long.valueOf(1000),timeline.entire.longest);
            assertEquals(10000,data.path.size());
            assertEquals(1,data.sections());
            InspectorRecordingPreview preview=db.index(data);
            assertEquals(1,preview.points());
            assertEquals(0,preview.distance,0);
            for (int i=0;i<InspectorRecordingPreview.BINS;i++) assertEquals(63,preview.data[2*i]);
            db.rename(data.id,"Still");
            Item item=db.page(null,"Still",0,1000,0).items.get(0);
            assertArrayEquals(preview.data,db.preview(item).data);
            InspectorTrack review=db.read(item.id).review(db);
            assertEquals(10000,review.retained);
            assertEquals(10000,review.measured);
            assertEquals(9999000,review.playback.durationMs);
            assertEquals("high",db.observation(review.recording,10000,"id10000").arguments.get("preference"));
            assertTrue(db.usedBytes()>0 && !db.nearLimit());
        }
    }

    @Test public void libraryIsOrderedAndDeletionChecksIdentityAndPrefix() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            for (int i=0;i<=PAGE_SIZE;i++) {
                String id="track"+i;
                db.append(id,Arrays.asList(new Event(Kind.OPEN,500,0,null,false),report(1,"fixAccepted","high"),
                        new Event(Kind.END,1500,1000,null,false)));
                db.rename(id,"Walk 100%");
            }
            db.append("live",Collections.singletonList(new Event(Kind.OPEN,501,0,null,false)));
            Page result=db.page("live","walk 100%",500,501,0);
            assertEquals(2,result.pages);
            assertEquals("track"+PAGE_SIZE,result.items.get(0).id);
            assertEquals(1,db.page("live","%",500,501,1).items.size());
            assertTrue(db.page("live","_",500,501,0).items.isEmpty());
            assertTrue(db.page("live","",0,500,0).items.isEmpty());
            Item item=result.items.get(0);
            assertNull(db.preview(item).distance);
            assertEquals(1,db.preview(item).points());
            assertThrows(IllegalStateException.class,()->db.delete("live",1,"live"));
            assertThrows(IOException.class,()->db.delete(item.id,item.entries-1,"live"));
            InspectorRecording.Capture snapshot=db.read(item.id);
            InspectorTrack review=snapshot.review(db);
            db.delete(item.id,item.entries,"live");
            assertThrows(IOException.class,()->snapshot.review(db));
            assertThrows(IOException.class,()->db.observation(review.recording,1,"id1"));
            assertThrows(IOException.class,()->db.read(item.id));
            assertEquals(1,db.page("live","",0,1000,8).pages);
            assertEquals("live",db.latest().id);
            assertEquals(1,db.read("track0").reports.size());
        }
    }

    @Test public void previewPreservesBreaksPausesAndReportLanes() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            Event moved=report(6,"fixAccepted","high");
            Map<String,String> fields=new HashMap<>(moved.row.fields);
            fields.put("longitude","120.00001");
            moved=new Event(Kind.REPORT,6000,3500,new InspectorHistoryDatabase.Record("id6",6000,"fixAccepted",fields,
                    moved.row.arguments,moved.row.actual),false);
            db.append("walk",Arrays.asList(new Event(Kind.OPEN,500,0,null,false),report(1,"fixAccepted","high"),
                    report(2,"sampleOutOfOrder","high"),report(3,"fixAccepted","high"),
                    new Event(Kind.PAUSE,3200,2700,null,false),new Event(Kind.OPEN,5200,2700,null,false),
                    moved,new Event(Kind.END,6900,4400,null,false)));
            Item item=db.page(null,"",0,1000,0).items.get(0);
            InspectorRecordingPreview p=db.preview(item);
            assertEquals(2,p.points());
            assertTrue(p.starts(1));
            assertTrue(p.x(1)-p.x(0)<12);
            assertEquals(0,p.distance,0);
            assertEquals(1,p.data[5*2]);
            assertEquals(1,p.data[15*2+1]);
            assertTrue((p.data[35*2]&InspectorRecordingPreview.PAUSE)!=0);
            assertArrayEquals(p.data,db.preview(item).data);
        }
    }

    @Test public void emptyPrefixAndShortDatelineCrossingStayDistinct() throws Exception {
        try (InspectorRecordingArchive db=new InspectorRecordingArchive(null,MAX_BYTES)) {
            db.append("trip",Collections.singletonList(new Event(Kind.OPEN,500,0,null,false)));
            Item interrupted=db.page(null,"",0,1000,0).items.get(0);
            assertEquals(0,db.preview(interrupted).points());
            assertNull(db.preview(interrupted).distance);
            List<Event> rows=new ArrayList<>();
            for (int i=1;i<=3;i++) {
                Event r=report(i,"fixAccepted","high");
                Map<String,String> fields=new HashMap<>(r.row.fields);
                fields.put("longitude",i==1 ? "179.99999" : i==2 ? "-179.99999" : "-179.99998");
                rows.add(new Event(Kind.REPORT,r.wall,r.active,new InspectorHistoryDatabase.Record("id"+i,
                        r.wall,"fixAccepted",fields,r.row.arguments,r.row.actual),false));
            }
            rows.add(new Event(Kind.END,3500,3000,null,false));
            db.append("trip",rows);
            Item ended=db.page(null,"",0,1000,0).items.get(0);
            InspectorRecordingPreview p=db.preview(ended);
            assertEquals(3,p.points());
            assertTrue(p.x(0)<p.x(1) && p.x(1)<p.x(2));
            assertTrue(p.x(2)-p.x(0)<24);
            assertThrows(IOException.class,()->db.delete("trip",interrupted.entries,null));
            assertEquals(3,db.read("trip").reports.size());
        }
    }

    private static void await(java.util.function.BooleanSupplier complete) throws InterruptedException {
        long deadline=System.nanoTime()+5_000_000_000L;
        while (!complete.getAsBoolean() && System.nanoTime()<deadline) {
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            Thread.sleep(2);
        }
        assertTrue(complete.getAsBoolean());
    }

    @Test public void closingAnEmbeddedPresentationDiscardsPendingLinksAndPrivateRows() throws Exception {
        InspectorRecording owner=new InspectorRecording();
        try {
            owner.access(db->{
                db.append("r",List.of(new Event(Kind.OPEN,500,0,null,false),report(1,"fixAccepted","a")));
                return db.captureLinks("r");
            },(value,issue)->fail("A closed presentation must not receive a pending result"));
            owner.clear();
            boolean[] finished={false};
            owner.access(db->db.latest(),(value,issue)->{
                assertNull(issue);
                assertNull(value);
                finished[0]=true;
            });
            await(()->finished[0]);
        } finally { owner.clear(); }
    }

    @Test public void removingTheLatestSummaryRevealsThePreviousRecording() throws Exception {
        InspectorRecording owner=new InspectorRecording();
        try {
            List<Event> events=Arrays.asList(new Event(Kind.OPEN,500,0,null,false),
                    report(1,"fixAccepted","high"),new Event(Kind.END,1500,1000,null,false));
            InspectorRecording[] viewer=new InspectorRecording[1];
            owner.access(db -> {
                db.append("a",events);
                db.append("b",events);
                return db.page(null,"",0,2000,0).items.get(0);
            },(item,error) -> {
                assertNull(error);
                owner.access(db -> db.read(item.id),(capture,issue) -> {
                    assertNull(issue);
                    viewer[0]=owner.snapshot(item,capture);
                });
            });
            owner.prepare();
            await(()->viewer[0]!=null && !owner.loading);
            assertNotSame(owner.capture,viewer[0].capture);
            assertEquals("b",owner.capture.id);
            viewer[0].rename("Morning");
            await(()->!viewer[0].saving);
            assertEquals("Morning",owner.capture.name);
            viewer[0].delete();
            await(()->!viewer[0].saving && !owner.loading);
            assertNull(viewer[0].deletionError);
            assertTrue(viewer[0].deleted);
            assertEquals("a",owner.capture.id);
            assertNull(owner.capture.name);
            assertEquals(1,owner.capture.reports.size());
        } finally { owner.clear(); }
    }
}
