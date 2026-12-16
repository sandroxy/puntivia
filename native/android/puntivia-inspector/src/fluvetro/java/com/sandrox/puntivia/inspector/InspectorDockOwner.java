package com.sandrox.puntivia.inspector;

import android.annotation.SuppressLint;
import android.graphics.Canvas;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;

import com.sandrox.fluvetro.GlassAppearance;
import com.sandrox.fluvetro.GlassSelection;
import com.sandrox.fluvetro.GlassSession;
import com.sandrox.fluvetro.RecordingBudget;
import com.sandrox.fluvetro.ViewBackdrop;

/** One session for the activity, including locale and appearance rebinds. */
final class InspectorDockOwner implements AutoCloseable {
    private final Window window;
    private final GlassSession session;
    InspectorDockOwner(Window window) {
        this.window = window;
        session = new GlassSession(window.getContext());
    }

    boolean usesMapTexture() {
        return android.os.Build.VERSION.SDK_INT >= 33 && (window.getAttributes().flags
                & android.view.WindowManager.LayoutParams.FLAG_SECURE) == 0;
    }

    InspectorDock create(InspectorViews ui) {
        return new OpticalDock(ui, session, window, ui.tab.length, false);
    }

    InspectorDock tasks(InspectorViews ui, int count) {
        return new OpticalDock(ui, session, window, count, true);
    }

    void foreground(boolean active) { session.setEnabled(active); }
    @Override public void close() { session.close(); }

    private static final class OpticalDock extends InspectorDock {
        private final GlassSelection material;
        private boolean closed, opticalGesture;
        OpticalDock(InspectorViews ui, GlassSession session, Window window, int count, boolean inline) {
            super(ui);
            // The scene excludes this dock. Fluvetro checks the map texture's window,
            // protection, hardware layer and first buffer again before each recording.
            ViewBackdrop backdrop = new ViewBackdrop(inline ? ui.paper : ui.scene, window, ui.canvas, !inline);
            material = new GlassSelection(this, session, backdrop,
                    new GlassAppearance(ui.dark, ui.dockText, ui.palette.selectedInk),
                    count, true, this::drawLabel);
            if (!inline) material.setPriority(RecordingBudget.Priority.HIGH);
        }
        private void drawLabel(Canvas canvas, int index) {
            View slot = getChildAt(index);
            if (slot instanceof android.widget.TextView) { slot.draw(canvas); return; }
            LinearLayout item = (LinearLayout) slot;
            for (int n = 0; n < item.getChildCount(); n++) {
                View label = item.getChildAt(n);
                int saved = canvas.save();
                try {
                    canvas.translate(label.getLeft(), label.getTop());
                    label.draw(canvas);
                } finally { canvas.restoreToCount(saved); }
            }
        }
        @Override void select(int index) {
            super.select(index);
            if (closed) return;
            material.inkChanged();
            material.syncSelection(index);
        }
        @Override public void draw(Canvas canvas) {
            if (closed || !material.draw(canvas)) super.draw(canvas);
            else super.onDrawForeground(canvas);
        }
        @Override public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
                opticalGesture = !closed && material.isMaterialReady();
            return opticalGesture ? !closed && material.intercept(event) : super.onInterceptTouchEvent(event);
        }
        @SuppressLint("ClickableViewAccessibility") // GlassSelection uses the original child performClick.
        @Override public boolean onTouchEvent(MotionEvent event) {
            if (!opticalGesture) return super.onTouchEvent(event);
            if (closed) return false;
            if (event.getActionMasked() != MotionEvent.ACTION_UP || releaseIndex(event) >= 0)
                return material.touch(event);
            // Fluvetro tracks the horizontal drag beyond the view. Navigation requires a release on the dock.
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            try { return material.touch(cancel); }
            finally { cancel.recycle(); }
        }
        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            if (closed) return;
            if (changed) material.geometryChangedByLayout();
            material.updateRegistration();
        }
        @Override public void onDescendantInvalidated(View child, View target) {
            if (android.os.Build.VERSION.SDK_INT >= 26) super.onDescendantInvalidated(child, target);
            if (!closed && material != null) material.inkChanged();
        }
        @Override public void onRtlPropertiesChanged(int direction) {
            super.onRtlPropertiesChanged(direction);
            if (!closed && material != null) material.directionChanged();
        }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!closed) {
                material.setOverflow((android.view.ViewGroup) getParent(), (View) getParent());
                material.attached();
            }
        }
        @Override protected void onDetachedFromWindow() {
            if (!closed) material.detach();
            super.onDetachedFromWindow();
        }
        @Override public void onStartTemporaryDetach() {
            if (!closed) material.startTemporaryDetach();
            super.onStartTemporaryDetach();
        }
        @Override public void onFinishTemporaryDetach() {
            super.onFinishTemporaryDetach();
            if (!closed) material.finishTemporaryDetach();
        }
        @Override protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (!closed && material != null) material.updateRegistration();
        }
        @Override protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(visibility);
            if (!closed) material.updateRegistration();
        }
        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (!closed) material.focusChanged(focused);
        }
        @Override public void close() {
            if (!closed) material.close();
            closed = true;
            super.close();
        }
    }
}
