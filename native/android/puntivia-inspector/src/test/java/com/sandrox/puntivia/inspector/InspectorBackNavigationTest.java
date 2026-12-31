package com.sandrox.puntivia.inspector;

import static org.junit.Assert.*;
import android.view.KeyEvent;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import com.sandrox.puntivia.location.PuntiviaLocation;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, instrumentedPackages = "com.baidu.location.LocationClientOption")
public final class InspectorBackNavigationTest {
    private static final class Back implements OnBackInvokedDispatcher {
        OnBackInvokedCallback callback;

        @Override public void registerOnBackInvokedCallback(int priority, OnBackInvokedCallback next) {
            assertEquals(PRIORITY_DEFAULT, priority);
            assertNull(callback);
            callback = next;
        }

        @Override public void unregisterOnBackInvokedCallback(OnBackInvokedCallback previous) {
            assertSame(callback, previous);
            callback = null;
        }
    }

    public static class Embedded extends PuntiviaInspectorActivity {
        final Back back = new Back();
        @Override protected PuntiviaLocation provideRuntime() { return PuntiviaLocation.configure(this); }
        @Override public OnBackInvokedDispatcher getOnBackInvokedDispatcher() { return back; }
    }

    public static final class Standalone extends Embedded {
        @Override protected boolean standaloneMap() { return true; }
    }

    public static final class KeyHost extends PuntiviaInspectorActivity {
        @Override protected PuntiviaLocation provideRuntime() { return PuntiviaLocation.configure(this); }
        @Override protected boolean standaloneMap() { return true; }
    }

    @Test
    @Config(sdk = 28)
    public void backKeyReturnsOneLevelAtATimeOnOlderDevices() {
        // The attached window tracks the key from ACTION_DOWN through ACTION_UP.
        try (var lifecycle = Robolectric.buildActivity(KeyHost.class).setup()) {
            KeyHost host = lifecycle.get();
            host.ui.tab[1].performClick();
            host.tools.open(InspectorTools.Page.MAP_SETTINGS);
            assertEquals(InspectorTools.Page.MAP_SETTINGS, host.tools.page);
            sendBackKey(host);
            assertTrue(host.tools.atRoot());
            assertTrue(host.ui.tab[1].isSelected());
            sendBackKey(host);
            assertTrue(host.ui.tab[0].isSelected());
            assertFalse(host.isFinishing());
        }
    }

