package com.sandrox.puntivia.inspector;

import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import com.sandrox.puntivia.location.*;
import java.util.Locale;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Playback owns only the expanded view's clock. No map, watch or device location is involved. */
final class InspectorTrackPlayer extends LinearLayout implements Runnable {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final TextView readout, position, play, rate;
    private final SeekBar slider;
    private final TrackPlayback player;
    private int speed = 1;
    private long at, origin, started;
    private boolean playing;

    static void load(LinearLayout parent, PuntiviaInspectorActivity host, InspectorToolLayout layout, String id) {
        parent.setPadding(layout.u.dp(16),0,layout.u.dp(16),layout.u.dp(14));
        parent.addView(layout.text(layout.u.s(pv_history_loading),13,layout.u.sub,false));
        host.history.track(id,(track,error) -> {
            parent.removeAllViews();
            if (!host.runtime.hasConsent() || !parent.isAttachedToWindow()) return;
            if (error != null) {
                parent.addView(layout.text(layout.u.s(pv_history_storage_failed) + " · " + InspectorHistory.describe(error),13,layout.u.bad,false));
            } else if (track.playback == null) {
                parent.addView(layout.text(layout.u.s(pv_track_unavailable),14,layout.u.sub,false));
            } else {
                parent.addView(new InspectorTrackPlayer(host, layout, track),new LayoutParams(-1,-2));
            }
        });
    }

    private InspectorTrackPlayer(PuntiviaInspectorActivity host, InspectorToolLayout layout, InspectorTrack track) {
        super(layout.u.context);
        this.layout = layout;
        this.host = host;
        player = track.playback;
        setOrientation(VERTICAL);
        setTag("puntivia.trackPlayer");
        InspectorViews u = layout.u;
        addView(layout.text(u.context.getString(pv_track_stats,track.measured,track.retained,track.sections),13,u.sub,false));
        addView(layout.text(host.fmt.distance(track.distanceMeters),25,u.ink,true));
        readout = layout.text("",15,u.ink,true);
        position = layout.text("",13,u.sub,false);
        readout.setFontFeatureSettings("tnum");
        position.setFontFeatureSettings("tnum");
        addView(readout); addView(position);
        slider = new SeekBar(getContext());
        slider.setTag("puntivia.trackSeek");
        slider.setContentDescription(u.s(pv_track_seek));
        slider.setMax(10000);
        slider.setProgressTintList(android.content.res.ColorStateList.valueOf(u.accent));
        slider.setThumbTintList(android.content.res.ColorStateList.valueOf(u.accent));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar bar) { stop(); }
            public void onStopTrackingTouch(SeekBar bar) {}
            public void onProgressChanged(SeekBar bar,int value,boolean fromUser) {
                if (!fromUser) return;
                stop();
                try {
                    render(player.frameAt(value == bar.getMax() ? player.durationMs :
                            Math.round(player.durationMs * (double)value / bar.getMax())));
                } catch (LocationProblem problem) { failed(problem); }
            }
        });
        addView(slider,new LayoutParams(-1,u.dp(44)));
        LinearLayout row = u.row();
        play = action(row,"trackPlay");
        rate = action(row,"trackRate");
        rate.setText("1×");
        play.setText(u.s(pv_track_play));
        play.setOnClickListener(v -> { if (playing) stop(); else start(); });
        rate.setOnClickListener(v -> {
            boolean resume = playing;
            stop();
            speed = speed == 4 ? 1 : speed * 2;
            rate.setText(speed + "×");
            if (resume) start();
        });
        addView(row);
        addView(layout.text(u.s(pv_track_note),12,u.sub,false));
        render(player.frameAt(0));
    }

    private TextView action(LinearLayout row,String key) {
        TextView label = layout.text("",15,layout.u.accent,true);
        label.setGravity(Gravity.CENTER);
        label.setTag("puntivia." + key);
        label.setMinHeight(layout.u.dp(48));
        row.addView(label,new LayoutParams(0,-2,1));
        return label;
    }

    private void start() {
        if (at >= player.durationMs) at = 0;
        playing = true;
        play.setText(layout.u.s(pv_track_pause));
        origin = at;
        started = SystemClock.elapsedRealtime();
        run();
    }
    private void stop() {
        playing = false;
        removeCallbacks(this);
        play.setText(layout.u.s(pv_track_play));
    }
    @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
    @Override public void run() {
        if (!playing || !isShown() || !hasWindowFocus() || !host.runtime.hasConsent()) { stop(); return; }
        try { render(player.advance(origin,SystemClock.elapsedRealtime() - started,speed)); }
        catch (LocationProblem problem) { failed(problem); return; }
        if (at < player.durationMs) postDelayed(this,50);
        else stop();
    }
    private void failed(LocationProblem problem) {
        stop();
        position.setText(problem.code + " · " + problem.getMessage());
        slider.setProgress((int)Math.round((double)at / player.durationMs * slider.getMax()));
    }
    private void render(TrackPlayback.Frame frame) {
        at = frame.progressMs;
        readout.setText(String.format(Locale.ROOT,"%.2f / %.2f s",at / 1000.0,player.durationMs / 1000.0));
        position.setText(host.fmt.point(frame.coordinate) + "\n" + new InspectorHistoryText(host).date(frame.sampledAtMs,true)
            + " · " + layout.u.s(frame.interpolated ? pv_track_interpolated : pv_track_observed));
        slider.setProgress((int)Math.round((double)at / player.durationMs * slider.getMax()));
    }
}
