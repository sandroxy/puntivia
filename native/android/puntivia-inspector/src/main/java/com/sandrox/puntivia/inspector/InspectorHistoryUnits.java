package com.sandrox.puntivia.inspector;

import android.view.*;
import android.widget.*;
import java.util.Locale;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A pair of totals stays in sight when switching between requests and individual reports. */
final class InspectorHistoryUnits extends LinearLayout {
    private final InspectorViews ui;
    private final Unit requests, reports;

    InspectorHistoryUnits(InspectorToolLayout layout, Runnable chooseRequest, Runnable chooseReport) {
        super(layout.u.context);
        ui = layout.u;
        setPadding(0,ui.dp(8),0,0);
        setBaselineAligned(false);
        requests = new Unit(layout,true,chooseRequest);
        reports = new Unit(layout,false,chooseReport);
        layout.flexible(this,requests);
        addView(new View(ui.context),layout.lp(16,1));
        layout.flexible(this,reports);
    }
    void update(InspectorHistoryQuery query) {
        requests.bind(query.byRequest,query.page.reading == null ? 0 : query.page.reading.total);
        reports.bind(!query.byRequest,query.filteredCount());
    }

    private final class Unit extends LinearLayout {
        final TextView title, count;
        Unit(InspectorToolLayout layout, boolean request, Runnable choose) {
            super(layout.u.context);
            setPadding(ui.dp(4),0,ui.dp(4),0);
            setGravity(Gravity.CENTER_VERTICAL);
            setMinimumHeight(ui.dp(48));
            setBaselineAligned(false);
            title = layout.text(ui.s(request ? pv_reading_requests : pv_reading_reports),15,ui.ink,true);
            layout.flexible(this,title);
            count = ui.text(22,ui.ink,false);
            count.setTypeface(ui.numericSerif);
            count.setPadding(ui.dp(6),0,0,0);
            addView(count);
            layout.tap(this,request ? "historyByRequest" : "historyByReport",choose);
        }
        void bind(boolean selected, int n) {
            setSelected(selected);
            int ink = selected ? ui.accent : ui.sub;
            title.setTextColor(ink);
            count.setTextColor(ink);
            count.setText(String.format(Locale.ROOT,"%,d",n));
            setContentDescription(title.getText()+" "+n);
            setBackground(InspectorOptics.rule(selected ? ink : ui.outline,ui.dp(selected ? 2 : 1)));
        }
    }
}
