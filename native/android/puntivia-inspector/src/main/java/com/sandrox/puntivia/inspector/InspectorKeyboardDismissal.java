package com.sandrox.puntivia.inspector;

import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/** Defer focus changes until the complete touch has reached its original target. */
final class InspectorKeyboardDismissal {
    private EditText editing;
    private float x, y;
    void before(MotionEvent event, View focused) {
        if (event.getActionMasked() != MotionEvent.ACTION_DOWN) return;
        editing = null;
        if (!(focused instanceof EditText)) return;
        int[] location = new int[2]; focused.getLocationOnScreen(location);
        Rect bounds = new Rect(location[0], location[1], location[0] + focused.getWidth(), location[1] + focused.getHeight());
        x = event.getRawX(); y = event.getRawY();
        View field = focused.getParent() instanceof View ? (View) focused.getParent() : focused;
        if (field.getParent() instanceof InspectorInputField) {
            field.getLocationOnScreen(location); bounds.set(location[0], location[1], location[0] + field.getWidth(), location[1] + field.getHeight());
        }
        if (!bounds.contains((int) x, (int) y)) editing = (EditText) focused;
    }
    void after(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) { editing = null; return; }
        if (event.getActionMasked() != MotionEvent.ACTION_UP || editing == null) return;
        EditText prior = editing; editing = null;
        int slop = android.view.ViewConfiguration.get(prior.getContext()).getScaledTouchSlop();
        if (Math.abs(event.getRawX() - x) > slop || Math.abs(event.getRawY() - y) > slop) return;
        prior.post(() -> {
            if (!prior.isAttachedToWindow()) return;
            View next = prior.getRootView().findFocus();
            if (next instanceof EditText && next != prior) return;
            if (prior.hasFocus()) prior.clearFocus();
            ((InputMethodManager) prior.getContext().getSystemService(android.content.Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(prior.getWindowToken(), 0);
        });
    }
}