    private static void sendBackKey(KeyHost host) {
        assertTrue(host.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)));
        assertTrue(host.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)));
    }

    @Test
    @Config(instrumentedPackages={"com.baidu.location.LocationClientOption","com.baidu.location.LocationClient"})
    public void switchingSavedCopiesReturnsStraightToTheOriginalRequest() throws Exception {
        try(var lifecycle=Robolectric.buildActivity(Embedded.class).create();
            var history=new InspectorHistoryDatabase(null);
            var store=new InspectorRecordingArchive(null,1024*1024)) {
            Embedded host=lifecycle.get();
            var filter=new InspectorHistoryFilter(null,null,null,null,null,null,null,null,false);
            var link=new InspectorRequestEvidence.Link(filter,java.util.Map.of(),null);
            var request=new InspectorHistoryDatabase.Record("s:r",1,"active",
                    java.util.Map.of("recordKind","request","profile","watch","session","s","callbackCount","1"),
                    java.util.Map.of(),java.util.Map.of());
            history.saveRequests(java.util.List.of(request),java.util.List.of(),10);
            for(int n=0;n<=1;n++) {
                if(n>0) history.append(new InspectorHistoryDatabase.Record("r",2,"sampleOutOfOrder",
                        java.util.Map.of("requestIDs",request.id),java.util.Map.of(),java.util.Map.of()),10);
                var draft=new InspectorSavedHistory.Draft(request,history.evidence(request,link,10).get(0),false);
                store.snapshots.save(history.collect(draft,10),"same",10+n);
            }
            var copies=store.snapshots.related(request);
            assertEquals(2,copies.size());
            host.runtime.setConsent(true);
            try {
                host.ui.tab[2].performClick();
                host.tools.openHistory(request,link);
                for(var item:copies) {
                    host.tools.openSavedHistory(store.snapshots.read(item));
                    assertNotNull(host.ui.root.findViewWithTag("puntivia.savedHistory"));
                }
                host.tools.back();
                assertNotNull(host.ui.root.findViewWithTag("puntivia.archiveSave"));
                assertNull(host.ui.root.findViewWithTag("puntivia.savedHistory"));
                host.tools.back();
                assertTrue(host.tools.atRoot());
            } finally { host.runtime.setConsent(false); }
        }
    }

    @Test
    @Config(instrumentedPackages={"com.baidu.location.LocationClientOption","com.baidu.location.LocationClient"})
    public void editingPinsFromTheLastPageKeepsUndoInsideTheSameSheet() throws Exception {
        try(var lifecycle=Robolectric.buildActivity(Embedded.class).create()) {
            Embedded host=lifecycle.get();
            host.runtime.setConsent(true);
            try {
                host.recording.access(db->{
                    for(int i=1;i<=50;i++) {
                        String id="walk"+i;
                        db.append(id,java.util.List.of(
                                new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.OPEN,i,0,null,false),
                                new InspectorRecordingArchive.Event(InspectorRecordingArchive.Kind.END,i+1,1,null,false)));
                        db.rename(id,id);
                        db.pins.set(id,true,true,null);
                    }
                    return true;
                },(ok,error)->assertNull(error));
                var manager=new InspectorPinOrganizer(host,host.ui,24,()->{},()->{});
                manager.show();
                var dialog=org.robolectric.shadows.ShadowDialog.getLatestDialog();
                var sheet=dialog.getWindow().getDecorView();
                awaitPin(()->sheet.findViewWithTag("puntivia.pinsBefore")!=null);
                assertTrue(hasTitle(sheet,"pinOptions.11","walk1"));
                sheet.findViewWithTag("puntivia.pinOptions.11").performClick();
                sheet.findViewWithTag("puntivia.pinPromote").performClick();
                awaitPin(()->hasTitle(sheet,"pinOptions.0","walk1"));
                assertTrue(hasTitle(sheet,"pinOptions.1","walk50"));
                sheet.findViewWithTag("puntivia.pinOptions.0").performClick();
                assertNull(sheet.findViewWithTag("puntivia.pinPromote"));
                sheet.findViewWithTag("puntivia.pinRemove").performClick();
                awaitPin(()->sheet.findViewWithTag("puntivia.pinUndo")!=null);
                assertTrue(hasTitle(sheet,"pinOptions.0","walk50"));
                sheet.findViewWithTag("puntivia.pinUndo").performClick();
                awaitPin(()->hasTitle(sheet,"pinOptions.0","walk1"));
                assertNull(sheet.findViewWithTag("puntivia.pinUndo"));
                assertTrue(hasTitle(sheet,"pinOptions.1","walk50"));
                dialog.dismiss();
            } finally { host.runtime.setConsent(false); }
        }
    }

    private static boolean hasTitle(android.view.View sheet,String row,String name) {
        android.view.View item=sheet.findViewWithTag("puntivia."+row);
        if(item==null) return false;
        var matches=new java.util.ArrayList<android.view.View>();
        item.findViewsWithText(matches,name,android.view.View.FIND_VIEWS_WITH_TEXT);
        for(var match:matches) if(match instanceof android.widget.TextView
                && name.contentEquals(((android.widget.TextView)match).getText())) return true;
        return false;
    }

    private static void awaitPin(java.util.function.BooleanSupplier ready) throws InterruptedException {
        for(int i=0;i<500;i++) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper();
            if(ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Archive worker did not deliver the updated pin list");
    }

    @Test public void mapChildrenAndOtherTabsReturnToMapBeforeSystemExit() {
        Back back;
        try (var lifecycle = Robolectric.buildActivity(Standalone.class).create()) {
            Standalone host = lifecycle.get();
            back = host.back;
            assertNull(back.callback);
            host.ui.mapActions.settings.performClick();
            assertEquals(InspectorTools.Page.MAP_SETTINGS, host.tools.page);
            back.callback.onBackInvoked();
            assertTrue(host.ui.tab[0].isSelected());
            assertNull(back.callback);
            host.ui.tab[1].performClick();
            host.tools.open(InspectorTools.Page.MAP_SETTINGS);
            back.callback.onBackInvoked();
            assertTrue(host.tools.atRoot());
            assertTrue(host.ui.tab[1].isSelected());
            back.callback.onBackInvoked();
            assertTrue(host.ui.tab[0].isSelected());
            assertNull(back.callback);
            host.ui.tab[3].performClick();
            assertNotNull(back.callback);
        }
        assertNull(back.callback);
    }

    @Test public void embeddedRootLeavesBackToHostAndRestoresNestedPathByTab() {
        try (var lifecycle = Robolectric.buildActivity(Embedded.class).create()) {
            Embedded host = lifecycle.get();
            assertNull(host.back.callback);
            host.tools.open(InspectorTools.Page.MAP_SETTINGS);
            assertNotNull(host.back.callback);
            host.ui.tab[2].performClick();
            assertNull(host.back.callback);
            host.ui.tab[1].performClick();
            assertEquals(InspectorTools.Page.MAP_SETTINGS, host.tools.page);
            host.back.callback.onBackInvoked();
            assertTrue(host.tools.atRoot());
            assertNull(host.back.callback);
        }
    }
}
