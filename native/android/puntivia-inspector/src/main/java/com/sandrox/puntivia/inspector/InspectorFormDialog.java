package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;

/** Dialog editors follow the same outside-tap keyboard behavior as full-page forms. */
final class InspectorFormDialog extends AlertDialog {
    InspectorFormDialog(Context context) { super(context); }
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        View focused = getCurrentFocus();
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN && focused instanceof EditText) {
            Rect bounds = new Rect(); focused.getGlobalVisibleRect(bounds);
            if (!bounds.contains((int) event.getRawX(), (int) event.getRawY())) {
                focused.clearFocus();
                ((InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(focused.getWindowToken(), 0);
            }
        }
        return super.dispatchTouchEvent(event);
    }
}
