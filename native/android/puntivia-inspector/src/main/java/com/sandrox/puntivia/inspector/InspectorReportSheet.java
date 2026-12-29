package com.sandrox.puntivia.inspector;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntConsumer;

import static com.sandrox.puntivia.inspector.InspectorTrackReports.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The timeline only inspects retained reports. A seek requires an explicit action on a playable fix. */
final class InspectorReportSheet {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private final InspectorSheet sheet;
    private final InspectorTrack track;
    private final InspectorTrackReports reports;
    private final InspectorHistoryText history;
    private final IntConsumer reveal;
    private final Set<Integer> opened = new HashSet<>();
    private final int etch;
    private Runnable back;
    private Span focus;
    private boolean entire;
    private int focusTitle=pv_track_report_pair;
    private int page;
    private InspectorBackgroundSnapshot task;
    private InspectorBackgroundSnapshot.Period period;
    private String periodTitle;
    private Long highlightedReceipt;

    void returnToPeriods(Runnable action) { back = action; }

    void background(InspectorBackgroundSnapshot task, InspectorBackgroundSnapshot.Period period, String title) {
        this.task = task;
        this.period = period;
        periodTitle = title;
        timeline();
    }

    InspectorReportSheet(PuntiviaInspectorActivity host,InspectorTrack track,InspectorSheet sheet,IntConsumer reveal) {
        this.host = host;
        this.u = host.ui;
        this.history = new InspectorHistoryText(host);
        this.sheet = sheet;
        this.track = track;
        this.reports = track.reports;
        this.reveal = reveal;
        etch = InspectorOptics.etch(u);
    }

    private Span pairSpan(InspectorTrackProfile.Pair pair) {
        return new Span(track.stops.get(pair.end-1).report,track.stops.get(pair.end).report);
    }

    private void selectScope(InspectorTrackAnalysis analysis) {
        if (analysis.singlePoint()) {
            int point = track.stops.get(analysis.point()).report;
            focus = new Span(point,point);
        } else if (analysis.pair() != null) focus = pairSpan(analysis.pair());
    }

    void focusTimeline(InspectorTrackAnalysis analysis) {
        selectScope(analysis);
        timeline();
    }

    void comparison(InspectorTrackAnalysis analysis) {
        sheet.content.removeAllViews();
        sheet.readingTitle(u.s(analysis.detailsTitle()),null,false);
        selectScope(analysis);
        analysis.readings(text -> line(text,15,etch,true),text -> line(text,14,u.ink,false),
                text -> line(text,14,u.sub,false),() -> traceButton(() -> comparison(analysis)));
    }

    void processing(InspectorTrackRules rules,int point) {
        sheet.content.removeAllViews();
        sheet.readingTitle(u.s(pv_track_processing_info),null,true);
        focus=rules.scope(point);
        focusTitle=pv_track_processing_info;
        rules.readings(point,text -> line(text,15,etch,true),text -> line(text,14,u.ink,false),
                text -> line(text,14,u.sub,false),() -> traceButton(() -> processing(rules,point)));
    }

    void vertices(InspectorTrackLine geometry,InspectorTrackProcessing data,int i) {
        sheet.content.removeAllViews();
        focusTitle=pv_track_line_inspect;
        sheet.readingTitle(u.s(focusTitle),null,true);
        InspectorTrackLine.Span span=geometry.spans[i];
        focus=new Span(track.stops.get(span==null ? i : span.start).report,track.stops.get(span==null ? i : span.end).report);
        int state=geometry.source.rank[i]<0 ? pv_track_line_outside : !geometry.kept[i] ? pv_track_line_skipped :
                span==null ? pv_track_line_isolated : pv_track_line_kept;
        line(u.s(pv_track_report_point,i+1)+"   ·   "+u.s(state),15,etch,true);
        line(u.s(track.receiptTimeline ? pv_track_received : pv_track_sampled)+"    "+
                history.date(track.stops.get(i).timeMs,true),14,u.ink,false);
        if (span!=null) line(u.s(pv_track_line_span)+"    "+(span.start+1)+" → "+(span.end+1)+"    ·    "+
                u.s(pv_track_line_omitted,span.skipped),14,u.ink,false);
        line(u.s(pv_track_line_guide),14,u.sub,false);
        traceButton(()->vertices(geometry,data,i));
        line(u.s(pv_track_line_base)+"   ·   "+u.s(geometry.source.processed ? pv_track_line_result : pv_track_line_raw),15,etch,true);
        line(u.s(pv_track_line_tolerance)+"    "+InspectorLineTolerance.decimal(geometry.tolerance)+" m",14,u.ink,false);
        line(u.s(pv_track_line_count)+"    "+geometry.source.count+" → "+geometry.count,14,u.ink,false);
        line(u.s(pv_track_segments)+"    "+geometry.source.sections,14,u.ink,false);
        line(u.s(pv_track_singles)+"    "+(geometry.groups.size()-geometry.source.sections),14,u.ink,false);
        line(u.s(pv_track_line_raw)+"    "+InspectorTrackAnalysis.distance(data.track.distanceMeters)+"    ·    "+
                interval(track.playback.durationMs),14,u.ink,false);
        if (track.receiptTimeline) line(u.s(pv_track_line_receipts),14,u.sub,false);
        line(u.s(pv_track_line_order),14,u.sub,false);
        line(u.s(pv_track_line_repeat),14,u.sub,false);
    }

