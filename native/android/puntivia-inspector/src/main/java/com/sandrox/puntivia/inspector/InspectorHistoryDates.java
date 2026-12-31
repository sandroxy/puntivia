package com.sandrox.puntivia.inspector;

import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.InspectorHistoryActivity.*;
import static com.sandrox.puntivia.inspector.InspectorHistoryRail.tint;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Inline calendar and two adjustable endpoints. Only the owning sheet applies the draft. */
final class InspectorHistoryDates extends LinearLayout {
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final InspectorHistoryActivity activity;
    private final boolean filtered, journal;
    private final Consumer<Span> change;
    private final List<LinearLayout> days=new ArrayList<>();
    private final List<InspectorHistoryRail> signals=new ArrayList<>();
    private final LinearLayout editor,steps,axis;
    private final TextView dates,across,count,hint,start,end,unit;
    private final InspectorHistoryRail rail;
    private final TextView[] controls=new TextView[4];
    private static final int[] DELTAS={-60,-1,1,60};
    private Span selected,calendarBounds;
    private Strip strip;
    private boolean extending;
    private Boolean editing;

    InspectorHistoryDates(InspectorToolLayout layout, InspectorHistoryActivity activity, boolean filtered,
                          Span selected, Consumer<Span> change) {
        this(layout,activity,filtered,selected,change,false);
    }

