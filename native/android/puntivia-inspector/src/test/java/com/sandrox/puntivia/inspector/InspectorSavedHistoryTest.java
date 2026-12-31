package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.inspector.InspectorHistoryDatabase.Record;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk=28)
public final class InspectorSavedHistoryTest {
    @Rule public TemporaryFolder directory=new TemporaryFolder();
    private Record row(String id,long time,String status,String... fields) {
        Map<String,String> f=new LinkedHashMap<>();
        for(int i=0;i<fields.length;i+=2) f.put(fields[i],fields[i+1]);
        return new Record(id,time,status,f,Collections.singletonMap("rate","1"),Collections.singletonMap("rate","0"));
    }

    @Test public void snapshotsDistinguishMissingReportsFromZeroAndKeepTheirOwnBoundary() throws Exception {
        Record watch=row("s:w",100,"active","recordKind","request","session","s","callbackCount","2");
        Record failed=row("s:f",101,"failed","recordKind","request","session","s","callbackCount","0","nativeCode","506");
        try(InspectorHistoryDatabase source=new InspectorHistoryDatabase(null);
            InspectorRecordingArchive store=new InspectorRecordingArchive(null,1024*1024)) {
            source.saveRequests(Arrays.asList(watch,failed),Collections.emptyList(),104);
            InspectorHistoryFilter all=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            InspectorRequestEvidence.Link link=new InspectorRequestEvidence.Link(all,Collections.emptyMap(),null);
            for(Record request:Arrays.asList(failed,watch)) {
                InspectorRequestEvidence view=source.evidence(request,link,104).get(0);
                InspectorSavedHistory.Draft draft=new InspectorSavedHistory.Draft(request,view,false);
                assertEquals(request==watch,draft.summary.incomplete());
                assertEquals(request==watch,draft.summary.ongoing);
                assertTrue(store.snapshots.save(source.collect(draft,104),"test",104,request==watch).created);
            }
            source.append(row("p",102,"sampleOutOfOrder","session","s","requestIDs","s:w"),104);
            InspectorSavedHistory.Draft next=new InspectorSavedHistory.Draft(watch,source.evidence(watch,link,104).get(0),false);
            InspectorSavedHistory.Batch captured=source.collect(next,104);
            assertTrue(store.snapshots.save(captured,"test").created);
            source.clear();
            List<InspectorRecordingArchive.Item> files=store.page(null,"",0,200,0).items;
            assertEquals(3,files.size());
            assertEquals("506",files.get(0).saved.code);
            assertNull(store.snapshots.read(files.get(0)).track);
            assertEquals(1,files.get(1).saved.skipped);
            assertEquals(0,files.get(2).saved.count);
            List<InspectorRecordingArchive.Item> siblings=store.snapshots.related(watch);
            assertEquals(2,siblings.size());
            assertFalse(siblings.get(0).pinned);
            assertTrue(siblings.get(1).pinned);
            assertEquals(siblings.get(1).id,store.pins.page(0,null).items.get(0).id);
            assertEquals(files.get(1).id,siblings.get(0).id);
            assertEquals(Long.valueOf(102),store.snapshots.timelines(siblings).get(0).last);
            assertNull(store.snapshots.timelines(siblings).get(1).last);
            assertEquals(1,store.page(null,"506",0,200,0).items.size());
            store.snapshots.rename(siblings.get(0).id,"  日常  ");
            var first=store.page(null,"日常",0,200,0).items.get(0);
            assertEquals("日常",first.name);
            assertEquals(siblings.get(0).updated,first.updated);
            assertTrue(store.snapshots.related(row(watch.id,100,"fixAccepted")).isEmpty());
            InspectorSavedStore.Result duplicate=store.snapshots.save(captured,"changed");
            assertFalse(duplicate.created);
            assertEquals(first.id,duplicate.id);
            assertEquals("日常",store.snapshots.related(watch).get(0).name);
            assertEquals("test",store.snapshots.related(watch).get(1).name);
            store.snapshots.rename(first.id,"  ");
            assertNull(store.snapshots.related(watch).get(0).name);
            assertThrows(FileNotFoundException.class,()->store.snapshots.rename("missing","x"));
            assertTrue(files.get(2).saved.incomplete());
        }
    }

