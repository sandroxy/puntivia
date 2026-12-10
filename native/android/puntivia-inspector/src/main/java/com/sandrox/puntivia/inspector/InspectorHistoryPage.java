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
    private InspectorViews renderedUI;
    private boolean renderedConsent;
    private InspectorHistoryDatabase.Record selected,selectedRequest;
    InspectorHistoryPage(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout){
        this.host=host;this.tools=tools;this.layout=layout;text=new InspectorHistoryText(host);detail=new InspectorHistoryDetail(host,tools,layout);
    }
    private String s(int id){return layout.u.s(id);}
    void suspend(){if(current!=null)current.query.visible=false;}
    void show(){
        suspend();
        renderedConsent=host.runtime.hasConsent();
        if(!renderedConsent){layout.note(s(pv_history_consent));layout.button(layout.page,pv_grant,"historyGrant",0,host::accessAction,false);return;}
        if(tools.page==InspectorTools.Page.HISTORY_RECORD){detail.show(selected);return;}
        if(tools.page==InspectorTools.Page.HISTORY_REQUEST){detail.show(selectedRequest);return;}
        if(tools.page==InspectorTools.Page.HISTORY_EVENTS){detail.events(layout.page,null);return;}
        InspectorHistoryQuery query=tools.historyQuery();
        if(query.task==null&&query.request==null){
            layout.surface.toolbarActions.add(query.requests?pv_history_events:pv_history_diagnostics,query.requests?"historyEvents":"historyDiagnostics",false,
                (query.requests?R.drawable.pv_record_list:R.drawable.pv_pulse),()->tools.open(query.requests?InspectorTools.Page.HISTORY_EVENTS:InspectorTools.Page.HISTORY_DIAGNOSTICS));
            layout.surface.toolbarActions.add(pv_history_manage,"historyManage",false,R.drawable.pv_settings,()->manage(query));
        }
        if(renderedUI!=layout.u){readers.clear();renderedUI=layout.u;}
        current=readers.get(query);
        if(current==null){current=new Reader(query);readers.put(query,current);if(readers.size()>6)readers.remove(readers.keySet().iterator().next());}
        current.query.visible=true;current.query.poll();layout.surface.showList(current.list);current.update();
    }
    void update(){
        if(renderedConsent!=host.runtime.hasConsent()){tools.replace(tools.page);return;}
        if(current!=null && (tools.page==InspectorTools.Page.HISTORY || tools.page==InspectorTools.Page.BACKGROUND_RECORDS || tools.page==InspectorTools.Page.HISTORY_DIAGNOSTICS))current.update();
    }
    private void open(InspectorHistoryDatabase.Record record){
        if(record.isRequest()){selectedRequest=record;tools.open(InspectorTools.Page.HISTORY_REQUEST);}
        else{selected=record;tools.open(InspectorTools.Page.HISTORY_RECORD);}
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
        final TextView count,status,filter;
        final ImageView refresh;
        InspectorHistoryDatabase.Page rendered;
        boolean loading;
        String error,scope;
        int offset;
        Reader(InspectorHistoryQuery query){
            this.query=query;LinearLayout header=layout.u.column();
            if(query.taskTitle!=null){header.addView(layout.text(query.taskTitle,14,layout.u.ink,true));layout.gap(header,12);}
            LinearLayout controls=layout.u.row();controls.setGravity(Gravity.CENTER_VERTICAL);header.addView(controls);
            count=layout.text("",14,layout.u.ink,true);count.setTag("puntivia.historyCount");layout.flexible(controls,count);
            filter=layout.text(s(pv_history_filters),14,layout.u.accent,true);filter.setGravity(Gravity.CENTER);filter.setMinHeight(layout.u.dp(44));filter.setPadding(layout.u.dp(12),0,0,0);
            android.graphics.drawable.Drawable filterIcon=layout.u.context.getDrawable(R.drawable.pv_filter).mutate();filterIcon.setTint(layout.u.accent);filterIcon.setBounds(0,0,layout.u.dp(18),layout.u.dp(18));filter.setCompoundDrawables(null,null,filterIcon,null);filter.setCompoundDrawablePadding(layout.u.dp(6));
            count.setFontFeatureSettings("tnum");filter.setFontFeatureSettings("tnum");
            layout.tap(filter,"historyFilter",()->new InspectorHistoryFilters(layout,query).show());controls.addView(filter);
            LinearLayout update=layout.u.row();update.setGravity(Gravity.CENTER_VERTICAL);header.addView(update,new LinearLayout.LayoutParams(-1,layout.u.dp(52)));
            status=layout.text("",12,layout.u.sub,false);status.setMaxLines(2);layout.flexible(update,status);
            refresh=layout.u.icon(R.drawable.pv_refresh,layout.u.accent);refresh.setPadding(layout.u.dp(12),layout.u.dp(12),layout.u.dp(12),layout.u.dp(12));refresh.setContentDescription(s(pv_history_refresh));
            layout.tap(refresh,"historyRefresh",query::refresh);update.addView(refresh,new LinearLayout.LayoutParams(layout.u.dp(44),layout.u.dp(44)));
            layout.gap(header,8);list=layout.surface.showList(header,adapter,footer);
        }
        void update(){
            count.setText(query.ceiling==null?s(pv_history_loading):String.format(s(pv_history_showing_count),query.filteredCount()));count.setContentDescription(count.getText());
            int active=(query.category==null?0:1)+(query.sourceFilter==null?0:1)+(query.outcome==null?0:1)+(query.from==null&&query.until==null?0:1);
            filter.setText(s(pv_history_filters)+(active>0?" ("+active+")":""));
            status.setText(query.loading?s(pv_history_loading):query.newer>0?String.format(s(pv_history_new_count),query.newer):query.changed?s(pv_history_updates):s(pv_history_snapshot_hint));refresh.setEnabled(!query.loading);
            if(rendered==query.page&&loading==query.loading&&Objects.equals(error,query.error))return;
            String nextScope=query.category+"|"+query.from+"|"+query.sourceFilter+"|"+query.outcome;
            boolean reset=rendered!=null&&(offset!=query.offset||!Objects.equals(scope,nextScope));
            offset=query.offset;scope=nextScope;loading=query.loading;error=query.error;
            if(rendered!=query.page){rendered=query.page;adapter.items=query.page.records;adapter.notifyDataSetChanged();}
            if(reset)list.setSelection(0);
            footer.removeAllViews();layout.gap(footer,12);
            if(error!=null){footer.addView(layout.text(s(pv_history_storage_failed),14,layout.u.bad,true));footer.addView(layout.text(error,12,layout.u.sub,false));}
            if(query.page.records.isEmpty()&&!query.loading&&query.error==null)layout.row(footer,"historyEmpty",s(pv_history_filtered_empty),"",0,null);
            if(!query.page.records.isEmpty())footer.addView(new InspectorPagination(layout,query.offset/50,query.pageCount(),query.loading,"history",query::jump));
        }
    }
    private final class RecordAdapter extends BaseAdapter {
        List<InspectorHistoryDatabase.Record> items=Collections.emptyList();
        public int getCount(){return items.size();}
        public Object getItem(int i){return items.get(i);}
        public long getItemId(int i){return i;}
        public View getView(int i,View reusable,ViewGroup parent){
            RecordRow row=reusable instanceof RecordRow?(RecordRow)reusable:new RecordRow();
            String day=text.date(items.get(i).receivedAtMs,false);
            row.bind(items.get(i),i==0||!day.equals(text.date(items.get(i-1).receivedAtMs,false)),i==items.size()-1||!day.equals(text.date(items.get(i+1).receivedAtMs,false)),i==0);return row;
        }
    }
    private final class RecordRow extends LinearLayout {
        final TextView day,title,subtitle,accuracy;
        final LinearLayout body;
        final View divider;
        InspectorHistoryDatabase.Record record;
        RecordRow(){
            super(layout.u.context);setOrientation(VERTICAL);day=layout.text("",12,layout.u.sub,true);addView(day);
            body=layout.u.row();body.setGravity(Gravity.CENTER_VERTICAL);body.setPadding(layout.u.dp(14),layout.u.dp(14),layout.u.dp(14),layout.u.dp(14));body.setMinimumHeight(layout.u.dp(76));addView(body);
            LinearLayout words=layout.u.column();
            title=layout.text("",16,layout.u.ink,true);words.addView(title);
            subtitle=layout.text("",12,layout.u.sub,false);subtitle.setPadding(0,layout.u.dp(6),0,0);subtitle.setMaxLines(2);subtitle.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(subtitle);layout.flexible(body,words);
            accuracy=layout.text("",13,layout.u.ink,true);title.setFontFeatureSettings("tnum");accuracy.setFontFeatureSettings("tnum");accuracy.setPadding(layout.u.dp(8),0,0,0);body.addView(accuracy);
            ImageView arrow=layout.u.icon(R.drawable.pv_chevron,layout.u.sub);LinearLayout.LayoutParams b=new LinearLayout.LayoutParams(layout.u.dp(12),layout.u.dp(16));b.leftMargin=layout.u.dp(12);body.addView(arrow,b);
            FrameLayout separator=new FrameLayout(layout.u.context);separator.setBackgroundColor(layout.u.surface);divider=separator;
            View rule=new View(layout.u.context);rule.setBackgroundColor(layout.u.outline);rule.setAlpha(.65f);
            FrameLayout.LayoutParams inset=new FrameLayout.LayoutParams(-1,-1);inset.leftMargin=inset.rightMargin=layout.u.dp(14);separator.addView(rule,inset);
            addView(divider,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(layout.u.context.getResources().getDisplayMetrics().density*.5f))));
            layout.tap(body,"",()->open(record));
        }
        void bind(InspectorHistoryDatabase.Record r,boolean first,boolean last,boolean firstPage){
            record=r;day.setVisibility(first?VISIBLE:GONE);day.setText(text.date(r.receivedAtMs,false));day.setPadding(0,firstPage?0:layout.u.dp(18),0,layout.u.dp(8));
            String heading=text.title(r),state=text.status(r);
            android.text.SpannableString headline=new android.text.SpannableString(heading+"  "+state);
            int start=heading.length()+2;
            headline.setSpan(new android.text.style.RelativeSizeSpan(.75f),start,headline.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            headline.setSpan(new android.text.style.ForegroundColorSpan(r.category().equals("error")||r.outcome.equals("failed")?layout.u.bad:layout.u.sub),start,headline.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            title.setText(headline);subtitle.setText(text.subtitle(r));
            String a=r.isRequest()?null:text.accuracy(r);accuracy.setText(a);accuracy.setVisibility(a==null?GONE:VISIBLE);body.setTag("puntivia.historyRecord."+r.id);
            android.graphics.drawable.GradientDrawable background=layout.u.shape(layout.u.surface,0,false);float top=first?layout.u.dp(15):0,bottom=last?layout.u.dp(15):0;
            background.setCornerRadii(new float[]{top,top,top,top,bottom,bottom,bottom,bottom});body.setBackground(background);body.setClipToOutline(true);divider.setVisibility(last?GONE:VISIBLE);
        }
    }
}
