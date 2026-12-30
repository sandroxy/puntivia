package com.sandrox.puntivia.inspector;

import static org.junit.Assert.*;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.util.Pair;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.sandrox.puntivia.location.PuntiviaLocation;
import com.sandrox.puntivia.location.CoordinateSystem;
import com.sandrox.puntivia.location.GeoPoint;
import java.io.File;
import java.io.FileOutputStream;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

/** Inflate the real pages in a passive host. Never grant consent or create a map. */
@RunWith(RobolectricTestRunner.class)
// Let Robolectric rebuild JVM stack maps for the Android-only options class.
@Config(sdk = 33, instrumentedPackages = "com.baidu.location.LocationClientOption", qualifiers = "zh-rCN-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class InspectorWorkspaceLayoutTest {
    public static final class Host extends PuntiviaInspectorActivity {
        @Override protected PuntiviaLocation provideRuntime() { return PuntiviaLocation.configure(this); }
        @Override protected boolean allowsConfigurationTests() { return true; }
        @Override protected Boolean inspectorDarkAppearance() { return true; }
    }
    @Test public void bearingCrossesNorthByTheShortArcAndSettlesAtTheSensorAngle() {
        double clockwise = InspectorReticle.nextHeading(359, 1, .016);
        double counterclockwise = InspectorReticle.nextHeading(1, 359, .016);
        assertTrue(clockwise > 359 && clockwise < 361);
        assertTrue(counterclockwise < 1 && counterclockwise > -1);
        assertEquals(InspectorReticle.nextHeading(359, 1, .032),
                InspectorReticle.nextHeading(clockwise, 1, .016), 1e-8);
        assertEquals(1, InspectorReticle.nextHeading(360.99, 1, .016), 0);
        assertEquals(359, InspectorReticle.nextHeading(-.99, 359, .016), 0);
    }

    @Test public void mapTimingPreservesMissingZeroAndReversedSamples() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorFormat fmt = new InspectorFormat(lifecycle.get());
            InspectorFormat.MapSample missing = new InspectorFormat.MapSample(fmt, null, 123);
            assertNull(missing.sampled);
            assertNull(missing.interval);
            assertNotNull(missing.received);
            assertTrue(new InspectorFormat.MapSample(fmt, 123L, 123).interval.contains("0 ms"));
            assertEquals("接收时间比采样时间早 23 ms", new InspectorFormat.MapSample(fmt, 223L, 200).interval);
            assertTrue(new InspectorFormat.MapSample(fmt, 0L, 418351).interval.contains("6 分 58.351 秒"));
        }
    }
    @Test public void addressHeadingSplitsOnlyTheExactAdministrativePrefix() {
        assertEquals("上海市黄浦区", InspectorAddressLines.region("上海市黄浦区西藏中路18号", "上海市", "上海市", "黄浦区", null));
        assertEquals("江苏省苏州市相城区", InspectorAddressLines.region("江苏省苏州市相城区澄阳街道澄阳立交", "江苏省", "苏州市", "相城区", null));
        assertEquals("上海市黄浦区南京东路街道", InspectorAddressLines.region("上海市黄浦区南京东路街道延安东路483号", "上海市", "上海市", "黄浦区", "延安东路"));
        assertNull(InspectorAddressLines.region("上海市黄浦区", "上海市", "上海市", "黄浦区", null));
        assertNull(InspectorAddressLines.region("上海市黄浦区西藏中路", null, "上海市", "浦东新区", null));
        assertNull(InspectorAddressLines.region("Yorkshire", null, "York", null, null));
        assertNull(InspectorAddressLines.region("西藏中路18号", null, null, null, null));
    }
    @Test public void recordingShortcutYieldsTickSpaceBeforeTheClockOrChevron() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            host.recording.state = InspectorRecording.State.PAUSED;
            var ui = host.ui;
            var control = new InspectorRecordingReturn(ui,host.recording,InspectorRecordingReturn.Place.MAP,null);
            int end = control.getChildCount()-1;
            var text = (ViewGroup)control.getChildAt(end-1);
            ((TextView)text.getChildAt(0)).setText(R.string.pv_recording_return_unsaved);
            ((TextView)text.getChildAt(1)).setText("148:59:59");
            for (int width : new int[]{166,144,137,112,166}) {
                control.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width),View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(ui.dp(48),View.MeasureSpec.EXACTLY));
                control.layout(0,0,ui.dp(width),ui.dp(48));
                assertEquals(width>=144,control.scale.getVisibility()==View.VISIBLE);
                assertTrue(text.getRight()<=control.getChildAt(end).getLeft());
                for (int index=0;index<2;index++) {
                    TextView line=(TextView)text.getChildAt(index);
                    assertTrue(line.getWidth()>=ui.dp(72));
                    assertEquals(line.length(),line.getLayout().getLineEnd(0));
                    assertEquals(0,line.getLayout().getEllipsisCount(0));
                }
            }
        }
    }

    @Test public void independentTaskCanShareTheShortcutButNeverAppearsInTheLibrary() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            InspectorViews ui = host.ui;
            InspectorBackgroundTask watch = host.backgroundTask();
            InspectorBackgroundTask.Run run = new InspectorBackgroundTask.Run();
            watch.runs.add(0,run);
            try {
                var map = new InspectorRecordingReturn(ui,host.recording,InspectorRecordingReturn.Place.MAP,null,watch);
                var library = new InspectorRecordingReturn(ui,host.recording,InspectorRecordingReturn.Place.LIBRARY,null);
                assertTrue(map.shownTask());
                assertFalse(library.shownTask());
                host.recording.state = InspectorRecording.State.PAUSED;
                assertTrue(library.shownTask());
                for (int width : new int[]{166,137,112,166}) {
                    map.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(ui.dp(48),View.MeasureSpec.EXACTLY));
                    map.layout(0,0,ui.dp(width),ui.dp(48));
                    assertEquals(View.GONE,map.scale.getVisibility());
                    assertEquals(width >= 133, map.getChildAt(1).getVisibility() == View.VISIBLE);
                    assertTrue(map.getChildAt(map.getChildCount()-2).getWidth() >= ui.dp(64));
                }
            } finally {
                watch.runs.remove(run);
                host.recording.state = InspectorRecording.State.READY;
            }
        }
    }

    @Test public void embeddedObservationOverviewKeepsSeparateTargetsInNarrowEnglishLayouts() throws Exception {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create();
                var db = new InspectorHistoryDatabase(null)) {
            Host host = lifecycle.get();
            assertFalse(host.runtime.hasConsent());
            assertFalse(host.history.persistent);
            long time = 1704000000000L;
            String[] labels = {"network", "network", "gnss", "wifi", "offline", "cellular", ""};
            for (int i=0; i<labels.length; i++) {
                db.append(new InspectorHistoryDatabase.Record("r"+i, time+i*40000L,
                        i==1 ? "sampleOutOfOrder" : "fixAccepted", Collections.singletonMap("source", labels[i]),
                        Collections.emptyMap(), Collections.emptyMap()), time + i*40000L);
            }
            var reader = new InspectorHistoryQuery(host.history,null,null,null,false);
            reader.accept(reader.scope(),db.read(null,50,time+240000L),0);
            assertTrue(reader.page.distribution.hasFlow);
            var config = new android.content.res.Configuration(host.getResources().getConfiguration());
            config.fontScale = 1.8f;
            config.setLocale(java.util.Locale.US);
            var ui = new InspectorViews(host.createConfigurationContext(config),host.ui.accent);
            for (String view : new String[]{"overview","time","relations"}) {
                var chart = new InspectorObservationChart(ui,reader);
                chart.renderScope();
                if (!view.equals("overview")) {
                    assertTrue(chart.findViewWithTag("puntivia.overview."+view).performClick());
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
                }
                int width = ui.dp(288);
                chart.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
                chart.layout(0,0,width,chart.getMeasuredHeight());
                assertTrue(chart.findViewWithTag("puntivia.overview.accepted").isEnabled());
                assertFalse(chart.findViewWithTag("puntivia.overview.error").isEnabled());
                for (int i=1;i<chart.getChildCount();i++) {
                    View target = chart.getChildAt(i);
                    Rect bounds = new Rect(); target.getHitRect(bounds);
                    assertTrue(target.getTag().toString(),new Rect(0,0,width,chart.getHeight()).contains(bounds));
                    assertNotNull(target.getContentDescription());
                    for(int k=1;k<i;k++) {
                        Rect other = new Rect(); chart.getChildAt(k).getHitRect(other);
                        assertFalse(target.getTag().toString(),Rect.intersects(bounds,other));
                    }
                }
                String path = System.getenv("PUNTIVIA_REVIEW_DIR");
                if(path!=null) export(chart,new File(path,"history-"+view+".png"));
            }
            assertFalse(host.runtime.hasConsent());
        }
    }

    @Test public void recordingSummaryPreservesCountsAtCompactWidths() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            InspectorViews original = host.ui;
            InspectorRecording.Capture data = host.recording.capture;
            data.begin(0,1_000,null);
            for (int i=1;i<=InspectorRecording.LIMIT;i++) {
                var fields = new java.util.HashMap<String,String>();
                fields.put("session","watch");
                fields.put("attempt","1");
                fields.put("sequence",String.valueOf(i));
                fields.put("coordinateSystem","wgs84");
                fields.put("latitude","0");
                fields.put("longitude","0");
                String outcome = i%29==0 ? "providerUnavailable" : i%5==1 ? "sampleOutOfOrder" : "fixAccepted";
                data.append(new InspectorHistoryDatabase.Record("r"+i,i*1000L,outcome,
                        fields,Collections.emptyMap(),Collections.emptyMap()),false);
            }
            data.pause(10_000_000,10_001_000);
            host.recording.state = InspectorRecording.State.FULL;
            for (var locale : new java.util.Locale[]{java.util.Locale.ENGLISH,java.util.Locale.SIMPLIFIED_CHINESE}) {
                var config = new android.content.res.Configuration();
                config.setLocale(locale);
                config.fontScale = 1.5f;
                host.ui = new InspectorViews(host.createConfigurationContext(config),original.accent);
                var screen = new InspectorRecordingScreen(host,host.recording);
                screen.render();
                for (int width : new int[]{320,390}) {
                    View frame = screen.frame;
                    for (int pass=0;pass<2;pass++) {
                        frame.measure(View.MeasureSpec.makeMeasureSpec(host.ui.dp(width),View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(host.ui.dp(800),View.MeasureSpec.EXACTLY));
                        frame.layout(0,0,frame.getMeasuredWidth(),frame.getMeasuredHeight());
                    }
                    ViewGroup counts = (ViewGroup)frame.findViewWithTag("puntivia.recordingAccepted").getParent();
                    int visible = 0;
                    for (int i=0;i<counts.getChildCount();i++) {
                        TextView item = (TextView)counts.getChildAt(i);
                        if (item.getVisibility()!=View.VISIBLE) continue;
                        visible++;
                        String text = item.getText().toString();
                        int space = item.getWidth()-item.getCompoundPaddingLeft()-item.getCompoundPaddingRight();
                        assertTrue(text+" at "+width,item.getPaint().measureText(text)<=space+1);
                    }
                    assertEquals(3,visible);
                    assertTrue(frame.findViewWithTag("puntivia.recordingManage").getHeight()>=host.ui.dp(44));
                    for (String id : new String[]{"Primary","New"}) {
                        TextView item = frame.findViewWithTag("puntivia.recording"+id);
                        assertTrue(id,item.getHeight()>=host.ui.dp(44));
                        int space = item.getWidth()-item.getCompoundPaddingLeft()-item.getCompoundPaddingRight();
                        String label = item.getText().toString();
                        assertTrue(label+" at "+width,item.getPaint().measureText(label)<=space+1);
                    }
                }
            }
            host.ui = original;
        }
    }

    @Test public void trackReadoutKeepsRecordingPrecisionWhilePlayingAndSeeking() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            int[] durations = {1, 837, 999, 1000, 1999, 3661000};
            String[] values = {"00:00.001", "00:00.837", "00:00.999", "00:01", "00:01", "1:01:01"};
            for (int i = 0; i < durations.length; i++) {
                int duration = durations[i];
                var row = new InspectorTrackReadout(ui, duration);
                String start = duration < 1000 ? "00:00.000" : "00:00";
                row.display(0);
                assertEquals(start, row.elapsed.getText().toString());
                assertEquals(values[i], row.total.getText().toString());
                if (duration > 326) {
                    row.display(326);
                    assertEquals(duration < 1000 ? "00:00.326" : "00:00", row.elapsed.getText().toString());
                }
                row.display(duration);
                assertEquals(values[i], row.elapsed.getText().toString());
                row.display(0);
                assertEquals(start, row.elapsed.getText().toString());
            }
        }
    }

    @Test public void trackUnknownSourceHasItsOwnToneInBothAppearances() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            for (int mode : new int[]{android.content.res.Configuration.UI_MODE_NIGHT_NO,
                    android.content.res.Configuration.UI_MODE_NIGHT_YES}) {
                var config = new android.content.res.Configuration();
                config.uiMode = mode;
                InspectorViews ui = new InspectorViews(host.createConfigurationContext(config),host.ui.accent);
                int unknown = InspectorTrackPlot.tint(ui,null);
                assertNotEquals(unknown,InspectorTrackPlot.tint(ui,InspectorTrackProfile.Filter.CHANGED));
                assertNotEquals(unknown,InspectorTrackPlot.tint(ui,InspectorTrackProfile.Filter.SAME));
            }
        }
    }

    @Test public void metricPickerPreservesReasonForEmptySourceFilter() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            InspectorTrack.Reader reader = new InspectorTrack.Reader(2);
            for (int n=1;n<=2;n++) {
                var fields = new java.util.HashMap<String,String>();
                fields.put("session","session");
                fields.put("attempt","1");
                fields.put("sequence",String.valueOf(n));
                fields.put("coordinateSystem","wgs84");
                fields.put("latitude","0");
                fields.put("longitude","0");
                fields.put("source","WIFI");
                reader.accept(new InspectorHistoryDatabase.Record("f"+n,n*700L,"fixAccepted",
                        fields,Collections.emptyMap(),Collections.emptyMap()));
            }
            var panel = new InspectorTrackAnalysis(host.ui,reader.finish(),new InspectorHistoryText(host),
                    (focus,seek) -> {},trace -> {},() -> {});
            panel.enter(0);
            panel.findViewWithTag("puntivia.trackFilter1").performClick();
            assertEquals(host.ui.s(R.string.pv_track_no_changes),panel.pairHint());
            panel.showMetric(InspectorTrackProfile.Metric.ACCURACY);
            assertEquals(host.ui.s(R.string.pv_track_no_changes),panel.pairHint());
        }
    }

    @Test public void narrowTrackTitlesKeepTheArrowAndPointNumbersSeparate() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            for (var locale : new java.util.Locale[]{java.util.Locale.ENGLISH,java.util.Locale.SIMPLIFIED_CHINESE}) {
                var config = new android.content.res.Configuration();
                config.setLocale(locale);
                config.fontScale = 1.5f;
                InspectorViews ui = new InspectorViews(host.createConfigurationContext(config),host.ui.accent);
                var row = new InspectorTrackMetricTitle(ui,10000);
                for (int key : new int[]{R.string.pv_track_receipt_delta,R.string.pv_track_sample_delta,
                        R.string.pv_track_pair,R.string.pv_track_accuracy}) {
                    String compact = key == R.string.pv_track_receipt_delta ? ui.s(R.string.pv_track_receipt_clock)
                            : key == R.string.pv_track_sample_delta ? ui.s(R.string.pv_track_sample_clock) : null;
                    String[] references = key == R.string.pv_track_accuracy
                            ? new String[]{ui.s(R.string.pv_track_report_point,1),ui.s(R.string.pv_track_report_point,10000)}
                            : new String[]{"1 → 2","9999 → 10000"};
                    int firstWidth = -1;
                    for (String pair : references) {
                        row.show(ui.s(key),pair,compact);
                        row.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(117),View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.makeMeasureSpec(ui.dp(22),View.MeasureSpec.EXACTLY));
                        row.layout(0,0,row.getMeasuredWidth(),row.getMeasuredHeight());
                        TextView title = (TextView)row.getChildAt(0), numbers = (TextView)row.getChildAt(1);
                        assertNotNull(title.getCompoundDrawables()[2]);
                        if (firstWidth > 0) assertEquals(firstWidth,title.getWidth());
                        firstWidth = title.getWidth();
                        assertEquals(pair.replace(" ",""),numbers.getText().toString().replace(" ",""));
                        for (TextView item : new TextView[]{title,numbers}) {
                            assertTrue(item.getTextSize()>=ui.dp(9));
                            assertTrue(ui.s(key)+" "+item.getText(),item.getPaint().measureText(item.getText().toString())
                                    <= item.getWidth()-item.getCompoundPaddingLeft()-item.getCompoundPaddingRight()+1);
                        }
                    }
                }
            }
        }
    }

    @Test public void narrowTrackAnalysisFitsEveryDigitAndUsesOneLegendSize() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            InspectorTrack.Reader reader = new InspectorTrack.Reader(250);
            for (int n=1;n<=246;n++) {
                var fields = new java.util.HashMap<String,String>();
                fields.put("session","session");
                fields.put("attempt","1");
                fields.put("sequence",String.valueOf(n));
                fields.put("coordinateSystem","wgs84");
                fields.put("latitude","0");
                fields.put("longitude",n==122 ? "0.00734" : "0");
                fields.put("source",n==122 ? "WIFI" : "NETWORK");
                fields.put("nativeCode","161");
                if (n != 123) fields.put("accuracyMeters",n==124 ? "25" : "100");
                reader.accept(new InspectorHistoryDatabase.Record("f"+n,n*700L,"fixAccepted",
                        fields,Collections.emptyMap(),Collections.emptyMap()));
            }
            InspectorTrack data = reader.finish();
            for (var locale : new java.util.Locale[]{java.util.Locale.ENGLISH,java.util.Locale.SIMPLIFIED_CHINESE}) {
                var config = new android.content.res.Configuration();
                config.setLocale(locale);
                config.fontScale = 1.3f;
                InspectorViews ui = new InspectorViews(host.createConfigurationContext(config),host.ui.accent);
                var seeks = new java.util.ArrayList<Integer>();
                var panel = new InspectorTrackAnalysis(ui,data,new InspectorHistoryText(host),
                        (focus,seek) -> { if (seek) seeks.add(focus.point()); },trace -> {},() -> {});
                panel.enter(122);
                for (int width : new int[]{248,268,308,338,362}) {
                    panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.UNSPECIFIED);
                    panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                    TextView first = panel.findViewWithTag("puntivia.trackFilter0");
                    for (String id : new String[]{"Filter0","Filter1","Filter2","PairInfo","Peak","PairLabels"}) {
                        TextView item = panel.findViewWithTag("puntivia.track"+id);
                        if (id.startsWith("Filter")) assertEquals(first.getTextSize(),item.getTextSize(),0);
                        String title = item.getText().toString();
                        assertTrue(title,item.getTextSize()>=ui.dp(9));
                        assertTrue(title,item.getLayout().getLineCount()<=item.getMaxLines());
                        assertTrue(title,item.getLayout().getHeight()<=item.getHeight()+1);
                        if (id.equals("PairLabels")) {
                            assertTrue(title,title.contains(ui.s(R.string.pv_track_network_unspecified)));
                            assertTrue(title,title.contains("Wi-Fi"));
                        }
                        for (String line : title.split("\n")) {
                            assertTrue(title,item.getPaint().measureText(line) <= item.getWidth()
                                    -item.getPaddingLeft()-item.getPaddingRight()+1);
                        }
                    }
                    int height = panel.getHeight();
                    panel.showMetric(InspectorTrackProfile.Metric.ACCURACY);
                    panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.UNSPECIFIED);
                    panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                    assertEquals(height,panel.getHeight());
                    assertTrue(panel.findViewWithTag("puntivia.trackMetric").getHeight()>=ui.dp(44));
                    assertEquals(ui.s(R.string.pv_track_report_missing),panel.accuracyReading());
                    assertEquals(122,panel.point());
                    for (String id : new String[]{"PairInfo","Peak"}) {
                        TextView action = panel.findViewWithTag("puntivia.track"+id);
                        String text = action.getText().toString();
                        assertTrue(text,action.getTextSize()>=ui.dp(9));
                        for (String line : text.split("\n")) {
                            assertTrue(text,action.getPaint().measureText(line) <= action.getWidth()
                                    -action.getPaddingLeft()-action.getPaddingRight()+1);
                        }
                    }
                    panel.showMetric(InspectorTrackProfile.Metric.INTERVALS);
                    panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.UNSPECIFIED);
                    panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                    assertEquals(height,panel.getHeight());
                    assertEquals("0.700 s",panel.intervalReading());
                    assertFalse(panel.findViewWithTag("puntivia.trackSampleClock").isEnabled());
                    assertTrue(panel.findViewWithTag("puntivia.trackReceiptClock").isSelected());
                    assertEquals(122,panel.pair().end);
                    for (String id : new String[]{"PairInfo","Peak","Between","SampleClock","ReceiptClock"}) {
                        TextView item = panel.findViewWithTag("puntivia.track"+id);
                        assertTrue(id,item.getHeight()>=ui.dp(44));
                        assertTrue(id,item.getTextSize()>=ui.dp(9));
                        for (String line : item.getText().toString().split("\n")) {
                            assertTrue(line,item.getPaint().measureText(line) <= item.getWidth()
                                    -item.getCompoundPaddingLeft()-item.getCompoundPaddingRight()+1);
                        }
                    }
                    panel.showMetric(InspectorTrackProfile.Metric.SPEED);
                    for (String id : new String[]{"ReportedSpeed","BetweenSpeed"}) {
                        TextView button = panel.findViewWithTag("puntivia.track"+id);
                        button.performClick();
                        panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.UNSPECIFIED);
                        panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                        assertTrue(button.isSelected());
                        assertTrue(button.getHeight()>=ui.dp(44));
                        assertEquals(height,panel.getHeight());
                        assertEquals(122,panel.point());
                        assertFalse(panel.findViewWithTag("puntivia.trackPeak").isEnabled());
                        assertEquals(ui.s(id.equals("ReportedSpeed") ? R.string.pv_track_report_missing
                                : R.string.pv_track_speed_missing),panel.speedReading());
                        for (String tag : new String[]{"Between","ReportedSpeed","BetweenSpeed","Peak","PairInfo"}) {
                            TextView item = panel.findViewWithTag("puntivia.track"+tag);
                            for (String line : item.getText().toString().split("\n")) {
                                assertTrue(line,item.getPaint().measureText(line) <= item.getWidth()
                                        -item.getCompoundPaddingLeft()-item.getCompoundPaddingRight()+1);
                            }
                        }
                    }
                    panel.showMetric(InspectorTrackProfile.Metric.SOURCES);
                    panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.UNSPECIFIED);
                    panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                    assertEquals(height,panel.getHeight());
                    assertEquals(122,panel.point());
                    assertEquals(ui.s(R.string.pv_track_network_unspecified),panel.sourceReading());
                    for (String tag : new String[]{"Between","AllSources","OnlySource","Peak","PairInfo"}) {
                        TextView item = panel.findViewWithTag("puntivia.track"+tag);
                        assertTrue(item.getHeight()>=ui.dp(44));
                        assertTrue(item.getTextSize()>=ui.dp(9));
                        for (String line : item.getText().toString().split("\n")) {
                            assertTrue(line,item.getPaint().measureText(line) <= item.getWidth()
                                    -item.getCompoundPaddingLeft()-item.getCompoundPaddingRight()+1);
                        }
                    }
                    for (String id : new String[]{"PairInfo","Peak"}) {
                        TextView item = panel.findViewWithTag("puntivia.track"+id);
                        assertEquals(1,item.getMaxLines());
                        assertEquals(1,item.getLayout().getLineCount());
                    }
                    panel.findViewWithTag("puntivia.trackOnlySource").performClick();
                    assertTrue(panel.findViewWithTag("puntivia.trackOnlySource").isSelected());
                    panel.findViewWithTag("puntivia.trackPeak").performClick();
                    assertEquals(InspectorTrackProfile.Metric.SPACING,panel.metric());
                    assertEquals(122,panel.pair().end);
                }
                assertTrue(seeks.isEmpty());
                panel.showMetric(InspectorTrackProfile.Metric.ACCURACY);
                panel.findViewWithTag("puntivia.trackPairNext").performClick();
                assertEquals("25.0 m",panel.accuracyReading());
                panel.findViewWithTag("puntivia.trackPeak").performClick();
                assertEquals(java.util.Arrays.asList(123,0),seeks);
            }
        }
    }

    @Test public void narrowTrackReadoutFitsLargeTypeWithoutMovingTheClocks() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            for (var locale : new java.util.Locale[]{java.util.Locale.ENGLISH, java.util.Locale.SIMPLIFIED_CHINESE}) {
                var config = new android.content.res.Configuration();
                config.setLocale(locale);
                config.fontScale = 1.3f;
                InspectorViews ui = new InspectorViews(host.createConfigurationContext(config), host.ui.accent);
                var row = new InspectorTrackReadout(ui, 837);
                row.display(326);
                for (int width : new int[]{248, 268, 308, 362}) {
                    int side = 0, height = 0;
                    for (int[] state : new int[][]{{1,1,20}, {12,40,3}, {12,40,0}, {12,40,-1}}) {
                        if (state[2]<0) {
                            row.showResume(12,40,ui.s(R.string.pv_recording_foreground),"01:05:27");
                            assertTrue(row.section.getContentDescription().toString().endsWith("01:05:27"));
                        } else row.showSection(state[0], state[1], state[2]);
                        row.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width), View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.UNSPECIFIED);
                        row.layout(0, 0, ui.dp(width), row.getMeasuredHeight());
                        if (state[2] == 20) {
                            side = row.elapsed.getWidth();
                            height = row.getHeight();
                            if (locale.equals(java.util.Locale.ENGLISH) && width == 268) {
                                assertEquals("Same coordinates · 20 fixes", row.section.getContentDescription());
                                assertNotEquals(row.section.getContentDescription(), row.section.getText().toString());
                            }
                        }
                        assertEquals(side, row.elapsed.getWidth());
                        assertEquals(side, row.total.getWidth());
                        assertEquals(locale + " " + width + " " + row.section.getText(), height, row.getHeight());
                        assertEquals("00:00.326", row.elapsed.getText().toString());
                        assertEquals("00:00.837", row.total.getText().toString());
                        assertEquals(ui.dp(width), row.total.getRight());
                        for (TextView label : new TextView[]{row.elapsed, row.section, row.total}) {
                            assertEquals(1, label.getLineCount());
                            int space = label.getWidth() - label.getPaddingLeft() - label.getPaddingRight();
                            assertTrue(label.getText().toString(), label.getLayout().getLineWidth(0) <= space + 1);
                        }
                    }
                }
            }
        }
    }

    @Test public void duplicateAddressKeepsTheCoordinateSystemAndDetailsActionIntact() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            var config = new android.content.res.Configuration();
            config.setLocale(java.util.Locale.ENGLISH);
            config.fontScale = 1.3f;
            InspectorViews ui = new InspectorViews(host.createConfigurationContext(config), host.ui.accent);
            InspectorMapReadings panel = new InspectorMapReadings(ui);
            panel.update(new GeoPoint(0, 0, CoordinateSystem.BD09LL), true, "", Collections.emptyList(),
                    Collections.emptyList(), null);
            panel.setAddress("Street", null, null, "Street", false);
            panel.arrange(true, false, false);
            for (int width : new int[]{248, 326}) {
                panel.content.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.UNSPECIFIED);
                panel.content.layout(0, 0, ui.dp(width), panel.content.getMeasuredHeight());
                assertEquals(View.GONE, panel.addressRow.getVisibility());
                assertEquals(View.VISIBLE, panel.addressLink.getVisibility());
                assertEquals(1, panel.addressLink.getLineCount());
                assertTrue(panel.addressLink.getHeight() >= ui.dp(48));
                String label = panel.axesCaption.getText().toString();
                assertTrue(label.endsWith("BD-09LL"));
                android.text.Layout layout = panel.axesCaption.getLayout();
                assertEquals(layout.getLineForOffset(label.indexOf("BD-09LL")), layout.getLineForOffset(label.length() - 1));
                assertTrue(panel.axesCaption.getLineCount() <= 2);
            }
        }
    }

    @Test public void addressBreakTracksAvailableWidthAndPreservesTheSpokenAddress() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            InspectorMapReadings panel = new InspectorMapReadings(ui);
            String region = "上海市黄浦区南京东路街道", street = "延安东路483号306室";
            panel.setAddress(region + street, null, region, "Place", false);
            TextView label = panel.address;
            int narrow = (int) Math.ceil(Math.max(label.getPaint().measureText(region), label.getPaint().measureText(street))) + 6;
            int wide = (int) Math.ceil(label.getPaint().measureText(region + street)) + 6;
            label.layout(0, 0, narrow, 150);
            assertEquals(region + "\n" + street, label.getText().toString());
            assertTrue(label.getContentDescription().toString().contains(region + street));
            label.layout(0, 0, wide, 150);
            assertEquals(region + street, label.getText().toString());
        }
    }
    @Test public void referenceRadiusKeepsPastedTextAndRejectsInvalidMeters() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            InspectorInputField field = InspectorInputField.named(ui, R.string.pv_target_range).embedded().withoutLabel();
            assertNull(field.edit.getHint());
            field.edit.getText().replace(0, 0, "1.5");
            assertEquals("1.5", field.edit.getText().toString());
            assertEquals(R.string.pv_radius_whole_number, InspectorReferenceRadius.parse("1.5").message);
            assertEquals(R.string.pv_radius_minimum, InspectorReferenceRadius.parse("0").message);
            assertEquals(R.string.pv_radius_too_large, InspectorReferenceRadius.parse("2147483648").message);
            for (String value : new String[]{"", "0", "-1", "1.5", "2m", "1e3", "2147483648"})
                assertNull(value, InspectorReferenceRadius.parse(value).meters);
            for (int n : new int[]{1, 125, Integer.MAX_VALUE})
                assertEquals(Integer.valueOf(n), InspectorReferenceRadius.parse(Integer.toString(n)).meters);
        }
    }
    @Test public void mapDetailsKeepMeasurementsWholeAndDetachTimingForSelectedPlaces() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            InspectorMapReadings panel = new InspectorMapReadings(ui);
            InspectorFormat.MapSample sample = new InspectorFormat.MapSample(new InspectorFormat(lifecycle.get()), 0L, 321);
            sample.observations.add(Pair.create(R.string.pv_source, "GNSS"));
            sample.observations.add(Pair.create(R.string.pv_device_heading, ui.s(R.string.pv_runtime_unavailable)));
            sample.unavailable.add(R.string.pv_device_heading);
            sample.observations.add(Pair.create(R.string.pv_speed, "0.0 m/s"));
            GeoPoint point = new GeoPoint(0, 0, CoordinateSystem.GCJ02);
            panel.update(point, false, "", Collections.emptyList(), Collections.emptyList(), sample);
            panel.setAddress("Street", null, null, "Place", false);
            panel.arrange(false, false, false);
            ViewGroup content = panel.content;
            content.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(320), View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            content.layout(0, 0, content.getMeasuredWidth(), content.getMeasuredHeight());
            TextView speed = content.findViewWithTag("puntivia.mapFact.speed");
            TextView heading = content.findViewWithTag("puntivia.mapFact.device_heading");
            assertEquals(ui.ink, speed.getCurrentTextColor());
            assertEquals(ui.muted, heading.getCurrentTextColor());
            assertNotNull(content.findViewWithTag("puntivia.mapFact.received"));
            for (String key : new String[]{"source", "device_heading", "speed"}) {
                View value = content.findViewWithTag("puntivia.mapFact." + key);
                Rect bounds = new Rect();
                value.getDrawingRect(bounds);
                content.offsetDescendantRectToMyCoords(value, bounds);
                for (int limit = 210; limit <= 268; limit += 2) {
                    int height = panel.readingHeight(ui.dp(limit));
                    assertTrue(height <= ui.dp(limit));
                    assertFalse(key, bounds.top < height && height < bounds.bottom);
                }
            }
            panel.update(point, true, "", Collections.emptyList(), Collections.emptyList(), null);
            panel.arrange(true, false, false);
            assertNull(content.findViewWithTag("puntivia.mapFact.received"));
        }
    }
    @Test public void coordinateReadingWrapsBetweenAxesAndKeepsTheCopyValue() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            String raw = "-121.47370000,-31.23040000";
            TextView label = ui.text(15, ui.ink, false);
            InspectorCoordinateTools.styleCoordinate(label);
            label.setText(raw);
            int line = (int)Math.ceil(label.getPaint().measureText("-121.47370000,-31"));
            label.measure(View.MeasureSpec.makeMeasureSpec(line, View.MeasureSpec.EXACTLY), View.MeasureSpec.UNSPECIFIED);
            label.layout(0, 0, line, label.getMeasuredHeight());
            android.text.Layout result = label.getLayout();
            assertEquals(2, result.getLineCount());
            assertEquals("-31.23040000", result.getText().subSequence(result.getLineStart(1), result.getLineEnd(1)).toString());
            assertEquals(raw, label.getText().toString());
        }
    }
    @Test public void eventAxisIsContinuousAndEndsAtItsNodes() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            android.widget.LinearLayout group = ui.column();
            for (int index = 0; index < 3; index++) {
                android.widget.LinearLayout event = InspectorLogEntry.event(ui, index == 0, index == 2, index == 1);
                TextView text = ui.text(13, ui.ink, false);
                text.setText(index == 1 ? "One\nTwo\nThree\nFour" : "Single line");
                text.setMinHeight(ui.dp(52));
                event.addView(text);
                group.addView(event);
            }
            int width = ui.dp(280);
            group.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int height = group.getMeasuredHeight();
            group.layout(0, 0, width, height);
            Bitmap image = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            try {
                group.draw(new Canvas(image));
                int x = ui.dp(4);
                assertEquals(0, image.getPixel(x, 0));
                assertEquals(0, image.getPixel(x, height - 1));
                int from = group.getChildAt(0).getHeight() / 2;
                int to = height - group.getChildAt(2).getHeight() / 2;
                for (int y = from; y <= to; y++) assertNotEquals("break at " + y, 0, image.getPixel(x, y));
            } finally { image.recycle(); }
        }
    }

    @Test public void mapSearchKeepsACompletePromptWhenTheWindowResizes() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            for (String language : new String[]{"zh-Hans", "en"}) {
                var config = new android.content.res.Configuration();
                config.setLocale(java.util.Locale.forLanguageTag(language));
                config.fontScale = 1.3f;
                InspectorViews ui = new InspectorViews(host.createConfigurationContext(config), host.ui.accent);
                ViewGroup search = (ViewGroup) ui.mapActions.search;
                TextView prompt = (TextView) ((ViewGroup) search.getChildAt(0)).getChildAt(1);
                for (int width : new int[]{390, 320, 280, 360, 390}) {
                    ui.toolbar.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width), View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(ui.dp(48), View.MeasureSpec.EXACTLY));
                    ui.toolbar.layout(0, 0, ui.dp(width), ui.dp(48));
                    assertEquals(ui.s(R.string.pv_map_search_action), search.getContentDescription());
                    assertEquals(1, prompt.getLineCount());
                    assertEquals(0, prompt.getLayout().getEllipsisCount(0));
                    if (width == 280) assertEquals(ui.s(R.string.pv_search_action), prompt.getText());
                    if (width >= 360) assertEquals(ui.s(R.string.pv_map_search_prompt), prompt.getText());
                }
            }
        }
    }

    @Test public void mapControlsStayOnMapAndYieldToDrawing() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            InspectorViews ui = host.ui;
            ui.tab[0].performClick();
            for (int width : new int[]{320, 390}) {
                int w = ui.dp(width), h = ui.dp(844);
                ui.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                ui.root.layout(0, 0, w, h);
                assertTrue(ui.mapActions.search.getWidth() >= ui.dp(150));
                assertEquals(ui.dp(48), ui.mapActions.settings.getWidth());
                assertEquals(View.GONE, ui.mapActions.zoom.getVisibility());
                checkBounds(ui.toolbar, "toolbar");
                ui.mapActions.camera(true, 22);
                assertFalse(ui.mapActions.plus.isEnabled());
                assertTrue(ui.mapActions.minus.isEnabled());
                ui.mapActions.minus.setPressed(true);
                assertTrue(ui.mapActions.zoom.isPressed());
                assertFalse(ui.mapActions.plus.isPressed());
                ui.mapActions.minus.setPressed(false);
                assertFalse(ui.mapActions.zoom.isPressed());
                assertFalse(ui.mapActions.zoom.isClickable());
                ui.mapActions.camera(true, 4);
                assertTrue(ui.mapActions.plus.isEnabled());
                assertFalse(ui.mapActions.minus.isEnabled());
                ui.mapActions.editing(true);
                assertEquals(View.GONE, ui.mapActions.zoom.getVisibility());
                assertEquals(View.GONE, ui.mapActions.settings.getVisibility());
                ui.mapActions.editing(false);
                ui.mapActions.camera(false, Float.NaN);
            }
            // The notice is optional when space is short. The action surface is not.
            ui.showMapNotice(true);
            for (int height : new int[]{370, 844}) {
                int w = ui.dp(height < 400 ? 844 : 390), h = ui.dp(height);
                ui.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                ui.root.layout(0, 0, w, h);
                assertEquals(View.VISIBLE, ui.card.getVisibility());
                if (height < 400) assertEquals(View.INVISIBLE, ui.blank.getVisibility());
                else {
                    assertEquals(View.VISIBLE, ui.blank.getVisibility());
                    assertTrue(ui.blank.getY() >= ui.toolbar.getBottom());
                    assertTrue(ui.blank.getY() + ui.blank.getHeight() <= ui.card.getTop());
                }
            }
            assertTrue(ui.mapActions.search.performClick());
            assertEquals(InspectorTools.Page.MAP_SEARCH, host.tools.page);
            assertTrue(ui.tab[0].isSelected());
            ui.tab[0].performClick();
            assertTrue(ui.mapActions.settings.performClick());
            assertEquals(InspectorTools.Page.MAP_SETTINGS, host.tools.page);
            assertTrue(ui.tab[0].isSelected());
            assertFalse(host.runtime.hasConsent());
        }
    }

    @Test @Config(qualifiers = "en-rUS-w700dp-h320dp-land-xhdpi")
    public void compactMapActionFitsNextToItsSummary() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            InspectorViews ui = lifecycle.get().ui;
            ui.tab[0].performClick();
            ui.showMapNotice(true);
            ui.insets(0, ui.dp(24), 0, ui.dp(24));
            ui.primary.setVisibility(View.VISIBLE);
            ui.primary.setText(R.string.pv_health);
            ui.title.setText(R.string.pv_map_error);
            ui.subtitle.setText(R.string.pv_no_fix);
            int w = ui.dp(700), h = ui.dp(320);
            for (int pass = 0; pass < 2; pass++) {
                ui.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                ui.root.layout(0, 0, w, h);
            }
            assertTrue(ui.primary.getWidth() > 0);
            assertTrue(ui.header.getRight() <= ui.primary.getLeft());
            assertTrue(ui.card.getTop() >= ui.toolbar.getBottom());
            assertTrue(ui.card.getBottom() < ui.dockSurface.getTop());
            assertEquals(View.INVISIBLE, ui.blank.getVisibility());
        }
    }

    @Test public void routeInputLayoutKeepsBothEndsAndTheActiveMode() {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            host.tools.open(InspectorTools.Page.ROUTES);
            InspectorToolSurface surface = host.ui.toolPages[0];
            assertNotNull(surface.content.findViewWithTag("puntivia.grant"));
            surface.content.removeAllViews();
            host.tools.maps.routeInputs();
            for (int width : new int[]{280, 350}) {
                surface.content.measure(View.MeasureSpec.makeMeasureSpec(host.ui.dp(width), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.UNSPECIFIED);
                surface.content.layout(0, 0, host.ui.dp(width), surface.content.getMeasuredHeight());
                for (String id : new String[]{"routeOrigin", "routeDestination", "routeSwap", "routeMode"}) {
                    View control = surface.content.findViewWithTag("puntivia." + id);
                    assertNotNull(id, control);
                    assertTrue(id, control.getHeight() >= host.ui.dp(48));
                    assertTrue(id, control.getWidth() >= host.ui.dp(48));
                }
                checkBounds(surface.content, "route");
            }
            assertFalse(host.runtime.hasConsent());
        }
    }

    @Test public void keepHeaderAndContentVisibleWithoutProviderAccess() throws Exception {
        verifyPages();
    }
    @Test @Config(qualifiers = "en-rUS-w320dp-h844dp-xhdpi", instrumentedPackages = "com.baidu.location.LocationClientOption")
    public void keepEnglishHeadersAtLargeText() throws Exception {
        float scale = org.robolectric.RuntimeEnvironment.getApplication().getResources().getConfiguration().fontScale;
        try {
            org.robolectric.RuntimeEnvironment.setFontScale(1.3f);
            verifyPages();
        } finally {
            org.robolectric.RuntimeEnvironment.setFontScale(scale);
        }
    }
    private void verifyPages() throws Exception {
        try (var lifecycle = Robolectric.buildActivity(Host.class).create()) {
            Host host = lifecycle.get();
            InspectorViews ui = host.ui;
            InspectorToolSurface surface = ui.toolPages[0];
            for (InspectorTools.Page page : new InspectorTools.Page[] {
                InspectorTools.Page.SETTINGS, InspectorTools.Page.MAP_SETTINGS, InspectorTools.Page.GEOCODING,
                InspectorTools.Page.COORDINATE_CONVERSION, InspectorTools.Page.TWO_POINT_DISTANCE,
                InspectorTools.Page.ROUTES, InspectorTools.Page.MAP_SEARCH, InspectorTools.Page.MAP_LAB,
                InspectorTools.Page.FENCES, InspectorTools.Page.SERVICES, InspectorTools.Page.OFFLINE_MAPS,
                InspectorTools.Page.APPLICATION, InspectorTools.Page.PREFERENCES, InspectorTools.Page.SAMPLES,
                InspectorTools.Page.ACCESS, InspectorTools.Page.REQUESTS
            }) {
                host.tools.open(page);
                // Fence and bookmark reads complete on a worker and post the results to the UI.
                long deadline = System.nanoTime() + 4_000_000_000L;
                while (surface.content.getChildCount() == 0 && System.nanoTime() < deadline) {
                    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
                    if (surface.content.getChildCount() == 0) Thread.sleep(10);
                }
                for (int width : new int[]{320, 390, 430}) {
                    int w = ui.dp(width), h = ui.dp(844);
                    ui.root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                    ui.root.layout(0, 0, w, h);
                    TextView heading = surface.navigation.findViewWithTag("puntivia.pageTitle");
                    String name = page.name() + "@" + width;
                    assertNotNull(name, heading);
                    if (page == InspectorTools.Page.SERVICES) {
                        assertEquals(name, ui.s(R.string.pv_provider_services), heading.getText().toString());
                    }
                    assertTrue(name + " title width " + heading.getWidth(), heading.getWidth() >= ui.dp(48));
                    assertTrue(name, surface.content.getChildCount() > 0);
                    assertTrue(name, surface.scroll.getHeight() > ui.dp(240));
                    checkBounds(surface.navigation, name);
                    String path = System.getenv("PUNTIVIA_REVIEW_DIR");
                    if (path != null && InspectorOptics.chinese(ui) && width == 390) export(ui.root, new File(path, page.name() + ".png"));
                }
                host.tools.back();
            }
            assertFalse(host.runtime.hasConsent());
        }
    }
    private static void checkBounds(ViewGroup group, String name) {
        for (int n = 0; n < group.getChildCount(); n++) {
            View v = group.getChildAt(n);
            if (v.getVisibility() != View.VISIBLE) continue;
            assertTrue(name + " " + v.getTag(), v.getLeft() >= -1 && v.getRight() <= group.getWidth() + 1);
            if (v instanceof ViewGroup) checkBounds((ViewGroup)v, name);
        }
    }
    private static void export(View view, File output) throws Exception {
        Bitmap b = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(b));
        try (FileOutputStream out = new FileOutputStream(output)) {
            assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally { b.recycle(); }
    }

    @Test public void trackComparisonPreservesSelectedOriginalAndFitsTheAnalysisViewport() {
        try (var lifecycle=Robolectric.buildActivity(Host.class).create()) {
            Host host=lifecycle.get();
            InspectorTrack.Reader reader=new InspectorTrack.Reader(250);
            for (int i=1;i<=246;i++) {
                var f=new java.util.HashMap<String,String>();
                f.put("session","watch"); f.put("attempt","1"); f.put("sequence",String.valueOf(i));
                f.put("coordinateSystem","wgs84"); f.put("latitude","0"); f.put("longitude","0"); f.put("accuracyMeters","9");
                reader.accept(new InspectorHistoryDatabase.Record("r"+i,i*700L,"fixAccepted",
                        f,Collections.emptyMap(),Collections.emptyMap()));
            }
            InspectorTrack track=reader.finish();
            var original=new InspectorTrackProcessing(track);
            var excluded=new InspectorTrackProcessing(track,new InspectorTrackProcessing.Rules("","0",""));
            for (var locale : new java.util.Locale[]{java.util.Locale.ENGLISH,java.util.Locale.SIMPLIFIED_CHINESE}) {
                var config=new android.content.res.Configuration();
                config.setLocale(locale);
                config.fontScale=1.3f;
                InspectorViews ui=new InspectorViews(host.createConfigurationContext(config),host.ui.accent);
                var seeks=new java.util.ArrayList<Integer>();
                var panel=new InspectorTrackComparison(ui,original,new InspectorHistoryText(host),
                        (data,layer,i,seek)->{ if (seek) seeks.add(i); },()->{},()->{});
                panel.enter(122);
                View jump=panel.findViewWithTag("puntivia.trackChange");
                assertFalse(jump.isEnabled());
                panel.apply(excluded);
                assertTrue(jump.isEnabled());
                for (int width : new int[]{248,268,308,338,362}) {
                    for (int pass=0;pass<2;pass++) {
                        panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                                View.MeasureSpec.UNSPECIFIED);
                        panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                    }
                    for (String id : new String[]{"Rules","Change","ProcessPrevious","ProcessNext","Layer0","Layer1","Layer2","Decision"}) {
                        View control=panel.findViewWithTag("puntivia.track"+id);
                        assertTrue(id,control.getHeight()>=ui.dp(43));
                        if (id.equals("Rules") || id.equals("Change")) {
                            TextView item=(TextView)control;
                            assertTrue(id,item.getTextSize()>=ui.dp(9));
                            for (String line : item.getText().toString().split("\n")) {
                                assertTrue(line+" at "+width,item.getPaint().measureText(line)<=item.getWidth()
                                        -item.getCompoundPaddingLeft()-item.getCompoundPaddingRight()+1);
                            }
                        }
                    }
                    View layer=panel.findViewWithTag("puntivia.trackLayer2");
                    layer.performClick();
                    assertTrue(layer.isSelected());
                    assertEquals(122,panel.point());
                    assertTrue(seeks.isEmpty());
                }
                jump.performClick();
                assertEquals(Collections.singletonList(123),seeks);
                panel.apply(original);
                assertFalse(jump.isEnabled());
                assertTrue(panel.findViewWithTag("puntivia.trackLayer1").isSelected());
                assertEquals(123,panel.point());
                assertEquals(Collections.singletonList(123),seeks);
                panel.drawLine=(line,layer,i,seek)->{ if (seek) seeks.add(i); };
                panel.switchMethod(1);
                assertEquals(246,panel.line().count);
                for (int width : new int[]{248,268,308,338,362}) {
                    panel.measure(View.MeasureSpec.makeMeasureSpec(ui.dp(width+32),View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.UNSPECIFIED);
                    panel.layout(0,0,panel.getMeasuredWidth(),panel.getMeasuredHeight());
                    for (String id : new String[]{"Method","LineReset","LineExact","LineDone","Tolerance"}) {
                        View control=panel.findViewWithTag("puntivia.track"+id);
                        assertTrue(id,control.getHeight()>=ui.dp(44));
                        assertTrue(id,control.getLeft()>=0 && control.getRight()<=panel.getWidth());
                    }
                }
                panel.findViewWithTag("puntivia.trackLineDone").performClick();
                panel.findViewWithTag("puntivia.trackLayer0").performClick();
                panel.findViewWithTag("puntivia.trackAdjust").performClick();
                assertTrue(panel.findViewWithTag("puntivia.trackLayer1").isSelected());
                panel.adjust(.5);
                panel.adjust(10);
                var selection=new InspectorTrackComparison.Selection(panel);
                assertEquals(10,selection.requested,0);
                panel.switchMethod(0);
                var restored=new InspectorTrackComparison(ui,selection.data,new InspectorHistoryText(host),
                        (data,layer,i,seek)->fail("Restoring line tuning must not seek or draw the rule layer"),()->{},()->{});
                restored.drawLine=(line,layer,i,seek)->{ assertEquals(123,i); assertFalse(seek); };
                restored.restore(selection,true);
                assertEquals(1,restored.methodIndex());
                assertTrue(restored.findViewWithTag("puntivia.trackTolerance").getContentDescription().toString().contains("10 m"));
                assertEquals(123,restored.point());
                restored.close();
                assertNull(panel.line());
                assertEquals(123,panel.point());
                assertEquals(Collections.singletonList(123),seeks);
                panel.close();
            }
        }
    }
}
