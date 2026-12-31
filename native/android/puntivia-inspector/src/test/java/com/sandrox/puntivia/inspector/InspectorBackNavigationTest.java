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
