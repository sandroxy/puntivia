package com.sandrox.puntivia.inspector;

import android.app.Activity;
import android.content.res.Configuration;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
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
        private InspectorGlassOwner owner;
        private InspectorViews ui;

        @Override protected void onCreate(Bundle state) {
            super.onCreate(state);
            owner = new InspectorGlassOwner(getWindow());
            Configuration config = new Configuration(getResources().getConfiguration());
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
            config.setLocale(Locale.SIMPLIFIED_CHINESE);
            ui = new InspectorViews(createConfigurationContext(config), InspectorDisplay.swatch("gold", true), owner);
            InspectorToolSurface page = ui.toolPages[0];
            page.showNavigation(false);
            InspectorToolLayout layout = new InspectorToolLayout(ui, page);
            new InspectorTaskMenu(layout, target -> fail("Unexpected navigation")).home(new InspectorRecording(), () -> fail("Unexpected recording"));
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

    @Test public void keepsDockOverBothSceneBranches() {
        try (ActivityScenario<Surface> scene = ActivityScenario.launch(Surface.class)) {
            awaitGlass(scene);
            if ("true".equals(androidx.test.platform.app.InstrumentationRegistry.getArguments().getString("review"))) {
                capture(scene);
            }
            scene.onActivity(activity -> {
                assertEquals(1, activity.selection().selectedIndex());
                activity.ui.tab[0].performClick();
                assertFalse(activity.ui.body.isShown());
                assertTrue(activity.ui.mapPage.isShown());
            });
            awaitGlass(scene);
            scene.onActivity(activity -> {
                assertEquals(0, activity.selection().selectedIndex());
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

    @Test public void releasingBeyondTheDockCommitsTheGlassPreview() {
        checkRelease(false, MotionEvent.ACTION_UP);
    }

    @Test public void cancellingBeyondTheDockKeepsTheCurrentPage() {
        checkRelease(false, MotionEvent.ACTION_CANCEL);
    }

    @Test public void releasingInsideTheDockCommitsTheGlassPreview() {
        checkRelease(true, MotionEvent.ACTION_UP);
    }

    private static void checkRelease(boolean inside, int action) {
        try (ActivityScenario<Surface> scene = ActivityScenario.launch(Surface.class)) {
            awaitGlass(scene);
            scene.onActivity(activity -> {
                InspectorDock dock = activity.ui.dockSurface;
                View start = dock.getChildAt(1), end = dock.getChildAt(3);
                float from = start.getLeft() + start.getWidth() / 2f;
                float to = end.getLeft() + end.getWidth() / 2f;
                float y = dock.getHeight() / 2f;
                long down = SystemClock.uptimeMillis();
                dispatch(dock, down, MotionEvent.ACTION_DOWN, from, y);
                dispatch(dock, down, MotionEvent.ACTION_MOVE, (from + to) / 2, y);
                dispatch(dock, down, MotionEvent.ACTION_MOVE, to, y);
                assertTrue(activity.selection().isPreviewing());
                assertEquals(3, activity.selection().previewTargetIndex());
                assertEquals(1, activity.selection().selectedIndex());
                dispatch(dock, down, action, to, inside ? y : -dock.getHeight());
                assertFalse(activity.selection().isPreviewing());
                int expected = action == MotionEvent.ACTION_UP ? 3 : 1;
                assertEquals(expected, activity.selection().selectedIndex());
                assertTrue(activity.ui.tab[expected].isSelected());
            });
        }
    }

    private static void dispatch(View dock, long down, int action, float x, float y) {
        MotionEvent event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0);
        try { assertTrue(dock.dispatchTouchEvent(event)); }
        finally { event.recycle(); }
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
