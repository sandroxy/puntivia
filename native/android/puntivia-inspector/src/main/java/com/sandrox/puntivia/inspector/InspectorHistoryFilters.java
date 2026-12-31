package com.sandrox.puntivia.inspector;

import android.view.View;
import android.view.Gravity;
import android.widget.TextView;
import com.sandrox.puntivia.inspector.InspectorHistoryActivity.Span;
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
        {pv_history_range_all, pv_history_range_hour, pv_history_range_day, pv_history_range_today, pv_history_range_week, pv_history_range_five, pv_history_range_thirty},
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
    private LinearLayout calendar;
    private Span span;
    private int revision;
    private final TextView[] quick = new TextView[4];
    private static final int[] RANGES = {5,6,3,-1};
    private int expanded = -1;

    InspectorHistoryFilters(InspectorToolLayout layout, InspectorHistoryQuery query, String selectionLabel) {
        this.selectionLabel = query.request!=null && query.selection!=null && "".equals(query.selection.source)
                ? layout.u.s(pv_request_no_source) : selectionLabel;
        keepSelection = !this.selectionLabel.isEmpty() && query.selection != null;
        this.layout = layout;
        this.query = query;
        selection = indices(query.scope());
        if (query.from!=null && query.until!=null && query.from<query.until)
            span=new Span(query.from,query.until);
    }

    private static int[] indices(InspectorHistoryFilter query) {
        return new int[] {
            query.range == null ? 0 : query.range.ordinal(),
            Math.max(0, Arrays.asList(VALUES[1]).indexOf(query.category)),
            Math.max(0, Arrays.asList(VALUES[2]).indexOf(query.source)),
            Math.max(0, Arrays.asList(VALUES[3]).indexOf(query.outcome))
        };
    }

    static String summary(InspectorViews ui, InspectorHistoryQuery query) {
        return summary(ui,query.scope());
    }
    static String summary(InspectorViews ui, InspectorHistoryFilter query) {
        int[] indices = indices(query);
        List<String> labels = new ArrayList<>();
        if (query.from!=null && query.until!=null && query.from<query.until)
            labels.add(new Span(query.from,query.until).label());
        for (int i = 0; i < indices.length; i++) {
            if (indices[i] > 0) {
                labels.add(ui.s(LABELS[i][indices[i]]));
                if (i==0 && !query.requests && query.from!=null && query.range.duration>0 && query.range.duration<=3_600_000L) {
                    labels.add(InspectorHistoryActivity.date(query.from,"HH:mm:ss")+" – "
                            +InspectorHistoryActivity.date(query.from+query.range.duration,"HH:mm:ss"));
                }
            }
        }
        if(query.request!=null && query.task!=null) labels.add(ui.s(pv_request_task_scope));
        if(query.request!=null && query.focus!=null && "".equals(query.focus.source)) labels.add(ui.s(pv_request_no_source));
        return android.text.TextUtils.join("  ·  ", labels);
    }

    void adjustTime() {
        ObservationDistribution.Focus focus=query.selection;
        if (focus!=null && focus.source==null) {
            long a=query.from==null ? focus.from : Math.max(query.from,focus.from);
            long b=query.until==null ? focus.until : Math.min(query.until,focus.until);
            if (a<b) {
                span=new Span(a,b);
                selection[0]=0;
                keepSelection=false;
            }
        }
        show();
    }
    void show() {
        sheet = new InspectorSheet(layout.u, layout.u.s(query.requests ? pv_history_range : pv_history_filters));
        if (query.requests) {
            sheet.content.addView(options(0));
        } else {
            if (query.home) shortcuts();
            LinearLayout resetGroup = layout.u.column();
            sheet.content.addView(resetGroup);
            layout.command(resetGroup, "historyResetFilter", layout.u.s(pv_history_reset_filter),
                    "", R.drawable.pv_undo, false, () -> {
                        keepSelection = false;
                        span=null;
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
        if(span!=null && calendar!=null) openDates();
    }

    private void shortcuts() {
        InspectorViews ui=layout.u;
        LinearLayout row=ui.row();
        row.setBaselineAligned(false);
        row.setPadding(0,ui.dp(8),0,ui.dp(8));
        sheet.content.addView(row);
        int[] titles={pv_history_quick_five,pv_history_quick_thirty,pv_history_range_today,pv_history_dates};
        for(int i=0;i<quick.length;i++) {
            int range=RANGES[i];
            if(i>0) row.addView(new View(ui.context),layout.lp(6,1));
            TextView button=layout.text(ui.s(titles[i]),13,ui.ink,true);
            button.setMinHeight(ui.dp(44));
            button.setGravity(Gravity.CENTER);
            layout.pad(button,3,0);
            layout.tap(button,range<0 ? "historyDates" : "historyQuick."+range,()->{
                if(range<0) {
                    if(calendar.getVisibility()==View.VISIBLE) expand(-1); else openDates();
                } else {
                    keepSelection=false;
                    span=null;
                    selection[0]=range;
                    expand(-1);
                }
            });
            row.addView(button,new LinearLayout.LayoutParams(0,-2,1));
            quick[i]=button;
        }
        calendar=ui.column();
        sheet.content.addView(calendar);
    }
    private void styleShortcuts() {
        if(calendar==null) return;
        boolean open=calendar.getVisibility()==View.VISIBLE;
        for(int i=0;i<quick.length;i++) {
            boolean on=RANGES[i]<0 ? span!=null : selection[0]==RANGES[i];
            quick[i].setSelected(on);
            if(RANGES[i]<0) {
                android.graphics.drawable.Drawable icon=layout.u.context.getDrawable(open ? R.drawable.pv_up : R.drawable.pv_down).mutate();
                icon.setBounds(0,0,layout.u.dp(14),layout.u.dp(14));
                quick[i].setCompoundDrawables(null,null,icon,null);
            }
            InspectorActionButton.style(quick[i],layout.u,on,false,11,InspectorActionButton.Elevation.NAVIGATION);
        }
    }
    private void openDates() {
        expand(-1);
        int token=revision;
        calendar.setVisibility(View.VISIBLE);
        sheet.tallReading(true);
        styleShortcuts();
        InspectorViews ui=layout.u;
        calendar.addView(layout.text(ui.s(pv_history_loading),14,ui.sub,false));
        boolean filtered=selection[1]+selection[2]+selection[3]>0;
        query.activity(VALUES[1][selection[1]],VALUES[2][selection[2]],VALUES[3][selection[3]],(activity,error)->{
            if(token!=revision || !sheet.dialog.isShowing()) return;
            calendar.removeAllViews();
            if(error!=null) {
                calendar.addView(layout.text(ui.s(pv_history_storage_failed)+" · "+error.getMessage(),14,ui.bad,false));
                return;
            }
            calendar.addView(new InspectorHistoryDates(layout,activity,filtered,span,next->{
                boolean first=span==null;
                span=next;
                selection[0]=0;
                keepSelection=false;
                if(selectedRange!=null) selectedRange.setVisibility(View.GONE);
                reset.setVisibility(View.VISIBLE);
                fields[0].value(next.label());
                if(first) styleShortcuts();
            }));
        });
    }

    private void expand(int index) {
        if (calendar!=null) {
            revision++;
            sheet.tallReading(false);
            calendar.removeAllViews();
            calendar.setVisibility(View.GONE);
            styleShortcuts();
        }
        if (expanded >= 0) slots[expanded].removeAllViews();
        expanded = index;
        boolean active = keepSelection || span!=null;
        if(selectedRange!=null)selectedRange.setVisibility(keepSelection ? View.VISIBLE:View.GONE);
        for (int i = 0; i < TITLES.length; i++) {
            active |= selection[i] != 0;
            fields[i].value(i==0 && span!=null ? span.label() : layout.u.s(LABELS[i][selection[i]]));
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
        return new InspectorChoiceOptions(layout, names, ids, null, field==0 && span!=null ? -1 : selection[field], index -> {
            if (field==0 && span!=null) { keepSelection=false; span=null; }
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
                query.task, query.request, span==null ? null : span.from, span==null ? null : span.until, null, query.requests,
                span!=null ? null : InspectorHistoryFilter.Range.values()[selection[0]]));
        sheet.dialog.dismiss();
    }
}
