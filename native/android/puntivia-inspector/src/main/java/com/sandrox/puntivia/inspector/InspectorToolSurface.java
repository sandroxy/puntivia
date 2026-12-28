package com.sandrox.puntivia.inspector;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.ListView;
import android.widget.ListAdapter;
import static android.view.ViewGroup.LayoutParams.*;

/** A tab retains its native views, including focus-independent input and scroll state. */
final class InspectorToolSurface extends LinearLayout {
    final LinearLayout navigation, pinned, content, actions;
    private final View divider;
    final ScrollView scroll;
    final InspectorToolbarActions toolbarActions;
    private final InspectorViews ui;
    private ListView list;
    private InspectorDock choices;
    private boolean changingChoice;

    // A selection rebuilds the form synchronously. Keep the same control attached
    // while replacing its siblings so Fluvetro can finish the release.
    void changeChoice(java.util.function.IntConsumer change, int item) {
        changingChoice = true;
        try { change.accept(item); }
        finally {
            if (changingChoice && choices != null) {
                content.removeView(choices);
                closeChoices();
            }
            changingChoice = false;
        }
    }

    void clearForm() {
        if (!changingChoice || choices == null || choices.getParent() != content) {
            closeChoices();
            content.removeAllViews();
            return;
        }
        for (int i = content.getChildCount() - 1; i >= 0; --i) {
            if (content.getChildAt(i) != choices) content.removeViewAt(i);
        }
    }

    InspectorDock choiceStrip(String tag, int count, boolean wrap) {
        changingChoice = false;
        if (choices != null) {
            if (!wrap && tag.equals(choices.getTag()) && choices.getChildCount() == count) {
                choices.bringToFront();
                return choices;
            }
            content.removeView(choices);
            closeChoices();
        }
        if (!wrap) choices = ui.glassOwner == null ? new InspectorDock(ui) : ui.glassOwner.tasks(ui, count);
        return choices;
    }

    void closeChoices() {
        if (choices != null) choices.close();
        choices = null;
    }

    private int cover;
    static final class ReadingPosition {
        final int row, top;
        ReadingPosition(int row, int top) { this.row = row; this.top = top; }
    }
    InspectorToolSurface(InspectorViews ui) {
        super(ui.context);
        this.ui = ui;
        setOrientation(VERTICAL);
        setFocusableInTouchMode(true);
        navigation = new Navigation(ui);
        navigation.setMinimumHeight(ui.dp(61));
        navigation.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(6));
        addView(navigation);
        divider = new View(ui.context);
        divider.setBackgroundColor(ui.outline);
        addView(divider, new LayoutParams(MATCH_PARENT, ui.dp(1)));
        pinned = ui.column();
        pinned.setPadding(ui.dp(20), 0, ui.dp(20), 0);
        addView(pinned);
        content = ui.column();
        scroll = new ScrollView(ui.context);
        scroll.setFillViewport(true);
        scroll.setTag("puntivia.reading");
        scroll.addView(content);
        addView(scroll, new LayoutParams(MATCH_PARENT, 0, 1));
        actions = ui.row();
        toolbarActions = new InspectorToolbarActions(ui, actions);
        // Button shadows may extend into the gutters; grouped surfaces keep their own outline clipping.
        for (LinearLayout group : new LinearLayout[]{navigation, pinned, content, actions}) {
            group.setClipChildren(false); group.setClipToPadding(false);
        }
    }
    /** Reflow the same controls so draft changes never replace focused buttons. */
    private static final class Navigation extends LinearLayout {
        private final int titleSpace;

        Navigation(InspectorViews ui) {
            super(ui.context);
            titleSpace = ui.dp(48 + 14 + 105);
            setGravity(android.view.Gravity.END | android.view.Gravity.CENTER_VERTICAL);
        }

        @Override protected void onMeasure(int width, int height) {
            if (getChildCount() == 2) {
                int available = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
                View actions = getChildAt(1);
                actions.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED);
                int needed = Math.max(titleSpace, getChildAt(0).getMinimumWidth());
                boolean stack = actions.getMeasuredWidth() > 0 && actions.getMeasuredWidth() + needed > available;
                setOrientation(stack ? VERTICAL : HORIZONTAL);
                LayoutParams title = (LayoutParams) getChildAt(0).getLayoutParams();
                title.width = stack ? MATCH_PARENT : 0;
                title.weight = stack ? 0 : 1;
            }
            super.onMeasure(width, height);
        }
    }

    void showNavigation(boolean shown) {
        navigation.setVisibility(shown ? VISIBLE : GONE);
        divider.setVisibility(shown ? VISIBLE : GONE);
    }
    void readingInset(InspectorViews ui, int cover) {
        this.cover = cover;
        if (list == null) content.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), cover + ui.dp(12));
        else list.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), cover + ui.dp(12));
    }
    /** History uses the platform recycling viewport, never a list nested in a ScrollView. */
    ListView showList(View header, ListAdapter adapter, View footer) {
        ListView list = new ListView(ui.context);
        list.setTag("puntivia.historyList");
        list.setDivider(null); list.setSelector(android.R.color.transparent);
        list.setClipToPadding(false); list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
        list.addHeaderView(header, null, false); list.addFooterView(footer, null, false);
        list.setAdapter(adapter); showList(list);
        return list;
    }
    void showList(ListView retained) {
        if (list != null && list != retained) removeView(list);
        if (retained.getParent() == this) { list = retained; scroll.setVisibility(GONE); readingInset(ui, cover); return; }
        list = retained; scroll.setVisibility(GONE);
        addView(list, indexOfChild(scroll) + 1, new LayoutParams(MATCH_PARENT, 0, 1));
        readingInset(ui, cover);
    }
    void showScroll() {
        if (list == null) return;
        removeView(list); list = null;
        scroll.setVisibility(VISIBLE); readingInset(ui, cover);
    }
    ReadingPosition position() {
        if (list == null) return new ReadingPosition(-1, scroll.getScrollY());
        View first = list.getChildAt(0);
        if (first == null || !first.isLaidOut()) return new ReadingPosition(0, 0);
        return new ReadingPosition(list.getFirstVisiblePosition(), first.getTop() - list.getPaddingTop());
    }
    void restore(ReadingPosition position) {
        if (position == null) return;
        if (list == null) scroll.scrollTo(0, position.row < 0 ? position.top : 0);
        else if (list.isLaidOut()) list.setSelectionFromTop(Math.max(0, position.row), position.top);
        else if (position.row > 0 || position.top != 0) {
            // A hidden tab has not measured its list padding yet. A fresh list already starts
            // at its padded origin; restore an actual reading offset only after first layout.
            list.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View view, int l, int t, int r, int b,
                                                     int oldL, int oldT, int oldR, int oldB) {
                    view.removeOnLayoutChangeListener(this);
                    if (view == list) list.setSelectionFromTop(Math.max(0, position.row), position.top);
                }
            });
        }
    }
}
