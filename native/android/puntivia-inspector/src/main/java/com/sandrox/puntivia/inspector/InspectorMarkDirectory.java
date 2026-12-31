package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.Subscription;
import java.util.ArrayList;
import java.util.Locale;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.R.string.*;

/** One archive, multiple readings. Expanding a mark never moves the map or the paused clock. */
final class InspectorMarkDirectory {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private final InspectorReviewMark.Target target;
    private final InspectorTrack track;
    private final InspectorSheet sheet;
    private final InspectorHistoryText history;
    private InspectorReviewMark.Position destination;
    private Row selected;
    private String expanded;

    static View link(PuntiviaInspectorActivity host,InspectorSavedHistory saved) {
        InspectorViews u=host.ui;
        TextView link=u.text(15,u.ink,true);
        InspectorReviewMark.Target target=new InspectorReviewMark.Target(saved.item.id,false);
        InspectorMarkEditor.bookmark(link,u,true,InspectorRequestDistribution.blue(u));
        link.setGravity(Gravity.CENTER_VERTICAL);
        link.setMinHeight(u.dp(48));
        link.setVisibility(View.GONE);
        Drawable arrow=u.context.getDrawable(R.drawable.pv_chevron).mutate();
        arrow.setTint(u.sub);
        arrow.setBounds(0,0,u.dp(16),u.dp(16));
        link.setCompoundDrawables(link.getCompoundDrawables()[0],null,arrow,null);
        u.makeAction(link,"reviewMarks",10,android.graphics.Color.TRANSPARENT);
        Runnable load=()->host.recording.access(db->db.marks.read(target).size(),(count,error)->{
            if(!host.runtime.hasConsent() || !link.isAttachedToWindow()) return;
            link.setVisibility(error!=null || count>0 ? View.VISIBLE : View.GONE);
            link.setText(error==null ? u.s(pv_review_marks)+"  ·  "+count :
                    u.s(pv_review_marks)+" · "+InspectorHistory.describe(error));
        });
        link.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            public void onViewAttachedToWindow(View v) { host.recording.libraryReaders.add(load); load.run(); }
            public void onViewDetachedFromWindow(View v) { host.recording.libraryReaders.remove(load); }
        });
        link.setOnClickListener(v->{
            if(!host.runtime.hasConsent() || host.trackPlayer!=null) return;
            new InspectorMarkDirectory(host,target,saved.track).show(position->{
                if(link.isShown() && host.trackPlayer==null)
                    InspectorTrackPlayer.openMarked(host,saved.track,InspectorReviewScope.saved(saved),position);
            },null);
        });
        return link;
    }

    InspectorMarkDirectory(PuntiviaInspectorActivity host,InspectorReviewMark.Target target,InspectorTrack track) {
        this.host=host;
        this.target=target;
        this.track=track;
        u=host.ui;
        sheet=new InspectorSheet(u,u.s(pv_review_marks));
        sheet.tallReading(true);
        history=new InspectorHistoryText(host);
    }

    InspectorSheet show(Consumer<InspectorReviewMark.Position> open,Runnable closed) {
        Subscription consent=host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
        sheet.onDismiss(()->{
            consent.close();
            if(!host.runtime.hasConsent()) return;
            if(destination!=null) open.accept(destination);
            else if(closed!=null) closed.run();
        });
        sheet.show();
        load();
        return sheet;
    }

    private void load() {
        host.recording.access(db->db.marks.read(target),(items,error)->{
            if(!host.runtime.hasConsent() || !sheet.dialog.isShowing()) return;
            LinearLayout list=sheet.content;
            list.removeAllViews();
            selected=null;
            if(error!=null) {
                list.addView(label(InspectorHistory.describe(error),13,u.bad,false));
                list.addView(u.button(pv_retry,"reviewMarkRetry",this::load));
                return;
            }
            if(items.isEmpty()) { sheet.requestDismiss(); return; }
            for(InspectorReviewMark item:items) {
                if(list.getChildCount()>0) {
                    View rule=new View(u.context);
                    rule.setBackgroundColor(u.outline);
                    list.addView(rule,new LinearLayout.LayoutParams(-1,Math.max(1,u.dp(1))));
                }
                new Row(item,list);
            }
        });
    }

    private TextView label(String value,int size,int ink,boolean strong) {
        TextView line=u.text(size,ink,strong);
        line.setText(value);
        line.setFontFeatureSettings("tnum");
        return line;
    }

    private String evidence(InspectorReviewMark item) {
        if(item.first==item.last) return u.s(pv_review_report)+" #"+item.first;
        String text=u.s(pv_review_reports)+" #"+item.first+" → #"+item.last;
        if(item.last-item.first>1) {
            InspectorTrackReports.Counts counts=track.reports.counts(new InspectorTrackReports.Span(item.first+1,item.last-1));
            ArrayList<String> between=new ArrayList<>(3);
            if(counts.accepted>0) between.add(u.s(pv_review_used,counts.accepted));
            if(counts.discarded>0) between.add(u.s(pv_review_skipped,counts.discarded));
            if(counts.failed>0) between.add(u.s(pv_review_failed,counts.failed));
            text+="  ·  "+u.s(pv_review_span,android.text.TextUtils.join(" · ",between));
        }
        return text;
    }

    private String value(InspectorTrackProfile.Focus focus) {
        String missing=u.s(pv_track_report_missing);
        switch(focus.metric) {
            case SPACING: return InspectorTrackAnalysis.distance(focus.pair().meters);
            case ACCURACY:
                Double radius=track.stops.get(focus.point()).accuracy;
                return radius==null ? missing : InspectorTrackAnalysis.distance(radius);
            case INTERVALS:
                Long ms=track.profile.intervals.get(focus.clock).values[focus.intervalIndex()];
                return ms==null ? missing : InspectorReportSheet.interval(ms);
            case SPEED:
                Double speed=track.profile.speeds.get(focus.speed).values[focus.selection()];
                return speed!=null ? InspectorTrackSpeeds.format(speed) :
                        u.s(focus.singlePoint() ? pv_track_report_missing : pv_track_speed_missing);
            case SOURCES: return InspectorTrackSourcePlot.name(u,focus.source().label);
            default: throw new AssertionError(focus.metric);
        }
    }

    private String summary(InspectorReviewMark item) {
        int first=track.reports.stop(item.first)+1,last=track.reports.stop(item.last)+1;
        String text=first==last ? u.s(pv_review_point)+" "+first : u.s(pv_review_points)+" "+first+" → "+last;
        if(item.frame>=0) {
            InspectorTrack.Stop stop=track.stops.get(first-1);
            return text+"  ·  "+u.s(pv_review_frame)+" "+history.readingTime(stop.timeMs+(item.frame-stop.progressMs),true);
        }
        InspectorTrackReports.Entry report=track.reports.at(item.last);
        boolean receipt=item.reading==InspectorReviewMark.Reading.RECEIVED ||
                (item.reading!=InspectorReviewMark.Reading.SAMPLED && track.receiptTimeline);
        Long time=receipt ? Long.valueOf(report.received) : report.sampled;
        return text+"  ·  "+u.s(receipt ? pv_track_receipt_clock : pv_track_sample_clock)+" "+
                (time==null ? u.s(pv_track_report_missing) : history.readingTime(time,true));
    }

    private String caption(InspectorReviewMark item) {
        String metric=u.s(item.reading.title);
        switch(item.reading) {
            case CHANGED: return metric+" · "+u.s(pv_track_changed);
            case SAME: return metric+" · "+u.s(pv_track_unchanged);
            case ISOLATED: return metric+" · "+u.s(pv_track_source_only);
            default: return metric;
        }
    }

    private final class Row {
        final InspectorReviewMark item;
        final InspectorReviewMark.Position position;
        final LinearLayout header=u.column(),actions=u.column();
        final android.widget.ImageView arrow=u.icon(R.drawable.pv_down,u.sub);
        InspectorReportFlow flow;

        Row(InspectorReviewMark item,LinearLayout list) {
            this.item=item;
            position=item.resolve(track);
            header.setPadding(0,u.dp(14),0,u.dp(4));
            String key="reviewMarkRow."+item.first+"."+item.last+"."+item.reading.name().toLowerCase(Locale.ROOT);
            u.makeAction(header,item.frame>=0 ? key+"."+item.frame : key,10,android.graphics.Color.TRANSPARENT);
            LinearLayout row=u.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title=label(item.name.isEmpty() ? caption(item) : item.name,17,u.ink,true);
            InspectorMarkEditor.bookmark(title,u,true,InspectorRequestDistribution.blue(u));
            row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            if(position!=null && position.focus!=null) {
                TextView reading=label(value(position.focus),15,InspectorRequestDistribution.blue(u),true);
                reading.setGravity(Gravity.END);
                reading.setMaxWidth(u.dp(136));
                reading.setPadding(u.dp(4),0,u.dp(8),0);
                row.addView(reading,new LinearLayout.LayoutParams(-2,-2));
            }
            row.addView(arrow,u.square(18));
            header.addView(row);
            if(!item.name.isEmpty()) header.addView(label(caption(item),13,InspectorOptics.etch(u),true));
            if(position!=null) {
                TextView detail=label(summary(item),13,u.sub,false);
                detail.setPadding(0,u.dp(5),0,0);
                header.addView(detail);
                flow=InspectorReportFlow.marked(u,track.reports,item);
                header.addView(flow,new LinearLayout.LayoutParams(-1,u.dp(38)));
            } else header.addView(label(u.s(pv_review_inactive),13,u.bad,false));
            header.setOnClickListener(v->{
                boolean opening=selected!=this;
                if(selected!=null) selected.fold();
                if(opening) expand();
            });
            list.addView(header);
            list.addView(actions);
            if(item.id.equals(expanded)) expand();
        }

        void fold() {
            actions.removeAllViews();
            header.setSelected(false);
            arrow.setImageResource(R.drawable.pv_down);
            if(flow!=null) flow.unfold(false);
            selected=null;
            expanded=null;
        }

        void expand() {
            selected=this;
            expanded=item.id;
            header.setSelected(true);
            arrow.setImageResource(R.drawable.pv_up);
            if(position!=null) {
                flow.unfold(true);
                TextView text=label(evidence(item),13,u.sub,false);
                text.setTag("puntivia.reviewMarkSpan");
                text.setPadding(0,0,0,u.dp(12));
                actions.addView(text);
                TextView view=u.button(pv_review_open,"reviewMarkOpen",()->{
                    destination=position;
                    sheet.requestDismiss();
                });
                InspectorActionButton.style(view,u,true,false,10,InspectorActionButton.Elevation.NAVIGATION);
                actions.addView(view,new LinearLayout.LayoutParams(-1,u.dp(48)));
            }
            new InspectorMarkEditor(host,actions,target,item,InspectorMarkDirectory.this::load);
            actions.setPadding(0,0,0,u.dp(6));
        }
    }
}