    private void traceButton(Runnable restore) {
        int count = scope().count();
        TextView action = u.button(pv_track_inspect_reports,"trackReports",() -> {
            int offset = sheet.readingOffset();
            back = () -> {
                entire = false;
                page = 0;
                opened.clear();
                restore.run();
                sheet.restoreReading(offset);
            };
            timeline();
        });
        action.setText(u.s(pv_track_inspect_reports)+"   ·   "+
                (count == 1 ? u.s(pv_track_report_single) : u.s(pv_track_report_count,count)));
        InspectorActionButton.style(action,u,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1,-2);
        bounds.topMargin = u.dp(12);
        sheet.content.addView(action,bounds);
    }

    private Span scope() { return !entire && focus != null ? focus : reports.all; }

    private void turn(int index) {
        page = index;
        highlightedReceipt = null;
        opened.clear();
        timeline();
    }

    void timeline() {
        sheet.content.removeAllViews();
        sheet.readingTitle(u.s(pv_track_reports),back,true);
        Span scope = scope(), slice = scope.page(page);
        LinearLayout top = u.row();
        top.setPadding(0,0,0,u.dp(12));
        String title = scope.count() == 1 ? u.s(pv_track_report_single) : u.s(pv_track_report_range,scope.first,scope.last);
        top.addView(label(title,15,etch,true),weight());
        if (focus != null) {
            TextView change = u.button(pv_track_report_all,"trackReportAll",() -> {
                entire = !entire;
                turn(entire ? (focus.first-1)/PAGE_SIZE : 0);
            });
            change.setText(entire ? u.s(focus.count()==1 ? pv_track_point_selected : focusTitle) : u.s(pv_track_report_all)+" · "+reports.all.count());
            change.setMaxWidth(u.context.getResources().getDisplayMetrics().widthPixels/2);
            change.setTextSize(13);
            change.setMinHeight(u.dp(44));
            InspectorActionButton.style(change,u,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
            top.addView(change);
        }
        if (task == null) {
            sheet.content.addView(top);
        } else {
            TextView caption = label(periodTitle, 13, etch, true);
            caption.setTag("puntivia.backgroundReportScope");
            caption.setFontFeatureSettings("tnum");
            sheet.content.addView(caption);
            if (task.ordered && period.duration() > 0) {
                InspectorBackgroundDistribution strip = InspectorBackgroundDistribution.miniature(
                        u, task, period, true, highlightedReceipt);
                strip.setTag("puntivia.backgroundReportStrip");
                LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1, -2);
                bounds.topMargin = u.dp(8);
                bounds.bottomMargin = u.dp(9);
                sheet.content.addView(strip, bounds);
            }
            if (!task.complete) line(u.s(pv_background_partial_short), 12, u.sub, false);
        }
        LinearLayout stats = u.row();
        stats.setGravity(Gravity.TOP);
        if (focus != null && !entire && focus.count()>1) {
            Interval delta = new Interval(reports.at(focus.first),reports.at(focus.last));
            stat(stats,pv_track_sample_delta,delta.sampled == null ? null : interval(delta.sampled));
            stat(stats,pv_track_receipt_delta,interval(delta.received));
        } else {
            Counts counts = reports.counts(scope);
            stat(stats,pv_history_accepted,String.valueOf(counts.accepted));
            stat(stats,pv_history_discarded,String.valueOf(counts.discarded));
            stat(stats, task == null ? pv_track_report_failure : pv_history_error, String.valueOf(counts.failed));
        }
        stats.setPadding(0,0,0,u.dp(14));
        sheet.content.addView(stats);
        for (int n=slice.first;n<=slice.last;n++) {
            Entry entry = reports.at(n);
            if (entry.sampled==null && entry.networkTime!=null) {
                TextView note = label(u.s(pv_track_report_network_hint),12,u.sub,false);
                note.setPadding(0,0,0,u.dp(12));
                sheet.content.addView(note);
                break;
            }
        }
        divider(sheet.content,0);
        if (scope.count()>PAGE_SIZE) pager("trackReport");
        boolean dates = reports.spansDays(slice,ms -> history.date(ms,false));
        for (Span group : slice.rows(reports)) {
            if (group.count()>1) bundle(group);
            if (group.count()==1 || opened.contains(group.first))
                for (int n=group.first;n<=group.last;n++) row(n,dates);
        }
        line(u.s(task != null && period != task.entire ? pv_background_reports_order : pv_track_report_notice),12,u.sub,false);
        if (scope.count()>PAGE_SIZE) pager("trackReportFooter");
    }

