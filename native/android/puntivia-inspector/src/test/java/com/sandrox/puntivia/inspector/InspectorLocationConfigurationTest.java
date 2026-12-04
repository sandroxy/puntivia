package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.BaiduLocationSettings;
import com.sandrox.puntivia.location.BaiduLocationSettings.Option;
import java.util.EnumMap;
import java.util.Map;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28, instrumentedPackages = "com.baidu.location")
public final class InspectorLocationConfigurationTest {
    @Test public void sheetConfirmationIsIsolatedAndCancellationPreservesAnEarlierDraft() {
        InspectorLocationConfiguration page = new InspectorLocationConfiguration(); page.restorePreferred();
        com.sandrox.puntivia.location.CoordinateSystem system = com.sandrox.puntivia.location.CoordinateSystem.GCJ02;
        InspectorLocationConfiguration sheet = page.workingCopy();
        sheet.typeInput(Option.SCAN_MS, "2.5");
        assertFalse(page.changed(Option.SCAN_MS, BaiduLocationSettings.initial(), system));
        assertTrue(sheet.confirmInputs()); page.accept(sheet);
        assertEquals("2.5", page.input(Option.SCAN_MS, system));
        InspectorLocationConfiguration cancelled = page.workingCopy(); cancelled.edit(Option.SCAN_MS, "3");
        assertEquals("2.5", page.input(Option.SCAN_MS, system));
        InspectorLocationConfiguration invalid = page.workingCopy(); invalid.typeInput(Option.SCAN_MS, "");
        assertFalse(invalid.confirmInputs()); assertEquals("2.5", page.input(Option.SCAN_MS, system));
        invalid.deadline = ""; assertFalse(invalid.timingValid()); assertEquals("90", page.deadline);
        sheet = page.workingCopy(); sheet.typeInput(Option.SCAN_MS, "2.500");
        assertTrue(sheet.confirmInputs()); assertFalse(sheet.changed(Option.SCAN_MS, page.draft, system));
    }

    @Test public void launchPreferencesAreWrittenOnlyByWholePageApply() {
        PreferenceHost host = new PreferenceHost();
        InspectorLocationConfiguration page = new InspectorLocationConfiguration(); page.restorePreferred(); page.loadLaunch(host);
        InspectorLocationConfiguration sheet = page.workingCopy();
        sheet.coordinate = com.sandrox.puntivia.location.CoordinateSystem.BD09LL;
        sheet.overseas = true; page.accept(sheet);
        assertEquals(com.sandrox.puntivia.location.CoordinateSystem.GCJ02, host.preferredSystem()); assertFalse(host.preferredOverseas());
        page.applyLaunch(host);
        assertEquals(com.sandrox.puntivia.location.CoordinateSystem.BD09LL, host.preferredSystem()); assertTrue(host.preferredOverseas());
    }
    @Test public void restoreIncludesLaunchPreferencesWithoutApplyingThem() {
        PreferenceHost host = new PreferenceHost();
        host.coordinate = com.sandrox.puntivia.location.CoordinateSystem.BD09LL; host.overseas = true;
        InspectorLocationConfiguration page = new InspectorLocationConfiguration(); page.loadLaunch(host);
        page.draft = BaiduLocationSettings.initial().with(Option.SCAN_MS, "5000");
        page.deadline = "55"; page.checksStale = false;
        page.restorePreferred(host);
        assertEquals(BaiduLocationSettings.initial().arguments(false), page.draft.arguments(false));
        assertEquals(com.sandrox.puntivia.location.CoordinateSystem.GCJ02, page.coordinate); assertFalse(page.overseas);
        assertEquals(com.sandrox.puntivia.location.CoordinateSystem.BD09LL, host.coordinate); assertTrue(host.overseas);
        page.restorePreferred(host); page.applyLaunch(host);
        assertEquals(com.sandrox.puntivia.location.CoordinateSystem.GCJ02, host.coordinate); assertFalse(host.overseas);
        assertEquals("90", page.deadline); assertEquals("30", page.stale); assertTrue(page.checksStale);
        assertEquals(com.sandrox.puntivia.location.PuntiviaLocation.RecoveryPolicy.PASSIVE, page.recovery);
    }

    @Test public void restoreNeverInventsHostControlsOrOverwritesAnUnspecifiedBaseline() {
        InspectorLocationConfiguration page = new InspectorLocationConfiguration();
        page.restorePreferred(new PreferenceHost()); assertNull(page.coordinate); assertNull(page.overseas);
        page.coordinate = com.sandrox.puntivia.location.CoordinateSystem.BD09LL; page.overseas = true;
        page.restorePreferred();
        assertEquals(com.sandrox.puntivia.location.CoordinateSystem.BD09LL, page.coordinate); assertTrue(page.overseas);
    }

