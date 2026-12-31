package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Shared directory and save preview. Only the right side is text; the left never invents a route. */
final class InspectorArchiveEntry extends LinearLayout {
    private final InspectorViews ui;
    private final InspectorHistoryText text;
    private final TextView kind,title,when,facts,aside;
    private final boolean navigable;
    private final InspectorArchiveMark mark;
    private final int used,skip;

    void pinned(boolean value) { InspectorArchivePin.indicate(kind,ui,value); }

    InspectorArchiveEntry(InspectorToolLayout layout, InspectorHistoryText text, boolean navigable) {
        super(layout.u.context);
        ui=layout.u;
        this.text=text;
        this.navigable=navigable;
        used=ui.dark ? 0xff89dfc1 : 0xff126b59;
        skip=ui.dark ? 0xfff3b377 : 0xff914807;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int v=ui.dp(navigable ? 16 : 4);
        setPadding(0,v,0,v);
        android.content.res.Configuration config=getResources().getConfiguration();
        boolean compact=config.fontScale>1.05 || config.screenWidthDp<365;
        mark=new InspectorArchiveMark(ui);
        LayoutParams box=layout.lp(compact ? 76 : 94,78);
        box.rightMargin=ui.dp(compact ? 10 : 15);
        addView(mark,box);
        LinearLayout column=ui.column(), label=ui.row();
        layout.flexible(this,column);
        kind=layout.text("",12,ui.ink,true);
        kind.setLetterSpacing(0.045f);
        layout.flexible(label,kind);
        aside=layout.text("",12,ui.sub,true);
        aside.setFontFeatureSettings("tnum");
        aside.setPadding(ui.dp(6),0,navigable ? ui.dp(6) : 0,0);
        label.addView(aside);
        if(navigable) {
            ImageView arrow=ui.icon(R.drawable.pv_chevron,ui.sub);
            arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.addView(arrow,layout.lp(14,14));
        }
        column.addView(label);
        title=layout.text("",17,ui.ink,true);
        if(navigable) {
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
        }
        when=layout.text("",12,ui.sub,false);
        facts=layout.text("",13,ui.ink,true);
        for(TextView line:new TextView[]{title,when,facts}) {
            layout.gap(column,5);
            line.setFontFeatureSettings("tnum");
            column.addView(line);
        }
    }

    void show(InspectorSavedHistory.Summary s,long start,String name) { show(s,start,name,null); }

    void show(InspectorSavedHistory.Summary s,long start,String name,String match) {
        boolean failed="error".equals(s.category) || "failed".equals(s.outcome);
        kind.setTextColor(failed ? ui.bad : InspectorOptics.etch(ui));
        kind.setText(s.request ? pv_archive_request : pv_archive_receipt);
        title.setText(name==null ? InspectorArchiveSearch.caption(s,text.host.fmt) : name);
        String span=text.readingTime(start,true);
        if(s.request) {
            boolean precise=s.end!=null && start/1000==s.end/1000;
            span=text.readingTime(start,precise);
            if(s.end==null) span+=" · "+ui.s(s.ongoing ? pv_archive_open_at_save : pv_archive_missing_end);
            else {
                String day=text.date(s.end,false);
                span+=" – "+(day.equals(text.date(start,false)) ? "" : day.substring(Math.max(0,day.length()-5))+" ")
                        +text.readingTime(s.end,precise);
            }
        }
        when.setText(span);
        facts.setTextColor(failed ? ui.bad : ui.ink);
        boolean split=s.request && s.skipped>0 && s.skipped>=s.used;
        aside.setText(navigable ? split ? count(s) : "" : text.date(start,false));
        aside.setVisibility(navigable && !split ? GONE : VISIBLE);
        facts.setText(split ? distribution(s) : details(s,name));
        if(match!=null && !title.getText().toString().contains(match) && !facts.getText().toString().contains(match)) {
            android.text.SpannableStringBuilder value=new android.text.SpannableStringBuilder(facts.getText());
            add(value,match,InspectorOptics.etch(ui));
            facts.setText(value);
        }
        mark.display(s,failed);
    }

    private String count(InspectorSavedHistory.Summary s) {
        return ui.s(s.count==1 ? pv_archive_one_count : pv_archive_count,s.count);
    }

    private CharSequence distribution(InspectorSavedHistory.Summary s) {
        android.text.SpannableStringBuilder result=new android.text.SpannableStringBuilder();
        add(result,ui.s(pv_archive_used,s.used),used);
        add(result,ui.s(pv_archive_skip,s.skipped),skip);
        int errors=s.count-s.used-s.skipped;
        if(errors>0) add(result,ui.s(pv_archive_error,errors),ui.bad);
        if(!navigable) result.append("\n").append(count(s));
        return result;
    }
    private static void add(android.text.SpannableStringBuilder text,String value,int color) {
        if(text.length()>0) text.append("    ");
        text.append(value,new android.text.style.ForegroundColorSpan(color),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private String details(InspectorSavedHistory.Summary s,String name) {
        if(!s.request) {
            boolean accepted=s.category.equals("accepted");
            String state=ui.s(accepted ? pv_history_accepted : s.category.equals("discarded") ? pv_history_discarded : pv_history_error);
            return s.source!=null && (name!=null || !accepted) ? state+" · "+text.source(s.source) : state;
        }
        if(s.count==0) return ui.s(s.total!=null && s.total==0 ? pv_archive_no_reports : pv_archive_no_details);
        List<String> labels=new ArrayList<>();
        labels.add(count(s));
        if(s.same) labels.add(ui.s(pv_reading_same));
        if(s.skipped>0) labels.add(ui.s(pv_archive_skip,s.skipped));
        int errors=s.count-s.used-s.skipped;
        if(errors>0) labels.add(ui.s(pv_archive_error,errors));
        if(labels.size()==1 && s.count==1 && s.source!=null) labels.add(text.source(s.source));
        return TextUtils.join(" · ",labels);
    }
}
