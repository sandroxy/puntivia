package com.sandrox.puntivia.inspector;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.graphics.*;
import android.os.Build;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.location.*;

import static android.view.ViewGroup.LayoutParams.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The presentation owns its clock and borrows the shared map only while visible. */
final class InspectorTrackPlayer implements Runnable {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private final InspectorTrackWindow window;
    private final InspectorRecordingScreen summary;
    private final InspectorReviewScope scope;
    private final FrameLayout canvas;
    private final LinearLayout frame;
    private static final int CONTROL_SIZE = 48, PLAYBACK_SIZE = 60;
    private static final int CONTROL_RADIUS = CONTROL_SIZE / 2;
    private final InspectorHistoryText history;
    private TextView clock, stamp, rate, distance, mapError;
    private InspectorTrackReadout readout;
    private InspectorDock modes;
    private InspectorTrackAnalysis analysis;
    private InspectorTrackComparison comparison;
    private int mode;
    private TextView switchRange;
    private LinearLayout controls;
    private ImageView play, previous, next, follow;
    private InspectorTrackMap surface;
    private InspectorTrackRuler ruler;
    private InspectorTrack track;
    private Subscription withdrawal;
    private Dialog details;
    private int speed = 1, index;
    private long at, timeMs, origin, started;
    private boolean playing, estimated, following, compact;
    private GeoPoint point;
    private String day, reading;

    static final class Session {
        final InspectorTools.RequestPath origin;
        final InspectorReviewScope scope;
        final InspectorTrackProfile.Focus focus;
        final InspectorTrackComparison.Selection processing;
        final InspectorTrackMap.Camera camera;
        final int mode, index, speed;
        final long progress;
        final boolean estimated, following;

        Session(InspectorTrackPlayer player) {
            scope = player.scope;
            origin = player.summary == null && player.host.tools.page != InspectorTools.Page.BACKGROUND_DETAIL
                    ? new InspectorTools.RequestPath(player.host.tools) : null;
            focus=player.analysis.selection();
            processing=player.comparison==null ? null : new InspectorTrackComparison.Selection(player.comparison);
            camera=player.surface.camera();
            mode=player.mode;
            index=player.index;
            speed=player.speed;
            progress=player.at;
            estimated=player.estimated;
            following=player.following;
        }
        void restore(PuntiviaInspectorActivity host) {
            if (origin!=null) {
                origin.restore(host.tools);
                open(host,focus.track,scope,this,null);
            } else if (host.tools.page == InspectorTools.Page.BACKGROUND_DETAIL && host.recordingScreen == null) {
                // The retained background reading already restored its own page and selected interval.
                open(host, focus.track, scope, this,null);
            } else if (host.recordingScreen!=null) {
                host.recordingScreen.presentReview(focus.track,this);
            }
        }
    }

    static void open(PuntiviaInspectorActivity host, InspectorTrack track, InspectorReviewScope scope) {
        open(host,track,scope,null,null);
    }

    static void openMarked(PuntiviaInspectorActivity host, InspectorTrack track, InspectorReviewScope scope,
                           InspectorReviewMark.Position mark) {
        open(host,track,scope,null,mark);
    }

    private static void open(PuntiviaInspectorActivity host, InspectorTrack track, InspectorReviewScope scope, Session session,
                             InspectorReviewMark.Position mark) {
        InspectorTrackPlayer player = new InspectorTrackPlayer(host,null,scope);
        host.trackPlayer = player;
        player.window.show();
        player.withdrawal = host.runtime.onConsentWithdrawn(player::dismiss);
        player.present(track,session,mark);
    }

    static void open(InspectorRecordingScreen summary, InspectorTrack data, Session session, InspectorReviewMark.Position mark) {
        InspectorBackgroundDetail.Reading reading = summary.returnPeriod;
        InspectorReviewScope scope = session != null ? session.scope :
                reading == null ? InspectorReviewScope.recording(summary.recordingTitle()) :
                InspectorReviewScope.interval(reading.data, reading.selected < 0 || reading.localPlayback!=null ? reading.data.entire :
                        reading.data.periods.get(reading.selected),summary.recordingTitle());
        InspectorTrackPlayer player = new InspectorTrackPlayer(summary.host,summary,scope);
        summary.host.trackPlayer = player;
        player.present(data,session,mark);
    }

    private InspectorTrackPlayer(PuntiviaInspectorActivity host,InspectorRecordingScreen summary,InspectorReviewScope scope) {
        this.scope = scope;
        this.host = host;
        this.summary = summary;
        u = host.ui;
        history = new InspectorHistoryText(host);
        if (summary==null) {
            window = new InspectorTrackWindow(host,"puntivia.trackPlayer",false) {
                @Override protected void onStop() {
                    release();
                }
            };
            frame = window.frame;
        } else {
            window = summary;
            frame = u.row();
            window.controls(frame);
            frame.setTag("puntivia.trackPlayer");
        }
        canvas = window.canvas;
    }

    boolean isShowing() { return window.isShowing(); }

