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
    @Test public void unfinishedInputReturnsToThePreviousValidDraftWhenLeaving() {
        InspectorLocationConfiguration editor = new InspectorLocationConfiguration();
        editor.restorePreferred();
        assertTrue(editor.edit(Option.SCAN_MS, "2.5"));
        assertEquals("2500", editor.draft.arguments(false).get(Option.SCAN_MS));
        editor.typeInput(Option.SCAN_MS, "1");
        editor.typeInput(Option.SCAN_MS, "");
        assertEquals("", editor.input(Option.SCAN_MS, com.sandrox.puntivia.location.CoordinateSystem.GCJ02));
        assertEquals("2500", editor.draft.arguments(false).get(Option.SCAN_MS));
        assertTrue(editor.invalid.contains(Option.SCAN_MS));
        editor.finishInputs();
        assertTrue(editor.invalid.isEmpty());
        assertEquals("2500", editor.draft.arguments(false).get(Option.SCAN_MS));
        editor.deadline = ""; editor.finishTiming();
        assertEquals("90", editor.deadline); assertTrue(editor.timingValid());
        editor.restorePreferred(); assertTrue(editor.invalid.isEmpty()); assertTrue(editor.timingValid());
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