    static String interval(long ms) {
        return (ms < 0 ? "−" : "")+String.format(Locale.ROOT,"%d.%03d s",Math.abs(ms/1000),Math.abs(ms%1000));
    }

    private void stat(LinearLayout row,int name,String value) {
        LinearLayout column = u.column();
        column.addView(label(u.s(name),12,u.sub,false));
        TextView figure = value==null ? label(u.s(pv_track_report_missing),15,u.sub,true) : label(value,23,u.ink,false);
        String key = u.context.getResources().getResourceEntryName(name);
        figure.setTag("puntivia.trackReportMetric." + key.substring("pv_".length()));
        figure.setPadding(0,u.dp(4),u.dp(4),0);
        if (value==null) {
            figure.setMinimumHeight(u.dp(30));
            figure.setGravity(Gravity.CENTER_VERTICAL);
        } else {
            figure.setTypeface(Typeface.SERIF);
            fit(figure,23);
        }
        column.addView(figure,new LinearLayout.LayoutParams(-1,-2));
        row.addView(column,weight());
    }

    private void pager(String id) {
        int pages = (scope().count()+PAGE_SIZE-1)/PAGE_SIZE;
        InspectorPagination nav = new InspectorPagination(u,page,pages,false,id,this::turn);
        nav.setPadding(0,u.dp(10),0,u.dp(8));
        sheet.content.addView(nav);
    }

    private void bundle(Span group) {
        boolean expanded = opened.contains(group.first);
        LinearLayout row = u.row(), info = u.column();
        info.addView(label("#"+group.first+" – "+group.last,14,u.ink,true));
        info.addView(label(host.fmt.historyOutcome(reports.at(group.first).outcome),12,u.sub,false));
        row.addView(info,weight());
        row.addView(label(expanded ? u.s(pv_track_report_collapse) : u.s(pv_track_report_expand,group.count()),13,etch,true));
        row.setPadding(0,u.dp(14),0,u.dp(14));
        u.makeAction(row,"trackReportGroup."+group.first,10,0);
        row.setOnClickListener(v -> {
            int offset = sheet.readingOffset();
            if (expanded) opened.remove(group.first); else opened.add(group.first);
            timeline();
            sheet.restoreReading(offset);
        });
        sheet.content.addView(row);
    }