    InspectorHistoryDates(InspectorToolLayout layout, InspectorHistoryActivity activity, boolean filtered,
                          Span selected, Consumer<Span> change, boolean journal) {
        super(layout.u.context);
        this.journal=journal;
        this.ui=layout.u;
        this.layout=layout;
        this.activity=activity;
        this.filtered=filtered;
        this.change=change;
        this.selected=selected;
        setOrientation(VERTICAL);
        editor=ui.column();
        int color=ui.dark ? 0xff89dfc1 : 0xff126b59;
        GradientDrawable background=new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{tint(color,26),tint(color,9)});
        background.setCornerRadius(ui.dp(17));
        editor.setBackground(background);
        editor.setPadding(ui.dp(12),0,ui.dp(12),ui.dp(9));
        addView(editor);
        LinearLayout head=row(editor);
        dates=layout.text("",18,ui.ink,false);
        dates.setTypeface(ui.numericSerif);
        layout.flexible(head,dates);
        head.addView(action(ui.s(pv_history_span_whole),"historyFullDay",()->{
            extending=false; editing=null; showRange(calendarBounds,calendarBounds);
        }));
        across=action(ui.s(pv_history_span_days),"historyAcross",()->{
            editing=null; extending=!extending; update();
        });
        head.addView(across);
        LinearLayout limits=row(editor);
        layout.flexible(limits,start=endpoint(true));
        TextView arrow=layout.text("→",15,ui.sub,true);
        layout.pad(arrow,8,0);
        limits.addView(arrow);
        layout.flexible(limits,end=endpoint(false));
        steps=row(editor);
        for(int i=0;i<DELTAS.length;i++) {
            int minutes=DELTAS[i];
            String label=(minutes>0 ? "+" : "−")+Math.abs(minutes);
            TextView button=action(label,"historyShift."+minutes,()->select(this.selected.adjust(editing,shift(minutes),strip.bounds.unit())));
            controls[i]=button;
            layout.flexible(steps,button);
        }
        steps.addView(unit=layout.text("",12,ui.sub,false));
        rail=new InspectorHistoryRail(ui,null,this::select);
        editor.addView(rail,layout.lp(-1,64));
        axis=row(editor);
        count=layout.text("",14,ui.ink,true);
        count.setGravity(Gravity.CENTER);
        count.setTag("puntivia.historySpanCount");
        count.setPadding(0,ui.dp(12),0,ui.dp(6));
        editor.addView(count);
        hint=layout.text("",12,ui.accent,true);
        hint.setGravity(Gravity.CENTER);
        editor.addView(hint);
        LinearLayout header=row(this);
        header.setPadding(0,ui.dp(12),0,ui.dp(3));
        header.addView(layout.text(ui.s(pv_history_dates_title),12,ui.sub,true),layout.lp(108,-2));
        LinearLayout hours=ui.row();
        layout.flexible(header,hours);
        axis(hours,null);
        TextView totals=layout.text(ui.s(journal ? pv_journal_event_unit : pv_history_day_reports),11,ui.sub,true);
        totals.setGravity(Gravity.END);
        header.addView(totals,layout.lp(50,-2));
        long low=Long.MAX_VALUE,high=Long.MIN_VALUE;
        for(Strip day:activity.days) {
            dayRow(day);
            if(selected!=null && selected.from<day.bounds.until && selected.until>day.bounds.from) {
                low=Math.min(low,day.bounds.from);
                high=Math.max(high,day.bounds.until);
            }
        }
        TextView note=layout.text(ui.s(journal ? pv_journal_range_hint : pv_history_dates_hint),12,ui.sub,false);
        layout.pad(note,0,10);
        addView(note);
        if(filtered) {
            addView(layout.text(ui.s(pv_history_dates_filtered),12,ui.accent,true));
            layout.gap(this,10);
        }
        layout.line(this,0);
        if(selected!=null && low<high) {
            calendarBounds=new Span(Math.min(low,selected.from),Math.max(high,selected.until));
            strip=activity.strip(calendarBounds.context(selected));
            axis(axis,strip.bounds);
        }
        update();
    }

    private LinearLayout row(LinearLayout parent) {
        LinearLayout row=ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBaselineAligned(false);
        parent.addView(row,layout.lp(-1,-2));
        return row;
    }
    private TextView action(String title,String id,Runnable perform) {
        TextView v=layout.text(title,13,ui.accent,true);
        v.setMinHeight(ui.dp(44));
        layout.pad(v,7,0);
        v.setGravity(Gravity.CENTER);
        layout.tap(v,id,perform);
        return v;
    }
    private TextView endpoint(boolean left) {
        TextView v=action("",left ? "historyStart" : "historyEnd",()->{
            extending=false;
            editing=Objects.equals(editing,left) ? null : left;
            update();
        });
        v.setTextSize(19);
        v.setTypeface(ui.numericSerif);
        layout.pad(v,3,0);
        v.setBackground(ui.shape(tint(ui.surface,204),10,false));
        v.setClipToOutline(true);
        return v;
    }
    private void label(TextView v,boolean left) {
        String clock=selected.clock(left);
        String key=ui.s(left ? pv_history_span_from : pv_history_span_until);
        android.text.SpannableString label=new android.text.SpannableString(key+"  "+clock);
        label.setSpan(new android.text.style.RelativeSizeSpan(.65f),0,key.length(),0);
        v.setText(label);
        v.setTextColor(Objects.equals(editing,left) ? ui.accent : ui.ink);
    }
    private void axis(LinearLayout row,Span bounds) {
        row.removeAllViews();
        layout.pad(row,6,0);
        for(int i=0;i<=4;i++) {
            boolean precise=bounds!=null && bounds.unit()<MINUTE;
            if(precise && i%2!=0) continue;
            if(i!=0) layout.flexible(row,new View(ui.context));
            long mark=bounds==null ? 0 : bounds.from+(bounds.until-bounds.from)*i/4;
            boolean laterMidnight=i>0 && mark!=0 && InspectorHistoryFilter.Range.TODAY.start(mark)==mark;
            String label=bounds==null ? String.format(Locale.ROOT,"%02d",i*6)
                    : laterMidnight ? date(mark,"MM/dd") : date(mark,"HH:mm").replaceFirst(":00$","");
            if(precise) label=date(mark,"HH:mm:ss");
            if(i==4 && (bounds==null || laterMidnight)) label="24";
            row.addView(layout.text(label,11,ui.sub,false));
        }
    }
    private void dayRow(Strip day) {
        int i=days.size();
        LinearLayout row=row(this);
        days.add(row);
        row.setMinimumHeight(ui.dp(44));
        long lo=day.bounds.from;
        String number=date(lo,"MM/dd");
        SimpleDateFormat f=new SimpleDateFormat("EEE",getResources().getConfiguration().getLocales().get(0));
        String weekday=i<2 ? ui.s(i==0 ? pv_history_day_today : pv_history_day_yesterday) : f.format(new Date(lo));
        TextView name=layout.text("",16,ui.ink,false);
        layout.pad(name,5,0);
        android.text.SpannableString title=new android.text.SpannableString(number+"  "+weekday);
        title.setSpan(new android.text.style.TypefaceSpan("serif"),0,number.length(),0);
        title.setSpan(new android.text.style.RelativeSizeSpan(.75f),number.length(),title.length(),0);
        name.setText(title);
        row.addView(name,layout.lp(108,-2));
        InspectorHistoryRail signal=new InspectorHistoryRail(ui,day,null);
        signals.add(signal);
        row.addView(signal,new LinearLayout.LayoutParams(0,ui.dp(34),1));
        boolean empty=day.requests+day.reports==0;
        TextView numberOfReports=layout.text(empty ? "—" : String.format(Locale.ROOT,"%,d",day.reports),
                empty ? 12 : 16,empty ? ui.muted : ui.ink,false);
        numberOfReports.setTypeface(ui.numericSerif);
        numberOfReports.setGravity(Gravity.END);
        numberOfReports.setPadding(0,0,ui.dp(4),0);
        row.addView(numberOfReports,layout.lp(50,-2));
        if(empty) {
            name.setTextColor(ui.sub);
            signal.setAlpha(.48f);
        }
        GradientDrawable surface=ui.shape(0,11,false);
        surface.setColor(new ColorStateList(
                new int[][]{{android.R.attr.state_selected},{}},new int[]{tint(ui.accent,23),0}));
        int inset=ui.dp(2);
        row.setBackground(new InsetDrawable(surface,0,inset,0,inset));
        // InsetDrawable also reports padding. Only inset the fill and ripple, never the row contents.
        row.setPadding(0,0,0,0);
        layout.tap(row,"historyDay."+i,()->choose(day));
        row.setContentDescription(title+" "+ui.s(journal ? pv_journal_span : pv_history_span_total,day.requests,day.reports));
    }
    private void choose(Strip day) {
        Span next=day.bounds;
        if(strip!=null) {
            next=day.bounds.selectingDay(calendarBounds,selected,extending);
        }
        boolean opening=strip==null;
        Span days=extending ? next : day.bounds;
        extending=false;
        editing=null;
        showRange(days,next);
        if(opening) {
            editor.setAlpha(0);
            editor.animate().alpha(1).setDuration(200).start();
        }
        editor.post(()->editor.requestRectangleOnScreen(new android.graphics.Rect(0,0,editor.getWidth(),editor.getHeight()),false));
    }
    private void showRange(Span dates,Span selection) {
        calendarBounds=dates;
        strip=activity.strip(dates.context(selection));
        axis(axis,strip.bounds);
        select(selection);
    }
    private long shift(int delta) { return (editing ? selected.from : selected.until)+delta*strip.bounds.unit(); }
    private void select(Span next) {
        selected=next;
        update();
        change.accept(next);
    }
    private void update() {
        editor.setVisibility(strip==null ? GONE : VISIBLE);
        if(strip==null) return;
        String first=date(selected.from,"MM/dd"), last=date(selected.until-1,"MM/dd");
        dates.setText(first.equals(last) ? first : first+" – "+last);
        label(start,true);
        label(end,false);
        steps.setVisibility(editing==null ? GONE : VISIBLE);
        unit.setText(ui.s(strip.bounds.unit()<MINUTE ? pv_history_span_second : pv_history_span_minute));
        if(editing!=null) for(int i=0;i<controls.length;i++) {
            controls[i].setContentDescription(controls[i].getText()+" "+unit.getText());
            long next=shift(DELTAS[i]);
            boolean allowed=next>=strip.bounds.from && next<=strip.bounds.until
                    && (editing ? next<selected.until : next>selected.from);
            controls[i].setEnabled(allowed);
            controls[i].setTextColor(allowed ? ui.accent : ui.disabledInk);
        }
        across.setSelected(extending);
        across.setBackground(ui.shape(tint(ui.accent,extending ? 36 : 0),10,false));
        rail.select(strip,selected);
        Count result=activity.count(selected);
        count.setText(result.reports+result.requests>0 ? ui.s(journal ? pv_journal_span : pv_history_span_total,result.requests,result.reports)
                : ui.s(filtered ? pv_history_span_nomatch : pv_history_span_empty));
        hint.setVisibility(extending || selected.from<activity.earliest ? VISIBLE : GONE);
        hint.setText(ui.s(extending ? pv_history_span_other : pv_history_span_cut));
        for(int i=0;i<days.size();i++) {
            LinearLayout row=days.get(i);
            Strip day=activity.days.get(i);
            boolean active=selected.from<day.bounds.until && selected.until>day.bounds.from;
            if(row.isSelected()!=active) {
                row.setSelected(active);
                ((TextView)row.getChildAt(0)).setTextColor(active ? ui.accent
                        : day.requests+day.reports==0 ? ui.sub : ui.ink);
            }
            signals.get(i).select(day,active ? selected : null);
        }
    }
}
