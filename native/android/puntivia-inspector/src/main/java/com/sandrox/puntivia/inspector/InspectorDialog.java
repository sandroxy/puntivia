package com.sandrox.puntivia.inspector;

import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.LinkedHashMap;
import java.util.Map;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** Centered decisions and short forms share one surface, with scrolling content and fixed actions. */
final class InspectorDialog extends Dialog {
    private final InspectorViews ui;
    private final LinearLayout panel, content;
    private final TextView heading, message;
    private final ActionRow actions;
    private final Map<Integer, Button> buttons = new LinkedHashMap<>();

    InspectorDialog(InspectorViews ui) {
        super(ui.context);
        this.ui = ui;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(false);
        panel = ui.column();
        panel.setTag("puntivia.dialog");
        panel.setBackground(ui.shape(ui.surface, 32, false));
        panel.setPadding(ui.dp(16), ui.dp(22), ui.dp(16), ui.dp(16));
        panel.setFocusableInTouchMode(true);
        heading = ui.text(19, ui.ink, true);
        heading.setPadding(ui.dp(12), 0, ui.dp(12), ui.dp(10));
        heading.setVisibility(View.GONE);
        panel.addView(heading, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (android.os.Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
        content = ui.column();
        content.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        message = ui.text(15, ui.sub, false);
        message.setLineSpacing(ui.dp(3), 1);
        message.setVisibility(View.GONE);
        content.addView(message, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        ScrollView scroll = new ScrollView(ui.context);
        scroll.setFillViewport(false);
        scroll.setClipToPadding(false);
        scroll.addView(content);
        panel.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
        actions = new ActionRow();
        LinearLayout.LayoutParams actionBounds = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        actionBounds.topMargin = ui.dp(20);
        panel.addView(actions, actionBounds);
        setContentView(panel);
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.CENTER);
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        window.setDimAmount(.32f);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    @Override public void setTitle(CharSequence title) {
        super.setTitle(title);
        heading.setText(title);
        heading.setVisibility(title == null || title.length() == 0 ? View.GONE : View.VISIBLE);
        if (android.os.Build.VERSION.SDK_INT >= 28) panel.setAccessibilityPaneTitle(title);
    }
    void setMessage(CharSequence text) {
        message.setText(text);
        message.setVisibility(text == null || text.length() == 0 ? View.GONE : View.VISIBLE);
    }
    void setView(View view) {
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        if (message.getVisibility() == View.VISIBLE) bounds.topMargin = ui.dp(16);
        content.addView(view, bounds);
    }
    void setButton(int which, CharSequence label, boolean destructive, DialogInterface.OnClickListener listener) {
        if (which != BUTTON_NEGATIVE && which != BUTTON_POSITIVE && which != BUTTON_NEUTRAL)
            throw new IllegalArgumentException("Unknown dialog action: " + which);
        Button button = new Button(ui.context);
        button.setText(label);
        button.setId(which == BUTTON_POSITIVE ? android.R.id.button1 : which == BUTTON_NEGATIVE ? android.R.id.button2 : android.R.id.button3);
        button.setTag("puntivia.dialog." + (which == BUTTON_POSITIVE ? "confirm" : which == BUTTON_NEGATIVE ? "cancel" : "neutral"));
        InspectorActionButton.dialog(button, ui, which == BUTTON_POSITIVE, destructive);
        button.setOnClickListener(view -> {
            dismiss();
            if (listener != null) listener.onClick(this, which);
        });
        buttons.put(which, button);
        actions.removeAllViews();
        for (int role : new int[] {BUTTON_NEGATIVE, BUTTON_NEUTRAL, BUTTON_POSITIVE}) {
            Button action = buttons.get(role);
            if (action != null) actions.addView(action);
        }
    }
    Button getButton(int which) { return buttons.get(which); }

    @Override protected void onStart() {
        super.onStart();
        int available = ui.root.getWidth() > 0 ? ui.root.getWidth() : getContext().getResources().getDisplayMetrics().widthPixels;
        getWindow().setLayout(Math.min(ui.dp(360), available - ui.dp(48)), WRAP_CONTENT);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        View focused = getCurrentFocus();
        boolean hideKeyboard = false;
        if ((event.getActionMasked() == MotionEvent.ACTION_DOWN || event.getActionMasked() == MotionEvent.ACTION_OUTSIDE)
                && focused instanceof EditText) {
            Rect inputBounds = new Rect(), actionBounds = new Rect();
            focused.getGlobalVisibleRect(inputBounds);
            actions.getGlobalVisibleRect(actionBounds);
            int x = (int) event.getRawX(), y = (int) event.getRawY();
            hideKeyboard = !inputBounds.contains(x, y) && !actionBounds.contains(x, y);
        }
        boolean handled = super.dispatchTouchEvent(event);
        View current = getCurrentFocus();
        if (hideKeyboard && isShowing() && (!(current instanceof EditText) || current == focused)) {
            focused.clearFocus();
            ((InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE))
                    .hideSoftInputFromWindow(focused.getWindowToken(), 0);
        }
        return handled;
    }

    private final class ActionRow extends LinearLayout {
        ActionRow() { super(ui.context); }
        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int count = getChildCount(), gap = ui.dp(8);
            int slot = count == 0 ? 0 : (MeasureSpec.getSize(widthSpec) - gap * (count - 1)) / count;
            boolean stacked = false;
            for (int i = 0; i < count; i++) {
                Button button = (Button) getChildAt(i);
                if (button.getPaint().measureText(button.getText().toString()) + button.getPaddingLeft() + button.getPaddingRight() > slot)
                    stacked = true;
            }
            setOrientation(stacked ? VERTICAL : HORIZONTAL);
            for (int i = 0; i < count; i++) {
                LayoutParams bounds = new LayoutParams(stacked ? MATCH_PARENT : 0, WRAP_CONTENT, stacked ? 0 : 1);
                if (i > 0) { if (stacked) bounds.topMargin = gap; else bounds.setMarginStart(gap); }
                View action = getChildAt(i);
                LayoutParams old = (LayoutParams) action.getLayoutParams();
                if (old.width != bounds.width || old.height != bounds.height || old.weight != bounds.weight
                        || old.topMargin != bounds.topMargin || old.getMarginStart() != bounds.getMarginStart())
                    action.setLayoutParams(bounds);
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }
}
