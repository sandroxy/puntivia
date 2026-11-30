package com.sandrox.puntivia.inspector;

import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A bounded bottom sheet with a fixed title, close control and independently scrolling content. */
final class InspectorSheet {
    final Dialog dialog;
    final LinearLayout content;
    InspectorSheet(InspectorViews ui, String title) {
        dialog = new Dialog(ui.context);
        int limit = (int) (ui.context.getResources().getDisplayMetrics().heightPixels * .84f);
        LinearLayout panel = new LinearLayout(ui.context) {
            @Override protected void onMeasure(int width, int height) {
                super.onMeasure(width, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST));
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(ui.shape(ui.canvas, 22, false));
        panel.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(12));
        panel.setTag("puntivia.choiceSheet");
        LinearLayout handle = new LinearLayout(ui.context) {
            @Override public boolean performClick() { super.performClick(); return true; }
        };
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        handle.setGravity(Gravity.CENTER);
        View grip = new View(ui.context); grip.setBackground(ui.shape(ui.outline, 3, false));
        handle.addView(grip, new LinearLayout.LayoutParams(ui.dp(32), ui.dp(4)));
        panel.addView(handle, new LinearLayout.LayoutParams(-1, ui.dp(16)));
        LinearLayout header = ui.row();
        TextView name = ui.text(21, ui.ink, true); name.setText(title);
        if (android.os.Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = ui.button(R.string.pv_close, "sheetClose", dialog::dismiss);
        close.setText("×"); close.setTextSize(24); close.setTextColor(ui.ink);
        close.setContentDescription(ui.s(R.string.pv_close));
        close.setBackground(ui.shape(ui.wash, 22, false));
        header.addView(close, ui.square(44));
        panel.addView(header);
        float[] down = {0};
        View.OnTouchListener drag = (view, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) { down[0] = event.getRawY(); return true; }
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                if (event.getRawY() - down[0] > ui.dp(64)) dialog.dismiss();
                view.performClick(); return true;
            }
            return true;
        };
        handle.setOnTouchListener(drag);
        content = ui.column(); content.setPadding(0, ui.dp(12), 0, ui.dp(12));
        ScrollView scroll = new ScrollView(ui.context); scroll.setClipToPadding(false); scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, -2));
        panel.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom = insets.getSystemWindowInsetBottom();
            view.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), Math.max(ui.dp(12), bottom));
            return insets;
        });
        View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) {}
            public void onViewDetachedFromWindow(View view) { dialog.dismiss(); }
        };
        dialog.setOnShowListener(ignored -> ui.root.addOnAttachStateChangeListener(attachment));
        dialog.setOnDismissListener(ignored -> ui.root.removeOnAttachStateChangeListener(attachment));
        dialog.setContentView(panel);
        dialog.setCanceledOnTouchOutside(true);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        dialog.getWindow().setGravity(Gravity.BOTTOM);
    }
    void show() { dialog.show(); dialog.getWindow().setLayout(-1, -2); }
}
