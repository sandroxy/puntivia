package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, qualifiers = "zh-rCN-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public final class InspectorTaskMenuTest {
    @Test public void directoryKeepsAllDestinationsAtBothTextScales() throws Exception {
        for (boolean dark : new boolean[]{true,false}) {
            render(dark,390,Locale.SIMPLIFIED_CHINESE);
            render(dark,320,Locale.US);
        }
    }

    @Test public void deviceSymbolAndDialMoveTogetherAndRetainOneTouchTarget() {
        InspectorViews u = new InspectorViews(RuntimeEnvironment.getApplication(), InspectorDisplay.swatch("gold", false));
        int w = u.dp(390), h = u.dp(844);
        android.graphics.Point centre = new android.graphics.Point(w / 2,h / 2);
        u.select(0);
        u.card.setVisibility(View.GONE);
        place(u.root, w, h);
        u.indexDevice(centre, true, -52);
        place(u.root, w, h);
        assertEquals(View.VISIBLE, u.reticle.getVisibility());
        assertSame(u.deviceLayer, u.reticle.getParent());
        assertSame(u.deviceLayer, u.deviceSymbol.getParent());
        assertEquals(u.reticle.diameter(), u.deviceLayer.getWidth());
        assertEquals(u.dp(24), u.deviceMarker.getWidth());
        assertFalse(u.deviceSymbol.isClickable());
        assertFalse(u.reticle.isClickable());
        u.reticle.setHeading(359d);
        u.reticle.setHeading(1d);
        for (int offset : new int[] {0, 31, -61}) {
            android.graphics.Point p = new android.graphics.Point(centre.x + offset, centre.y - offset);
            u.indexDevice(p, true, -52);
            for (View child : new View[]{u.deviceSymbol, u.reticle, u.deviceMarker}) {
                assertEquals(p.x, u.deviceLayer.getX() + child.getX() + child.getWidth() / 2f, 0.5f);
                assertEquals(p.y, u.deviceLayer.getY() + child.getY() + child.getHeight() / 2f, 0.5f);
            }
        }
        u.card.setVisibility(View.VISIBLE);
        place(u.root, w, h);
        for (android.graphics.Point edge : new android.graphics.Point[]{
                new android.graphics.Point(2, centre.y), new android.graphics.Point(w-2, centre.y),
                new android.graphics.Point(centre.x, 2), new android.graphics.Point(centre.x, h-2)}) {
            u.indexDevice(edge, true, 0);
            assertEquals(View.VISIBLE, u.deviceLayer.getVisibility());
            assertEquals(View.VISIBLE, u.reticle.getVisibility());
        }
        u.reticle.signalFix();
        u.reticle.clearReading();
        u.indexDevice(centre, true, 24);
        assertEquals(View.VISIBLE, u.reticle.getVisibility());
        assertEquals(2, visibleDialImages(u.reticle));
        u.reticle.setHeading(42d);
        assertEquals(3, visibleDialImages(u.reticle));
        u.indexDevice(centre, true, Float.NaN);
        assertEquals(View.INVISIBLE, u.reticle.getVisibility());
        u.indexDevice(centre, true, 0);
        assertEquals(View.VISIBLE, u.reticle.getVisibility());
        u.indexDevice(centre, false, 0);
        assertEquals(View.INVISIBLE, u.reticle.getVisibility());
        assertEquals(View.VISIBLE, u.deviceLayer.getVisibility());
        u.indexDevice(null, false, 0);
        assertEquals(View.INVISIBLE, u.deviceLayer.getVisibility());
    }

    // Face and scale persist. The third image is the live direction beam.
    private static int visibleDialImages(InspectorReticle dial) {
        int count = 0;
        for (int i = 0; i < dial.getChildCount(); i++) {
            View child = dial.getChildAt(i);
            if (child instanceof android.widget.ImageView && child.getVisibility() == View.VISIBLE) count++;
        }
        return count;
    }

    @Test public void nativeDockPresentsOneAccessibleActionPerTabAndKeepsMapNavigation() {
        Context app = RuntimeEnvironment.getApplication();
        InspectorViews ui = new InspectorViews(app, InspectorDisplay.swatch("gold", false));
        List<Integer> taps = new ArrayList<>();
        for (int index = 0; index < ui.tab.length; index++) {
            final int target = index;
            ui.tab[index].setOnClickListener(v -> { taps.add(target); ui.select(target); });
        }
        ui.select(1);
        place(ui.root, ui.dp(390), ui.dp(844));
        place(ui.root, ui.dp(390), ui.dp(844));
        InspectorDock dock = ui.dockSurface;
        assertEquals(ui.tab.length, dock.getChildCount());
        for (View tab : ui.tab) {
            assertTrue(tab.isClickable());
            assertTrue(tab.isFocusable());
            assertTrue(tab.getWidth() >= ui.dp(44));
            assertTrue(tab.getHeight() >= ui.dp(44));
        }
        assertTrue(ui.tab[3].performAccessibilityAction(
                android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK, null));
        assertEquals(Collections.singletonList(3), taps);
        assertTrue(ui.tab[3].isSelected());
        assertFalse(ui.tab[1].isSelected());
        assertFalse(ui.body == ui.root);
        assertEquals(ui.root, ui.scene.getParent());
        assertEquals(ui.root, dock.getParent());
        assertEquals(ui.scene, ui.mapPage.getParent());
        assertEquals(ui.scene, ui.body.getParent());
        assertEquals(ui.body, ui.toolPages[0].getParent());
        ui.select(0);
        assertEquals(View.GONE, ui.body.getVisibility());
        ui.select(0, true);
        assertEquals(View.VISIBLE, ui.body.getVisibility());
        dock.close();
    }

    private void render(boolean dark,int width,Locale language) throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        Configuration traits = new Configuration(app.getResources().getConfiguration());
        traits.setLocale(language);
        traits.uiMode = (traits.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) |
                (dark ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        traits.screenWidthDp = width;
        traits.fontScale = width < 360 ? 1.3f : 1;
        Context context = app.createConfigurationContext(traits);
        context.setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        InspectorViews u = new InspectorViews(context,InspectorDisplay.swatch("gold",dark));
        InspectorToolSurface surface = u.toolPages[0];
        surface.showNavigation(false);
        InspectorToolLayout layout = new InspectorToolLayout(u,surface);
        layout.heading("Tools","",null,"",true,null);
        List<InspectorTools.Page> visited = new ArrayList<>();
        InspectorRecording recording = new InspectorRecording();
        boolean[] opened = {false}, resumed = {false};
        new InspectorTaskMenu(layout,visited::add).home(recording,null,() -> resumed[0] = true,() -> opened[0] = true);
        u.select(1);
        u.insets(0,u.dp(24),0,0);
        int w = u.dp(width), h = u.dp(844);
        place(u.root,w,h);
        int full = Math.max(h,surface.content.getMeasuredHeight() + u.dp(24));
        place(u.root,w,full);
        View current = surface.content.findViewWithTag("puntivia.toolsRecording");
        assertNotNull(current);
        assertEquals(View.GONE,current.getVisibility());
        checkText(surface.content);
        ArrayList<View> titles = new ArrayList<>();
        View map = surface.content.findViewWithTag("puntivia.mapSettings");
        map.findViewsWithText(titles, u.s(R.string.pv_map_settings), View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1, titles.size());
        assertTrue("The map title needs room for whole words", ((TextView) titles.get(0)).getLineCount() <= 2);
        assertNotNull(surface.content.findViewWithTag("puntivia.pageTitle"));
        assertNull(surface.navigation.findViewWithTag("puntivia.pageTitle"));
        for (View tab : u.tab) checkText(tab);
        String[] ids = {"settings","mapSettings","geocoding","reverse_geocoding","coordinate_conversion",
            "two_point_distance","map_search","route_preview","map_lab","stars","recordTrack","fence_monitor","provider_services","offline_maps"};
        String directory = System.getenv("PUNTIVIA_REVIEW_DIR");
        if (directory != null && width == 390) {
            Bitmap bitmap = Bitmap.createBitmap(w,full,Bitmap.Config.ARGB_8888);
            u.root.draw(new Canvas(bitmap));
            try (FileOutputStream out = new FileOutputStream(new File(directory,dark ? "android-dark.png" : "android-light.png"))) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
            } finally { bitmap.recycle(); }
        }
        for (String id : ids) {
            View tap = surface.findViewWithTag("puntivia." + id);
            assertNotNull(id,tap);
            assertTrue(id, tap.getHeight() >= u.dp(44) && tap.getWidth() >= u.dp(44));
            assertTrue(tap.performClick());
        }
        assertTrue(opened[0]);
        assertFalse(recording.running());
        assertEquals(13,new HashSet<>(visited).size());
        assertEquals(14,ids.length);

        // The shortcut occupies the heading only while there is a recording to return to.
        recording.state = InspectorRecording.State.PAUSED;
        recording.capture.accumulated = 45067000;
        opened[0] = false;
        layout.heading("Tools","",null,"",true,null);
        new InspectorTaskMenu(layout,visited::add).home(recording,null,() -> resumed[0] = true,() -> opened[0] = true);
        place(u.root,w,full);
        View shortcut = surface.content.findViewWithTag("puntivia.toolsRecording");
        assertEquals(View.VISIBLE,shortcut.getVisibility());
        assertTrue(shortcut.getHeight()>=u.dp(44));
        assertFalse(resumed[0]);
        assertTrue(shortcut.performClick());
        assertTrue(resumed[0]);
        assertFalse(opened[0]);
        assertEquals(InspectorRecording.State.PAUSED,recording.state);
    }
    private static void place(View v,int w,int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);
    }
    private static void checkText(View view) {
        // Hidden task controls are not measured until a recording exists.
        if (view.getVisibility()==View.GONE) return;
        if (view instanceof TextView) {
            TextView text = (TextView)view;
            assertTrue(text.getText().toString(),text.getWidth()>0 && text.getLineCount()>0);
            for (int i=0;i<text.getLineCount();i++) assertEquals(text.getText().toString(),0,text.getLayout().getEllipsisCount(i));
        } else if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for (int i=0;i<group.getChildCount();i++) checkText(group.getChildAt(i));
        }
    }
}