    void dismiss() {
        if (summary==null) window.dismiss();
        else if (host.trackPlayer==this) {
            release();
            summary.returnToSummary();
        }
    }

    private ImageView back() {
        return icon("trackBack",pv_back,R.drawable.pv_down,false,this::dismiss);
    }
    private TextView label(int size, int color, boolean bold) {
        TextView v = u.text(size,color,bold);
        v.setGravity(Gravity.CENTER);
        return v;
    }
    private FrameLayout.LayoutParams floating(int gravity, int margin) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(u.dp(CONTROL_SIZE),u.dp(CONTROL_SIZE),gravity);
        int m = u.dp(margin);
        p.setMargins(m,m,m,m);
        return p;
    }
    private ImageView icon(String id, int label, int resource, boolean playback, Runnable action) {
        ImageView image = new ImageView(u.context);
        image.setImageResource(resource);
        image.setContentDescription(u.s(label));
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // A single-place track changes emphasis, never the playback silhouette or glyph size.
        // The chevron spans 11 of 24 viewport units. A 30 dp box gives it a 16 dp width including the stroke.
        int glyph = resource == R.drawable.pv_down ? 30 : 22;
        int inset = u.dp(playback ? (PLAYBACK_SIZE-26)/2 : (CONTROL_SIZE-glyph)/2);
        image.setPadding(inset,inset,inset,inset);
        InspectorActionButton.style(image,u,playback && !track.singlePlace,false,CONTROL_RADIUS,
                InspectorActionButton.Elevation.ON_FACE);
        u.markAction(image,id);
        image.setOnClickListener(v -> action.run());
        return image;
    }

    InspectorReviewMark currentReading() {
        if(playing || mode==2) return null;
        return mode==1 ? InspectorReviewMark.analysis(analysis.selection()) :
                InspectorReviewMark.replay(track,index,estimated ? at : -1);
    }

    void unavailable() { readFailure(u.s(pv_review_no_match)); }

    void readFailure(String message) {
        if(host.trackPlayer!=this) return;
        InspectorDialog error=new InspectorDialog(u);
        error.setTitle(pv_track_review);
        error.setMessage(message);
        error.setButton(DialogInterface.BUTTON_POSITIVE,u.s(pv_close),false,(dialog,which)->{});
        error.show();
    }

    private void rangeBar(LinearLayout stack,InspectorBackgroundDetail.Reading reading) {
        InspectorBackgroundSnapshot.Period period=reading.data.periods.get(reading.selected);
        InspectorPeriodKey key=InspectorPeriodKey.of(period);
        if(key==null) return;
        LinearLayout row=u.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(u.dp(16),u.dp(8),u.dp(14),0);
        LinearLayout left=u.column();
        TextView title=label(12,InspectorOptics.etch(u),true);
        title.setGravity(Gravity.START);
        title.setText(scope.local ? u.s(key.background ? pv_review_phase_back : pv_review_phase_front) :
                u.s(pv_review_whole_label)+"  ·  "+u.s(key.background ? pv_background_phase_back : pv_background_phase_front));
        left.addView(title);
        TextView times=label(12,u.sub,false);
        times.setGravity(Gravity.START);
        times.setFontFeatureSettings("tnum");
        times.setText(key.rangeText(history));
        left.addView(times);
        left.addView(InspectorBackgroundDistribution.framed(u,reading.data,period,null),new LinearLayout.LayoutParams(-1,-2));
        row.addView(left,new LinearLayout.LayoutParams(0,-2,1));
        switchRange=u.button(scope.local ? pv_review_whole : pv_review_local,"reviewSwitchRange",()->{
            pause();
            summary.compareInterval(this,currentReading());
        });
        InspectorActionButton.style(switchRange,u,false,false,13,InspectorActionButton.Elevation.ON_FACE);
        switchRange.setMinHeight(u.dp(44));
        switchRange.setTextSize(13);
        switchRange.setGravity(Gravity.CENTER);
        switchRange.setPadding(u.dp(12),u.dp(6),u.dp(12),u.dp(6));
        // Keep the receipt scale at the same width when the action changes direction.
        float widest=Math.max(switchRange.getPaint().measureText(u.s(pv_review_whole)),
                switchRange.getPaint().measureText(u.s(pv_review_local)));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(Math.min(u.dp(126),(int)Math.ceil(widest)+u.dp(26)),-2);
        lp.leftMargin=u.dp(10);
        row.addView(switchRange,lp);
        stack.addView(row);
    }

    private void present(InspectorTrack data, Session session, InspectorReviewMark.Position mark) {
        track = data;
        if (summary==null) {
            surface = new InspectorTrackMap(host,track,() -> setFollow(false),this::showMapError);
            canvas.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        } else {
            surface = summary.surface;
            surface.beginPlayback(track,session==null ? null : session.camera);
        }
        android.content.res.Configuration config = host.getResources().getConfiguration();
        boolean wide = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
                && config.screenWidthDp >= 550;
        compact = wide && config.screenHeightDp < 352;
        frame.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        canvas.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        FrameLayout area = new FrameLayout(u.context);
        frame.addView(area,new LinearLayout.LayoutParams(wide ? 0 : -1,wide ? -1 : 0,1));
        View close = back();
        area.addView(close,floating(Gravity.TOP|Gravity.LEFT,12));
        modes = u.glassOwner == null ? new InspectorDock(u) : u.glassOwner.mapChoices(u,3,window.getWindow(),
                window.onMap() ? u.mapBackdrop : surface);
        modes.setTag("puntivia.trackModes");
        int[] labels = {pv_track_replay,pv_track_analysis,pv_track_process};
        String[] ids = {"trackReplay","trackAnalysis","trackProcess"};
        for (int i = 0;i<labels.length;i++) {
            int destination = i;
            TextView tab = label(13,u.dockText,true);
            tab.setText(labels[i]);
            tab.setMaxLines(1);
            tab.setPadding(u.dp(5),0,u.dp(5),0);
            u.markAction(tab,ids[i]);
            tab.setOnClickListener(v -> showMode(destination));
            modes.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
        }
        final float preferred = Math.min(u.dp(16),((TextView)modes.getChildAt(0)).getTextSize());
        modes.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB) -> {
            if (r-l==oldR-oldL || r<=l) return;
            float size = preferred;
            android.text.TextPaint measure = new android.text.TextPaint();
            for (int i=0;i<modes.getChildCount();i++) {
                TextView item = (TextView)modes.getChildAt(i);
                measure.set(item.getPaint());
                measure.setTextSize(preferred);
                int room=item.getWidth()-item.getPaddingLeft()-item.getPaddingRight();
                size=Math.min(size,preferred*(room-1)/Math.max(1,measure.measureText(item.getText().toString())));
            }
            for (int i=0;i<modes.getChildCount();i++)
                ((TextView)modes.getChildAt(i)).setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,Math.max(u.dp(10),size));
        });
        selectMode(0);
        FrameLayout.LayoutParams titleFrame = new FrameLayout.LayoutParams(u.dp(248),u.dp(44),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        titleFrame.topMargin = u.dp(14);
        area.addView(modes,titleFrame);
        View full = icon("trackFull",pv_track_full,R.drawable.pv_track_full,false,() -> {
            setFollow(false); surface.overview();
        });
        area.addView(full,floating(Gravity.TOP|Gravity.RIGHT,12));
        follow = icon("trackFollow",pv_track_follow,R.drawable.pv_track_follow,false,() -> setFollow(!following));
        FrameLayout.LayoutParams button = floating(Gravity.BOTTOM|Gravity.RIGHT,12);
        button.bottomMargin = u.dp(60);
        area.addView(follow,button);
        area.addOnLayoutChangeListener((v,left,top,right,bottom,ol,ot,or,ob) -> {
            Rect control = new Rect();
            follow.getHitRect(control);
            control.offset(left, top);
            int available = Math.min(u.dp(248),Math.max(0,v.getWidth()-u.dp(138)));
            if (titleFrame.width != available) {
                titleFrame.width = available;
                modes.setLayoutParams(titleFrame);
            }
            int toolbar = Math.max(close.getBottom(), Math.max(modes.getBottom(), full.getBottom()));
            surface.viewport(new InspectorTrackFraming(new Rect(left,top,right,bottom), top + toolbar,
                    control, wide, v.getResources().getDisplayMetrics().density));
        });
        mapError = label(14,u.bad,true);
        mapError.setBackground(u.shape(u.pane,12,false));
        mapError.setPadding(u.dp(12),u.dp(8),u.dp(12),u.dp(8));
        mapError.setVisibility(View.GONE);
        area.addView(mapError,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));

        ScrollView panel = new ScrollView(u.context);
        panel.setFillViewport(true);
        panel.setBackground(InspectorOptics.material(u,InspectorOptics.Material.FACE,23));
        int width = Math.min(u.dp(395),Math.max(u.dp(300),u.dp(config.screenWidthDp)/2));
        int margin = u.dp(compact ? 4 : 8);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(wide ? width : -1,wide ? -1 : -2);
        lp.setMargins(u.dp(10),wide ? margin : 0,u.dp(10),margin);
        frame.addView(panel,lp);
        FrameLayout content = new FrameLayout(u.context);
        if(summary!=null && summary.returnPeriod!=null && summary.returnPeriod.selected>=0 &&
                (scope.local && track.recording.period!=null || summary.returnPeriod.localPlayback!=null)) {
            LinearLayout stack=u.column();
            rangeBar(stack,summary.returnPeriod);
            stack.addView(content,new LinearLayout.LayoutParams(-1,-2,1));
            panel.addView(stack,new FrameLayout.LayoutParams(-1,-2));
        } else panel.addView(content,new FrameLayout.LayoutParams(-1,-2));
        controls = u.column();
        controls.setGravity(Gravity.CENTER_VERTICAL);
        controls.setPadding(u.dp(16),u.dp(compact ? 4 : 15),u.dp(16),u.dp(compact ? 4 : 16));
        // Both faces contribute to measurement so changing modes preserves the borrowed camera.
        content.addView(controls,new FrameLayout.LayoutParams(-1,-1));
        analysis = new InspectorTrackAnalysis(u,track,history,(focus,seek) -> {
            if (seek) sample(focus.point());
            surface.compare(focus);
        },this::comparisonDetails,this::chooseMetric);
        if (compact) analysis.setPadding(u.dp(16),u.dp(4),u.dp(16),u.dp(4));
        content.addView(analysis,new FrameLayout.LayoutParams(-1,-1));
        analysis.setVisibility(View.INVISIBLE);

        int etch = InspectorOptics.etch(u);
        LinearLayout line = u.row();
        stamp = label(12,etch,true); stamp.setGravity(Gravity.LEFT);
        stamp.setMaxLines(1);
        stamp.setPadding(0,0,u.dp(6),0);
        if (Build.VERSION.SDK_INT>=26) stamp.setAutoSizeTextTypeUniformWithConfiguration(
                u.dp(9),Math.round(stamp.getTextSize()),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        stamp.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (day!=null && r-l!=or-ol) displayStamp(day,reading);
        });
        line.addView(stamp,new LinearLayout.LayoutParams(0,u.dp(20),1));
        TextView length = label(12,u.sub,true); length.setText(u.s(pv_track_length));
        line.addView(length);
        controls.addView(line);
        line = u.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        clock = label(29,u.ink,true);
        clock.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        clock.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
        clock.setTag("puntivia.trackClock");
        distance = label(19,u.ink,false);
        distance.setTypeface(u.numericSerif);
        distance.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
        distance.setText(host.fmt.distance(track.distanceMeters));
        if (Build.VERSION.SDK_INT >= 26) {
            clock.setAutoSizeTextTypeUniformWithConfiguration(16,29,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            distance.setAutoSizeTextTypeUniformWithConfiguration(12,20,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        }
        clock.setMaxLines(1);
        distance.setMaxLines(1);
        line.addView(clock,new LinearLayout.LayoutParams(0,u.dp(48),.72f));
        line.addView(distance,new LinearLayout.LayoutParams(0,u.dp(48),.28f));
        controls.addView(line);
        ruler = new InspectorTrackRuler(u,track,this::seek);
        controls.addView(ruler,new LinearLayout.LayoutParams(-1,u.dp(88)));
        readout = new InspectorTrackReadout(u, track.playback.durationMs);
        controls.addView(readout,new LinearLayout.LayoutParams(-1,-2));
        line = u.row();
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0,u.dp(compact ? 6 : 16),0,0);
        line.addView(icon("trackDetails",pv_track_details,R.drawable.pv_notice_info,false,this::details),u.square(CONTROL_SIZE));
        previous = icon("trackPrevious",pv_track_previous,R.drawable.pv_track_previous,false,() -> sample(estimated ? index : index-1));
        next = icon("trackNext",pv_track_next,R.drawable.pv_track_next,false,() -> sample(index+1));
        play = icon("trackPlay",pv_track_play,R.drawable.pv_track_play,true,this::toggle);
        rate = label(16,u.ink,true);
        rate.setTag("puntivia.trackRate");
        rate.setText("1×");
        rate.setContentDescription(u.s(pv_track_rate)+" · 1×");
        InspectorActionButton.style(rate,u,false,false,CONTROL_RADIUS,InspectorActionButton.Elevation.ON_FACE);
        rate.setOnClickListener(v -> changeSpeed());
        for (View control : new View[]{previous,play,next,rate}) {
            line.addView(new Space(u.context),new LinearLayout.LayoutParams(0,1,1));
            line.addView(control,u.square(control==play ? PLAYBACK_SIZE : CONTROL_SIZE));
        }
        controls.addView(line);
        if (summary==null) surface.open(session==null ? null : session.camera);
        if (session==null) {
            if(mark!=null && mark.frame>=0) seek(mark.frame);
            else sample(mark==null ? 0 : mark.point);
            if(mark!=null && mark.focus!=null) showMode(1,null,mark.focus);
            if(mark!=null && mark.calculation!=null) showMode(2,null,null,mark.calculation);
            if(summary!=null && summary.returnPeriod!=null && summary.returnPeriod.localPlayback!=null) {
                setSpeed(summary.returnPeriod.localPlayback.speed);
            } else if (summary!=null) summary.transition(frame,panel,ruler,track.reports.at(track.stops.get(index).report).received);
            else if (host.tools.page == InspectorTools.Page.BACKGROUND_DETAIL) ruler.markArrival();
            return;
        }
        // Never advance through a gap or collapse equal timestamps while restoring a paused reading.
        if (session.estimated) seek(session.progress); else sample(session.index);
        setSpeed(session.speed);
        if (session.following) setFollow(true);
        showMode(session.mode,session,null);
    }

    private void selectMode(int index) {
        for (int i=0;i<modes.getChildCount();i++) {
            TextView tab = (TextView)modes.getChildAt(i);
            tab.setSelected(i==index);
            tab.setTextColor(i==index ? u.palette.selectedInk : u.dockText);
        }
        modes.select(index);
    }

    private void showMode(int destination) {
        if (mode==destination) return;
        showMode(destination,null,null);
    }

    private void showMode(int destination, Session session, InspectorTrackProfile.Focus reading) {
        showMode(destination,session,reading,null);
    }

    private void showMode(int destination,Session session,InspectorTrackProfile.Focus reading,InspectorTrial.Calculation calculation) {
        pause();
        InspectorTrackComparison.Selection saved=session==null ? null : session.processing;
        if ((destination==2 || saved!=null) && comparison==null) {
            try {
                comparison=new InspectorTrackComparison(u,calculation!=null ? calculation.data : saved==null ? new InspectorTrackProcessing(track) : saved.data,history,
                        (data,layer,point,seek) -> {
                            if (seek) sample(point);
                            surface.processing(data,layer,point);
                        },this::editRules,this::decision);
                if(calculation!=null && calculation.line!=null) comparison.restoreLine(calculation.line);
                if (compact) comparison.setPadding(u.dp(16),u.dp(4),u.dp(16),u.dp(4));
                comparison.chooseMethod=this::chooseMethod;
                comparison.input=this::editTolerance;
                comparison.failure=this::report;
                comparison.drawLine=(line,layer,point,seek)->{
                    if (seek) sample(point);
                    surface.simplify(line,layer,point);
                };
            } catch (LocationProblem problem) {
                selectMode(mode);
                report(problem);
                return;
            }
            ((FrameLayout)controls.getParent()).addView(comparison,new FrameLayout.LayoutParams(-1,-1));
        }
        int prior=mode;
        mode=destination;
        selectMode(mode);
        controls.setVisibility(mode==0 ? View.VISIBLE : View.INVISIBLE);
        analysis.setVisibility(mode==1 ? View.VISIBLE : View.INVISIBLE);
        if (comparison!=null && mode!=2) comparison.suspend();
        if (comparison!=null) comparison.setVisibility(mode==2 ? View.VISIBLE : View.INVISIBLE);
        if(switchRange!=null) switchRange.setVisibility(mode==2 ? View.INVISIBLE : View.VISIBLE);
        if (session!=null) {
            analysis.restore(session.focus,mode==1);
            if (saved!=null) comparison.restore(saved,mode==2);
            return;
        }
        int anchor=estimated ? index+1 : index;
        // Keep the inspected point independent of the paused replay clock.
        if (mode==2) comparison.enter(prior==1 ? analysis.point() : anchor);
        else if (mode==1) {
            if (reading!=null) analysis.restore(reading,true);
            else if (prior==2) analysis.resumeAt(comparison.point());
            else analysis.enter(anchor);
        } else surface.compare(null);
    }

    private void chooseMethod() {
        InspectorSheet sheet=new InspectorSheet(u,u.s(pv_track_method));
        InspectorTrackProcessing data=comparison.data();
        String prefix=u.s(pv_track_line)+" · ";
        String[] names=data.rules.count()>0 ?
                new String[]{u.s(pv_track_rule_view),prefix+u.s(pv_track_line_raw),prefix+u.s(pv_track_line_result)} :
                new String[]{u.s(pv_track_rule_view),prefix+u.s(pv_track_line_raw)};
        InspectorChoiceOptions choices=new InspectorChoiceOptions(new InspectorToolLayout(u,u.toolPages[1]),names,
                new String[]{"trackRuleView","trackLineRaw","trackLineResult"},
                new String[]{u.s(pv_track_rule_hint),u.s(pv_track_line_hint),u.s(data.meters==null ? pv_track_line_none : pv_track_line_post_hint)},
                comparison.methodIndex(),index->{
                    sheet.dialog.dismiss();
                    comparison.switchMethod(index);
                });
        if (names.length>2 && data.meters==null) {
            View option=choices.findViewWithTag("puntivia.trackLineResult");
            option.setEnabled(false);
            option.setAlpha(.55f);
        }
        sheet.content.addView(choices);
        presentSheet(sheet);
    }

    private void editTolerance(double value) {
        InspectorSheet sheet=new InspectorSheet(u,u.s(pv_track_line_exact));
        InspectorInputField field=new InspectorInputField(u,u.s(pv_track_line_tolerance),"0")
                .number(true,false,"m").helper(u.s(pv_track_line_explanation))
                .validation(text->!text.trim().isEmpty() && InspectorTrackProcessing.Rule.ACCURACY.accepts(text) ?
                        null : u.s(pv_track_line_invalid));
        field.edit.setTag("puntivia.trackToleranceValue");
        field.edit.setText(InspectorLineTolerance.decimal(value));
        field.setPadding(0,0,0,u.dp(16));
        sheet.content.addView(field,new LinearLayout.LayoutParams(-1,-2));
        TextView save=u.button(pv_apply,"trackApplyTolerance",()->{
            if (!field.validate()) return;
            double meters=Double.parseDouble(field.edit.getText().toString().trim());
            sheet.dialog.dismiss();
            comparison.adjust(meters);
        });
        InspectorActionButton.style(save,u,true,false,10,InspectorActionButton.Elevation.ON_FACE);
        sheet.content.addView(save,new LinearLayout.LayoutParams(-1,u.dp(48)));
        presentSheet(sheet);
    }

    private void editRules() {
        InspectorSheet sheet=new InspectorSheet(u,u.s(pv_track_rules));
        sheet.readingTitle(u.s(pv_track_rules),null,true);
        new InspectorTrackRules(host,comparison.data()).edit(sheet,comparison::apply);
        presentSheet(sheet);
    }

    private void decision() {
        InspectorTrackLine line=comparison.line();
        InspectorSheet sheet=new InspectorSheet(u,u.s(line==null ? pv_track_processing_info : pv_track_line_inspect));
        if (line!=null) reportSheet(sheet).vertices(line,comparison.data(),comparison.point());
        else reportSheet(sheet).processing(new InspectorTrackRules(host,comparison.data()),comparison.point());
        presentSheet(sheet);
    }

    private InspectorReportSheet reportSheet(InspectorSheet sheet) {
        return new InspectorReportSheet(host,track,scope,sheet,position -> {
            sheet.dialog.dismiss();
            showMode(0);
            sample(position);
        });
    }

    private void chooseMetric() {
        InspectorSheet sheet = new InspectorSheet(u,u.s(pv_track_metrics));
        InspectorChoiceOptions choices = new InspectorChoiceOptions(new InspectorToolLayout(u,u.toolPages[1]),
                new String[]{u.s(pv_track_pair),u.s(pv_track_accuracy_info),u.s(pv_track_intervals),u.s(pv_track_speeds),u.s(pv_track_sources)},
                new String[]{"trackSpacingMetric","trackAccuracyMetric","trackIntervalMetric","trackSpeedMetric","trackSourceMetric"},
                new String[]{analysis.pairHint(),analysis.pointName(),analysis.intervalHint(),analysis.speedHint(),analysis.pointName()},
                analysis.metric().ordinal(),index -> {
                    sheet.dialog.dismiss();
                    analysis.showMetric(InspectorTrackProfile.Metric.values()[index]);
                });
        choices.reading(0,analysis.spacingReading());
        choices.reading(1,analysis.accuracyReading());
        choices.reading(2,analysis.intervalReading());
        choices.reading(3,analysis.speedReading());
        choices.reading(4,analysis.sourceReading());
        sheet.content.addView(choices);
        presentSheet(sheet);
    }

    private void comparisonDetails(boolean direct) {
        InspectorSheet sheet = new InspectorSheet(u,u.s(analysis.detailsTitle()));
        if (!direct && analysis.metric() == InspectorTrackProfile.Metric.SOURCES) {
            new InspectorTrackSourceSheet(host,track,sheet,analysis).show(host,track,scope);
            presentSheet(sheet);
            return;
        }
        InspectorReportSheet reports = reportSheet(sheet);
        if (direct) reports.focusTimeline(analysis);
        else reports.comparison(analysis);
        presentSheet(sheet);
    }

    void showMapError(LocationProblem error) {
        mapError.setText(u.s(pv_track_map_error)+" · "+host.fmt.problem(error));
        mapError.setVisibility(View.VISIBLE);
    }

    void setFollow(boolean value) {
        following = value;
        surface.follow(value);
        follow.setSelected(value);
        follow.setImageResource(value ? R.drawable.pv_track_follow_active : R.drawable.pv_track_follow);
        InspectorActionButton.style(follow,u,value,false,CONTROL_RADIUS,InspectorActionButton.Elevation.ON_FACE);
    }

    private void sample(int i) {
        pause();
        InspectorTrack.Stop target = track.stops.get(i);
        render(i,target.coordinate,target.progressMs,target.timeMs,false);
    }

    private void seek(long value) {
        pause();
        try { display(track.playback.frameAt(value)); }
        catch (LocationProblem problem) { report(problem); }
    }

    private void display(TrackPlayback.Frame frame) {
        render(track.lastStop(frame.progressMs),frame.coordinate,frame.progressMs,frame.sampledAtMs,frame.interpolated);
    }

    private InspectorRecordingIndex.Resume resumeAt(int i) {
        if (track.recording==null || i<=0) return null;
        InspectorTrack.Stop current=track.stops.get(i);
        if (current.section==0) return null;
        int start=track.cuts[current.section-1];
        // A playback frame may skip the exact cut. Carry the origin over the first interval,
        // including coincident samples, without adding a pause to the playback clock.
        if (current.progressMs!=track.stops.get(start).progressMs) return null;
        return track.recording.boundary(track.stops.get(start-1).report,track.stops.get(start).report);
    }

    private String resumeReason(InspectorRecordingIndex.Resume resume) {
        if (resume.reason==InspectorRecordingArchive.Kind.FAILURE) return u.s(pv_recording_retried);
        return u.s(resume.reason==InspectorRecordingArchive.Kind.BACKGROUND ? pv_recording_foreground : pv_recording_resumed);
    }

    private void render(int i, GeoPoint position, long progress, long time, boolean interpolated) {
        InspectorTrack.Repeat group = track.repeatedAt(i,interpolated);
        boolean newSection = point == null || track.stops.get(index).section != track.stops.get(i).section
                || group != track.repeatedAt(index,estimated);
        boolean resumeChanged = track.recording!=null && index!=i &&
                (resumeAt(index)!=null || resumeAt(i)!=null);
        index = i;
        point = position;
        at = progress;
        timeMs = time;
        estimated = interpolated;
        InspectorTrack.Stop stop = track.stops.get(i);
        SpannableString face = new SpannableString(history.readingTime(time,true));
        face.setSpan(new RelativeSizeSpan(.63f),8,face.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        face.setSpan(new ForegroundColorSpan(InspectorOptics.etch(u)),8,face.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        clock.setText(face);
        String date = history.date(time,false);
        String kind = group == null ? readingKind() : u.s(track.receiptTimeline ? pv_track_received : pv_track_sampled);
        if (!date.equals(day) || !kind.equals(reading)) {
            day = date;
            reading = kind;
            displayStamp(day,kind);
        }
        if (newSection || resumeChanged) {
            InspectorRecordingIndex.Resume resume=resumeAt(i);
            if (resume==null) readout.showSection(stop.section+1,track.sections,group==null ? 0 : group.last-group.first+1);
            else readout.showResume(stop.section+1,track.sections,resumeReason(resume),
                    resume.elapsed<0 ? null : InspectorTrackRuler.elapsed(resume.elapsed,resume.elapsed));
        }
        readout.display(at);
        previous.setEnabled(i > 0 || estimated);
        next.setEnabled(i < track.measured-1);
        ruler.display(at);
        surface.display(point, index, estimated, at);
    }

    private void displayStamp(String day, String kind) {
        String value = day+"  ·  "+kind;
        String full = scope.label(u)+"  ·  "+value;
        android.text.TextPaint paint = new android.text.TextPaint(stamp.getPaint());
        paint.setTextSize(u.dp(10));
        stamp.setText(paint.measureText(full) < stamp.getWidth()-u.dp(6) ? full : value);
        stamp.setContentDescription(full);
    }

    private String readingKind() {
        String kind = u.s(!estimated ? pv_track_observed
                : track.repeatedAt(index,true) == null ? pv_track_interpolated : pv_track_between);
        return track.receiptTimeline ? u.s(pv_track_received)+" · "+kind : kind;
    }

    private void details() {
        pause();
        InspectorTrack.Stop sample = track.stops.get(index);
        InspectorTrack.Repeat group = track.repeatedAt(index,estimated);
        String source = estimated ? u.s(group == null ? pv_track_interpolation_note : pv_track_same_note)
            : history.source(sample.source) + (sample.accuracy == null ? "" : " · ± " + host.fmt.distance(sample.accuracy));
        InspectorSheet sheet = new InspectorSheet(u,u.s(pv_track_details));
        sheet.tallReading(scope.request!=null);
        int etch = InspectorOptics.etch(u);
        LinearLayout heading = u.row();
        TextView kind = u.text(13,etch,true);
        kind.setText(readingKind());
        heading.addView(kind,new LinearLayout.LayoutParams(0,-2,1));
        TextView system = u.text(13,etch,true);
        system.setText(InspectorCoordinateText.systemName(point.coordinateSystem));
        heading.addView(system);
        sheet.content.addView(heading,new LinearLayout.LayoutParams(-1,-2));
        line(sheet,history.date(timeMs,true),14,u.sub,false);
        coordinate(sheet,pv_longitude,point.longitude);
        coordinate(sheet,pv_latitude,point.latitude);
        line(sheet,source,14,u.sub,false);
        InspectorMarkEditor.add(host,sheet.content,track,scope,InspectorReviewMark.replay(track,index,estimated ? at : -1));
        if (group != null) {
            long start = track.stops.get(group.first).timeMs, end = track.stops.get(group.last).timeMs;
            boolean sameDay = history.date(start,false).equals(history.date(end,false));
            String interval = sameDay ? history.readingTime(start,true)+" – "+history.readingTime(end,true)
                    : history.date(start,true)+" – "+history.date(end,true);
            line(sheet,u.s(pv_track_same_observations,group.last-group.first+1),14,etch,true);
            line(sheet,interval,14,u.sub,false);
        }
        View rule = new View(u.context);
        rule.setBackgroundColor(u.outline);
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1,1);
        gap.setMargins(0,u.dp(14),0,u.dp(6));
        sheet.content.addView(rule,gap);
        line(sheet,scope.title(u),15,etch,true);
        String range = scope.range(history);
        if (!range.isEmpty()) line(sheet,range,13,u.sub,false);
        if (scope.partial) line(sheet,u.s(pv_review_partial),13,u.sub,false);
        InspectorRecordingIndex.Resume resume=sample.section==0 ? null : resumeAt(track.cuts[sample.section-1]);
        if (resume!=null) line(sheet,resumeReason(resume)+(resume.elapsed<0 ? "" :
                " · "+InspectorTrackRuler.elapsed(resume.elapsed,resume.elapsed)),14,u.ink,false);
        line(sheet,u.s(pv_track_stats,track.measured,track.retained,track.sections),15,u.ink,true);
        line(sheet,u.s(pv_track_elapsed)+"  "+readout.durationText,14,u.ink,false);
        if (track.receiptTimeline) line(sheet,u.s(pv_track_receipt_note),14,etch,false);
        line(sheet,u.s(track.singlePlace ? pv_track_same_track : pv_track_note),14,u.sub,false);
        if (track.hasGaps) line(sheet,u.s(pv_track_gap_note),14,u.sub,false);
        presentSheet(sheet);
    }

    private void presentSheet(InspectorSheet sheet) {
        details = sheet.dialog;
        sheet.onDismiss(() -> { if (details == sheet.dialog) details = null; });
        sheet.show();
    }

    private void coordinate(InspectorSheet sheet, int label, double degrees) {
        LinearLayout pair = u.row();
        pair.setPadding(0,u.dp(5),0,0);
        TextView name = u.text(13,u.sub,false);
        name.setText(label);
        pair.addView(name,new LinearLayout.LayoutParams(u.dp(InspectorOptics.chinese(u) ? 48 : 98),-2));
        TextView value = u.text(19,u.ink,false);
        value.setTypeface(Typeface.MONOSPACE);
        value.setSingleLine();
        if (Build.VERSION.SDK_INT >= 26)
            value.setAutoSizeTextTypeUniformWithConfiguration(12,19,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        value.setText(String.format(java.util.Locale.ROOT,"%.8f°",degrees));
        pair.addView(value,new LinearLayout.LayoutParams(0,u.dp(29),1));
        sheet.content.addView(pair,new LinearLayout.LayoutParams(-1,-2));
    }

    private void line(InspectorSheet sheet, String value, int size, int color, boolean strong) {
        TextView label = u.text(size,color,strong);
        label.setPadding(0,u.dp(8),0,0);
        label.setLineSpacing(u.dp(3),1);
        label.setText(value);
        sheet.content.addView(label,new LinearLayout.LayoutParams(-1,-2));
    }

    private void report(LocationProblem error) {
        pause();
        details = new AlertDialog.Builder(host,u.dark ? AlertDialog.THEME_DEVICE_DEFAULT_DARK : AlertDialog.THEME_DEVICE_DEFAULT_LIGHT)
                .setTitle(u.s(pv_track_review)).setMessage(host.fmt.problem(error)).setPositiveButton(u.s(pv_close),null).show();
    }

    private void changeSpeed() {
        if (playing) tick();
        setSpeed(speed==4 ? 1 : speed*2);
    }
    private void setSpeed(int value) {
        speed=value;
        rate.setText(speed+"×");
        rate.setContentDescription(u.s(pv_track_rate)+" · "+rate.getText());
        if (playing) { started = SystemClock.elapsedRealtime(); origin = at; surface.setPlaybackRate(speed); }
    }

    private void toggle() {
        if (playing) { tick(); pause(); return; }
        if (at == track.playback.durationMs) sample(0);
        started = SystemClock.elapsedRealtime();
        origin = at;
        playing = true;
        surface.setPlaybackRate(speed);
        play.setImageResource(R.drawable.pv_track_pause);
        play.setContentDescription(u.s(pv_track_pause));
        canvas.postOnAnimation(this);
    }

    private void pause() {
        if (!playing) return;
        canvas.removeCallbacks(this);
        playing = false;
        surface.setPlaybackRate(0);
        play.setImageResource(R.drawable.pv_track_play);
        play.setContentDescription(u.s(pv_track_play));
    }

    private void tick() {
        try {
            display(track.playback.advance(origin,SystemClock.elapsedRealtime()-started,speed));
            if (at == track.playback.durationMs) pause();
        } catch (LocationProblem error) { report(error); }
    }

    @Override public void run() {
        if (!playing || !canvas.hasWindowFocus() || !host.runtime.hasConsent()) { pause(); return; }
        tick();
        if (playing) canvas.postOnAnimationDelayed(this,20);
    }

    void foreground(boolean visible) {
        if (!visible) pause();
        if (surface != null) {
            if (visible) surface.resume();
            else surface.pause();
        }
    }

    void release() {
        pause();
        if (details != null) details.dismiss();
        if (withdrawal != null) withdrawal.close();
        if (modes != null) modes.close();
        if (comparison!=null) comparison.close();
        if (summary==null) surface.close();
        else canvas.removeView(frame);
        if (host.trackPlayer == this) host.trackPlayer = null;
    }
}
