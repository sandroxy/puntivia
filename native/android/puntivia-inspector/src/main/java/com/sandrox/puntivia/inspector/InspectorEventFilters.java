package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.Consumer;
import com.sandrox.puntivia.inspector.InspectorEventJournal.*;
import com.sandrox.puntivia.inspector.InspectorHistoryFilter.Range;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Edits are local, including the calendar. No restart of the service or change to the history home query. */
final class InspectorEventFilters {
    private static final int[] NAMES={pv_journal_kind_all,pv_journal_kind_failure,pv_journal_kind_shared,
            pv_journal_kind_retry,pv_journal_kind_stale,pv_journal_kind_incomplete,pv_journal_kind_independent};
    private static final int[] TIMES={pv_history_quick_five,pv_history_quick_thirty,pv_history_range_today,pv_history_dates};
    private static final Range[] RANGES={Range.FIVE_MINUTES,Range.HALF_HOUR,Range.TODAY,null};
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorSheet sheet;
    private final InspectorHistoryActivity activity;
    private final TextView[] times=new TextView[4];
    private final LinearLayout calendar,choices;
    private final InspectorInputField search;
    private Filter draft;

    static String summary(InspectorViews ui,Filter f) {
        java.util.List<String> labels=new java.util.ArrayList<>();
        if(f.dates!=null) labels.add(f.dates.label());
        for(int i=0;i<3;i++) if(f.range==RANGES[i]) labels.add(ui.s(TIMES[i]));
        if(f.kind!=Kind.ALL) labels.add(ui.s(NAMES[f.kind.ordinal()]));
        if(!f.search.isEmpty()) labels.add(f.search);
        return String.join(" · ",labels);
    }

    InspectorEventFilters(InspectorToolLayout layout,InspectorHistoryActivity activity,Filter initial,Consumer<Filter> apply) {
        this.layout=layout;
        this.activity=activity;
        ui=layout.u;
        draft=initial.copy();
        sheet=new InspectorSheet(ui,ui.s(pv_journal_filter));
        LinearLayout row=ui.row();
        row.setBaselineAligned(false);
        layout.pad(row,0,8);
        sheet.content.addView(row);
        calendar=ui.column();
        for(int i=0;i<4;i++) {
            int index=i;
            if(i>0) row.addView(new View(ui.context),layout.lp(6,1));
            TextView quick=layout.text(ui.s(TIMES[i]),13,ui.ink,true);
            times[i]=quick;
            layout.pad(quick,3,0);
            quick.setMinHeight(ui.dp(44));
            quick.setGravity(Gravity.CENTER);
            layout.flexible(row,quick);
            layout.tap(quick,i==3 ? "historyDates" : "historyQuick."+RANGES[i].ordinal(),()->{
                if(index==3) dates(calendar.getVisibility()!=View.VISIBLE);
                else {
                    draft.range=draft.range==RANGES[index] ? Range.ALL : RANGES[index];
                    draft.dates=null;
                    dates(false);
                }
            });
        }
        sheet.content.addView(calendar);
        search=new InspectorInputField(ui,ui.s(pv_journal_find),ui.s(pv_journal_find)).search();
        search.edit.setTag("puntivia.journalSearch");
        search.edit.setText(draft.search);
        sheet.content.addView(search);
        choices=ui.column();
        layout.command(sheet.content,"historyResetFilter",ui.s(pv_history_reset_filter),"",R.drawable.pv_undo,false,()->{
            draft=new Filter();
            search.edit.setText("");
            dates(false);
            options();
        });
        sheet.content.addView(choices);
        options();
        sheet.confirmAction(()->{
            draft.search=search.edit.getText().toString().trim();
            sheet.dialog.dismiss();
            apply.accept(draft);
        });
        dates(draft.dates!=null);
        sheet.show();
    }

    private void options() {
        choices.removeAllViews();
        for(Kind kind:Kind.values()) {
            layout.line(choices,0);
            boolean on=kind==draft.kind;
            LinearLayout line=ui.row();
            line.setGravity(Gravity.CENTER_VERTICAL);
            line.setMinimumHeight(ui.dp(46));
            choices.addView(line);
            layout.flexible(line,layout.text(ui.s(NAMES[kind.ordinal()]),14,on ? ui.accent : ui.ink,on));
            if(on) line.addView(ui.icon(R.drawable.pv_check,ui.accent),ui.square(16));
            line.setSelected(on);
            layout.tap(line,"journalKind."+kind.ordinal(),()->{ draft.kind=kind;options(); });
        }
    }
    private void dates(boolean show) {
        calendar.removeAllViews();
        calendar.setVisibility(show ? View.VISIBLE : View.GONE);
        sheet.tallReading(show);
        if(show) calendar.addView(new InspectorHistoryDates(layout,activity,false,draft.dates,span->{
            draft.dates=span;
            draft.range=Range.ALL;
            style();
        },true));
        style();
    }
    private void style() {
        for(int i=0;i<4;i++) {
            boolean on=i==3 ? draft.dates!=null : RANGES[i]==draft.range;
            times[i].setSelected(on);
            if(i==3) {
                android.graphics.drawable.Drawable arrow=ui.context.getDrawable(
                        calendar.getVisibility()==View.VISIBLE ? R.drawable.pv_up : R.drawable.pv_down).mutate();
                arrow.setBounds(0,0,ui.dp(14),ui.dp(14));
                times[i].setCompoundDrawables(null,null,arrow,null);
            }
            InspectorActionButton.style(times[i],ui,on,false,11,InspectorActionButton.Elevation.NAVIGATION);
        }
    }
}
