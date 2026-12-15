package com.sandrox.puntivia.inspector;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.WindowInsets;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.filters.SdkSuppress;

import com.sandrox.fluvetro.GlassSelection;
import com.sandrox.fluvetro.MaterialStatus;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Exercise the actual display list without loading a map, a location runtime or any app data. */
@RunWith(AndroidJUnit4.class)
@SdkSuppress(minSdkVersion = 33)
public final class InspectorDockRenderingTest {
    public static final class Surface extends Activity {
        private InspectorDockOwner owner;
        private InspectorViews ui;

        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            owner = new InspectorDockOwner(getWindow());
            Configuration config = new Configuration(getResources().getConfiguration());
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
            config.setLocale(Locale.SIMPLIFIED_CHINESE);
            ui = new InspectorViews(createConfigurationContext(config), InspectorDisplay.swatch("gold", true), owner);
            InspectorToolSurface page = ui.toolPages[0];
            page.showNavigation(false);
            InspectorToolLayout layout = new InspectorToolLayout(ui, page);
            new InspectorTaskMenu(layout, target -> fail("Unexpected navigation")).home();
            for (int index = 0; index < ui.tab.length; index++) {
                int target = index;
                ui.tab[index].setOnClickListener(v -> ui.select(target));
            }
            ui.root.setOnApplyWindowInsetsListener((view, insets) -> {
                android.graphics.Insets safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                ui.insets(safe.left, safe.top, safe.right, safe.bottom);
                return insets;
            });
            ui.select(1);
            setContentView(ui.root);
        }

        @Override protected void onResume() { super.onResume(); owner.foreground(true); }
        @Override protected void onPause() { owner.foreground(false); super.onPause(); }
        @Override protected void onDestroy() { ui.dockSurface.close(); owner.close(); super.onDestroy(); }

        GlassSelection selection() {
            return (GlassSelection) ui.dockSurface.getTag(com.sandrox.fluvetro.R.id.fluvetro_material);
        }
    }

    @Test public void rendersOrdinaryPagesAndReleasesMapBackdrop() {
        try (ActivityScenario<Surface> scene = ActivityScenario.launch(Surface.class)) {
            awaitGlass(scene);
            if ("true".equals(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("review"))) {
                capture(scene);
            }
            scene.onActivity(activity -> {
                assertEquals(1, activity.selection().selectedIndex());
                activity.ui.tab[0].performClick();
                assertFalse(activity.selection().isMaterialReady());
                assertFalse(activity.ui.body.isShown());
                assertTrue(activity.ui.mapPage.isShown());
                activity.ui.tab[1].performClick();
            });
            awaitGlass(scene);
            scene.onActivity(activity -> {
                assertEquals(1, activity.selection().selectedIndex());
                activity.ui.toolPages[0].scroll.fullScroll(android.view.View.FOCUS_DOWN);
            });
            awaitGlass(scene);
        }
    }

    private static void capture(ActivityScenario<Surface> scene) {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        AtomicReference<AssertionError> error = new AtomicReference<>();
        scene.onActivity(activity -> {
            android.graphics.Bitmap frame = android.graphics.Bitmap.createBitmap(activity.ui.root.getWidth(),
                    activity.ui.root.getHeight(), android.graphics.Bitmap.Config.ARGB_8888);
            android.view.PixelCopy.request(activity.getWindow(), frame, result -> {
                try (java.io.FileOutputStream file = activity.openFileOutput("dock.png", 0)) {
                    assertEquals(android.view.PixelCopy.SUCCESS, result);
                    assertTrue(frame.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, file));
                } catch (java.io.IOException | AssertionError failure) {
                    error.set(new AssertionError(failure));
                } finally { frame.recycle(); done.countDown(); }
            }, activity.ui.root.getHandler());
        });
        try { assertTrue(done.await(10, java.util.concurrent.TimeUnit.SECONDS)); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new AssertionError(interrupted); }
        if (error.get() != null) throw error.get();
    }

    private static void awaitGlass(ActivityScenario<Surface> scene) {
        AtomicReference<MaterialStatus> status = new AtomicReference<>();
        long deadline = SystemClock.elapsedRealtime() + 12000;
        do {
            SystemClock.sleep(80);
            scene.onActivity(activity -> status.set(activity.selection().status()));
            if (status.get() == MaterialStatus.RENDERED) return;
        } while (SystemClock.elapsedRealtime() < deadline && status.get() == MaterialStatus.NOT_READY);
        assertEquals(MaterialStatus.RENDERED, status.get());
    }
}