    private void row(int n,boolean dates) {
        Entry entry = reports.at(n);
        int color = "accepted".equals(entry.category) ? etch : "error".equals(entry.category) ? u.bad : u.sub;
        LinearLayout item = new LinearLayout(u.context) {
            private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            @Override protected void dispatchDraw(Canvas canvas) {
                float x = u.dp(6), y = getChildAt(0).getTop() + getChildAt(0).getHeight()/2f;
                paint.setColor(u.outline);
                paint.setStrokeWidth(Math.max(1,u.dp(1)));
                canvas.drawLine(x,0,x,getHeight(),paint);
                paint.setColor("discarded".equals(entry.category) ? u.surface : color);
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(x,y,u.dp(4),paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setColor(color);
                canvas.drawCircle(x,y,u.dp(4),paint);
                super.dispatchDraw(canvas);
            }
        };
        item.setOrientation(LinearLayout.VERTICAL);
        item.setPadding(u.dp(22),u.dp(14),0,0);
        LinearLayout heading = u.row();
        heading.addView(label("#"+n+"    ",13,u.sub,false));
        String status = reports.stop(n)>=0 ? u.s(pv_track_report_point,reports.stop(n)+1)
                : u.s("accepted".equals(entry.category) ? pv_track_report_alone :
                        "discarded".equals(entry.category) ? pv_history_discarded : pv_track_report_failure);
        heading.addView(label(status,13,color,true),weight());
        heading.addView(u.icon(R.drawable.pv_chevron,u.sub),u.square(16));
        item.addView(heading);
        LinearLayout clocks = u.row();
        clocks.setGravity(Gravity.TOP);
        clocks.setPadding(0,u.dp(6),0,u.dp(6));
        // This textual network clock has no absolute time base. Keep its own label and precision.
        if (entry.sampled==null && entry.networkTime!=null) {
            String day = entry.networkDay();
            clock(clocks,pv_track_report_network,day==null ? entry.networkTime : entry.networkTime.substring(11),
                    dates ? day : null);
        } else clock(clocks,pv_track_report_sample,entry.sampled,dates);
        clock(clocks,pv_track_report_clock,entry.received,dates);
        item.addView(clocks);
        String summary = summary(entry);
        item.addView(label(summary,13,u.sub,false));
        divider(item,14);
        u.makeAction(item,"trackReport."+n,10,0);
        item.setOnClickListener(v -> {
            int offset = sheet.readingOffset();
            new InspectorReportDetail(host,sheet,reports,n,history).show(n,status,summary,color,reports.stop(n),reveal,() -> {
                highlightedReceipt = entry.received;
                timeline();
                sheet.restoreReading(offset);
            });
        });
        sheet.content.addView(item);
    }

    private String summary(Entry entry) {
        if ("error".equals(entry.category))
            return host.fmt.eventName(entry.outcome)+(entry.code == null ? "" : " · "+entry.code);
        String name = "network".equalsIgnoreCase(entry.source) ? u.s(pv_track_network_unspecified) : history.source(entry.source);
        if ("discarded".equals(entry.category))
            return (entry.source==null ? "" : name+"  ·  ")+host.fmt.historyOutcome(entry.outcome);
        return name+(entry.accuracy==null ? "" : String.format(Locale.ROOT,"  ·  ±%.1f m",entry.accuracy));
    }

    private void clock(LinearLayout row,int name,Long ms,boolean dates) {
        clock(row,name,ms==null ? "—" : history.readingTime(ms,true),dates && ms!=null ? history.date(ms,false) : null);
    }

    private void clock(LinearLayout row,int name,String time,String day) {
        LinearLayout column = u.column();
        column.addView(label(u.s(name),11,u.sub,false));
        if (day!=null) column.addView(label(day,12,u.sub,false));
        TextView clock = label(time,15,u.ink,false);
        clock.setPadding(0,u.dp(3),u.dp(4),0);
        clock.setTypeface(Typeface.MONOSPACE);
        if (time.length()<=12) fit(clock,15);
        column.addView(clock,new LinearLayout.LayoutParams(-1,-2));
        row.addView(column,weight());
    }

    private static LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0,-2,1); }
    private void fit(TextView view,int size) {
        view.setMaxLines(1);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            view.setAutoSizeTextTypeUniformWithConfiguration(10,size,1,TypedValue.COMPLEX_UNIT_SP);
    }

    private void divider(LinearLayout column,int top) {
        View line = new View(u.context);
        line.setBackgroundColor(u.outline);
        LinearLayout.LayoutParams bounds = new LinearLayout.LayoutParams(-1,Math.max(1,u.dp(1)));
        bounds.topMargin = u.dp(top);
        column.addView(line,bounds);
    }

    private TextView label(String text,int size,int color,boolean strong) {
        TextView label = u.text(size,color,strong);
        label.setText(text);
        return label;
    }

    private void line(String text,int size,int color,boolean strong) {
        TextView label = label(text,size,color,strong);
        label.setPadding(0,u.dp(10),0,0);
        label.setLineSpacing(u.dp(3),1);
        sheet.content.addView(label,new LinearLayout.LayoutParams(-1,-2));
    }
}
