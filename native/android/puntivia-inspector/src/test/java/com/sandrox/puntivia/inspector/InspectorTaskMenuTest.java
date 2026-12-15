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
        assertNotNull(surface.content.findViewWithTag("puntivia.pageTitle"));
        assertNull(surface.navigation.findViewWithTag("puntivia.pageTitle"));
        android.graphics.Point centre = new android.graphics.Point(w / 2,h / 2);
        u.reticle.place(centre,w,0,h);
        assertEquals(View.VISIBLE,u.reticle.getVisibility());
        assertEquals(centre.x, u.reticle.getX()+u.reticle.diameter()/2f,0.1f);
        assertEquals(centre.y, u.reticle.getY()+u.reticle.diameter()/2f,0.1f);
        assertFalse(u.reticle.isClickable());
        u.reticle.place(centre,w,0,centre.y+1);
        assertEquals(View.INVISIBLE,u.reticle.getVisibility());
        u.reticle.place(null,w,0,h);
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
