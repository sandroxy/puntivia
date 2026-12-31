package com.sandrox.puntivia.inspector;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Content-sized sheets expand only when needed. Reading and dragging share the same surface. */
final class InspectorSheet {
    final Dialog dialog;
    final LinearLayout content;
    private final InspectorViews ui;
    private final Surface panel;
    private final ScrollView scroll;
    private int availableHeight, topInset;
    private Runnable dismissed = () -> {};
    private Runnable dismissRequest;
    private final ColorDrawable shade = new ColorDrawable(0x52000000);
    private boolean closing;
    private final LinearLayout header;
    private final TextView titleView;
    private Runnable readingBack;
    private boolean tallReading;
    private final InspectorNotification notification;

    InspectorSheet(InspectorViews ui, String title) {
        this.ui = ui;
        dialog = new Dialog(ui.context, R.style.PuntiviaInspectorSheetTheme) {
            private final InspectorKeyboardDismissal keyboard = new InspectorKeyboardDismissal();
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                if (closing) return true;
                keyboard.before(event, getCurrentFocus());
                boolean handled = super.dispatchTouchEvent(event);
                keyboard.after(event); return handled;
            }
            @Override public void cancel() {
                if (readingBack != null) readingBack.run();
                else requestDismiss();
            }
        };
        FrameLayout backdrop = new FrameLayout(ui.context) {
            @Override protected void onMeasure(int width, int height) {
                availableHeight = MeasureSpec.getSize(height) - getPaddingBottom();
                super.onMeasure(width, height);
            }
        };
        notification = new InspectorNotification(ui, backdrop);
        panel = new Surface();
        dismissRequest = () -> panel.dismissAnimated();
        backdrop.setOnClickListener(view -> requestDismiss());
        android.graphics.drawable.GradientDrawable background = ui.shape(ui.surface, 28, false);
        float radius = ui.dp(28);
        background.setCornerRadii(new float[]{radius, radius, radius, radius, 0, 0, 0, 0});
        panel.setBackground(background);
        panel.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(16));
        panel.setTag("puntivia.choiceSheet");
        panel.setClipToOutline(true); panel.setClipToPadding(false);
        panel.setClickable(true); panel.setFocusableInTouchMode(true);
        panel.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(view, info);
                info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_DISMISS);
            }
            @Override public boolean performAccessibilityAction(View view, int action, android.os.Bundle args) {
                if (action == AccessibilityNodeInfo.ACTION_DISMISS) { requestDismiss(); return true; }
                return super.performAccessibilityAction(view, action, args);
            }
        });
        FrameLayout handle = new FrameLayout(ui.context);
        handle.setTag("puntivia.sheetHandle");
        handle.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        View grip = new View(ui.context); grip.setBackground(ui.shape(ui.outline, 3, false));
        handle.addView(grip, new FrameLayout.LayoutParams(ui.dp(32), ui.dp(4), Gravity.CENTER));
        panel.addView(handle, new LinearLayout.LayoutParams(-1, ui.dp(28)));
        TextView name = InspectorOptics.title(ui,title,23);
        titleView = name;
        name.setGravity(Gravity.CENTER_VERTICAL); name.setMinHeight(ui.dp(48));
        name.setPadding(0, 0, 0, ui.dp(4));
        name.setTag("puntivia.sheetHeader");
        if (Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
        header = ui.row();
        header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(header, new LinearLayout.LayoutParams(-1, -2));
        content = ui.column(); content.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(4));
        content.setClipChildren(false); content.setClipToPadding(false);
        scroll = new ScrollView(ui.context); scroll.setTag("puntivia.sheetReading");
        scroll.setPadding(0, 0, 0, 0);
        scroll.setClipToPadding(false); scroll.addView(content);
        LinearLayout.LayoutParams reading = new LinearLayout.LayoutParams(-1, -2);
        reading.leftMargin = reading.rightMargin = -ui.dp(20);
        panel.addView(scroll, reading);
        backdrop.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        backdrop.setOnApplyWindowInsetsListener((view, insets) -> {
            int bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                topInset = bars.top;
                int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
                backdrop.setPadding(0, 0, 0, keyboard);
                bottom = keyboard > 0 ? 0 : bars.bottom;
            } else { topInset = insets.getSystemWindowInsetTop(); bottom = insets.getSystemWindowInsetBottom(); }
            panel.setPadding(ui.dp(20), 0, ui.dp(20), bottom + ui.dp(16));
            return insets;
        });
        View.OnAttachStateChangeListener attachment = new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View view) {}
            public void onViewDetachedFromWindow(View view) { dialog.dismiss(); }
        };
        dialog.setOnShowListener(ignored -> ui.root.addOnAttachStateChangeListener(attachment));
        dialog.setOnDismissListener(ignored -> {
            notification.dismiss();
            panel.stopAnimation();
            panel.releaseVelocity();
            ui.root.removeOnAttachStateChangeListener(attachment);
            dismissed.run();
        });
        dialog.setContentView(backdrop);
        dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        // Animate the scrim with the panel. A separate window exit can intercept a fresh
        // touch on the page even after the last visible pixel of the sheet is gone.
        backdrop.setBackground(shade);
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialog.getWindow().setWindowAnimations(0);
        dialog.getWindow().setStatusBarColor(Color.TRANSPARENT);
        dialog.getWindow().setNavigationBarColor(ui.canvas);
        if (Build.VERSION.SDK_INT >= 28) dialog.getWindow().setNavigationBarDividerColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) dialog.getWindow().setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 30) dialog.getWindow().setDecorFitsSystemWindows(false);
        else dialog.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        View decor = dialog.getWindow().getDecorView();
        int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0);
        decor.setSystemUiVisibility(ui.dark ? decor.getSystemUiVisibility() & ~lightBars : decor.getSystemUiVisibility() | lightBars);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    void tallReading(boolean tall) {
        tallReading = tall;
        panel.requestLayout();
    }

    void readingTitle(String title, Runnable back, boolean tall) {
        tallReading = tall;
        readingBack = back;
        titleView.setText(title);
        if (header.getChildAt(0) != titleView) header.removeViewAt(0);
        if (back != null) {
            android.widget.ImageView button = ui.icon(R.drawable.pv_back,ui.ink);
            button.setContentDescription(ui.s(R.string.pv_back));
            button.setTag("puntivia.sheetBack");
            button.setOnClickListener(v -> back.run());
            InspectorActionButton.cardIcon(button,ui);
            LinearLayout.LayoutParams size = ui.square(48);
            size.leftMargin = -ui.dp(10);
            size.rightMargin = ui.dp(4);
            header.addView(button,0,size);
        }
        scroll.scrollTo(0,0);
    }

    int readingOffset() { return scroll.getScrollY(); }
    void restoreReading(int offset) { scroll.post(() -> scroll.scrollTo(0,offset)); }
    void onDismiss(Runnable action) { dismissed = action; }
    void notify(InspectorNotification.Kind kind, String message) {
        notification.show(header, kind, message);
    }
    void onDismissRequest(Runnable action) { dismissRequest = action; }
    void closeReading() { if(!closing) panel.dismissAnimated(); }
    void requestDismiss() { if (!closing) dismissRequest.run(); }
    void doneAction(int title,Runnable done) {
        TextView button=headerAction(ui.s(title),"sheetDone",false,done);
        header.addView(button,new LinearLayout.LayoutParams(-2,ui.dp(48)));
    }
    int readingHeight() { return scroll.getHeight(); }
    void observeReading(Runnable change) {
        scroll.setOnScrollChangeListener((view,x,y,oldX,oldY)->change.run());
    }
    void confirmAction(Runnable confirm) {
        titleView.setTextSize(17); titleView.setGravity(Gravity.CENTER);
        TextView cancel = headerAction(ui.s(R.string.pv_cancel), "sheetCancel", false, dialog::dismiss);
        TextView done = headerAction(ui.s(R.string.pv_confirm), "sheetConfirm", true, confirm);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-2, ui.dp(48)); bounds.rightMargin = ui.dp(12);
        header.addView(cancel, 0, bounds);
        LinearLayout.LayoutParams trailing = new LinearLayout.LayoutParams(-2, ui.dp(48)); trailing.leftMargin = ui.dp(12);
        header.addView(done, trailing);
    }
    private TextView headerAction(String title, String id, boolean primary, Runnable action) {
        TextView button = ui.text(14, ui.accent, true); button.setText(title); button.setGravity(Gravity.CENTER);
        button.setPadding(ui.dp(14), 0, ui.dp(14), 0); button.setTag("puntivia." + id);
        button.setOnClickListener(view -> action.run());
        InspectorActionButton.style(button, ui, primary, false, 10, InspectorActionButton.Elevation.NAVIGATION);
        return button;
    }
    void show() {
        prepareRows(content);
        content.getViewTreeObserver().addOnGlobalLayoutListener(() -> prepareRows(content));
        dialog.show(); dialog.getWindow().setLayout(-1, -1);
    }

    /** Keep text gutters inside row hit areas; only the sheet clips the outer corners. */
    private void prepareRows(View view) {
        boolean row=Boolean.TRUE.equals(view.getTag(R.id.pv_row_surface));
        boolean surface=Boolean.TRUE.equals(view.getTag(R.id.pv_group_surface));
        boolean group=surface||Boolean.TRUE.equals(view.getTag(R.id.pv_row_container));
        boolean divider=Boolean.TRUE.equals(view.getTag(R.id.pv_row_divider));
        if((row||group||divider)&&!Boolean.TRUE.equals(view.getTag(R.id.pv_sheet_prepared))) {
            view.setTag(R.id.pv_sheet_prepared,true);
            if(view.getLayoutParams() instanceof LinearLayout.LayoutParams) {
                LinearLayout.LayoutParams bounds=(LinearLayout.LayoutParams)view.getLayoutParams();
                bounds.leftMargin=bounds.rightMargin=divider?0:-ui.dp(20);
                view.setLayoutParams(bounds);
            }
            if(row||group) view.setPadding(ui.dp(20),view.getPaddingTop(),
                    Boolean.TRUE.equals(view.getTag(R.id.pv_row_accessories)) ? 0 : ui.dp(20),view.getPaddingBottom());
            if(surface){view.setBackgroundColor(ui.surface);view.setClipToOutline(false);}
        }
        if(view instanceof android.view.ViewGroup) {
            android.view.ViewGroup parent=(android.view.ViewGroup)view;
            if(!row){parent.setClipChildren(false);parent.setClipToPadding(false);}
            for(int i=0;i<parent.getChildCount();i++)prepareRows(parent.getChildAt(i));
        }
    }

    private final class Surface extends LinearLayout {
        private final int slop = ViewConfiguration.get(ui.context).getScaledTouchSlop();
        private int compactHeight, expandedHeight, heightOverride = -1;
        private float startX, startY, startHeight;
        private boolean expanded, dragging, startedOnHeader, startedAtTop;
        private VelocityTracker velocity;
        private ValueAnimator animation;

        Surface() { super(ui.context); setOrientation(VERTICAL); }

        @Override protected void onMeasure(int width, int height) {
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int natural = Math.max(ui.dp(180), getMeasuredHeight());
            int maximum = Math.max(ui.dp(180), availableHeight - topInset - ui.dp(12));
            expandedHeight = Math.min(natural, maximum);
            compactHeight = Math.min(expandedHeight, Math.max(ui.dp(180), Math.round(maximum * (tallReading ? .78f : .6f))));
            int target = heightOverride >= 0 ? Math.min(expandedHeight, heightOverride) : expanded ? expandedHeight : compactHeight;
            super.onMeasure(width, MeasureSpec.makeMeasureSpec(target, MeasureSpec.EXACTLY));
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                stopAnimation(); releaseVelocity(); velocity = VelocityTracker.obtain();
                startX = event.getRawX(); startY = event.getRawY(); startHeight = getHeight() - getTranslationY();
                startedOnHeader = event.getY() < scroll.getTop();
                startedAtTop = !scroll.canScrollVertically(-1); dragging = false;
            }
            if (velocity != null) {
                MotionEvent screenEvent = MotionEvent.obtain(event);
                screenEvent.offsetLocation(event.getRawX() - event.getX(), event.getRawY() - event.getY());
                velocity.addMovement(screenEvent); screenEvent.recycle();
            }
            float dy = event.getRawY() - startY;
            if (action == MotionEvent.ACTION_MOVE && !dragging && Math.abs(dy) > slop
                    && Math.abs(dy) > Math.abs(event.getRawX() - startX)
                    && (startedOnHeader || startedAtTop && (dy > 0 || getHeight() < expandedHeight))) {
                dragging = true;
                // Cancel the row press before taking ownership; a drag must never select an option.
                MotionEvent cancel = MotionEvent.obtain(event); cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel); cancel.recycle();
            }
            if (dragging) {
                if (action == MotionEvent.ACTION_MOVE) effectiveHeight(startHeight - dy);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                    velocity.computeCurrentVelocity(1000);
                    float speed = velocity.getYVelocity();
                    float current = getHeight() - getTranslationY();
                    boolean cancel = action == MotionEvent.ACTION_CANCEL;
                    boolean dismiss = !cancel && (getTranslationY() > Math.max(ui.dp(64), compactHeight * .25f)
                            || getTranslationY() > slop && speed > ui.dp(1200));
                    boolean grow = cancel ? expanded : current - speed * .15f > (compactHeight + expandedHeight) / 2f;
                    dragging = false; releaseVelocity();
                    if (dismiss) {
                        requestDismiss();
                        if (!closing && dialog.isShowing()) settle(compactHeight);
                    }
                    else settle(grow ? expandedHeight : compactHeight);
                }
                return true;
            }
            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) releaseVelocity();
            return handled;
        }

        private void effectiveHeight(float value) {
            heightOverride = Math.max(compactHeight, Math.min(expandedHeight, Math.round(value)));
            setTranslationY(Math.max(0, compactHeight - value)); requestLayout();
        }
        void dismissAnimated() {
            if (closing) return;
            closing = true;
            stopAnimation();
            int height = getHeight();
            float remaining = height - getTranslationY();
            if (remaining <= 1) { dialog.dismiss(); return; }
            // Translate at the measured size. Relayout on each frame collapses long lists
            // under the finger, and a slow deceleration leaves an invisible modal tail.
            ValueAnimator movement = ValueAnimator.ofFloat(remaining, 0);
            animation = movement;
            movement.setDuration(Math.round(210 * remaining / height));
            movement.setInterpolator(new android.view.animation.AccelerateInterpolator(.8f));
            movement.addUpdateListener(value -> {
                if (animation != value) return;
                float visible = (float) value.getAnimatedValue();
                shade.setAlpha(Math.round(82 * visible / remaining));
                if (visible <= 1) {
                    animation = null;
                    dialog.dismiss();
                } else setTranslationY(height - visible);
            });
            movement.start();
        }
        private void settle(int target) {
            stopAnimation();
            expanded = target > compactHeight;
            ValueAnimator movement = ValueAnimator.ofFloat(getHeight() - getTranslationY(), target);
            animation = movement; movement.setDuration(260); movement.setInterpolator(new DecelerateInterpolator());
            movement.addUpdateListener(value -> effectiveHeight((float) value.getAnimatedValue()));
            movement.addListener(new AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(Animator value) {
                    if (animation != value) return;
                    animation = null;
                    heightOverride = -1; setTranslationY(0); requestLayout();
                }
            });
            movement.start();
        }
        void stopAnimation() {
            ValueAnimator previous = animation; animation = null;
            if (previous != null) previous.cancel();
        }
        void releaseVelocity() { if (velocity != null) { velocity.recycle(); velocity = null; } }
    }
}
