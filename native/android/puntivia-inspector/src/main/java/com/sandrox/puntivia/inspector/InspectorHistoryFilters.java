package com.sandrox.puntivia.inspector;

import android.view.View;
import android.widget.LinearLayout;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Filter edits remain local until the sheet's confirmation. */
final class InspectorHistoryFilters {
    private static final String[][] VALUES = {
        {},
        {null, "accepted", "discarded", "error"},
        {null, "gnss", "wifi", "cellular", "network", "offline", "cache", "unknown"},
        {null, "coordinateRejected", "networkCacheReplay", "sampleTimeRepeated", "sampleOutOfOrder"}
    };
    private static final int[] TITLES = {
        pv_history_range, pv_history_filter, pv_history_source_filter, pv_history_reason_filter
    };
    private static final int[][] LABELS = {
        {pv_history_range_all, pv_history_range_hour, pv_history_range_day, pv_history_range_today, pv_history_range_week},
        {pv_history_all, pv_history_accepted, pv_history_discarded, pv_history_error},
        {pv_history_any, pv_gnss, pv_wifi, pv_cellular, pv_track_network_unspecified, pv_offline, pv_cache, pv_unknown},
        {pv_history_any, pv_history_invalid_coordinate, pv_history_cached, pv_history_duplicate, pv_history_out_of_order}
    };
    private final InspectorToolLayout layout;
    private final InspectorHistoryQuery query;
    private final int[] selection;
    private final InspectorToolLayout.Row[] fields = new InspectorToolLayout.Row[TITLES.length];
    private final LinearLayout[] slots = new LinearLayout[TITLES.length];
    private InspectorSheet sheet;
    private View reset, selectedRange;
    private final String selectionLabel;
    private boolean keepSelection;
    private int expanded = -1;

    InspectorHistoryFilters(InspectorToolLayout layout, InspectorHistoryQuery query, String selectionLabel) {
        this.selectionLabel = selectionLabel;
        keepSelection = !selectionLabel.isEmpty() && query.selection != null;
        this.layout = layout;
        this.query = query;
        selection = indices(query);
    }

    private static int[] indices(InspectorHistoryQuery query) {
        return new int[] {
            query.range == null ? 0 : query.range.ordinal(),
            Math.max(0, Arrays.asList(VALUES[1]).indexOf(query.category)),
            Math.max(0, Arrays.asList(VALUES[2]).indexOf(query.sourceFilter)),
            Math.max(0, Arrays.asList(VALUES[3]).indexOf(query.outcome))
        };
    }

    static String summary(InspectorViews ui, InspectorHistoryQuery query) {
        int[] indices = indices(query);
        List<String> labels = new ArrayList<>();
        for (int i = 0; i < indices.length; i++) {
            if (indices[i] > 0) labels.add(ui.s(LABELS[i][indices[i]]));
        }
        return android.text.TextUtils.join("  ·  ", labels);
    }

    void show() {
        sheet = new InspectorSheet(layout.u, layout.u.s(query.requests ? pv_history_range : pv_history_filters));
        if (query.requests) {
            sheet.content.addView(options(0));
        } else {
            LinearLayout resetGroup = layout.u.column();
            sheet.content.addView(resetGroup);
            layout.command(resetGroup, "historyResetFilter", layout.u.s(pv_history_reset_filter),
                    "", R.drawable.pv_undo, false, () -> {
                        keepSelection = false;
                        Arrays.fill(selection, 0);
                        expand(-1);
                    });
            reset = resetGroup;
            if (keepSelection) {
                InspectorToolLayout.Row row = layout.row(sheet.content, "historyClearSelection",
                        layout.u.s(pv_overview_selection), "", R.drawable.pv_input_clear,
                        () -> { keepSelection=false; expand(-1); });
                row.value(selectionLabel);
                selectedRange=row.view;
                selectedRange.setContentDescription(layout.u.s(pv_overview_remove) + " " + selectionLabel);
            }
            LinearLayout conditions = layout.u.column();
            sheet.content.addView(conditions);
            for (int i = 0; i < TITLES.length; i++) {
                int index = i;
                fields[i] = layout.row(conditions, i == 1 ? "historyCategory" : "historyFilter." + i,
                        layout.u.s(TITLES[i]), "", R.drawable.pv_down,
                        () -> expand(expanded == index ? -1 : index));
                slots[i] = layout.u.column();
                conditions.addView(slots[i]);
            }
            expand(-1);
        }
        sheet.confirmAction(this::apply);
        sheet.show();
    }

    private void expand(int index) {
        if (expanded >= 0) slots[expanded].removeAllViews();
        expanded = index;
        boolean active = keepSelection;
        if(selectedRange!=null)selectedRange.setVisibility(keepSelection ? View.VISIBLE:View.GONE);
        for (int i = 0; i < TITLES.length; i++) {
            active |= selection[i] != 0;
            fields[i].value(layout.u.s(LABELS[i][selection[i]]));
            fields[i].icon.setRotation(i == expanded ? 180 : 0);
            fields[i].view.setSelected(i == expanded);
        }
        reset.setVisibility(active ? View.VISIBLE : View.GONE);
        if (index >= 0) {
            slots[index].addView(options(index));
            slots[index].post(() -> {
                if (expanded != index) return;
                View first = slots[index].getChildAt(0);
                first.requestRectangleOnScreen(new android.graphics.Rect(0, -fields[index].view.getHeight(),
                        first.getWidth(), Math.min(layout.u.dp(156), first.getHeight())), false);
            });
        }
    }

    private InspectorChoiceOptions options(int field) {
        String[] names = new String[LABELS[field].length];
        String[] ids = new String[names.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = layout.u.s(LABELS[field][i]);
            ids[i] = field == 1 ? "historyFilter." + (i == 0 ? "all" : VALUES[field][i])
                    : "historyChoice." + field + "." + i;
        }
        return new InspectorChoiceOptions(layout, names, ids, null, selection[field], index -> {
            if ((field == 0 || field == 2) && index != selection[field]) keepSelection = false;
            selection[field] = index;
            if(field==1 && index!=2)selection[3]=0;
            if(field==3 && index!=0)selection[1]=2;
            if (!query.requests) expand(-1);
        });
    }

    private void apply() {
        if (keepSelection) {
            query.focus(VALUES[1][selection[1]], VALUES[3][selection[3]], query.selection);
        } else query.apply(new InspectorHistoryFilter(query.requests ? null : VALUES[1][selection[1]],
                query.requests ? null : VALUES[2][selection[2]], query.requests ? null : VALUES[3][selection[3]],
                query.task, query.request, null, null, null, query.requests,
                InspectorHistoryFilter.Range.values()[selection[0]]));
        sheet.dialog.dismiss();
    }
}
