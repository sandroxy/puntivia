package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.sandrox.puntivia.location.PuntiviaLocation;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "w320dp-h640dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class InspectorRequestEntryTest {
    public static final class Host extends PuntiviaInspectorActivity {
        @Override protected PuntiviaLocation provideRuntime() { throw new AssertionError("Layout must not start location"); }
    }

    @Test public void longCountsAndPreciseTimesStayLegibleWhenRowsAreReused() {
        try (var lifecycle = Robolectric.buildActivity(Host.class)) {
            Host host = lifecycle.get();
            for (Locale language : new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) {
                Configuration traits = new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.fontScale = 1.3f;
                Context context = host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui = new InspectorViews(context,InspectorDisplay.swatch("gold",false));
                host.ui = ui;
                InspectorRequestEntry row = new InspectorRequestEntry(new InspectorToolLayout(ui,ui.toolPages[0]));
                InspectorHistoryText text = new InspectorHistoryText(host);
                InspectorTrack.Reader reader = new InspectorTrack.Reader(10000);
                Map<String,String> fields = new HashMap<>();
                fields.put("recordKind","request");
                fields.put("endedAtMs","386100000");
                fields.put("callbackCount","10000");
                var request = new InspectorHistoryDatabase.Record("r",1000,"completed",fields,Collections.emptyMap(),Collections.emptyMap());
                for (int n : new int[]{0,1,10000}) {
                    for (int i=reader.reports().size(); i<n; i++) {
                        reader.accept(new InspectorHistoryDatabase.Record("s"+i,1001+i,"providerFailed",
                                Collections.emptyMap(),Collections.emptyMap(),Collections.emptyMap()));
                    }
                    var card = new InspectorRequestReading.Card(request,reader,Collections.emptyList());
                    row.bind(text,card,n,true,false,null,null);
                    for (int width : new int[]{272,380}) {
                        row.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width),View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                        row.layout(0,0,row.getMeasuredWidth(),row.getMeasuredHeight());
                        check(row.getChildAt(0));
                    }
                }
                ui.dockSurface.close();
            }
        }
    }

    @Test public void linkedRequestsKeepBothBranchesAndTheTimeWindowOnNarrowScreens() throws Exception {
        try (var lifecycle=Robolectric.buildActivity(Host.class); var db=new InspectorHistoryDatabase(null);
             var archive=new InspectorRecordingArchive(null,InspectorRecordingArchive.MAX_BYTES)) {
            var map=new InspectorHistoryDatabase.Record("map",100000,"cancelled",
                    Map.of("recordKind","request","origin","map","endedAtMs","160000"),Map.of(),Map.of());
            var caller=new InspectorHistoryDatabase.Record("watch",125000,"cancelled",
                    Map.of("recordKind","request","origin","caller","endedAtMs","147000"),Map.of(),Map.of());
            db.saveRequests(Arrays.asList(map,caller),List.of(),160000);
            var data=new ArrayList<InspectorHistoryDatabase.Record>();
            for(int i=0;i<60;i++) {
                var fields=Map.of("requestIDs",i>=25 && i<47 ? "map\nwatch" : "map","sequence",Integer.toString(i+1),
                        "session","test","attempt","1","coordinateSystem","wgs84","latitude","1","longitude","1");
                data.add(new InspectorHistoryDatabase.Record("s"+i,100000+i*1000L,
                        i%3==0 ? "sampleOutOfOrder" : "fixAccepted",fields,Map.of(),Map.of()));
            }
            db.append(data,160000);
            var window=new InspectorHistoryFilter(null,null,null,null,null,121000L,141000L,null,false);
            var link=new InspectorRequestEvidence.Link(window,Map.of(),"s30");
            var parents=db.evidence(data.get(30),link,160001);
            var opening=new InspectorHistoryDatabase.Record("trip",125000,"open",Map.of("request","watch"),Map.of(),Map.of());
            archive.append("trip",List.of(
                    new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.OPEN,125000,0,opening,false),
                    new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.REPORT,130000,5000,data.get(30),false),
                    new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.END,147000,22000,null,false)));
            archive.rename("trip","Morning walk across the station to the office");
            var matches=archive.associations(Set.of("map","watch"),"s30");
            var detail=db.evidence(map,link,160001).get(0);
            Host host=lifecycle.get();
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) for(boolean dark:new boolean[]{false,true}) {
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.uiMode=(traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                traits.fontScale=1.3f;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
                host.ui=ui;
                InspectorTools tools=new InspectorTools(host,InspectorTools.Page.HISTORY,2);
                var slot=ui.column();
                var face=new InspectorRequestContext(tools,new InspectorToolLayout(ui,slot),new InspectorHistoryText(host));
                face.parents(slot,data.get(30),parents,matches,false);
                face.request(slot,detail,false);
                slot.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(272),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                slot.layout(0,0,slot.getMeasuredWidth(),slot.getMeasuredHeight());
                for(String tag:List.of("historyParent.map","historyParent.watch","historyRequestMatches","historyRequestSamples")) {
                    View action=slot.findViewWithTag("puntivia."+tag);
                    assertTrue(tag,action.isClickable() && action.getHeight()>=ui.dp(44));
                    assertTrue(tag,action.getRight()<=slot.getWidth());
                }
                assertEquals("20",((TextView)slot.findViewWithTag("puntivia.historyRequestMatchesCount")).getText().toString());
                assertEquals("60",((TextView)slot.findViewWithTag("puntivia.historyRequestSamplesCount")).getText().toString());
                Bitmap image=Bitmap.createBitmap(slot.getWidth(),slot.getHeight(),Bitmap.Config.ARGB_8888);
                image.eraseColor(ui.surface);
                slot.draw(new Canvas(image));
                String directory=System.getenv("PUNTIVIA_REVIEW_DIR");
                if(directory!=null) {
                    String name="links-"+language+(dark ? "-dark" : "-light")+".png";
                    try(var out=new java.io.FileOutputStream(new java.io.File(directory,name))) {
                        image.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                }
                image.recycle();
                ui.dockSurface.close();
            }
        }
    }

    @Test public void pinnedHistoryPreservesBothSnapshotClocksInACompactHeader() throws Exception {
        try(var lifecycle=Robolectric.buildActivity(Host.class);
            var db=new InspectorHistoryDatabase(null);
            var archive=new InspectorRecordingArchive(null,1024*1024)) {
            for(int i=0;i<4;i++) {
                boolean request=i==0 || i==3;
                var report=new InspectorHistoryDatabase.Record("r"+i,1000,request ? "stopped":"sampleOutOfOrder",
                        request ? Map.of("recordKind","request","profile","watch","callbackCount","2","session","s"+i)
                                : Map.of("accuracyMeters","118.5"),Map.of(),Map.of());
                if(request) {
                    db.saveRequests(List.of(report),List.of(),10000);
                    for(int n=1;n<=2;n++) {
                        long clock=n==1 ? 1100 : 9100;
                        var fields=Map.of("session","s"+i,"requestIDs",report.id,"attempt","1","sequence",""+n,
                                "sampledAtMs",""+clock,"latitude","31","longitude","121.00"+n,"coordinateSystem","wgs84");
                        db.append(new InspectorHistoryDatabase.Record("p"+i+"-"+n,clock,"fixAccepted",fields,Map.of(),Map.of()),10000);
                    }
                } else db.append(report,10000);
                var filter=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
                var link=new InspectorRequestEvidence.Link(filter,Map.of(),null);
                var view=request ? db.evidence(report,link,10000).get(0) : null;
                var draft=new InspectorSavedHistory.Draft(report,view,false);
                archive.snapshots.save(db.collect(draft,10000),request ? "Site A" : "Walk",10020+i,true);
            }
            Host host=lifecycle.get();
            var page=archive.pins.page(0,null);
            var older=archive.pins.page(1,null).items.get(1);
            var mark=new InspectorReviewMark("m",InspectorReviewMark.Reading.RECEIVED,1,2,"p3-1","p3-2",-1,
                    "Station entrance");
            page.items.get(0).shortcut=new InspectorPinFocus(mark,"8000");
            assertTrue(page.items.get(0).showSavedTime && page.items.get(0).showMilliseconds);
            assertTrue(older.showSavedTime && older.showMilliseconds);
            assertFalse(page.items.get(0).id.equals(older.id));
            assertEquals(4,page.total);
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) for(boolean dark:new boolean[]{false,true}) {
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.uiMode=(traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                traits.fontScale=1.3f;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
                host.ui=ui;
                host.fmt=new InspectorFormat(context);
                var slot=ui.column();
                var layout=new InspectorToolLayout(ui,slot);
                var single=new InspectorArchivePins.Page(0,1);
                single.items.add(page.items.get(2));
                for(var data:List.of(new InspectorArchivePins.Page(0,0),single)) {
                    var strip=new InspectorHistoryPins(host,host.tools,layout);
                    strip.display(data,Map.of(),false);
                    strip.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(278),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                    assertEquals(data.total==0,strip.getMeasuredHeight()==0);
                    assertNull(strip.findViewWithTag("puntivia.historyPinExpand"));
                    if(data.total==1) assertTrue(strip.findViewWithTag("puntivia.historyPin.0").isClickable());
                    slot.addView(strip);
                }
                for(boolean expanded:new boolean[]{false,true}) {
                    var strip=new InspectorHistoryPins(host,host.tools,layout);
                    strip.display(page,Map.of(),expanded);
                    slot.addView(strip);
                }
                slot.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(278),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                slot.layout(0,0,slot.getMeasuredWidth(),slot.getMeasuredHeight());
                checkArchive(slot);
                int first=slot.getChildAt(2).findViewWithTag("puntivia.historyPin.0").getHeight();
                assertEquals(first,slot.getChildAt(3).findViewWithTag("puntivia.historyPin.0").getHeight());
                assertTrue(slot.getChildAt(3).getHeight()>first*2);
                for(int i=2;i<=3;i++) {
                    View card=slot.getChildAt(i);
                    View top=card.findViewWithTag("puntivia.historyPin.0");
                    View shortcut=card.findViewWithTag("puntivia.historyFocus.0");
                    assertTrue(shortcut.isClickable());
                    assertTrue(shortcut.getHeight()>=ui.dp(54));
                    assertTrue(shortcut.getTop()>=top.getBottom());
                }
                String directory=System.getenv("PUNTIVIA_REVIEW_DIR");
                if(directory!=null) {
                    Bitmap image=Bitmap.createBitmap(slot.getWidth(),slot.getHeight(),Bitmap.Config.ARGB_8888);
                    image.eraseColor(ui.canvas);
                    slot.draw(new Canvas(image));
                    String name="pins-"+language+(dark ? "-dark" : "-light")+".png";
                    try(var out=new java.io.FileOutputStream(new java.io.File(directory,name))) {
                        image.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                }
            }
        }
    }

    @Test public void archiveDistinguishesFailureAndMixedReceiptsAtCompactWidth() throws Exception {
        try(var lifecycle=Robolectric.buildActivity(Host.class);var db=new InspectorHistoryDatabase(null)) {
            var request=new InspectorHistoryDatabase.Record("watch",1000,"cancelled",Map.of(
                    "recordKind","request","profile","watch","callbackCount","90","endedAtMs","151000"),Map.of(),Map.of());
            var empty=new InspectorHistoryDatabase.Record("failed",1030,"failed",Map.of(
                    "recordKind","request","profile","single","callbackCount","0","nativeCode","506","endedAtMs","1080"),Map.of(),Map.of());
            db.saveRequests(List.of(request,empty),List.of(),151000);
            var rows=new ArrayList<InspectorHistoryDatabase.Record>();
            for(int i=1;i<=90;i++) rows.add(new InspectorHistoryDatabase.Record("r"+i,1000+i*1500,
                    i%3==0 ? "fixAccepted" : "sampleOutOfOrder",Map.of("session","s","attempt","1","sequence",""+i,
                    "requestIDs","watch","source","wifi","latitude","31","longitude","120","coordinateSystem","wgs84",
                    "accuracyMeters","118.5"),Map.of(),Map.of()));
            db.append(rows,151000);
            var f=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            var view=db.evidence(request,new InspectorRequestEvidence.Link(f,Map.of(),null),151000).get(0);
            InspectorSavedHistory.Summary mixed=new InspectorSavedHistory.Summary(request,view,false);
            assertEquals(60,mixed.skipped);
            assertEquals(30,mixed.used);
            Host host=lifecycle.get();
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) for(boolean dark:new boolean[]{false,true}) {
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.uiMode=(traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                traits.fontScale=1.3f;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
                host.ui=ui;
                var slot=ui.column();
                host.fmt=new InspectorFormat(context);
                var layout=new InspectorToolLayout(ui,slot);
                for(int i=0;i<4;i++) {
                    var entry=new InspectorArchiveEntry(layout,new InspectorHistoryText(host),i<3);
                    var summary=i==1 ? new InspectorSavedHistory.Summary(empty,null,false)
                            : i==2 ? new InspectorSavedHistory.Summary(rows.get(0),null,false) : mixed;
                    entry.show(summary,i==1 ? 1030 : i==2 ? 2500 : 1000,i==0 ? "Morning station reception" : null);
                    slot.addView(entry);
                }
                slot.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(272),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                slot.layout(0,0,slot.getMeasuredWidth(),slot.getMeasuredHeight());
                checkArchive(slot);
                Bitmap image=Bitmap.createBitmap(slot.getWidth(),slot.getHeight(),Bitmap.Config.ARGB_8888);
                image.eraseColor(ui.canvas);
                slot.draw(new Canvas(image));
                String directory=System.getenv("PUNTIVIA_REVIEW_DIR");
                if(directory!=null) {
                    String name="archive-"+language+(dark ? "-dark" : "-light")+".png";
                    try(var out=new java.io.FileOutputStream(new java.io.File(directory,name))) {
                        image.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                }
                image.recycle();
                ui.dockSurface.close();
            }
        }
    }

    @Test public void snapshotsOfOneRequestUseActualClocksAcrossAQuietInterval() throws Exception {
        try(var lifecycle=Robolectric.buildActivity(Host.class);var db=new InspectorHistoryDatabase(null);
            var archive=new InspectorRecordingArchive(null,1024*1024)) {
            var host=lifecycle.get();
            long start=1798525290000L;
            int[] sizes={18,56,82};
            String[] names={"出站前","进入开阔区域","回到办公室"};
            InspectorHistoryDatabase.Record request=null;
            int previous=0;
            for(int k=0;k<sizes.length;k++) {
                var rows=new ArrayList<InspectorHistoryDatabase.Record>();
                for(int i=previous+1;i<=sizes[k];i++) {
                    rows.add(new InspectorHistoryDatabase.Record("r"+i,start+i*1500+(i>24 ? 12000:0),
                            i%7==0 || i>=20 && i<=38 ? "sampleOutOfOrder":"fixAccepted",
                            Map.of("session","s","attempt","1","sequence",""+i,"requestIDs","watch",
                                    "source","wifi","latitude","31","longitude","120","coordinateSystem","wgs84"),Map.of(),Map.of()));
                }
                previous=sizes[k];
                request=new InspectorHistoryDatabase.Record("watch",start,"active",Map.of("recordKind","request",
                        "session","s","profile","watch","callbackCount",""+previous),Map.of(),Map.of());
                long now=rows.get(rows.size()-1).receivedAtMs+4621;
                db.saveRequests(List.of(request),List.of(),now);
                db.append(rows,now);
                var filter=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
                var view=db.evidence(request,new InspectorRequestEvidence.Link(filter,Map.of(),null),now).get(0);
                var draft=new InspectorSavedHistory.Draft(request,view,false);
                archive.snapshots.save(db.collect(draft,now),names[k],now);
            }
            var files=archive.snapshots.related(request);
            assertEquals(3,files.size());
            var bars=archive.snapshots.timelines(files);
            for(int i=0;i<15;i++) assertEquals(bars.get(0).times[i],bars.get(2).times[i]);
            assertEquals(0.2,InspectorSnapshotTimeline.fraction(bars.get(2).last,start,bars.get(0).last),0.001);
            assertEquals(0.5,InspectorSnapshotTimeline.fraction(5,5,5),0.001);
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) for(boolean dark:new boolean[]{false,true}) {
                boolean english=language.equals(Locale.US);
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.uiMode=(traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                traits.fontScale=english ? 1.3f:1;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
                host.ui=ui;
                host.fmt=new InspectorFormat(context);
                assertEquals(3,archive.page(null,"Wi-Fi",0,Long.MAX_VALUE,0,InspectorSavedHistory.Section.REQUESTS,host.fmt).items.size());
                assertEquals(3,archive.page(null,ui.s(R.string.pv_profile_watch),0,Long.MAX_VALUE,0,
                        InspectorSavedHistory.Section.REQUESTS,host.fmt).items.size());
                if(english) {
                    String[] titles={"Return to the office","Out in the open","At the station"};
                    for(int i=0;i<3;i++) files.get(i).name=titles[i];
                } else for(int i=0;i<3;i++) files.get(i).name=names[2-i];
                var text=new InspectorHistoryText(host);
                var slot=ui.column();
                var layout=new InspectorToolLayout(ui,slot);
                slot.addView(InspectorArchiveLinks.receipt(layout,text,files.get(0),3,null,true));
                layout.gap(slot,10);
                List<String> chosen=new ArrayList<>();
                var stack=new InspectorSnapshotList(layout,text,bars,null,item->chosen.add(item.id),false);
                slot.addView(stack);
                slot.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(english ? 272:342),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                slot.layout(0,0,slot.getMeasuredWidth(),slot.getMeasuredHeight());
                for(int i:new int[]{2,0,1}) {
                    String id=files.get(i).id;
                    assertTrue(stack.findViewWithTag("puntivia.snapshot."+id).performClick());
                    assertEquals(id,chosen.remove(0));
                }
                var saved=ui.column();
                saved.addView(InspectorArchiveLinks.disclosure(layout,files.size(),true));
                layout.gap(saved,10);
                saved.addView(new InspectorSnapshotList(layout,text,bars,files.get(1).id,item->chosen.add(item.id),false));
                saved.measure(View.MeasureSpec.makeMeasureSpec(slot.getMeasuredWidth(),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                saved.layout(0,0,saved.getMeasuredWidth(),saved.getMeasuredHeight());
                checkArchive(saved);
                assertNull(saved.findViewWithTag("puntivia.snapshot."+files.get(1).id));
                assertTrue(saved.findViewWithTag("puntivia.snapshot."+files.get(2).id).performClick());
                assertEquals(files.get(2).id,chosen.remove(0));
                checkArchive(stack);
                String directory=System.getenv("PUNTIVIA_REVIEW_DIR");
                if(directory!=null) {
                    Bitmap image=Bitmap.createBitmap(slot.getWidth(),slot.getHeight(),Bitmap.Config.ARGB_8888);
                    image.eraseColor(ui.canvas);
                    slot.draw(new Canvas(image));
                    String name="snapshots-"+language+(dark ? "-dark" : "-light")+".png";
                    try(var out=new java.io.FileOutputStream(new java.io.File(directory,name))) {
                        image.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                    image.recycle();
                }
                ui.dockSurface.close();
            }
        }
    }

    private static void checkArchive(View node) {
        if(node instanceof TextView) {
            TextView label=(TextView)node;
            for(int line=0;line<label.getLineCount();line++)
                assertEquals(label.getText().toString(),0,label.getLayout().getEllipsisCount(line));
        }
        if(node instanceof ViewGroup) {
            ViewGroup group=(ViewGroup)node;
            for(int i=0;i<group.getChildCount();i++) {
                View child=group.getChildAt(i);
                if(child.getVisibility()!=View.VISIBLE) continue;
                // A request thumbnail draws at a smaller scale than its layout bounds.
                android.graphics.RectF drawn=new android.graphics.RectF(0,0,child.getWidth(),child.getHeight());
                child.getMatrix().mapRect(drawn);
                drawn.offset(child.getLeft(),child.getTop());
                assertTrue(child.getClass().getName()+" "+drawn+" in "+group.getWidth(),
                        Math.round(drawn.left)>=0 && Math.round(drawn.right)<=group.getWidth());
                checkArchive(child);
            }
        }
    }

    @Test public void sharedRequestsUnfoldAtTheSameWidthAndKeepShortIntervalsSelectable() throws Exception {
        var current=new InspectorHistoryDatabase.Record("app:request:2",150000,"completed",Map.of(
                "recordKind","request","origin","map","profile","single","session","app","attemptKeys","app:1",
                "startedAtMs","150000","endedAtMs","150001","callbackCount","0"),Map.of(),Map.of());
        var peer=new InspectorHistoryDatabase.Record("app:request:1",99999,"completed",Map.of(
                "recordKind","request","origin","caller","profile","watch","session","app","attemptKeys","app:1",
                "startedAtMs","99999","endedAtMs","160001","callbackCount","12000"),Map.of(),Map.of());
        var retry=new InspectorHistoryDatabase.Record("app:request:3",150000,"completed",Map.of(
                "recordKind","request","origin","caller","profile","watch","session","app","attemptKeys","app:1\napp:2",
                "startedAtMs","150000","endedAtMs","180000"),Map.of(),Map.of());
        var log=new ArrayList<InspectorHistoryDatabase.Record>();
        for(String stage:new String[]{"initializing","joinedProvider","firstFixTimeout","providerStopped"}) {
            log.add(new InspectorHistoryDatabase.Record(stage,100000+log.size()*20000,stage,
                    Map.of("attemptKey","app:1","failure",Boolean.toString(stage.equals("firstFixTimeout"))),Map.of(),Map.of()));
        }
        var run=InspectorServiceRun.group(current,List.of(peer,retry),log).get(0);
        try (var lifecycle=Robolectric.buildActivity(Host.class)) {
            Host host=lifecycle.get();
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) for(boolean dark:new boolean[]{false,true}) {
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.uiMode=(traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                traits.fontScale=1.3f;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
                host.ui=ui;
                host.fmt=new InspectorFormat(context);
                var slot=ui.column();
                var state=new InspectorRunDisclosure.State(run.current);
                List<String> opened=new ArrayList<>();
                new InspectorRunDisclosure(new InspectorToolLayout(ui,slot),new InspectorHistoryText(host),run,state,0,
                        id->false,r->opened.add(r.id)).show(slot,false,false);
                View header=slot.findViewWithTag("puntivia.serviceRun.0");
                header.performClick();
                assertTrue(state.expanded);
                slot.findViewWithTag("puntivia.runRequest.0.0").performClick();
                slot.findViewWithTag("puntivia.runOpen.0").performClick();
                assertEquals(List.of(peer.id),opened);
                slot.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(272),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                slot.layout(0,0,slot.getMeasuredWidth(),slot.getMeasuredHeight());
                View lane=slot.findViewWithTag("puntivia.runRequest.0.1");
                assertTrue(lane.getHeight()>=ui.dp(44));
                assertEquals(header.getWidth(),lane.getWidth());
                assertTrue(slot.findViewWithTag("puntivia.runRequest.0.0").isSelected());
                assertNotNull(slot.findViewWithTag("puntivia.runEvent.0.3"));
                Bitmap image=Bitmap.createBitmap(slot.getWidth(),slot.getHeight(),Bitmap.Config.ARGB_8888);
                image.eraseColor(ui.surface);
                slot.draw(new Canvas(image));
                String directory=System.getenv("PUNTIVIA_REVIEW_DIR");
                if(directory!=null) {
                    String name="service-"+language+(dark ? "-dark" : "-light")+".png";
                    try(var out=new java.io.FileOutputStream(new java.io.File(directory,name))) {
                        image.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                }
                image.recycle();
                header.performClick();
                assertFalse(state.expanded);
                ui.dockSurface.close();
            }
        }
    }

    @Test public void journalBracketsKeepTiedEventsAndNeutralRequestsReadable() throws Exception {
        var requests=new ArrayList<InspectorHistoryDatabase.Record>();
        for(String origin:new String[]{"map","caller"}) {
            requests.add(new InspectorHistoryDatabase.Record("app:request:"+requests.size(),100000,"completed",Map.of(
                    "recordKind","request","origin",origin,"profile","watch","session","app","attemptKeys","app:1",
                    "startedAtMs","100000","endedAtMs","150000","callbackCount","0"),Map.of(),Map.of()));
        }
        var events=new ArrayList<InspectorHistoryDatabase.Record>();
        for(String stage:new String[]{"initializing","joinedProvider","firstFixTimeout","providerStopped","mapAuthentication"}) {
            int i=events.size();
            events.add(new InspectorHistoryDatabase.Record("e"+i,100000+Math.min(i,2)*25000,stage,
                    Map.of("attemptKey",i==4 ? "app:0" : "app:1","failure",Boolean.toString(i==2 || i==4)),Map.of(),Map.of()));
        }
        var journal=new InspectorEventJournal(events,requests,200000,604800000);
        var groups=journal.select(new InspectorEventJournal.Filter(),e->e.outcome).groups;
        assertNull(groups.get(0).entry.run);
        assertEquals(-1,groups.get(1).entry.run.current);
        try (var lifecycle=Robolectric.buildActivity(Host.class)) {
            Host host=lifecycle.get();
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) for(boolean dark:new boolean[]{false,true}) {
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.uiMode=(traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                        | (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
                traits.fontScale=1.3f;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
                host.ui=ui;
                host.fmt=new InspectorFormat(context);
                var slot=ui.column();
                var layout=new InspectorToolLayout(ui,slot);
                var state=new InspectorJournalRow.State();
                state.expanded=true;
                state.members=true;
                var text=new InspectorHistoryText(host);
                new InspectorJournalRow(layout,text,groups.get(1),0,state,false,r->fail()).show(slot);
                new InspectorJournalRow(layout,text,groups.get(0),1,new InspectorJournalRow.State(),false,r->fail()).show(slot);
                assertNull(slot.findViewWithTag("puntivia.runOpen.0"));
                assertFalse(slot.findViewWithTag("puntivia.runRequest.0.0").isSelected());
                slot.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(272),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                slot.layout(0,0,slot.getMeasuredWidth(),slot.getMeasuredHeight());
                for(int i=0;i<4;i++) {
                    View step=slot.findViewWithTag("puntivia.journalStep.0."+i);
                    assertTrue(step.getHeight()>=ui.dp(44));
                    assertEquals(ui.dp(272)-ui.dp(40),step.getWidth());
                }
                Bitmap image=Bitmap.createBitmap(slot.getWidth(),slot.getHeight(),Bitmap.Config.ARGB_8888);
                image.eraseColor(ui.surface);
                slot.draw(new Canvas(image));
                String directory=System.getenv("PUNTIVIA_REVIEW_DIR");
                if(directory!=null) {
                    String name="journal-"+language+(dark ? "-dark" : "-light")+".png";
                    try(var out=new java.io.FileOutputStream(new java.io.File(directory,name))) {
                        image.compress(Bitmap.CompressFormat.PNG,100,out);
                    }
                }
                image.recycle();
                slot.findViewWithTag("puntivia.journalRun.0").performClick();
                assertFalse(state.expanded);
                ui.dockSurface.close();
            }
        }
    }

    @Test public void requestAndEventPagesNavigateIndependentlyWithinOneServiceRun() {
        try (var lifecycle=Robolectric.buildActivity(Host.class)) {
            Host host=lifecycle.get();
            InspectorViews ui=new InspectorViews(host,InspectorDisplay.swatch("gold",false));
            host.ui=ui;
            host.fmt=new InspectorFormat(host);
            var peers=new ArrayList<InspectorHistoryDatabase.Record>();
            var events=new ArrayList<InspectorHistoryDatabase.Record>();
            for(int i=0;i<15;i++) {
                peers.add(new InspectorHistoryDatabase.Record("a:request:"+i,100+i,"completed",
                        Map.of("recordKind","request","origin","caller","session","a","attemptKeys","a:1",
                                "startedAtMs",Integer.toString(100+i),"endedAtMs","115"),Map.of(),Map.of()));
                events.add(new InspectorHistoryDatabase.Record("e"+i,100+i,"joinedProvider",
                        Map.of("attemptKey","a:1"),Map.of(),Map.of()));
            }
            var run=InspectorServiceRun.group(peers.get(8),peers,events).get(0);
            var slot=ui.column();
            var state=new InspectorRunDisclosure.State(run.current);
            new InspectorRunDisclosure(new InspectorToolLayout(ui,slot),new InspectorHistoryText(host),run,state,0,
                    id->false,r->fail("Paging should not open a request")).show(slot,false,false);
            slot.findViewWithTag("puntivia.serviceRun.0").performClick();
            assertTrue(slot.findViewWithTag("puntivia.runRequest.0.8").isSelected());
            assertNull(slot.findViewWithTag("puntivia.runRequest.0.0"));
            slot.findViewWithTag("puntivia.runEvents.0Next").performClick();
            assertNotNull(slot.findViewWithTag("puntivia.runEvent.0.14"));
            assertNull(slot.findViewWithTag("puntivia.runEvent.0.0"));
            assertTrue(slot.findViewWithTag("puntivia.runRequest.0.8").isSelected());
            slot.findViewWithTag("puntivia.runRequests.0Previous").performClick();
            assertTrue(slot.findViewWithTag("puntivia.runRequest.0.0").isSelected());
            assertNotNull(slot.findViewWithTag("puntivia.runEvent.0.14"));
            ui.dockSurface.close();
        }
    }

    @Test public void dateRailKeepsShortIntervalsAndFullDaysReachableOnNarrowScreens() {
        long day=InspectorHistoryFilter.Range.TODAY.start(1_765_789_000_000L);
        long start=day+48_000_000;
        InspectorHistoryActivity data=new InspectorHistoryActivity(day+72_000_000,604_800_000,false);
        data.request(new InspectorHistoryDatabase.Record("run",start,"completed",
                Collections.singletonMap("endedAtMs",Long.toString(start+1_200_000)),
                Collections.emptyMap(),Collections.emptyMap()));
        for(int i=0;i<10_000;i++) data.receipt(start+i*120L,"run");
        data.finish();
        assertEquals(10_000,data.days.get(0).reports);
        assertEquals(1,data.days.get(0).requests);
        assertEquals(0,data.days.get(1).reports);
        for(int i=0;i<60;i++) {
            long point=start+i*1000L;
            var result=data.count(new InspectorHistoryActivity.Span(point,point+60_000));
            assertEquals(500,result.reports);
            assertEquals(1,result.requests);
        }
        try (var lifecycle=Robolectric.buildActivity(Host.class)) {
            Host host=lifecycle.get();
            for(Locale language:new Locale[]{Locale.US,Locale.SIMPLIFIED_CHINESE}) {
                Configuration traits=new Configuration(host.getResources().getConfiguration());
                traits.setLocale(language);
                traits.fontScale=1.3f;
                Context context=host.createConfigurationContext(traits);
                context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
                InspectorViews ui=new InspectorViews(context,InspectorDisplay.swatch("gold",false));
                InspectorToolLayout layout=new InspectorToolLayout(ui,ui.toolPages[0]);
                var chosen=new java.util.concurrent.atomic.AtomicReference<InspectorHistoryActivity.Span>();
                var picker=new InspectorHistoryDates(layout,data,false,
                        new InspectorHistoryActivity.Span(start,start+1000),chosen::set);
                for (String step:new String[]{"historyEnd","historyShift.1","historyFullDay","historyAcross","historyDay.1"}) {
                    picker.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(272),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                    picker.layout(0,0,picker.getMeasuredWidth(),picker.getMeasuredHeight());
                    View button=picker.findViewWithTag("puntivia."+step);
                    assertTrue(step,button.isEnabled());
                    assertTrue(step,button.getHeight()>=ui.dp(44));
                    assertTrue(step,button.getWidth()>0 && button.getRight()<=((View)button.getParent()).getWidth());
                    button.performClick();
                    if(step.equals("historyShift.1")) assertEquals(start+2000,chosen.get().until);
                    if(step.equals("historyFullDay")) assertEquals(day,chosen.get().from);
                }
                assertEquals(data.days.get(1).bounds.from,chosen.get().from);
                assertEquals(data.days.get(0).bounds.until,chosen.get().until);
                View today=picker.findViewWithTag("puntivia.historyDay.0");
                View yesterday=picker.findViewWithTag("puntivia.historyDay.1");
                assertEquals(today.getBottom(),yesterday.getTop());
                for(View row:new View[]{today,yesterday}) {
                    assertTrue(row.isSelected() && row.isClickable());
                    assertTrue(row.getHeight()>=ui.dp(44));
                    int width=row.getWidth(),height=row.getHeight(),edge=ui.dp(2);
                    Bitmap fill=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
                    row.getBackground().setBounds(0,0,width,height);
                    row.getBackground().draw(new Canvas(fill));
                    for(int y=0;y<height;y++) {
                        assertEquals(y>=edge && y<height-edge,Color.alpha(fill.getPixel(width/2,y))>0);
                    }
                    fill.recycle();
                }
                ui.dockSurface.close();
            }
        }
    }

    private static void check(View view) {
        if (view.getVisibility()!=View.VISIBLE) return;
        if (view instanceof TextView) {
            TextView text = (TextView)view;
            assertEquals(text.getText().toString(),1,text.getLineCount());
            assertTrue(text.getText().toString(),text.getPaint().measureText(text.getText().toString())
                    <= text.getWidth()-text.getPaddingLeft()-text.getPaddingRight()+1);
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) {
                View child = group.getChildAt(i);
                if(child.getVisibility()!=View.VISIBLE) continue;
                assertTrue("Child "+i+" ends at "+child.getRight()+" of "+group.getWidth(),child.getRight() <= group.getWidth());
                check(child);
            }
        }
    }
}
