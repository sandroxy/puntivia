package com.sandrox.puntivia.inspector;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.widget.FrameLayout;

/** Standalone builds have no glass dependency, sample source, lens or renderer. */
final class InspectorGlassOwner implements AutoCloseable {
    InspectorGlassOwner(Window window) {}
    boolean usesMapTexture() { return false; }
    InspectorDock create(InspectorViews ui) {
        InspectorDock dock = new NativeStrip(ui, false);
        dock.setElevation(ui.dp(5));
        return dock;
    }
    InspectorDock tasks(InspectorViews ui, int count) { return new NativeStrip(ui, true); }
    InspectorDock mapChoices(InspectorViews ui, int count, Window owner, View map) { return tasks(ui,count); }
    FrameLayout mapSurface(InspectorViews ui) { return new FrameLayout(ui.context); }
    void bindMapSurfaces(InspectorViews ui) {}
    void releaseMapSurfaces() {}
    void foreground(boolean active) {}
    @Override public void close() {}

    // This source set is excluded entirely when Fluvetro is linked. Keep horizontal
    // navigation for standalone hosts using only the native buttons and their states.
    private static final class NativeStrip extends InspectorDock {
        private final int slop;
        private final boolean inline;
        private View origin;
        private float x, y;

        NativeStrip(InspectorViews ui, boolean inline) {
            super(ui);
            this.inline = inline;
            slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x = event.getX(); y = event.getY();
                    origin = null;
                    for (int i = 0; i < getChildCount(); ++i) {
                        View child = getChildAt(i);
                        if (child.isSelected() && child.isEnabled() && x >= child.getLeft() && x < child.getRight())
                            origin = child;
                    }
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (origin == null) break;
                    float dx = Math.abs(event.getX() - x), dy = Math.abs(event.getY() - y);
                    if (dy > slop && dy > dx) origin = null;
                    else if (dx > slop) return true;
                    break;
                default:
                    origin = null;
            }
            return false;
        }

        @SuppressLint("ClickableViewAccessibility") // The same native child handles activation and accessibility.
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (origin == null) return false;
            if (event.getActionMasked() == MotionEvent.ACTION_MOVE) return true;
            View start = origin;
            origin = null;
            boolean inside = event.getY() >= 0 && event.getY() < getHeight()
                    && event.getX() >= 0 && event.getX() < getWidth();
            if (event.getActionMasked() == MotionEvent.ACTION_UP && isEnabled() && start.isSelected()
                    && start.isEnabled() && (!inline || inside)) {
                int slot = Math.round((event.getX() - x) / Math.max(1, start.getWidth()));
                if (getLayoutDirection() == LAYOUT_DIRECTION_RTL) slot = -slot;
                int target = Math.min(getChildCount() - 1, Math.max(0, indexOfChild(start) + slot));
                View child = getChildAt(target);
                if (child != start && child.isEnabled() && child.getVisibility() == VISIBLE) child.performClick();
            }
            return true;
        }
    }
}
