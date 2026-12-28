package com.sandrox.puntivia.inspector;

import android.content.DialogInterface;
import android.graphics.*;
import android.os.Build;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import java.util.Locale;
import static com.sandrox.puntivia.inspector.R.string.*;
import static com.sandrox.puntivia.inspector.InspectorRecording.State;

/** The screen borrows the map. Closing it never closes the foreground recording. */
final class InspectorRecordingScreen extends InspectorTrackWindow implements Runnable {
    private final InspectorRecording recording;
    final InspectorTrackMap surface;
    private final InspectorReceiptScale scale;
    private final ImageView follow, full;
    private final TextView state, age, clock, distance, accuracy, speed, source, accepted, discarded, errors, mapError;
    private final InspectorActionButton primary, finish;
    private Subscription withdrawal, compass;
    private InspectorDialog confirm;
    boolean following;
    private boolean visible, showingEnd;

    static void open(PuntiviaInspectorActivity host, InspectorTrackMap.Camera camera, boolean following) {
        if (host.recordingScreen != null) return;
        if (!host.runtime.hasConsent() || (host.recording.state == State.READY && !host.ready())) {
            host.accessAction();
            return;
        }
        InspectorRecordingScreen screen = new InspectorRecordingScreen(host);
        host.recordingScreen = screen;
        screen.show();
        screen.withdrawal = host.runtime.onConsentWithdrawn(screen::dismiss);
        screen.surface.open(camera);
        screen.follow(following);
        host.recording.changed = screen::render;
        screen.foreground(true);
    }

    static int status(InspectorRecording model) {
        switch (model.state) {
            case READY: return pv_recording_ready;
            case RUNNING: return model.capture.latest == null ? pv_recording_waiting : pv_recording_running;
            case PAUSED: return pv_recording_paused;
            case BACKGROUND: return pv_recording_background;
            case FAILED: return pv_recording_failed;
            case FULL: return pv_recording_full;
            case ENDED: return pv_recording_ended;
            default: throw new AssertionError(model.state);
        }
    }

