package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;

/** Native labels, touch targets and a static selected state for the non-optical draw path. */
class InspectorDock extends LinearLayout implements AutoCloseable {
    private final Drawable highlight;
    private int selected = -1;

    InspectorDock(InspectorViews ui) {
        super(ui.context);
        setTag("puntivia.dock");
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        int inset = ui.dp(4);
        setPadding(inset, inset, inset, inset);
        setBackground(ui.shape(ui.dock, 32, false));
        highlight = ui.shape(ui.selectedColor, 28, false);
    }

    void select(int index) {
        if (selected == index) return;
        selected = index;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        View item = getChildAt(selected);
        if (item == null) return;
        highlight.setBounds(item.getLeft(), item.getTop(), item.getRight(), item.getBottom());
        highlight.draw(canvas);
    }

    @Override public void close() {}
}