    @Test public void failingToAttachAPinRollsBackOnlyTheNewSnapshot() throws Exception {
        File file=new File(directory.getRoot(),"rollback");
        try(InspectorHistoryDatabase source=new InspectorHistoryDatabase(null)) {
            Record prior=row("p",100,"sampleOutOfOrder"), next=row("q",102,"sampleOutOfOrder");
            source.append(prior,105);
            source.append(next,105);
            var old=source.collect(new InspectorSavedHistory.Draft(prior,null,false),105);
            var data=source.collect(new InspectorSavedHistory.Draft(next,null,false),105);
            String key;
            try(var store=new InspectorRecordingArchive(file,1024*1024)) {
                key=store.snapshots.save(old,"old",110,true).id;
                store.append("trip",List.of(new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.OPEN,300,0,null,false),
                        new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.END,301,1,null,false)));
                store.pins.set("trip",true,true,null);
            }
            try(var db=android.database.sqlite.SQLiteDatabase.openDatabase(file.getPath()+".saved",null,0)) {
                db.execSQL("CREATE TRIGGER reject_pin BEFORE INSERT ON home_pins BEGIN SELECT RAISE(ABORT,'busy'); END");
                db.execSQL("CREATE TRIGGER reject_move BEFORE UPDATE OF position ON home_pins BEGIN SELECT RAISE(ABORT,'busy'); END");
            }
            try(var store=new InspectorRecordingArchive(file,1024*1024)) {
                assertThrows(android.database.SQLException.class,()->store.snapshots.save(data,"new",111,true));
                assertEquals(1,store.page(null,"",0,200,0).items.size());
                var pinned=store.pins.page(0,null).items.get(1);
                assertEquals(key,pinned.id);
                assertThrows(android.database.SQLException.class,()->
                        store.pins.change(pinned,InspectorArchivePins.Change.PROMOTE,null));
                var after=store.pins.page(0,null);
                assertEquals("trip",after.items.get(0).id);
                assertEquals(pinned.pinPosition,after.items.get(1).pinPosition);
                assertEquals(key,after.items.get(1).id);
                assertTrue(store.snapshots.save(data,"new").created);
            }
        }
    }

    @Test public void homePinsFollowSpecificCopiesWithoutResortingTheArchive() throws Exception {
        File file=new File(directory.getRoot(),"archive");
        String first=null,last=null;
        try(InspectorRecordingArchive store=new InspectorRecordingArchive(file,1024*1024);
            InspectorHistoryDatabase source=new InspectorHistoryDatabase(null)) {
            assertEquals(0,store.pins.page(0,null).total);
            store.append("trip",Arrays.asList(new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.OPEN,1,0,null,false),
                    new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.END,2,1,null,false)));
            assertThrows(IOException.class,()->store.pins.set("trip",true,true,"trip"));
            for(int i=0;i<4;i++) {
                Record report=row("p"+i,100+i,"sampleOutOfOrder");
                source.append(report,105);
                var data=source.collect(new InspectorSavedHistory.Draft(report,null,false),105);
                String id=store.snapshots.save(data,"same",110,false).id;
                assertFalse(store.pins.pinned(id,false));
                assertEquals(id,store.snapshots.save(data,"unused",110,true).id);
                assertFalse(store.snapshots.save(data,"same",111,false).created);
                assertTrue(store.pins.pinned(id,false));
                if(i==0) first=id;
                last=id;
            }
            store.pins.set("trip",true,true,null);
            store.pins.set(first,false,true,null);
            assertEquals(4,store.pins.page(0,"trip").total);
            assertEquals(5,store.pins.page(0,null).total);
            assertEquals("trip",store.pins.page(0,null).items.get(0).id);
            assertEquals(last,store.pins.page(0,null).items.get(1).id);
            assertEquals(first,store.pins.page(1,null).items.get(2).id);
            assertEquals(last,store.page(null,"",0,200,0).items.get(0).id);
            store.snapshots.rename(first,"retained");
            source.clear();
        }
        try(InspectorRecordingArchive store=new InspectorRecordingArchive(file,1024*1024)) {
            assertEquals("retained",store.pins.page(1,null).items.get(2).name);
            store.snapshots.delete(last);
            store.delete("trip",2,null);
            assertEquals(3,store.pins.page(1,null).total);
            assertEquals(0,store.pins.page(1,null).index);
            store.pins.set(first,false,false,null);
            assertEquals(2,store.pins.page(0,null).total);
            assertEquals(3,store.page(null,"",0,200,0).items.size());
            assertThrows(FileNotFoundException.class,()->store.pins.set("missing",false,true,null));
        }
    }

    @Test public void leadStaysVisibleAcrossPagesAndUndoRestoresItsExactSlot() throws Exception {
        File file=new File(directory.getRoot(),"pins");
        var promote=InspectorArchivePins.Change.PROMOTE;
        var unpin=InspectorArchivePins.Change.UNPIN;
        var restore=InspectorArchivePins.Change.RESTORE;
        try(var db=new InspectorRecordingArchive(file,1024*1024)) {
            for(int i=1;i<=50;i++) {
                String id="walk"+i;
                db.append(id,List.of(new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.OPEN,i,0,null,false),
                        new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.END,i+1,1,null,false)));
                db.pins.set(id,true,true,null);
                var tail=db.pins.page(99,null);
                assertEquals(Math.max(1,i/2),tail.pages);
                assertEquals(id,tail.items.get(0).id);
                if(i==1) {
                    var only=tail.items.get(0);
                    db.pins.change(only,unpin,null);
                    assertEquals(0,db.pins.page(0,null).total);
                    db.pins.change(only,restore,null);
                    assertEquals(id,db.pins.page(0,null).items.get(0).id);
                }
                assertTrue(tail.items.size()<=3);
            }
            var tail=db.pins.page(24,null);
            assertEquals(2,tail.items.size());
            var first=tail.items.get(0);
            var last=tail.items.get(1);
            db.pins.change(last,promote,null);
            assertThrows(IOException.class,()->db.pins.change(last,unpin,null));
            var head=db.pins.page(0,null);
            assertEquals(last.id,head.items.get(0).id);
            assertEquals(first.id,head.items.get(1).id);
            assertEquals("walk49",head.items.get(2).id);
            var slice=db.pins.read(0,null,null,24);
            assertEquals(25,slice.items.size());
            var selected=slice.items.get(19);
            assertEquals(9,db.pins.read(0,null,selected,2).index);
            db.pins.change(selected,unpin,null);
            assertEquals("walk31",db.pins.page(9,null).items.get(1).id);
            db.pins.change(selected,restore,null);
            assertEquals(selected.id,db.pins.page(9,null).items.get(1).id);
            var lead=head.items.get(0);
            db.pins.change(lead,unpin,null);
            assertEquals(first.id,db.pins.page(0,null).items.get(0).id);
            db.pins.change(lead,restore,null);
            db.pins.change(selected,unpin,null);
            db.delete(selected.id,2,null);
            assertThrows(FileNotFoundException.class,()->db.pins.change(selected,restore,null));
        }
        try(var db=new InspectorRecordingArchive(file,1024*1024)) {
            assertEquals("walk1",db.pins.page(0,null).items.get(0).id);
            assertEquals(49,db.pins.page(0,null).total);
        }
    }

    @Test public void archiveUsesOnlyMatchingRecoveryEventsBetweenReports() throws Exception {
        try(var source=new InspectorHistoryDatabase(null);var store=new InspectorRecordingArchive(null,1024*1024)) {
            var all=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            for(int n=0;n<3;n++) {
                String session="sample"+n, key=session+":w", run=session+":1";
                Record request=row(key,100,"stopped","recordKind","request","profile","watch","session",session,
                        "callbackCount","4","attemptKeys",run+"\n"+session+":2");
                Record restart=row("restart"+n,n==2 ? 125 : 115,"recoveryRestart","attemptKey",n==0 ? session+":2" : run);
                source.saveRequests(List.of(request),List.of(restart),160);
                for(int i=1;i<=4;i++) source.append(row(key+i,100+10*i,"fixAccepted","session",session,
                        "attempt",i<=2?"1":"2","sequence",""+i,"requestIDs",key,"coordinateSystem","wgs84",
                        "latitude","31.23","longitude","121.47"+i),160);
                var view=source.evidence(request,new InspectorRequestEvidence.Link(all,Collections.emptyMap(),null),160).get(0);
                var batch=source.collect(new InspectorSavedHistory.Draft(request,view,false),160);
                assertEquals(n==2,source.track(view,160).stops.get(2).gapBefore);
                store.snapshots.save(batch,"");
                var copy=store.snapshots.read(store.snapshots.related(request).get(0));
                assertEquals(1,copy.events.size());
                assertEquals(n==2,copy.track.stops.get(2).gapBefore);
            }
        }
    }

    @Test public void savingFromReviewFreezesTheDisplayedPrefixAndCommitsTheMarkWithIt() throws Exception {
        try(var source=new InspectorHistoryDatabase(null);var store=new InspectorRecordingArchive(null,1024*1024)) {
            Record request=row("s:w",100,"active","recordKind","request","session","s","profile","watch","callbackCount","4");
            source.saveRequests(List.of(request),List.of(),180);
            for(int i=1;i<=4;i++) source.append(row("o"+i,100+10*i,i==2?"sampleOutOfOrder":"fixAccepted",
                    "session","s","attempt","1","sequence",""+i,"requestIDs",request.id,"coordinateSystem","wgs84",
                    "latitude","31.23","longitude","121.47"+i),180);
            var all=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            var link=new InspectorRequestEvidence.Link(all,Collections.emptyMap(),null);
            var view=source.evidence(request,link,180).get(0);
            var draft=new InspectorSavedHistory.Draft(request,view,false);
            var track=source.track(view,180);
            var focus=new InspectorTrackProfile.Focus(track);
            focus.compare(InspectorTrackProfile.Filter.ALL,1);
            var pair=InspectorReviewMark.analysis(focus);
            source.append(row("late",190,"providerUnavailable","session","s","requestIDs",request.id),200);
            var batch=source.collect(draft,200);
            assertEquals(4,batch.reports.size());
            var wrong=new InspectorReviewMark(pair.id,pair.reading,pair.first,pair.last,pair.startID,"other",
                    pair.frame,"");
            assertThrows(InspectorHistoryDatabase.ReceiptsChanged.class,()->store.snapshots.saveMarked(batch,wrong,""));
            assertNull(store.snapshots.matching(batch));
            var result=store.snapshots.saveMarked(batch,pair,"  jump  ");
            assertTrue(result.created);
            assertEquals(result.id,store.snapshots.matching(batch));
            assertFalse(store.pins.pinned(result.id,false));
            var target=new InspectorReviewMark.Target(result.id,false);
            assertEquals("jump",store.marks.read(target).get(0).name);
            var point=InspectorReviewMark.replay(track,0,-1);
            assertFalse(store.snapshots.saveMarked(batch,point,"").created);
            assertEquals(2,store.marks.read(target).size());
            var excluded=new InspectorTrackProcessing(track,new InspectorTrackProcessing.Rules("","10",""));
            var rule=InspectorTrial.mark(excluded,null,1);
            assertEquals(InspectorTrial.Decision.ACCURACY_UNKNOWN,rule.trial.decision);
            assertEquals(0,rule.trial.result);
            assertFalse(store.snapshots.saveMarked(batch,rule,"unknown accuracy").created);
            var original=new InspectorTrackProcessing(track);
            var raw=new InspectorTrackLine.Engine(new InspectorTrackLine.Source(original,false),track).render(0);
            var rawMark=InspectorTrial.mark(excluded,raw,1);
            assertEquals(InspectorTrial.Base.RAW,rawMark.trial.base);
            assertEquals(0,rawMark.trial.rules.count());
            assertFalse(store.snapshots.saveMarked(batch,rawMark,"full resolution").created);
            assertEquals(4,store.marks.read(target).size());
            var more=source.evidence(request,link,200).get(0);
            var next=source.collect(new InspectorSavedHistory.Draft(request,more,false),200);
            // Reusing the mark ID forces an insert failure after the new snapshot has been written.
            assertThrows(android.database.sqlite.SQLiteConstraintException.class,()->store.snapshots.saveMarked(next,pair,"later"));
            assertNull(store.snapshots.matching(next));
            assertEquals(1,store.snapshots.related(request).size());
            source.clear();
            assertThrows(InspectorHistoryDatabase.ReceiptsChanged.class,()->source.collect(draft,200));
            var copy=store.snapshots.read(store.snapshots.related(request).get(0));
            assertEquals(4,copy.track.retained);
            assertNotNull(pair.resolve(copy.track));
            for(var saved:store.marks.read(target)) {
                assertNotNull(saved.resolve(copy.track));
                if(saved.trial==null) continue;
                assertTrue(saved.matches(saved.trial.calculate(copy.track).current));
            }
            assertFalse(store.pins.pinned(result.id,false));
        }
    }

    @Test public void markedPairReopensFromFrozenReportsRegardlessOfPinAndPlaybackPosition() throws Exception {
        File file=new File(directory.getRoot(),"records");
        long time=1798693200000L,now=time+900000;
        Record request=row("s:w",time,"stopped","recordKind","request","profile","watch","session","s","callbackCount","431");
        InspectorReviewMark.Target target;
        try(var source=new InspectorHistoryDatabase(null); var db=new InspectorRecordingArchive(file,1024*1024)) {
            source.saveRequests(List.of(request),List.of(),now);
            List<Record> records=new ArrayList<>();
            for(int i=1;i<=431;i++) {
                records.add(row("p"+i,time+i*2000+105,i>=24 && i<=26 ? "networkCacheReplay":"fixAccepted",
                        "session","s","attempt","1","sequence",""+i,"requestIDs","s:w",
                        "longitude",Double.toString(121.470+Math.min(i,80)*0.00002+(i>=27 ? 0.0012 : 0)),
                        "latitude","31.23","coordinateSystem","wgs84","sampledAtMs",Long.toString(time+i*2000),
                        "source",i<27 ? "wifi":"network","accuracyMeters",i==27 ? "54":"12","speedMetersPerSecond","1.3"));
            }
            source.append(records,now);
            var all=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            var view=source.evidence(request,new InspectorRequestEvidence.Link(all,Collections.emptyMap(),null),now).get(0);
            var batch=source.collect(new InspectorSavedHistory.Draft(request,view,false),now);
            target=new InspectorReviewMark.Target(db.snapshots.save(batch,"",now,true).id,false);
            var track=db.snapshots.read(db.pins.page(0,null).items.get(0)).track;
            var focus=new InspectorTrackProfile.Focus(track);
            focus.compare(InspectorTrackProfile.Filter.ALL,23);
            var pair=InspectorReviewMark.analysis(focus);
            assertEquals(23,pair.first);
            assertEquals(27,pair.last);
            assertEquals(3,track.reports.counts(new InspectorTrackReports.Span(pair.first,pair.last)).discarded);
            db.marks.edit(target,pair,null,"  gap  ",null);
            assertThrows(android.database.sqlite.SQLiteConstraintException.class,()->db.marks.edit(target,pair,null,"copy",null));
            focus.metric=InspectorTrackProfile.Metric.INTERVALS;
            focus.clock=InspectorTrackIntervals.Clock.RECEIVED;
            var clock=InspectorReviewMark.analysis(focus);
            db.marks.edit(target,clock,null,"",null);
            // Equal request and endpoint IDs do not make two saved snapshots interchangeable.
            source.append(row("p432",now,"sampleOutOfOrder","session","s","requestIDs","s:w"),now);
            var next=source.evidence(request,new InspectorRequestEvidence.Link(all,Collections.emptyMap(),null),now).get(0);
            var data=source.collect(new InspectorSavedHistory.Draft(request,next,false),now);
            var other=new InspectorReviewMark.Target(db.snapshots.save(data,"",now,false).id,false);
            assertNotEquals(target.id,other.id);
            assertTrue(db.marks.read(other).isEmpty());
            focus.compare(InspectorTrackProfile.Filter.ALL,23);
            var otherPair=InspectorReviewMark.analysis(focus);
            assertTrue(otherPair.matches(pair));
            db.marks.edit(other,otherPair,null,"later",null);
            var jump=InspectorPinFocus.from(pair,pair.resolve(track));
            assertThrows(IOException.class,()->db.pins.choose(other,db.pins.selection(other),jump,null));
            assertFalse(db.pins.pinned(other.id,false));
            db.pins.choose(target,db.pins.selection(target),jump,null);
            var first=db.pins.page(0,null).items.get(0);
            assertEquals("gap",first.shortcut.mark.name);
            assertEquals(focus.pair().meters,Double.parseDouble(first.shortcut.preview),0);
            assertEquals(23,InspectorPinDestination.read(db,first).start.focus.displayedPair().end);
            db.pins.choose(target,db.pins.selection(target),InspectorPinFocus.from(clock,clock.resolve(track)),null);
            assertNull(InspectorPinDestination.read(db,first));
            var fresh=db.pins.page(0,null).items.get(0);
            assertEquals(first.pinPosition,fresh.pinPosition);
            assertEquals(InspectorTrackIntervals.Clock.RECEIVED,InspectorPinDestination.read(db,fresh).start.focus.clock);
            db.snapshots.delete(other.id);
            assertTrue(db.marks.read(other).isEmpty());
            db.pins.set(target.id,false,false,null);
            source.clear();
        }
        try(var db=new InspectorRecordingArchive(file,1024*1024)) {
            var marks=db.marks.read(target);
            assertEquals(2,marks.size());
            assertEquals("gap",marks.get(0).name);
            var track=db.snapshots.read(db.page(null,"",0,now+1,0).items.get(0)).track;
            assertEquals(23,marks.get(0).resolve(track).focus.displayedPair().end);
            assertEquals(InspectorTrackIntervals.Clock.RECEIVED,marks.get(1).resolve(track).focus.clock);
            db.marks.edit(target,marks.get(0),marks.get(0),"signal",null);
            assertThrows(IOException.class,()->db.marks.edit(target,marks.get(0),marks.get(0),null,null));
            db.marks.edit(target,marks.get(1),marks.get(1),null,null);
            assertEquals(1,db.marks.read(target).size());
            assertEquals("signal",db.marks.read(target).get(0).name);
            db.snapshots.delete(target.id);
            assertTrue(db.marks.read(target).isEmpty());
            assertThrows(IOException.class,()->db.marks.edit(target,marks.get(0),null,"",null));
        }
    }

    @Test public void fullRequestAndOneReceiptSurviveOrdinaryEvictionIndependently() throws Exception {
        File file=new File(directory.getRoot(),"records");
        Record request=row("s:a",100,"active","recordKind","request","session","s","attemptKeys","s:1","callbackCount","3");
        Record peer=row("s:b",100,"active","recordKind","request","session","s","attemptKeys","s:1");
        Record event=row("e",101,"providerStarted","attemptKey","s:1","details","unrelated");
        List<Record> data=new ArrayList<>();
        for(int i=1;i<=4;i++) data.add(row("p"+i,100+i,i==2 ? "sampleOutOfOrder" : "fixAccepted",
                "session","s","attempt","1","sequence",""+i,"requestIDs","s:a\ns:b","longitude","0","latitude","0","coordinateSystem","wgs84"));
        String id;
        try(InspectorHistoryDatabase source=new InspectorHistoryDatabase(null);
            InspectorRecordingArchive store=new InspectorRecordingArchive(file,1024*1024)) {
            source.saveRequests(Arrays.asList(request,peer),Collections.singletonList(event),104);
            source.append(data.subList(0,3),104);
            InspectorHistoryFilter f=new InspectorHistoryFilter("discarded",null,null,null,null,null,null,null,false);
            InspectorRequestEvidence view=source.evidence(request,new InspectorRequestEvidence.Link(f,Collections.emptyMap(),null),104).get(0);
            InspectorSavedHistory.Draft draft=new InspectorSavedHistory.Draft(request,view,false);
            source.append(data.get(3),104);
            source.saveRequests(Collections.emptyList(),Collections.singletonList(
                    row("late",104,"providerStopped","attemptKey","s:1")),104);
            InspectorSavedHistory.Batch batch=source.collect(draft,104);
            assertEquals(Collections.singletonList("s:1"),batch.shared);
            assertEquals(1,batch.events.size());
            assertEquals(event.id,batch.events.get(0).id);
            assertEquals(Collections.singletonMap("attemptKey","s:1"),batch.events.get(0).fields);
            id=store.snapshots.save(batch," case ").id;
            InspectorSavedStore.Result again=store.snapshots.save(batch,"other");
            assertFalse(again.created);
            assertEquals(id,again.id);
            InspectorSavedHistory.Draft single=new InspectorSavedHistory.Draft(data.get(1),null,false);
            store.snapshots.save(source.collect(single,104),"case");
            store.append("track",Arrays.asList(new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.OPEN,101,0,null,false),
                    new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.END,102,1,null,false)));
            InspectorRecordingArchive.Page page=store.page(null,"",0,200,0);
            assertEquals(3,page.items.size());
            assertEquals("track",page.items.get(1).id);
            assertEquals(2,store.page("track","",0,200,0).items.size());
            source.clear();
            assertThrows(InspectorHistoryDatabase.ReceiptsChanged.class,()->source.collect(draft,104));
        }
        try(InspectorRecordingArchive store=new InspectorRecordingArchive(file,1024*1024)) {
            InspectorRecordingArchive.Item item=store.page(null,"CASE",0,200,0,InspectorSavedHistory.Section.REQUESTS).items.get(0);
            InspectorSavedHistory opened=store.snapshots.read(item);
            assertEquals(3,opened.track.retained);
            assertEquals(1,item.saved.skipped);
            assertTrue(item.saved.same);
            assertEquals(request.id,opened.record.id);
            assertEquals(data.get(1).json(),store.snapshots.report(id,2,"p2").json());
            assertThrows(IOException.class,()->store.snapshots.report(id,1,"p2"));
            store.snapshots.delete(id);
            assertThrows(IOException.class,()->store.snapshots.read(item));
            InspectorRecordingArchive.Page page=store.page(null,"case",0,200,0,InspectorSavedHistory.Section.RECEIPTS);
            assertEquals(data.get(1).json(),store.snapshots.read(page.items.get(0)).record.json());
        }
    }
}