    private InspectorRecordingScreen(PuntiviaInspectorActivity host) {
        super(host,"puntivia.recording");
        recording = host.recording;
        mapError = u.text(13,u.bad,true);
        mapError.setBackground(u.shape(u.pane,12,false));
        mapError.setPadding(u.dp(12),u.dp(8),u.dp(12),u.dp(8));
        mapError.setVisibility(View.GONE);
        surface = new InspectorTrackMap(host,null,() -> follow(false),this::showError);
        canvas.addView(surface,new FrameLayout.LayoutParams(-1,-1));
        android.content.res.Configuration config = host.getResources().getConfiguration();
        boolean wide = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && config.screenWidthDp>=550;
        frame.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        canvas.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        FrameLayout area = new FrameLayout(u.context);
        frame.addView(area,new LinearLayout.LayoutParams(wide ? 0 : -1,wide ? -1 : 0,1));
        View back = icon(area,"recordingBack",pv_back,R.drawable.pv_down,Gravity.TOP|Gravity.LEFT,this::dismiss);
        full = icon(area,"recordingOverview",pv_track_full,R.drawable.pv_track_full,Gravity.TOP|Gravity.RIGHT,this::overview);
        follow = icon(area,"recordingFollow",pv_recording_follow,R.drawable.pv_track_follow,Gravity.BOTTOM|Gravity.RIGHT,
                () -> follow(!following));
        TextView title = label(15,u.ink,true,Gravity.CENTER);
        title.setText(u.s(pv_recording_title));
        title.setBackground(u.shape(u.pane,20,false));
        title.setPadding(u.dp(14),0,u.dp(14),0);
        FrameLayout.LayoutParams chip = new FrameLayout.LayoutParams(-2,u.dp(40),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        chip.topMargin = u.dp(16);
        area.addView(title,chip);
        area.addView(mapError,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        area.addOnLayoutChangeListener((v,left,top,right,bottom,ol,ot,or,ob) -> {
            int available = Math.max(1,right-left-u.dp(134));
            if (title.getMaxWidth()!=available) title.setMaxWidth(available);
            Rect control = new Rect();
            follow.getHitRect(control);
            control.offset(left,top);
            surface.viewport(new InspectorTrackFraming(new Rect(left,top,right,bottom),top+back.getBottom(),
                    control,wide,v.getResources().getDisplayMetrics().density));
        });

        ScrollView panel = new ScrollView(u.context);
        panel.setBackground(InspectorOptics.material(u,InspectorOptics.Material.FACE,23));
        panel.setClipToOutline(true);
        panel.setFillViewport(true);
        int width = u.dp(Math.min(395,Math.max(300,config.screenWidthDp/2)));
        int height = u.dp(Math.min(324,Math.max(230,config.screenHeightDp-278)));
        LinearLayout.LayoutParams panelFrame = new LinearLayout.LayoutParams(wide ? width : -1,wide ? -1 : height);
        panelFrame.setMargins(u.dp(10),wide ? u.dp(8) : 0,u.dp(10),u.dp(8));
        frame.addView(panel,panelFrame);
        LinearLayout content = u.column();
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(0,u.dp(14),0,u.dp(14));
        panel.addView(content,new ScrollView.LayoutParams(-1,-2));

        LinearLayout status = row(content,22);
        state = cell(status,13,u.ink,true,Gravity.LEFT,1);
        state.setTag("puntivia.recordingStatus");
        age = cell(status,12,u.sub,false,Gravity.RIGHT,1.18f);
        LinearLayout heads = row(content,21);
        cell(heads,11,u.sub,false,Gravity.LEFT,1).setText(pv_recording_time);
        cell(heads,11,u.sub,false,Gravity.RIGHT,1).setText(pv_track_length);
        LinearLayout readings = row(content,43);
        clock = cell(readings,34,u.ink,false,Gravity.LEFT,1.52f);
        clock.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        clock.setFontFeatureSettings("tnum");
        clock.setTag("puntivia.recordingClock");
        distance = cell(readings,25,u.ink,false,Gravity.RIGHT,1);
        distance.setTypeface(u.numericSerif);
        LinearLayout counts = row(content,26);
        cell(counts,11,u.sub,false,Gravity.LEFT,.6f).setText(pv_recording_total);
        accepted = cell(counts,12,u.dark ? 0xff9aeaf3 : 0xff006878,true,Gravity.LEFT,1.22f);
        accepted.setPadding(0,0,u.dp(3),0);
        accepted.setTag("puntivia.recordingAccepted");
        discarded = cell(counts,12,InspectorOptics.etch(u),true,Gravity.CENTER,1.18f);
        discarded.setPadding(u.dp(3),0,u.dp(3),0);
        errors = cell(counts,12,u.sub,true,Gravity.RIGHT,1);
        scale = new InspectorReceiptScale(u,recording);
        content.addView(scale,new LinearLayout.LayoutParams(-1,u.dp(72)));
        LinearLayout metrics = row(content,53);
        accuracy = metric(metrics,pv_recording_accuracy,Gravity.LEFT,1);
        speed = metric(metrics,pv_recording_speed,Gravity.CENTER,1.12f);
        source = metric(metrics,pv_recording_source,Gravity.RIGHT,1.16f);
        content.addView(new View(u.context),new LinearLayout.LayoutParams(1,u.dp(11)));
        LinearLayout actions = row(content,48);
        primary = action(actions,"recordingPrimary",true,this::activate);
        finish = action(actions,"recordingFinish",false,() -> confirm(false));
        finish.setText(pv_recording_stop);
    }

    private LinearLayout row(LinearLayout parent, int height) {
        LinearLayout row = u.row();
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(-1,u.dp(height));
        layout.setMargins(u.dp(17),0,u.dp(17),0);
        parent.addView(row,layout);
        return row;
    }

    private TextView label(int size,int color,boolean strong,int align) {
        TextView text = u.text(size,color,strong);
        text.setMaxLines(1);
        text.setIncludeFontPadding(false);
        text.setGravity(align|Gravity.CENTER_VERTICAL);
        fit(text,size);
        return text;
    }

    private void fit(TextView text,int size) {
        if (Build.VERSION.SDK_INT >= 26) text.setAutoSizeTextTypeUniformWithConfiguration(
                u.dp(Math.min(11,size-2)),Math.round(u.dp(size)*Math.min(1.18f,
                        u.context.getResources().getConfiguration().fontScale)),1,TypedValue.COMPLEX_UNIT_PX);
    }

    private TextView cell(LinearLayout row,int size,int color,boolean strong,int align,float weight) {
        TextView text = label(size,color,strong,align);
        row.addView(text,new LinearLayout.LayoutParams(0,-1,weight));
        return text;
    }

    private TextView metric(LinearLayout row,int key,int align,float weight) {
        LinearLayout pair = u.column();
        pair.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(pair,new LinearLayout.LayoutParams(0,-1,weight));
        TextView label = label(11,u.sub,false,align);
        label.setText(key);
        pair.addView(label,new LinearLayout.LayoutParams(-1,u.dp(19)));
        TextView value = label(15,u.ink,true,align);
        pair.addView(value,new LinearLayout.LayoutParams(-1,u.dp(23)));
        return value;
    }

    private InspectorActionButton action(LinearLayout row,String id,boolean main,Runnable tap) {
        InspectorActionButton button = new InspectorActionButton(u);
        button.setMaxLines(1);
        button.setPadding(u.dp(6),0,u.dp(6),0);
        fit(button,15);
        InspectorActionButton.style(button,u,main,false,12,InspectorActionButton.Elevation.ON_FACE);
        u.markAction(button,id);
        button.setOnClickListener(v -> tap.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,-1,main ? 1.5f : 1);
        if (!main) lp.leftMargin = u.dp(10);
        row.addView(button,lp);
        return button;
    }

    private ImageView icon(FrameLayout area,String id,int key,int glyph,int gravity,Runnable tap) {
        ImageView button = new ImageView(u.context);
        button.setImageResource(glyph);
        button.setContentDescription(u.s(key));
        int inset = u.dp(glyph == R.drawable.pv_down ? 9 : 13);
        button.setPadding(inset,inset,inset,inset);
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        InspectorActionButton.style(button,u,false,false,24,InspectorActionButton.Elevation.ON_FACE);
        u.markAction(button,id);
        button.setOnClickListener(v -> tap.run());
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(u.dp(48),u.dp(48),gravity);
        p.setMargins(u.dp(12),u.dp(12),u.dp(12),u.dp(60));
        area.addView(button,p);
        return button;
    }

    private void follow(boolean enabled) {
        following = enabled;
        surface.follow(enabled);
        follow.setSelected(enabled);
        follow.setImageResource(enabled ? R.drawable.pv_track_follow_active : R.drawable.pv_track_follow);
        InspectorActionButton.style(follow,u,enabled,false,24,InspectorActionButton.Elevation.ON_FACE);
    }
    private void overview() { follow(false); surface.overview(); }

    private void showError(LocationProblem problem) {
        mapError.setText(host.fmt.problem(problem));
        mapError.setVisibility(View.VISIBLE);
    }

    private boolean ended() { return recording.state == State.ENDED || recording.state == State.FULL; }

    private void activate() {
        if (recording.running()) recording.stop(State.PAUSED);
        else if (ended()) confirm(true);
        else start();
    }

    private void start() {
        if (!host.ready()) {
            dismiss();
            host.accessAction();
            return;
        }
        if (ended()) follow(true);
        recording.start(host.runtime,host.requestPolicy);
    }

    private void confirm(boolean replace) {
        confirm = new InspectorDialog(u);
        confirm.setTitle(u.s(replace ? pv_recording_replace_title : pv_recording_end_title));
        confirm.setMessage(u.s(replace ? pv_recording_replace_body : pv_recording_end_body));
        confirm.setButton(DialogInterface.BUTTON_NEGATIVE,u.s(pv_cancel),false,null);
        confirm.setButton(DialogInterface.BUTTON_POSITIVE,u.s(replace ? pv_recording_start : pv_recording_stop),
                replace,(dialog,which) -> {
                    if (replace) start(); else recording.stop(State.ENDED);
                });
        confirm.show();
    }

    private void render() {
        InspectorRecording.Capture data = recording.capture;
        State mode = recording.state;
        state.setText(u.s(pv_recording_status,u.s(status(recording))));
        state.setTextColor(mode == State.FAILED ? u.bad : recording.running() ? u.success : u.sub);
        primary.setText(ended() ? pv_recording_replace : mode == State.READY ? pv_recording_start :
                mode == State.FAILED ? pv_recording_retry : recording.running() ? pv_recording_pause : pv_recording_resume);
        finish.setVisibility(ended() || mode == State.READY ? View.GONE : View.VISIBLE);
        int controls = data.path.isEmpty() ? View.INVISIBLE : View.VISIBLE;
        follow.setVisibility(ended() ? View.INVISIBLE : controls);
        full.setVisibility(controls);
        Double length = data.distance();
        distance.setText(length == null ? "—" : host.fmt.distance(length));
        accepted.setText(u.s(pv_recording_accepted,data.path.size()));
        discarded.setText(u.s(pv_recording_discarded,data.discarded));
        errors.setText(u.s(pv_recording_errors,data.errors));
        errors.setTextColor(data.errors == 0 ? u.sub : u.bad);
        InspectorTrackReports.Entry fix = data.latest;
        accuracy.setText(fix == null || fix.accuracy == null ? "—" : host.fmt.distance(fix.accuracy));
        speed.setText(fix == null || fix.speedMetersPerSecond == null ? "—" :
                String.format(Locale.ROOT,"%.1f m/s",fix.speedMetersPerSecond));
        source.setText(fix == null ? "—" : InspectorTrackSourcePlot.name(u,InspectorTrackSources.label(fix.source)));
        scale.ticking(visible && recording.running());
        run();
        if (ended() && !showingEnd && !data.path.isEmpty()) overview();
        showingEnd = ended();
    }

    @Override public void run() {
        canvas.removeCallbacks(this);
        if (!visible) return;
        InspectorRecording.Capture data = recording.capture;
        long now = System.currentTimeMillis(), seconds = recording.elapsed()/1000;
        boolean fresh = recording.running() && data.fresh(now);
        clock.setText(String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60));
        if (recording.state == State.READY) age.setText(pv_recording_scope);
        else if (ended()) age.setText(pv_recording_held);
        else if (recording.state == State.FAILED) age.setText(host.fmt.problem(recording.error));
        else if (data.latest == null) age.setText(data.reports.size() == data.since ? pv_recording_pending : pv_recording_no_fix);
        else if (!recording.running()) age.setText(u.s(pv_recording_latest,host.fmt.clock(data.latest.received)));
        else {
            Long sampled = data.latest.sampled;
            long stamp = sampled == null ? data.latest.received : sampled;
            int elapsed = (int)Math.max(0,Math.min(Integer.MAX_VALUE,(now-stamp)/1000));
            String freshness = u.s(sampled == null ? pv_received_ago : pv_fresh_ago,host.fmt.duration(elapsed));
            age.setText(fresh ? freshness : u.s(pv_recording_stale,host.fmt.clock(stamp)));
        }
        surface.record(data,fresh,ended());
        if (fresh && compass == null) {
            compass = host.runtime.observeDeviceHeading(surface::heading);
        } else if (!fresh) stopHeading();
        if (recording.running()) canvas.postDelayed(this,500);
    }

    private void stopHeading() {
        if (compass != null) compass.close();
        compass = null;
    }

    void foreground(boolean active) {
        visible = active;
        if (active) { surface.resume(); render(); }
        else {
            canvas.removeCallbacks(this);
            scale.ticking(false);
            stopHeading();
            surface.pause();
        }
    }

    @Override protected void onStop() {
        foreground(false);
        if (confirm != null) confirm.dismiss();
        if (withdrawal != null) withdrawal.close();
        recording.changed = null;
        surface.close();
        if (host.recordingScreen == this) host.recordingScreen = null;
        super.onStop();
    }
}
