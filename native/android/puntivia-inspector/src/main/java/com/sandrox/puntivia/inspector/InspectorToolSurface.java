package com.sandrox.puntivia.inspector;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import static android.view.ViewGroup.LayoutParams.*;

/** A tab retains its native views, including focus-independent input and scroll state. */
final class InspectorToolSurface extends LinearLayout {
    final LinearLayout navigation, pinned, content, actions;
    final ScrollView scroll;
    final InspectorToolbarActions toolbarActions;
    InspectorToolSurface(InspectorViews ui) {
        super(ui.context);
        setOrientation(VERTICAL);
        setBackgroundColor(ui.canvas);
        setFocusableInTouchMode(true);
        navigation = ui.row();
        navigation.setMinimumHeight(ui.dp(61));
        navigation.setPadding(ui.dp(16), ui.dp(6), ui.dp(16), ui.dp(6));
        addView(navigation);
        View separator = new View(ui.context);
        separator.setBackgroundColor(ui.outline);
        addView(separator, new LayoutParams(MATCH_PARENT, ui.dp(1)));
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
    }
    void readingInset(InspectorViews ui, int cover) {
        content.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), cover + ui.dp(12));
    }
}
