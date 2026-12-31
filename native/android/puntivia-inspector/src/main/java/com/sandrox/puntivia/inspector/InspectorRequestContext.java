package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.List;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A receipt links only to the requests that observed it. A request retains its full spatial trace. */
final class InspectorRequestContext {
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorHistoryText text;
    private final InspectorViews ui;
    private final int blue;

    InspectorRequestContext(InspectorTools tools, InspectorToolLayout layout, InspectorHistoryText text) {
        this.tools=tools;
        this.layout=layout;
        this.text=text;
        ui=layout.u;
        blue=InspectorRequestDistribution.blue(ui);
    }

    void request(LinearLayout slot, InspectorRequestEvidence evidence,boolean animate) {
        int count=evidence.total.count();
        LinearLayout face=layout.panel(slot);
        layout.readingFace(face);
        layout.gap(face,4);
        LinearLayout top=ui.row(), words=ui.column();
        top.setGravity(Gravity.CENTER_VERTICAL);
        face.addView(top);
        layout.flexible(top,words);
        words.addView(layout.text(text.summary(evidence.request),14,ui.ink,true));
        layout.gap(words,4);
        if(count>0) {
            LinearLayout row=ui.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView n=layout.text(Integer.toString(count),42,ui.ink,false);
            n.setTypeface(ui.numericSerif);
            row.addView(n);
            TextView label=layout.text(ui.s(count==1 ? pv_request_kept_one : pv_request_kept),13,ui.sub,false);
            label.setPadding(ui.dp(8),ui.dp(12),0,0);
            layout.flexible(row,label);
            words.addView(row);
        } else {
            int message="0".equals(evidence.request.fields.get("callbackCount")) ? pv_request_no_reports : pv_reading_no_detail;
            words.addView(layout.text(ui.s(message),15,ui.ink,true));
            layout.gap(words,8);
        }
        if(evidence.card.samePosition) words.addView(layout.text(ui.s(pv_reading_same),12,ui.sub,false));
        if(evidence.card.preview.points()>1) {
            InspectorRecordingMarks marks=new InspectorRecordingMarks(ui,false);
            marks.display(evidence.card.preview);
            top.addView(marks,layout.lp(114,86));
        }
        if(count>0) {
            if(evidence.hasDistribution()) {
                face.addView(new InspectorRequestDistribution(ui,evidence,false,animate),new LinearLayout.LayoutParams(-1,ui.dp(78)));
                LinearLayout axis=ui.row();
                boolean dates=!text.date(evidence.start,false).equals(text.date(evidence.end,false));
                boolean precise=evidence.end-evidence.start<1000;
                String first=dates ? InspectorHistoryActivity.date(evidence.start,"MM/dd HH:mm:ss") : text.readingTime(evidence.start,precise);
                String last=dates ? InspectorHistoryActivity.date(evidence.end,"MM/dd HH:mm:ss") : text.readingTime(evidence.end,precise);
                layout.flexible(axis,layout.text(first,11,ui.sub,true));
                axis.addView(layout.text(last,11,ui.sub,true));
                face.addView(axis);
            }
            SpannableStringBuilder labels=new SpannableStringBuilder();
            label(labels,evidence.total.used,pv_reading_used,ui.dark ? 0xff89dfc1 : 0xff126b59);
            label(labels,evidence.total.skipped,pv_reading_skipped,ui.dark ? 0xfff3b377 : 0xff914807);
            label(labels,evidence.total.errors,pv_reading_error,ui.dark ? 0xffff9084 : 0xffa12f31);
            TextView totals=layout.text("",13,ui.ink,true);
            totals.setText(labels);
            layout.pad(totals,0,12);
            face.addView(totals);
        }
        if(evidence.link.anchor==null && evidence.onlyTime!=null) {
            face.addView(layout.text(ui.s(pv_request_receipt_time)+" · "+text.readingTime(evidence.onlyTime,true),13,ui.sub,true));
            layout.gap(face,10);
        }
        if(evidence.link.anchor!=null) {
            String message=evidence.focus==null ? ui.s(pv_request_anchor_lost)
                    : ui.s(pv_request_anchor)+" · "+text.readingTime(evidence.anchorTime,true);
            face.addView(layout.text(message,13,blue,true));
            layout.gap(face,10);
        }
        if(evidence.link.narrowed()) action(face,evidence,true);
        action(face,evidence,false);
    }

