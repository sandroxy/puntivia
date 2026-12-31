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
        try (var lifecycle=Robolectric.buildActivity(Host.class); var db=new InspectorHistoryDatabase(null)) {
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
                face.parents(slot,data.get(30),parents);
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
