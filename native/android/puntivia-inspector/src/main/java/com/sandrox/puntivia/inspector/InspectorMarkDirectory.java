package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.sandrox.puntivia.location.Subscription;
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
    private InspectorRecordingScreen recording;
    private InspectorMarkedPeriods periods;
    private Row intervalDestination;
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

    InspectorSheet showRecording(InspectorRecordingScreen screen, Consumer<InspectorReviewMark.Position> open,Runnable closed) {
        recording=screen;
        return show(open,closed);
    }

    InspectorSheet show(Consumer<InspectorReviewMark.Position> open,Runnable closed) {
        Subscription consent=host.runtime.onConsentWithdrawn(sheet.dialog::dismiss);
        sheet.onDismiss(()->{
            consent.close();
            if(selected!=null) selected.cancel();
            if(!host.runtime.hasConsent()) return;
            if(intervalDestination!=null) {
                Row row=intervalDestination;
                recording.openInterval(periods.data,row.interval,destination==null ? null : row.source,destination);
            } else if(destination!=null) open.accept(destination);
            else if(closed!=null) closed.run();
        });
        sheet.show();
        load();
        return sheet;
    }

    private void load() {
        InspectorRecording.Capture capture=recording==null ? null : recording.recording.capture;
        host.recording.access(db->{
            java.util.List<InspectorReviewMark> items=db.marks.read(target);
            InspectorMarkedPeriods scopes=null;
            if(capture!=null && capture.id.equals(target.id)) {
                for(InspectorReviewMark item:items) if(item.period!=null) {
                    scopes=new InspectorMarkedPeriods(db,capture,items);
                    break;
                }
            }
            return new android.util.Pair<>(items,scopes);
        },(result,error)->{
            if(!host.runtime.hasConsent() || !sheet.dialog.isShowing()) return;
            LinearLayout list=sheet.content;
            list.removeAllViews();
            if(selected!=null) selected.cancel();
            selected=null;
            if(error!=null) {
                list.addView(label(InspectorHistory.describe(error),13,u.bad,false));
                list.addView(u.button(pv_retry,"reviewMarkRetry",this::load));
                return;
            }
            periods=result.second;
            java.util.List<InspectorReviewMark> items=result.first;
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

    private String value(InspectorTrackProfile.Focus focus) {
        InspectorTrack track=focus.track;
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

    private String summary(InspectorReviewMark item,InspectorTrack track) {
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
        final InspectorTrack source;
        final int interval;
        final boolean periodOnly;
        InspectorBackgroundDistribution distribution;
        InspectorReportFlow flow;
        Thread worker;
        InspectorTrial.Calculation revised;

        Row(InspectorReviewMark item,LinearLayout list) {
            this.item=item;
            interval=periods==null ? -1 : periods.index(item);
            periodOnly=interval>=0 && item.reading==InspectorReviewMark.Reading.PERIOD;
            source=interval<0 ? track : periods.track(item);
            position=source==null ? null : item.resolve(source);
            header.setPadding(0,u.dp(14),0,u.dp(4));
            String key="reviewMarkRow."+item.first+"."+item.last+"."+item.reading.name().toLowerCase(Locale.ROOT);
            if(item.frame>=0) key+="."+item.frame;
            if(interval>=0) key+=".interval."+interval;
            u.makeAction(header,key,10,android.graphics.Color.TRANSPARENT);
            LinearLayout row=u.row();
            row.setGravity(Gravity.CENTER_VERTICAL);
            TextView title=label(item.name.isEmpty() ? caption(item) : item.name,17,u.ink,true);
            InspectorMarkEditor.bookmark(title,u,true,InspectorRequestDistribution.blue(u));
            row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
            if(position!=null && item.trial!=null) {
                TextView reading=label(u.s(item.trial.decision.title),14,InspectorRequestDistribution.blue(u),true);
                reading.setMaxWidth(u.dp(136));
                reading.setPadding(u.dp(4),0,u.dp(8),0);
                reading.setGravity(Gravity.END);
                row.addView(reading,new LinearLayout.LayoutParams(-2,-2));
            }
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
            if(interval>=0 && (periodOnly || position!=null)) {
                TextView intervalTitle=label(item.period.caption(u,history),13,InspectorOptics.etch(u),true);
                intervalTitle.setPadding(0,u.dp(5),0,u.dp(3));
                header.addView(intervalTitle);
                TextView axis=label(u.s(pv_review_receipt_axis),12,u.sub,false);
                axis.setPadding(0,0,0,u.dp(3));
                header.addView(axis);
                distribution=InspectorBackgroundDistribution.framed(u,periods.data,periods.data.periods.get(interval),
                        periodOnly ? null : item);
                header.addView(distribution,new LinearLayout.LayoutParams(-1,-2));
                String text=periodOnly ? u.s(pv_review_period_count,item.period.limit-item.period.first) : subtitle();
                TextView caption=label(text,13,u.sub,false);
                caption.setPadding(0,u.dp(4),0,u.dp(3));
                header.addView(caption);
            } else if(position!=null) {
                TextView detail=label(subtitle(),13,u.sub,false);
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

        String subtitle() {
            return item.trial==null ? summary(item,source) : item.trial.caption(u,position.point);
        }

        void cancel() {
            if(worker!=null) worker.interrupt();
            worker=null;
            revised=null;
        }

        void fold() {
            cancel();
            actions.removeAllViews();
            header.setSelected(false);
            arrow.setImageResource(R.drawable.pv_down);
            if(distribution!=null) distribution.focus(null,true);
            if(flow!=null) flow.unfold(false);
            selected=null;
            expanded=null;
        }

        void trialBody() {
            InspectorTrial trial=item.trial;
            int teal=InspectorTrackPlot.tint(u,InspectorTrackProfile.Filter.SAME);
            int blue=InspectorTrackComparisonPlot.blue(u);
            LinearLayout counts=u.row();
            counts.setPadding(0,u.dp(6),0,0);
            counts.setGravity(Gravity.CENTER_VERTICAL);
            boolean processed=trial.base==InspectorTrial.Base.PROCESSED;
            int last=processed ? 2 : 1;
            for(int j=0;j<=last;j++) {
                if(j>0) counts.addView(label("→",16,u.sub,false));
                LinearLayout col=u.column();
                col.setGravity(Gravity.CENTER);
                int title=j==0 ? pv_trial_raw : j<last ? pv_trial_basis :
                        trial.base==InspectorTrial.Base.RULES ? pv_trial_kept : pv_trial_line;
                TextView heading=label(u.s(title),12,u.sub,true);
                heading.setGravity(Gravity.CENTER);
                col.addView(heading);
                int value=j==0 ? trial.original : j<last ? trial.baseline : trial.result;
                TextView number=label(String.valueOf(value),22,j==0 ? blue : teal,true);
                number.setGravity(Gravity.CENTER);
                col.addView(number);
                counts.addView(col,new LinearLayout.LayoutParams(0,-2,1));
            }
            actions.addView(counts);
            InspectorTrialSketch sketch=new InspectorTrialSketch(u,trial,source);
            boolean rule=trial.base==InspectorTrial.Base.RULES;
            actions.addView(sketch,new LinearLayout.LayoutParams(-1,u.dp(rule ? 88 : 104)));
            String detail=u.s(pv_trial_saved)+"  ·  "+u.s(trial.decision.title);
            if(rule && trial.result==0) detail=u.s(pv_trial_excluded);
            else if(trial.decision==InspectorTrial.Decision.SPIKE || trial.decision==InspectorTrial.Decision.JOIN) {
                int start=source.reports.stop(item.first)+1,end=source.reports.stop(item.last)+1;
                detail=u.s(pv_trial_link,start,end,start+1);
            } else if(trial.decision==InspectorTrial.Decision.GAP || trial.decision==InspectorTrial.Decision.SPEED_BREAK)
                detail=u.s(pv_trial_broken);
            else if(trial.decision==InspectorTrial.Decision.ACCURACY_UNKNOWN || trial.decision==InspectorTrial.Decision.POOR_ACCURACY)
                detail=u.s(pv_trial_removed);
            else if(!rule && trial.samples.length>1) {
                detail=u.s(pv_trial_simplified)+"  "+(source.reports.stop(item.first)+1)+" → "+
                        (source.reports.stop(item.last)+1)+"  ·  "+u.s(pv_track_line_omitted,trial.skipped);
                if(sketch.coincident) detail+="\n"+u.s(pv_trial_coincident);
                else if(trial.samples.length<trial.skipped+2) detail+="\n"+u.s(pv_trial_sampled);
            }
            TextView text=label(detail,13,teal,true);
            text.setPadding(0,0,0,u.dp(5));
            text.setTag("puntivia.trialEffect");
            actions.addView(text);
        }

        void enter(InspectorReviewMark.Position reading) {
            if(interval>=0) intervalDestination=this;
            destination=reading;
            sheet.requestDismiss();
        }

        void open() {
            if(worker!=null || !host.runtime.hasConsent()) return;
            if(item.trial==null) { enter(position); return; }
            if(revised!=null) { enter(new InspectorReviewMark.Position(position.point,-1,null,revised)); return; }
            TextView button=actions.findViewWithTag("puntivia.reviewMarkOpen");
            View message=actions.findViewWithTag("puntivia.trialMessage");
            if(message!=null) actions.removeView(message);
            button.setEnabled(false);
            button.setText(pv_trial_running);
            worker=new Thread(()->{
                Thread current=Thread.currentThread();
                try {
                    InspectorTrial.Calculation result=item.trial.calculate(source);
                    button.post(()->complete(current,button,result,null));
                } catch(RuntimeException issue) {
                    button.post(()->complete(current,button,null,issue));
                }
            },"Puntivia trial");
            worker.start();
        }

        void complete(Thread task,TextView button,InspectorTrial.Calculation result,RuntimeException failure) {
            if(worker!=task || !host.runtime.hasConsent() || !sheet.dialog.isShowing() || selected!=this) return;
            worker=null;
            button.setEnabled(true);
            String text;
            if(failure!=null) {
                button.setText(pv_trial_run);
                text=InspectorHistory.describe(failure);
            } else {
                InspectorTrial fresh=result.current.trial;
                if(item.trial.sameResult(fresh) && item.first==result.current.first && item.last==result.current.last) {
                    enter(new InspectorReviewMark.Position(position.point,-1,null,result));
                    return;
                }
                revised=result;
                button.setText(pv_trial_show);
                text=u.s(pv_trial_changed)+"\n"+u.s(pv_trial_new)+"  ·  "+u.s(fresh.decision.title)+"  ·  "+fresh.baseline+" → "+fresh.result;
            }
            TextView status=label(text,14,failure!=null ? u.bad : InspectorOptics.etch(u),true);
            status.setTag("puntivia.trialMessage");
            status.setPadding(0,0,0,u.dp(10));
            actions.addView(status,actions.indexOfChild(button));
        }

        void expand() {
            selected=this;
            expanded=item.id;
            header.setSelected(true);
            arrow.setImageResource(R.drawable.pv_up);
            if(distribution!=null) distribution.focus(periods.data.periods.get(interval),true);
            if(position!=null) {
                if(interval>=0) {
                    int a=item.period.first+item.first,b=item.period.first+item.last;
                    String numbers="#"+a+(a==b ? "" : " → #"+b);
                    TextView axis=label(u.s(pv_review_local_order)+"  ·  "+u.s(pv_review_full_number)+" "+numbers,12,u.sub,false);
                    axis.setPadding(0,u.dp(8),0,0);
                    actions.addView(axis);
                }
                if(item.trial!=null) {
                    trialBody();
                } else if(interval>=0) {
                    InspectorReportFlow reports=InspectorReportFlow.marked(u,source.reports,item);
                    actions.addView(reports,new LinearLayout.LayoutParams(-1,u.dp(38)));
                    reports.postDelayed(()->{ if(reports.isAttachedToWindow()) reports.unfold(true); },
                            android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled() ? 240 : 0);
                } else flow.unfold(true);
                TextView text=label(item.evidence(u,source.reports),13,u.sub,false);
                text.setTag("puntivia.reviewMarkSpan");
                text.setPadding(0,0,0,u.dp(12));
                actions.addView(text);
            }
            if(periodOnly || position!=null) {
                TextView view=u.button(item.trial!=null ? pv_trial_run : periodOnly ? pv_review_open_interval :
                        pv_review_open,"reviewMarkOpen",this::open);
                InspectorActionButton.style(view,u,true,false,10,InspectorActionButton.Elevation.NAVIGATION);
                actions.addView(view,new LinearLayout.LayoutParams(-1,u.dp(48)));
            }
            new InspectorMarkEditor(host,actions,target,item,InspectorMarkDirectory.this::load);
            actions.setPadding(0,0,0,u.dp(6));
            if(distribution!=null || item.trial!=null) {
                int offset=sheet.readingOffset();
                actions.postDelayed(()->{
                    if(selected!=this || !actions.isAttachedToWindow() || offset!=sheet.readingOffset()) return;
                    int height=Math.min(sheet.readingHeight(),actions.getBottom()-header.getTop());
                    header.requestRectangleOnScreen(new android.graphics.Rect(0,0,header.getWidth(),height),false);
                },android.os.Build.VERSION.SDK_INT<26 || android.animation.ValueAnimator.areAnimatorsEnabled() ? 360 : 0);
            }
        }
    }
}
