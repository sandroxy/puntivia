package com.sandrox.puntivia.inspector;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.MotionEvent;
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

    @Test public void lensDragCommitsOneClickOrReturnsWithoutNavigating() {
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
        float first = ui.tab[1].getLeft() + ui.tab[1].getWidth() / 2f;
        float last = ui.tab[3].getLeft() + ui.tab[3].getWidth() / 2f;
        float y = dock.getHeight() / 2f;
        for (int end : new int[]{MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP}) {
            send(dock, MotionEvent.ACTION_DOWN, first, y);
            send(dock, MotionEvent.ACTION_MOVE, last, y);
            assertTrue(taps.isEmpty());
            send(dock, end, last, y);
        }
        assertEquals(Collections.singletonList(3), taps);
        assertTrue(ui.tab[3].isSelected());
        send(dock, MotionEvent.ACTION_DOWN, last, y);
        send(dock, MotionEvent.ACTION_MOVE, first, y);
        send(dock, MotionEvent.ACTION_UP, first, -dock.getHeight());
        assertEquals(1, taps.size());
        assertTrue(ui.tab[3].isSelected());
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

    private static void send(View view, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(0, android.os.SystemClock.uptimeMillis(), action, x, y, 0);
        try { view.dispatchTouchEvent(event); } finally { event.recycle(); }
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
        new InspectorTaskMenu(layout,visited::add).home();
        u.select(1);
        u.insets(0,u.dp(24),0,0);
        int w = u.dp(width), h = u.dp(844);
        place(u.root,w,h);
        int full = Math.max(h,surface.content.getMeasuredHeight() + u.dp(24));
        place(u.root,w,full);
        checkText(surface.content);
        ArrayList<View> titles = new ArrayList<>();
        View map = surface.content.findViewWithTag("puntivia.mapSettings");
        map.findViewsWithText(titles, u.s(R.string.pv_map_settings), View.FIND_VIEWS_WITH_TEXT);
        assertEquals(1, titles.size());
        assertTrue("The map title needs room for whole words", ((TextView) titles.get(0)).getLineCount() <= 2);
        assertNotNull(surface.content.findViewWithTag("puntivia.pageTitle"));
        assertNull(surface.navigation.findViewWithTag("puntivia.pageTitle"));
        android.graphics.Point centre = new android.graphics.Point(w / 2,h / 2);
        u.reticle.place(centre, w, 0, h, -52);
        assertEquals(View.VISIBLE,u.reticle.getVisibility());
        assertEquals(centre.x, u.reticle.getX()+u.reticle.diameter()/2f,0.1f);
        assertEquals(centre.y, u.reticle.getY()+u.reticle.diameter()/2f,0.1f);
        assertFalse(u.reticle.isClickable());
        u.reticle.setHeading(359d);
        u.reticle.setHeading(1d);
        u.reticle.place(centre, w, 0, centre.y + 1, 0);
        assertEquals(View.INVISIBLE,u.reticle.getVisibility());
        u.reticle.place(centre, w, 0, h, Float.NaN);
        assertEquals(View.INVISIBLE,u.reticle.getVisibility());
        u.reticle.place(centre, w, 0, h, 0);
        assertEquals(View.VISIBLE,u.reticle.getVisibility());
        u.reticle.place(null, w, 0, h, 0);
        assertEquals(View.INVISIBLE,u.reticle.getVisibility());
        for (View tab : u.tab) checkText(tab);
        String[] ids = {"settings","mapSettings","geocoding","reverse_geocoding","coordinate_conversion",
            "two_point_distance","map_search","route_preview","map_lab","stars","fence_monitor","provider_services","offline_maps"};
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
        assertEquals(13,new HashSet<>(visited).size());
    }
    private static void place(View v,int w,int h) {
        v.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        v.layout(0,0,w,h);
    }
    private static void checkText(View view) {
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