    public static final class PreferenceHost extends PuntiviaInspectorActivity {
        private com.sandrox.puntivia.location.CoordinateSystem coordinate = com.sandrox.puntivia.location.CoordinateSystem.GCJ02;
        private boolean overseas;
        protected com.sandrox.puntivia.location.PuntiviaLocation provideRuntime() { throw new AssertionError("No runtime is needed to store host preferences"); }
        protected boolean providesAccessControls() { return true; }
        protected com.sandrox.puntivia.location.CoordinateSystem preferredSystem() { return coordinate; }
        protected Boolean preferredOverseas() { return overseas; }
        protected void selectSystem(com.sandrox.puntivia.location.CoordinateSystem value) { coordinate = value; }
        protected void selectOverseas(boolean value) { overseas = value; }
        protected com.sandrox.puntivia.location.CoordinateSystem preferredSystemBaseline() { return com.sandrox.puntivia.location.CoordinateSystem.GCJ02; }
        protected Boolean preferredOverseasBaseline() { return false; }
    }

    @Test public void compoundChoiceReplacesItsFieldsWithoutChangingOtherParameters() {
        InspectorLocationConfiguration editor = new InspectorLocationConfiguration(); editor.restorePreferred();
        editor.edit(Option.GNSS, "false"); editor.edit(Option.SCAN_MS, "8"); editor.edit(Option.DIRECTION, "true");
        editor.edit(Option.PURPOSE, "Sport");
        assertFalse(editor.draft.arguments(false).containsKey(Option.GNSS));
        assertFalse(editor.draft.arguments(false).containsKey(Option.SCAN_MS));
        assertEquals("true", editor.draft.arguments(false).get(Option.DIRECTION));
        assertEquals(1250, InspectorLocationConfiguration.millis("1.25"));
        assertThrows(ArithmeticException.class, () -> InspectorLocationConfiguration.millis("0.0001"));
    }

    @Test public void discardedIncompleteInputCreatesNoChangeButRetainedInactiveValuesDo() {
        InspectorLocationConfiguration editor = new InspectorLocationConfiguration(); editor.restorePreferred();
        BaiduLocationSettings before = editor.draft;
        com.sandrox.puntivia.location.CoordinateSystem system = com.sandrox.puntivia.location.CoordinateSystem.GCJ02;
        editor.typeInput(Option.SCAN_MS, "1"); editor.typeInput(Option.SCAN_MS, ""); editor.finishInputs();
        assertFalse(editor.changed(Option.SCAN_MS, before, system));
        editor.edit(Option.AUTO_NOTIFY, "true"); editor.edit(Option.AUTO_MAX_MS, "60"); editor.edit(Option.AUTO_NOTIFY, "false");
        assertEquals("false", editor.draft.preview(false, system).get(Option.AUTO_NOTIFY));
        assertEquals("60000", InspectorLocationConfiguration.values(editor.draft, system).get(Option.AUTO_MAX_MS));
        assertTrue(editor.changed(Option.AUTO_MAX_MS, before, system));
    }

    @Test public void everySharedArgumentMatchesAcrossInitialDefaultAndEditedRequests() {
        for (BaiduLocationSettings shared : new BaiduLocationSettings[]{
                BaiduLocationSettings.initial(), BaiduLocationSettings.vendorDefaults(),
                BaiduLocationSettings.initial().with(Option.SCAN_MS, "3000").with(Option.ADDRESS, "true"),
                BaiduLocationSettings.initial().followingSdk(Option.GNSS_NOTIFY),
                BaiduLocationSettings.vendorDefaults().with(Option.GNSS_NOTIFY, "true")}) {
            Map<Option, String> once = new EnumMap<>(InspectorLocationConfiguration.settings(shared, true).arguments(true));
            Map<Option, String> watch = new EnumMap<>(InspectorLocationConfiguration.settings(shared, false).arguments(false));
            assertEquals("true", once.remove(Option.ONCE));
            assertEquals("false", watch.remove(Option.ONCE));
            assertEquals(watch, once);
        }
    }

    @Test public void requestMappingDoesNotMutateTheDraftOrRestoreAnOmittedValue() {
        BaiduLocationSettings shared = BaiduLocationSettings.initial().followingSdk(Option.GNSS_NOTIFY);
        Map<Option, String> before = new EnumMap<>(shared.arguments(false));
        assertFalse(InspectorLocationConfiguration.settings(shared, true).arguments(true).containsKey(Option.GNSS_NOTIFY));
        assertEquals(before, shared.arguments(false));
        assertTrue(shared.followsSdk(Option.GNSS_NOTIFY));
    }
}