    private void label(SpannableStringBuilder out,int count,int name,int ink) {
        if(count==0)return;
        if(out.length()>0)out.append("    ");
        int from=out.length();
        out.append(String.format(ui.s(name),count));
        out.setSpan(new ForegroundColorSpan(ink),from,out.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void action(LinearLayout face,InspectorRequestEvidence evidence,boolean matching) {
        int amount=matching ? evidence.hits.count() : evidence.total.count();
        String hint=matching ? InspectorHistoryFilters.summary(ui,evidence.link.reports(evidence.request.id,true)) : "";
        InspectorToolLayout.Row row=layout.row(face,matching ? "historyRequestMatches" : "historyRequestSamples",
                ui.s(matching ? pv_request_hits : pv_request_all_reports),hint,amount>0 ? R.drawable.pv_chevron : 0,0,
                amount==0 ? null : () -> tools.openRequestHistory(evidence,matching));
        int color=amount==0 ? ui.sub : matching ? blue : ui.ink;
        row.view.setEnabled(amount>0);
        row.name.setTextColor(color);
        row.hint.setTextSize(12);
        row.value.setTypeface(ui.numericSerif);
        row.value.setTextSize(21);
        row.value.setTextColor(color);
        row.value.setTag(matching ? "puntivia.historyRequestMatchesCount" : "puntivia.historyRequestSamplesCount");
        row.value(Integer.toString(amount));
    }

    void parents(LinearLayout slot, InspectorHistoryDatabase.Record record, List<InspectorRequestEvidence> parents) {
        String keys=record.fields.get("requestIDs");
        int count=keys==null || keys.isEmpty() ? 0 : new java.util.HashSet<>(java.util.Arrays.asList(keys.split("\n"))).size();
        layout.section(slot,ui.s(pv_request_report_links),parents.isEmpty() ? "" : text.readingTime(record.receivedAtMs,true));
        if(parents.isEmpty()) {
            int key=keys==null ? pv_request_link_unknown : count==0 ? pv_request_link_absent : pv_request_link_only;
            slot.addView(layout.text(ui.s(key),13,ui.sub,false));
            return;
        }
        for(int i=0;i<parents.size();i++) {
            InspectorRequestEvidence parent=parents.get(i);
            boolean returning=tools.hasHistoryParent(parent.request.id);
            LinearLayout row=ui.row(), words=ui.column();
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinimumHeight(ui.dp(56));
            if(parents.size()>1) row.addView(branch(i==0,i+1==parents.size()),new LinearLayout.LayoutParams(ui.dp(26),-1));
            layout.flexible(row,words);
            layout.pad(words,0,11);
            LinearLayout heading=ui.row();
            heading.setGravity(Gravity.CENTER_VERTICAL);
            layout.flexible(heading,layout.text(text.summary(parent.request),15,ui.ink,true));
            if(returning) {
                TextView title=layout.text(ui.s(pv_request_return),12,ui.accent,true);
                title.setMaxWidth(ui.dp(98));
                title.setGravity(Gravity.END);
                title.setPadding(ui.dp(8),0,0,0);
                heading.addView(title);
            }
            words.addView(heading);
            layout.gap(words,5);
            String moment=text.date(parent.request.receivedAtMs,true)+" · "+text.status(parent.request);
            words.addView(layout.text(moment,12,ui.sub,false));
            if(parent.hasDistribution()) {
                layout.gap(words,5);
                words.addView(new InspectorRequestDistribution(ui,parent,true,false),new LinearLayout.LayoutParams(-1,ui.dp(32)));
            }
            heading.addView(ui.icon(returning ? R.drawable.pv_undo : R.drawable.pv_chevron,
                    returning ? ui.accent : ui.sub),layout.lp(18,16));
            layout.tap(row,"historyParent."+parent.request.id,()->tools.openHistory(parent.request,parent.link));
            slot.addView(row);
        }
        if(count>parents.size()) slot.addView(layout.text(ui.s(pv_request_link_lost),12,ui.sub,false));
    }
    private View branch(boolean first,boolean last) {
        return new View(ui.context) {
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            final Path line=new Path();
            @Override protected void onDraw(Canvas c) {
                float d=getResources().getDisplayMetrics().density;
                float height=getHeight()/d,y=height/2;
                c.save();
                c.scale(d,d);
                line.rewind();
                line.moveTo(6,first ? 5 : 0);
                line.lineTo(6,last ? y-11 : height);
                line.moveTo(6,y-11);
                line.quadTo(6,y,17,y);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(1.2f);
                paint.setColor(blue);
                paint.setAlpha(138);
                c.drawPath(line,paint);
                if(first) {
                    paint.setStyle(Paint.Style.FILL);
                    paint.setColor(blue);
                    c.drawCircle(6,5,3.4f,paint);
                }
                c.restore();
            }
        };
    }
}
