package com.sandrox.puntivia.inspector;

import android.view.*;
import android.widget.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Frozen, independently scoped readers share presentation and bounded storage. */
final class InspectorHistoryPage {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    private final InspectorHistoryDetail detail;
    private final LinkedHashMap<InspectorHistoryQuery,Reader> readers=new LinkedHashMap<>();
    private Reader current;
    private InspectorHistoryEvents journal;
    private InspectorViews renderedUI;
    private boolean renderedConsent;
    static final class Visit {
        final InspectorHistoryDatabase.Record record;
        final InspectorRequestEvidence.Link link;
        List<InspectorRequestEvidence> evidence;
        String snapshot;
        boolean comparing;
        int snapshotPage;
        InspectorSavedHistory saved;
        final InspectorRequestRuns.State runs=new InspectorRequestRuns.State();
        Visit(InspectorHistoryDatabase.Record record, InspectorRequestEvidence.Link link) {
            this.record=record;
            this.link=link;
        }
    }
    Visit visit;
    InspectorHistoryPage(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout){
        this.host=host;this.tools=tools;this.layout=layout;text=new InspectorHistoryText(host);detail=new InspectorHistoryDetail(host,tools,layout);
    }
    private String s(int id){return layout.u.s(id);}
    void suspend(){if(current!=null)current.query.visible=false;}
    void show(){
        suspend();
        renderedConsent=host.runtime.hasConsent();
        if(!renderedConsent){journal=null;layout.note(s(pv_history_consent));layout.button(layout.page,pv_grant,"historyGrant",0,host::accessAction,false);return;}
        if(tools.page==InspectorTools.Page.HISTORY_RECORD || tools.page==InspectorTools.Page.HISTORY_REQUEST){
            detail.show(visit);
            return;
        }
        if(tools.page==InspectorTools.Page.HISTORY_EVENTS) {
            if(journal==null) journal=new InspectorHistoryEvents(tools,layout,text);
            journal.show();
            return;
        }
        if(tools.page==InspectorTools.Page.HISTORY_DIAGNOSTICS || tools.page==InspectorTools.Page.HISTORY) journal=null;
        InspectorHistoryQuery query=tools.historyQuery();
        if(query.task==null&&query.request==null){
            layout.surface.toolbarActions.add(query.requests?pv_history_events:pv_history_diagnostics,query.requests?"historyEvents":"historyDiagnostics",false,
                (query.requests?R.drawable.pv_record_list:R.drawable.pv_pulse),()->tools.open(query.requests?InspectorTools.Page.HISTORY_EVENTS:InspectorTools.Page.HISTORY_DIAGNOSTICS));
            layout.surface.toolbarActions.add(pv_history_manage,"historyManage",false,R.drawable.pv_settings,()->manage(query));
            if(tools.page==InspectorTools.Page.HISTORY) {
                InspectorViews ui=layout.u;
                TextView library=ui.button(pv_library_short,"recordingLibrary",()->tools.open(InspectorTools.Page.RECORDING_LIBRARY));
                library.setMinHeight(ui.dp(48));
                library.setTextSize(14);
                library.setPadding(ui.dp(12),0,ui.dp(12),0);
                library.setContentDescription(s(pv_recording_library));
                android.graphics.drawable.Drawable arrow=ui.context.getDrawable(R.drawable.pv_chevron).mutate();
                arrow.setTint(ui.ink);
                arrow.setBounds(0,0,ui.dp(12),ui.dp(12));
                library.setCompoundDrawables(null,null,arrow,null);
                library.setCompoundDrawablePadding(ui.dp(5));
                InspectorActionButton.style(library,ui,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
                layout.surface.actions.addView(library,0);
            }
        }
        if(renderedUI!=layout.u){readers.clear();renderedUI=layout.u;}
        current=readers.get(query);
        if(current==null){current=new Reader(query);readers.put(query,current);if(readers.size()>6)readers.remove(readers.keySet().iterator().next());}
        query.visible=true;
        if (query.home && query.ceiling==null && !query.loading) query.reload();
        else query.poll();
        layout.surface.showList(current.list);
        current.update();
    }
    void update(){
        if(renderedConsent!=host.runtime.hasConsent()){tools.replace(tools.page);return;}
        if(current!=null && (tools.page==InspectorTools.Page.HISTORY || tools.page==InspectorTools.Page.BACKGROUND_RECORDS || tools.page==InspectorTools.Page.HISTORY_DIAGNOSTICS))current.update();
    }
    private void open(InspectorHistoryDatabase.Record record) {
        if(current!=null) tools.openHistory(record,current.query.link(record));
    }
    private void manage(InspectorHistoryQuery query){
        InspectorSheet sheet=new InspectorSheet(layout.u,s(pv_history_manage));
        TextView note=layout.text(s(query.persistent?pv_history_storage_note:pv_history_storage_memory),14,layout.u.sub,false);note.setPadding(0,layout.u.dp(12),0,layout.u.dp(16));sheet.content.addView(note);
        layout.command(sheet.content,"historyClear",s(pv_history_clear),"",R.drawable.pv_trash,true,()->{
            sheet.dialog.dismiss();InspectorDialog dialog=new InspectorDialog(layout.u);dialog.setTitle(pv_history_clear);dialog.setMessage(s(pv_history_clear_confirm));
            dialog.setButton(android.content.DialogInterface.BUTTON_NEGATIVE,s(pv_cancel),false,null);
            dialog.setButton(android.content.DialogInterface.BUTTON_POSITIVE,s(pv_history_clear),true,(d,w)->query.clear());dialog.show();
        });sheet.show();
    }
    private final class Reader {
        final InspectorHistoryQuery query;
        final ListView list;
        final RecordAdapter adapter=new RecordAdapter();
        final LinearLayout footer=layout.u.column();
        final LinearLayout failure=layout.u.column();
        final TextView count,status,filter,summary;
        final ImageView refresh;
        InspectorObservationChart chart;
        InspectorHistoryUnits units;
        final LinearLayout reading;
        boolean renderedRequests;
        InspectorHistoryDatabase.Page rendered;
        boolean loading;
        String error;
        InspectorHistoryFilter scope;
        int offset;
        Reader(InspectorHistoryQuery query){
            this.query=query;LinearLayout header=layout.u.column();
            if(query.home) header.addView(new InspectorHistoryPins(host,tools,layout),layout.lp(-1,-2));
            if(query.taskTitle!=null){header.addView(layout.text(query.taskTitle,14,layout.u.ink,true));layout.gap(header,12);}
            if(!query.requests && query.task==null && query.request==null){
                chart=new InspectorObservationChart(layout.u,query);
                header.addView(chart,new LinearLayout.LayoutParams(-1,-2));
            }
            LinearLayout controls=layout.u.row();controls.setGravity(Gravity.CENTER_VERTICAL);header.addView(controls);
            reading=layout.u.column();
            layout.flexible(controls,reading);
            count=layout.text("",15,layout.u.ink,true);
            count.setTag("puntivia.historyCount");
            count.setFontFeatureSettings("tnum");
            reading.addView(count,new LinearLayout.LayoutParams(-2,-2));
            status=layout.text("",12,layout.u.sub,false);
            status.setPadding(0,layout.u.dp(3),layout.u.dp(6),0);
            reading.addView(status);
            if (query.home) {
                reading.setMinimumHeight(layout.u.dp(48));
                reading.setGravity(Gravity.CENTER_VERTICAL);
                layout.tap(reading,"historyLatest",() -> {
                    InspectorRequestReading directory=query.page.reading;
                    if(directory!=null && directory.latest!=null) open(directory.latest);
                });
            }
            filter=layout.text(s(query.home ? pv_history_time_filter : query.requests ? pv_history_range : pv_history_filter_action),14,layout.u.ink,true);
            filter.setGravity(Gravity.CENTER);
            filter.setMinHeight(layout.u.dp(48));
            filter.setPadding(layout.u.dp(12),0,layout.u.dp(12),0);
            android.graphics.drawable.Drawable icon=layout.u.context.getDrawable(R.drawable.pv_filter).mutate();
            icon.setBounds(0,0,layout.u.dp(16),layout.u.dp(16));
            filter.setCompoundDrawables(icon,null,null,null);
            filter.setCompoundDrawablePadding(layout.u.dp(6));
            layout.tap(filter,"historyFilter",()->new InspectorHistoryFilters(layout,query,chart==null?"":chart.selectionLabel()).show());
            InspectorActionButton.style(filter,layout.u,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
            controls.addView(filter);
            refresh=layout.u.icon(R.drawable.pv_refresh,layout.u.ink);
            refresh.setPadding(layout.u.dp(14),layout.u.dp(14),layout.u.dp(14),layout.u.dp(14));
            refresh.setContentDescription(s(pv_history_refresh));
            layout.tap(refresh,"historyRefresh",query::refresh);
            InspectorActionButton.style(refresh,layout.u,false,false,24,InspectorActionButton.Elevation.NAVIGATION);
            LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(layout.u.dp(48),layout.u.dp(48));
            bounds.leftMargin=layout.u.dp(8);
            controls.addView(refresh,bounds);
            summary=layout.text("",13,layout.u.ink,true);
            summary.setTag("puntivia.historySummary");
            summary.setPadding(0,layout.u.dp(12),0,0);
            LinearLayout conditions=layout.u.row();
            conditions.setGravity(Gravity.CENTER_VERTICAL);
            conditions.setBaselineAligned(false);
            layout.flexible(conditions,summary);
            adjust=layout.text(s(pv_history_adjust_time),13,layout.u.accent,true);
            adjust.setGravity(Gravity.CENTER);
            adjust.setMinHeight(layout.u.dp(44));
            adjust.setPadding(layout.u.dp(8),layout.u.dp(8),0,0);
            layout.tap(adjust,"historyAdjustTime",()->new InspectorHistoryFilters(layout,query,chart.selectionLabel()).adjustTime());
            adjust.setVisibility(View.GONE);
            conditions.addView(adjust);
            header.addView(conditions);
            if (query.home) {
                units = new InspectorHistoryUnits(layout,() -> choose(true),() -> choose(false));
                header.addView(units);
            }
            header.addView(failure);
            layout.gap(header,16);
            list=layout.surface.showList(header,adapter,footer);
        }
        final TextView adjust;
        void choose(boolean byRequest) {
            if (query.byRequest == byRequest) return;
            query.byRequest=byRequest;
            update();
        }
        void update(){
            String message = query.loading ? s(pv_history_loading)
                    : query.snapshotExpired ? s(pv_overview_expired)
                    : query.newer > 0 ? String.format(s(pv_history_new_count), query.newer)
                    : s(query.changed ? pv_history_updates : pv_history_snapshot_hint);
            if (!message.contentEquals(status.getText())) status.setText(message);
            status.setVisibility(query.ceiling == null ? View.GONE : View.VISIBLE);
            refresh.setEnabled(!query.loading);
            // A metadata poll only changes the status line. Keep the chart and list header in place.
            if (rendered == query.page && renderedRequests == query.byRequest && loading == query.loading && Objects.equals(error,query.error)) return;
            String quantity = query.ceiling == null ? s(pv_history_loading)
                    : String.format(s(pv_history_showing_count), query.filteredCount());
            boolean all = chart != null && query.category == null && query.outcome == null
                    && query.selection == null && query.page.total() > 0;
            String heading = all ? s(pv_logbook_title) : quantity;
            if (query.home) {
                InspectorRequestReading directory=query.page.reading;
                InspectorHistoryDatabase.Record latest=directory==null ? null : directory.latest;
                reading.setClickable(latest!=null);
                reading.setFocusable(latest!=null);
                reading.setTag(latest==null ? null : "puntivia.historyLatest");
                count.setTextColor(latest==null ? layout.u.ink : layout.u.accent);
                if (latest!=null) {
                    boolean today=android.text.format.DateUtils.isToday(latest.receivedAtMs);
                    heading=s(directory.narrowed ? pv_reading_latest_hit : pv_reading_latest)+(today ? "  " : "\n")
                            +(today ? text.readingTime(latest.receivedAtMs,false)
                                    : InspectorHistoryActivity.date(latest.receivedAtMs,"MM/dd HH:mm:ss"));
                    android.graphics.drawable.Drawable arrow=layout.u.context.getDrawable(R.drawable.pv_chevron).mutate();
                    arrow.setBounds(0,0,layout.u.dp(11),layout.u.dp(11));
                    arrow.setTint(layout.u.accent);
                    count.setCompoundDrawables(null,null,arrow,null);
                    count.setCompoundDrawablePadding(layout.u.dp(4));
                    count.setTextSize(14);
                    reading.setContentDescription(heading+" · "+text.date(latest.receivedAtMs,true));
                } else {
                    count.setCompoundDrawables(null,null,null,null);
                    reading.setContentDescription(null);
                    if (query.ceiling!=null) heading=s(pv_logbook_title);
                }
                units.update(query);
            }
            if (!heading.contentEquals(count.getText())) count.setText(heading);
            count.setContentDescription(quantity);
            if (chart != null) chart.renderScope();

            String filters = InspectorHistoryFilters.summary(layout.u,query);
            if (chart != null && query.selection != null) {
                filters = (filters.isEmpty() ? "" : filters + "  ·  ") + chart.selectionLabel();
            }
            if (!filters.contentEquals(summary.getText())) summary.setText(filters);
            summary.setVisibility(filters.isEmpty() ? View.GONE : View.VISIBLE);
            adjust.setVisibility(query.home && query.selection!=null && query.selection.source==null
                    && !query.page.selectionExpired ? View.VISIBLE : View.GONE);
            boolean reset = scope != null && (offset != query.listOffset() && renderedRequests == query.byRequest || !Objects.equals(scope.focus,query.selection)
                    || !Objects.equals(scope.category,query.category) || !Objects.equals(scope.from,query.from)
                    || !Objects.equals(scope.until,query.until) || !Objects.equals(scope.source,query.sourceFilter)
                    || !Objects.equals(scope.outcome,query.outcome));
            offset=query.listOffset();scope=query.scope();loading=query.loading;error=query.error;
            if(rendered!=query.page || renderedRequests!=query.byRequest) {
                rendered=query.page;
                renderedRequests=query.byRequest;
                adapter.directory=query.byRequest ? query.page.reading : null;
                adapter.items=adapter.directory==null ? query.page.records : adapter.directory.rows;
                adapter.notifyDataSetChanged();
            }
            if(reset)list.setSelection(0);
            footer.removeAllViews();layout.gap(footer,12);
            failure.removeAllViews();
            if (error != null) {
                layout.gap(failure,12);
                failure.addView(layout.text(s(pv_history_storage_failed),14,layout.u.bad,true));
                failure.addView(layout.text(error,12,layout.u.sub,false));
            }
            if (adapter.directory!=null && adapter.items.size()<Math.min(50,adapter.directory.total-adapter.directory.offset))
                failure.addView(layout.text(s(pv_reading_no_link),13,layout.u.sub,true));
            else if(adapter.items.isEmpty()&&!query.loading&&query.error==null) {
                int empty = chart!=null && filters.isEmpty() ? pv_history_empty : pv_history_filtered_empty;
                if(adapter.directory!=null && query.filteredCount()>0) empty=pv_reading_none;
                else if(!query.byRequest && query.page.reading!=null && query.page.reading.total>0) empty=pv_reading_replies_empty;
                layout.row(footer,"historyEmpty",s(empty),"",0,null);
            }
            if(!adapter.items.isEmpty()) footer.addView(new InspectorPagination(layout,query.listOffset()/50,query.pageCount(),query.loading,"history",query::jump));
        }
    }
    private final class RecordAdapter extends BaseAdapter {
        InspectorRequestReading directory;
        public int getViewTypeCount(){return 2;}
        public int getItemViewType(int position){return directory==null?0:1;}
        List<InspectorHistoryDatabase.Record> items=Collections.emptyList();
        public int getCount(){return items.size();}
        public Object getItem(int i){return items.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View reusable,ViewGroup parent){
            RecordRow row=reusable instanceof RecordRow && (((RecordRow)reusable).entry!=null)==(directory!=null)
                    ? (RecordRow)reusable : new RecordRow(directory!=null);
            String day=text.date(items.get(i).receivedAtMs,false);
            boolean first = i == 0 || !day.equals(text.date(items.get(i-1).receivedAtMs, false));
            boolean last = i == items.size()-1 || !day.equals(text.date(items.get(i+1).receivedAtMs, false));
            long second = items.get(i).receivedAtMs / 1000;
            boolean sameSecond = !first && items.get(i-1).receivedAtMs / 1000 == second
                    || !last && items.get(i+1).receivedAtMs / 1000 == second;
            row.bind(items.get(i), directory, first ? day : null, last, i == 0, sameSecond);
            return row;
        }
    }
    private final class RecordRow extends LinearLayout {
        private TextView day;
        private LinearLayout dayHeading;
        final InspectorLogEntry body;
        final InspectorRequestEntry entry;
        InspectorHistoryDatabase.Record record;
        RecordRow(boolean request) {
            super(layout.u.context);
            setOrientation(VERTICAL);
            body = request ? null : new InspectorLogEntry(layout);
            entry = request ? new InspectorRequestEntry(layout) : null;
            View target = request ? entry : body;
            addView(target, new LayoutParams(-1,-2));
            layout.tap(target,"",() -> open(record));
        }
        void bind(InspectorHistoryDatabase.Record r,InspectorRequestReading directory,String heading,boolean last,boolean firstPage,boolean sameSecond) {
            record = r;
            boolean first = heading != null;
            if (first) {
                // Most visible records share a day. Inflate the heading only for
                // rows that actually cross a day boundary, then reuse it.
                if (dayHeading == null) {
                    day = layout.text(heading, 21, layout.u.ink, false);
                    day.setTypeface(layout.u.numericSerif);
                    dayHeading = layout.u.sectionHeading(day, false);
                    addView(dayHeading, 0, new LayoutParams(-1, -2));
                } else {
                    dayHeading.setVisibility(VISIBLE);
                    day.setText(heading);
                }
                dayHeading.setPadding(0,firstPage ? 0 : layout.u.dp(18),0,layout.u.dp(8));
            } else if (dayHeading != null) {
                dayHeading.setVisibility(GONE);
            }
            if (entry!=null) {
                entry.bind(text,directory.cards.get(r.id),directory.narrowed ? directory.matches.getOrDefault(r.id,0) : null,sameSecond,last,
                        directory.from,directory.until);
                return;
            }
            String time = text.readingTime(r.receivedAtMs, sameSecond);
            String delivered = r.fields.get("deliveredCount");
            String reading = !r.isRequest() ? text.accuracy(r)
                    : delivered == null ? null : String.format(s(pv_history_fixes),delivered);
            body.bind(r,first,last,time,text.status(r),text.summary(r),reading);
        }
    }
}
