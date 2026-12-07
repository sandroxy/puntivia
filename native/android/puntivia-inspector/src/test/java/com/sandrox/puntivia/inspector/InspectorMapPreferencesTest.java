package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.map.PuntiviaMap;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(manifest = Config.NONE, sdk = 28)
public final class InspectorMapPreferencesTest {
    @Test public void oldBasemapChoiceSurvivesUntilAnExplicitNewChoice() {
        android.content.SharedPreferences store = RuntimeEnvironment.getApplication().getSharedPreferences("map-test", 0);
        store.edit().clear().putBoolean("satellite", true).commit();
        InspectorMapPreferences preferences = new InspectorMapPreferences(store);
        assertEquals(PuntiviaMap.Basemap.SATELLITE, preferences.basemap());
        preferences.setBasemap(PuntiviaMap.Basemap.BLANK, null);
        assertEquals(PuntiviaMap.Basemap.BLANK, new InspectorMapPreferences(store).basemap());
        assertFalse(store.contains("satellite"));
        preferences.restore(null);
        assertTrue(preferences.matchesPreferred()); assertTrue(store.getAll().isEmpty());
    }

    @Test public void invalidEditsLeaveTheLastConfirmedValuesAndRestoreCoversNewOptions() {
        InspectorMapPreferences preferences = new InspectorMapPreferences(null);
        preferences.setZoom(22);
        assertThrows(IllegalArgumentException.class, () -> preferences.setZoom(23));
        assertEquals(22, preferences.zoom(), 0);
        preferences.setTraffic(true, new String[]{"#123456", "#234567", "#345678", "#456789"}, null);
        assertThrows(IllegalArgumentException.class, () -> preferences.setTraffic(true, new String[]{"", "#234567", "#345678", "#456789"}, null));
        assertEquals("#123456", preferences.trafficColors()[0]);
        preferences.setDetail(InspectorMapPreferences.Detail.HOLD_ZOOM, true, null);
        preferences.setDetail(InspectorMapPreferences.Detail.URBAN_HEAT, true, null);
        preferences.setPoi(new boolean[]{true, false, true, false}, null);
        assertFalse(preferences.matchesPreferred());
        preferences.restore(null);
        assertTrue(preferences.matchesPreferred());
        assertEquals(19, preferences.zoom(), 0);
        assertArrayEquals(new boolean[]{true, true, true, true}, preferences.poiCategories());
    }
}
