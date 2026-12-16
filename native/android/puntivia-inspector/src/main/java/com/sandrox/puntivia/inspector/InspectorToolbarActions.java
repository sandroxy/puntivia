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
    private final List<TextView> destructiveItems = new ArrayList<>();
    String menuTitle;
    private TextView primary;
    private android.widget.FrameLayout primarySlot;
    private android.widget.ProgressBar progress;
    InspectorToolbarActions(InspectorViews ui, LinearLayout bar) { this.ui = ui; this.bar = bar; }
    void clear() { menuTitle = null; primary = null; primarySlot = null; progress = null; secondary.clear(); destructiveItems.clear(); bar.removeAllViews(); }
    TextView add(int label, String id, boolean submission, Runnable action) {
        return add(label, id, submission, 0, action);
    }
    TextView add(int label, String id, boolean submission, int icon, Runnable action) {
        return add(label, id, submission, icon, false, action);
    }
    TextView add(int label, String id, boolean submission, int icon, boolean destructive, Runnable action) {
        TextView button = ui.button(label, id, action);
        button.setMinHeight(ui.dp(48));
        button.setMinWidth(ui.dp(48));
        button.setTextSize(13);
        InspectorActionButton.style(button, ui, submission, destructive, icon == 0 ? 10 : 24, InspectorActionButton.Elevation.NAVIGATION);
        if (destructive) destructiveItems.add(button);
        if (icon != 0) {
            button.setPadding(ui.dp(14), 0, ui.dp(14), 0);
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
    /** Change the role only at a task boundary. Provider updates must not reset a live press. */
    void taskAction(TextView button, boolean running, int start, int stop) {
        String label = ui.s(running ? stop : start);
        if (!label.contentEquals(button.getText())) button.setText(label);
        if (destructiveItems.contains(button) == running) return;
        if (running) destructiveItems.add(button); else destructiveItems.remove(button);
        InspectorActionButton.style(button, ui, !running, running, 10, InspectorActionButton.Elevation.NAVIGATION);
    }
    private void render() {
        bar.removeAllViews();
        if (secondary.size() > (primary == null ? 2 : 1)) {
            TextView more = ui.button(pv_more_actions, "moreActions", this::showMenu);
            more.setContentDescription(ui.s(pv_more_actions));
            more.setText("···");
            more.setMinHeight(ui.dp(48));
            more.setWidth(ui.dp(48));
            more.setPadding(0, 0, 0, 0);
            InspectorActionButton.style(more, ui, false, false, 24, InspectorActionButton.Elevation.NAVIGATION);
            append(more);
        } else for (TextView item : secondary) append(item);
        if (primary != null) {
            if (primary.getParent() instanceof ViewGroup) ((ViewGroup) primary.getParent()).removeView(primary);
            primarySlot = new android.widget.FrameLayout(ui.context);
            primarySlot.setClipChildren(false);
            primarySlot.addView(primary, new android.widget.FrameLayout.LayoutParams(-2, -2));
            progress = new android.widget.ProgressBar(ui.context);
            progress.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(ui.palette.onAccent));
            progress.setVisibility(View.GONE);
            primarySlot.addView(progress, new android.widget.FrameLayout.LayoutParams(ui.dp(20), ui.dp(20), Gravity.CENTER));
            append(primarySlot);
        }
    }
    void loading(boolean loading) {
        if (primary == null || progress == null) return;
        primary.setVisibility(loading ? View.INVISIBLE : View.VISIBLE);
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        primarySlot.setBackground(loading ? ui.shape(ui.accent, primary.getText().length() == 0 ? 24 : 10, false) : null);
        primarySlot.setElevation(loading ? ui.dp(InspectorActionButton.Elevation.NAVIGATION.restingDp) : 0);
        progress.setContentDescription((primary.getText().length() > 0 ? primary.getText() : primary.getContentDescription()) + " · " + ui.s(pv_query_loading));
    }
    private void append(View item) {
        if (item.getParent() instanceof ViewGroup) ((ViewGroup) item.getParent()).removeView(item);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-2, -2);
        bounds.leftMargin = ui.dp(6);
        bar.addView(item, bounds);
    }
    private void showMenu() {
        InspectorSheet sheet = new InspectorSheet(ui, menuTitle == null ? ui.s(pv_more_actions) : menuTitle);
        LinearLayout panel = sheet.content;
        for (TextView item : secondary) {
            TextView row = ui.text(15, ui.ink, true);
            row.setMinHeight(ui.dp(48));
            row.setPadding(ui.dp(14), ui.dp(8), ui.dp(14), ui.dp(8));
            InspectorActionButton.style(row, ui, false, destructiveItems.contains(item), 10, InspectorActionButton.Elevation.NAVIGATION);
            row.setText(item.getText().length() == 0 ? item.getContentDescription() : item.getText());
            row.setTag(item.getTag());
            row.setEnabled(item.isEnabled());
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setOnClickListener(ignored -> { sheet.dialog.dismiss(); item.performClick(); });
            LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
            if (panel.getChildCount() > 0) bounds.topMargin = ui.dp(destructiveItems.contains(item) ? 16 : 10);
            panel.addView(row, bounds);
        }
        sheet.show();
    }
}
