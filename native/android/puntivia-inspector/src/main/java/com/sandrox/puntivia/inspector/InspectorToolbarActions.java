package com.sandrox.puntivia.inspector;

import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Submission stays visible; overflow preserves the order, identity and enabled state of other actions. */
final class InspectorToolbarActions {
    private final InspectorViews ui;
    private final LinearLayout bar;
    private final List<TextView> secondary = new ArrayList<>();
    private TextView primary;
    InspectorToolbarActions(InspectorViews ui, LinearLayout bar) { this.ui = ui; this.bar = bar; }
    void clear() { primary = null; secondary.clear(); bar.removeAllViews(); }
    TextView add(int label, String id, boolean submission, Runnable action) {
        return add(label, id, submission, 0, action);
    }
    TextView add(int label, String id, boolean submission, int icon, Runnable action) {
        TextView button = ui.button(label, id, action);
        button.setMinHeight(ui.dp(44));
        button.setMinWidth(ui.dp(44));
        button.setTextSize(14);
        button.setTextColor(new android.content.res.ColorStateList(
                new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
                new int[]{ui.muted, submission ? ui.canvas : ui.ink}));
        android.graphics.drawable.StateListDrawable backgrounds = new android.graphics.drawable.StateListDrawable();
        backgrounds.addState(new int[]{-android.R.attr.state_enabled}, ui.shape(ui.wash, 22, false));
        backgrounds.addState(new int[]{}, ui.shape(submission ? ui.ink : ui.wash, 22, false));
        button.setBackground(backgrounds);
        if (icon != 0) {
            android.graphics.drawable.Drawable drawing = ui.context.getDrawable(icon).mutate();
            drawing.setTintList(button.getTextColors()); drawing.setBounds(0, 0, ui.dp(20), ui.dp(20));
            button.setText(""); button.setContentDescription(ui.s(label));
            if (android.os.Build.VERSION.SDK_INT >= 26) button.setTooltipText(ui.s(label));
            button.setCompoundDrawablesRelative(drawing, null, null, null);
        }
        if (submission) primary = button; else secondary.add(button);
        render();
        return button;
    }
    private void render() {
        bar.removeAllViews();
        if (secondary.size() > (primary == null ? 2 : 1)) {
            TextView more = ui.button(pv_more_actions, "moreActions", this::showMenu);
            more.setContentDescription(ui.s(pv_more_actions));
            more.setText("···");
            more.setMinHeight(ui.dp(44));
            more.setTextColor(ui.ink);
            more.setBackground(ui.shape(ui.wash, 22, false));
            append(more);
        } else for (TextView item : secondary) append(item);
        if (primary != null) append(primary);
    }
    private void append(View item) {
        if (item.getParent() instanceof ViewGroup) ((ViewGroup) item.getParent()).removeView(item);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-2, -2);
        bounds.leftMargin = ui.dp(6);
        bar.addView(item, bounds);
    }
    private void showMenu() {
        InspectorSheet sheet = new InspectorSheet(ui, ui.s(pv_more_actions));
        LinearLayout panel = sheet.content;
        for (TextView item : secondary) {
            TextView row = ui.text(15, ui.ink, true);
            row.setMinHeight(ui.dp(48));
            row.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
            row.setBackground(ui.shape(ui.surface, 12, true));
            row.setText(item.getText().length() == 0 ? item.getContentDescription() : item.getText());
            row.setTag(item.getTag());
            row.setEnabled(item.isEnabled());
            row.setAlpha(item.isEnabled() ? 1f : .45f);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setOnClickListener(ignored -> { sheet.dialog.dismiss(); item.performClick(); });
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
            bounds.bottomMargin = ui.dp(6);
            panel.addView(row, bounds);
        }
        sheet.show();
    }
}
