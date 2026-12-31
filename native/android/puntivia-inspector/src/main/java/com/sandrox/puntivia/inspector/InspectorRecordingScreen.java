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

/** The screen borrows the map. Closing it never closes the recording. */
final class InspectorRecordingScreen extends InspectorTrackWindow implements Runnable {
    final InspectorRecording recording;
    final InspectorTrackMap surface;
    private final InspectorReceiptScale scale;
    private final ScrollView panel;
    private final ImageView follow, full, management, marks;
    private long marksRevision=-1;
    private String marksOwner;
    private final TextView title, name, total, notice, scope, background;
    private final LinearLayout statusRow;
    private final int compactHeight, noticeHeight;
    private final LinearLayout metrics, identity;
    private final TextView state, age, clock, distance, accuracy, speed, source, accepted, discarded, errors, mapError;
    private final InspectorActionButton primary, finish;
    private Subscription withdrawal, compass;
    private InspectorDialog confirm;
    private InspectorSheet sheet;
    InspectorBackgroundDetail periods;
    InspectorBackgroundDetail.Reading returnPeriod;
    private InspectorTrack review;
    private boolean reading, readErrorVisible;
    private final Runnable loading = () -> { if (reading) render(); };
    private InspectorReviewTransition handoff;
    boolean following;
    private boolean visible, showingEnd, hasLiveFrame;

    static void open(PuntiviaInspectorActivity host, InspectorTrackMap.Camera camera, boolean following) {
        open(host,camera,following,host.recording);
    }

    // A home shortcut borrows this map without adding the summary to the back stack.
    boolean directReading;
    private boolean openingReading;

    static void openShortcut(PuntiviaInspectorActivity host,InspectorPinDestination source,InspectorReviewMark.Position position) {
        InspectorRecording model=host.recording.snapshot(source.item,source.capture);
        open(host,null,false,model);
        InspectorRecordingScreen screen=host.recordingScreen;
        if(screen==null || screen.recording!=model) return;
        screen.directReading=true;
        screen.openingReading=true;
        if(source.intervals==null) screen.presentReview(source.track,null,position);
        else screen.openInterval(source.intervals.data,source.index,source.track,position);
        screen.openingReading=false;
    }

    private InspectorRecordingTransition expansion;
    static void openFromMap(PuntiviaInspectorActivity host,InspectorRecordingReturn source) {
        open(host,null,true,host.recording,source);
    }

    static void open(PuntiviaInspectorActivity host, InspectorTrackMap.Camera camera, boolean following, InspectorRecording model) {
        open(host,camera,following,model,null);
    }

    private static void open(PuntiviaInspectorActivity host, InspectorTrackMap.Camera camera, boolean following,
                             InspectorRecording model, InspectorRecordingReturn source) {
        if (host.recordingScreen != null || model.deleted) return;
        if (!host.runtime.hasConsent()) {
            host.accessAction();
            return;
        }
        model.prepare();
        InspectorRecordingScreen screen = new InspectorRecordingScreen(host,model);
        host.recordingScreen = screen;
        host.enterRecording(screen);
        screen.show();
        screen.withdrawal = host.runtime.onConsentWithdrawn(screen::dismiss);
        screen.surface.open(camera);
        // A restored manual camera takes precedence over a fresh overview, including
        // recreation while the recording is temporarily behind the player.
        screen.showingEnd=model.ended() && camera!=null && camera.view!=null;
        screen.follow(following);
        model.changed = () -> { if (screen.visible) screen.render(); };
        screen.foreground(true);
        if (source!=null) {
            screen.expansion = new InspectorRecordingTransition(screen,source,screen.panel,screen.scale);
            screen.expansion.start(null);
        }
    }

    static int status(InspectorRecording model) {
        if (model.loading) return pv_recording_loading;
        if (model.saving) return pv_recording_saving;
        if (model.renameFailed()) return pv_recording_rename_failed;
        if (model.storageError!=null) return model.ended() ? pv_recording_storage_failed : pv_recording_load_failed;
        switch (model.state) {
            case READY: return pv_recording_ready;
            case RUNNING: return model.capture.latest == null ? pv_recording_waiting : pv_recording_running;
            case PAUSED: return pv_recording_paused;
            case BACKGROUND: return pv_recording_background;
            case FAILED: return pv_recording_failed;
            case FULL: return pv_recording_full;
            case INTERRUPTED: return pv_recording_interrupted;
            case ENDED: return model.persistent ? pv_recording_saved : pv_recording_held;
            default: throw new AssertionError(model.state);
        }
    }

    InspectorRecordingScreen(PuntiviaInspectorActivity host, InspectorRecording model) {
        super(host,"puntivia.recording",host.recordsOnMap(model));
        recording = model;
        mapError = u.text(13,u.bad,true);
        mapError.setBackground(u.shape(u.pane,12,false));
        mapError.setPadding(u.dp(12),u.dp(8),u.dp(12),u.dp(8));
        mapError.setVisibility(View.GONE);
        surface = new InspectorTrackMap(host,null,() -> {
            if (host.trackPlayer!=null) host.trackPlayer.setFollow(false);
            else follow(false);
        },problem -> {
            if (host.trackPlayer!=null) host.trackPlayer.showMapError(problem);
            else showError(problem);
        });
        (onMap() ? u.mapBackdrop : canvas).addView(surface,new FrameLayout.LayoutParams(-1,-1));
        android.content.res.Configuration config = host.getResources().getConfiguration();
        boolean wide = config.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE && config.screenWidthDp>=550;
        frame.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        canvas.addView(frame,new FrameLayout.LayoutParams(-1,-1));
        FrameLayout area = new FrameLayout(u.context);
        frame.addView(area,new LinearLayout.LayoutParams(wide ? 0 : -1,wide ? -1 : 0,1));
        View back = icon(area,"recordingBack",pv_back,R.drawable.pv_down,Gravity.TOP|Gravity.LEFT,this::collapse);
        full = icon(area,"recordingOverview",pv_track_full,R.drawable.pv_track_full,Gravity.TOP|Gravity.RIGHT,this::overview);
        follow = icon(area,"recordingFollow",pv_recording_follow,R.drawable.pv_track_follow,Gravity.BOTTOM|Gravity.RIGHT,
                () -> follow(!following));
        title = label(15,u.ink,true,Gravity.CENTER);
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
            surface.summaryViewport(new InspectorTrackFraming(new Rect(left,top,right,bottom),top+back.getBottom(),
                    control,wide,v.getResources().getDisplayMetrics().density));
        });

        panel = new ScrollView(u.context);
        panel.setBackground(InspectorOptics.material(u,InspectorOptics.Material.FACE,23));
        panel.setClipToOutline(true);
        panel.setFillViewport(true);
        int width = u.dp(Math.min(395,Math.max(300,config.screenWidthDp/2)));
        int room=Math.max(230,config.screenHeightDp-278);
        int height=compactHeight=u.dp(Math.min(324,room));
        noticeHeight=wide ? -1 : u.dp(Math.min(374,room));
        LinearLayout.LayoutParams panelFrame = new LinearLayout.LayoutParams(wide ? width : -1,wide ? -1 : height);
        panelFrame.setMargins(u.dp(10),wide ? u.dp(8) : 0,u.dp(10),u.dp(8));
        frame.addView(panel,panelFrame);
        LinearLayout content = u.column();
        content.setGravity(Gravity.CENTER_VERTICAL);
        content.setPadding(0,u.dp(14),0,u.dp(14));
        panel.addView(content,new ScrollView.LayoutParams(-1,-2));

        statusRow = row(content,22);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        state = cell(statusRow,13,u.ink,true,Gravity.LEFT,1);
        state.setTag("puntivia.recordingStatus");
        background = label(11,u.dark ? 0xffa7d4ff : 0xff255887,true,Gravity.CENTER);
        background.setBackground(u.shape(u.dark ? 0x333c85c7 : 0x1c246db8,6,false));
        background.setPadding(u.dp(6),0,u.dp(6),0);
        background.setTag("puntivia.recordingDelivery");
        LinearLayout.LayoutParams badge = new LinearLayout.LayoutParams(-2,u.dp(22));
        badge.setMarginStart(u.dp(6));
        badge.setMarginEnd(u.dp(6));
        statusRow.addView(background,badge);
        age = cell(statusRow,12,u.sub,false,Gravity.RIGHT,1.18f);
        scope = label(13,u.ink,true,Gravity.CENTER);
        InspectorActionButton.style(scope,u,false,false,12,InspectorActionButton.Elevation.ON_FACE);
        scope.setCompoundDrawablesWithIntrinsicBounds(0,0,R.drawable.pv_down,0);
        scope.getCompoundDrawables()[2].mutate().setTint(InspectorOptics.etch(u));
        scope.setCompoundDrawablePadding(u.dp(4));
        scope.setPadding(u.dp(14),0,u.dp(8),0);
        u.markAction(scope,"recordingScope");
        scope.setOnClickListener(v -> chooseScope(false));
        statusRow.addView(scope,new LinearLayout.LayoutParams(-2,u.dp(44)));
        statusRow.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l == or-ol) return;
            scope.setMaxWidth(Math.round((r-l)*.62f));
            background.setMaxWidth(Math.round((r-l)*.32f));
            state.setMaxWidth(Math.round((r-l)*.29f));
        });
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
        total = cell(counts,11,u.sub,false,Gravity.LEFT,.6f);
        total.setText(pv_recording_total);
        accepted = cell(counts,12,u.dark ? 0xff9aeaf3 : 0xff006878,true,Gravity.LEFT,1.32f);
        accepted.setPadding(0,0,u.dp(3),0);
        accepted.setTag("puntivia.recordingAccepted");
        discarded = cell(counts,12,InspectorOptics.etch(u),true,Gravity.CENTER,1.2f);
        discarded.setTag("puntivia.recordingDiscarded");
        discarded.setPadding(u.dp(3),0,u.dp(3),0);
        errors = cell(counts,12,u.sub,true,Gravity.RIGHT,1.05f);
        errors.setTag("puntivia.recordingErrors");
        distance.setTag("puntivia.recordingDistance");
        scale = new InspectorReceiptScale(u,recording);
        scale.setOnClickListener(v -> readPeriods(scale.consumeTime()));
        scale.setClickable(false);
        content.addView(scale,new LinearLayout.LayoutParams(-1,u.dp(72)));
        metrics = row(content,53);
        accuracy = metric(metrics,pv_recording_accuracy,Gravity.LEFT,1);
        speed = metric(metrics,pv_recording_speed,Gravity.CENTER,1.12f);
        source = metric(metrics,pv_recording_source,Gravity.RIGHT,1.16f);
        identity = row(content,53);
        identity.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout naming = u.column();
        naming.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nameFrame = new LinearLayout.LayoutParams(0,-1,1);
        nameFrame.rightMargin = u.dp(10);
        identity.addView(naming,nameFrame);
        TextView caption = label(11,InspectorOptics.etch(u),true,Gravity.LEFT);
        caption.setText(pv_recording_name);
        naming.addView(caption,new LinearLayout.LayoutParams(-1,u.dp(18)));
        name = u.text(17,u.ink,true);
        name.setMaxLines(1);
        name.setGravity(Gravity.CENTER_VERTICAL);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTag("puntivia.recordingName");
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX,u.dp(17)*Math.min(1.18f,config.fontScale));
        naming.addView(name,new LinearLayout.LayoutParams(-1,u.dp(27)));
        naming.setOnClickListener(v -> editName());
        marks = u.icon(R.drawable.pv_bookmark_filled,u.ink);
        marks.setContentDescription(u.s(pv_review_marks));
        marks.setPadding(u.dp(12),u.dp(12),u.dp(12),u.dp(12));
        InspectorActionButton.style(marks,u,false,false,12,InspectorActionButton.Elevation.ON_FACE);
        u.markAction(marks,"recordingMarks");
        marks.setOnClickListener(v->read(false,true));
        LinearLayout.LayoutParams link=new LinearLayout.LayoutParams(u.dp(44),u.dp(44));
        link.rightMargin=u.dp(8);
        identity.addView(marks,link);
        marks.setVisibility(View.GONE);
        management = new ImageView(u.context);
        management.setImageResource(R.drawable.pv_more);
        management.setContentDescription(u.s(pv_recording_manage));
        management.setPadding(u.dp(12),u.dp(12),u.dp(12),u.dp(12));
        InspectorActionButton.style(management,u,false,false,12,InspectorActionButton.Elevation.ON_FACE);
        u.markAction(management,"recordingManage");
        management.setOnClickListener(v -> manage());
        identity.addView(management,new LinearLayout.LayoutParams(u.dp(44),u.dp(44)));
        identity.setVisibility(View.GONE);
        notice = label(13,u.ink,true,Gravity.LEFT);
        InspectorActionButton.style(notice,u,false,false,10,InspectorActionButton.Elevation.ON_FACE);
        notice.setMaxLines(2);
        notice.setCompoundDrawablesWithIntrinsicBounds(0,0,R.drawable.pv_chevron,0);
        notice.getCompoundDrawables()[2].mutate().setTint(InspectorOptics.etch(u));
        notice.setCompoundDrawablePadding(u.dp(6));
        notice.setPadding(u.dp(12),0,u.dp(10),0);
        u.markAction(notice,"recordingNotices");
        notice.setOnClickListener(v -> notices());
        LinearLayout.LayoutParams noteFrame=new LinearLayout.LayoutParams(-1,u.dp(44));
        noteFrame.setMargins(u.dp(17),u.dp(6),u.dp(17),0);
        content.addView(notice,noteFrame);
        notice.setVisibility(View.GONE);
        content.addView(new View(u.context),new LinearLayout.LayoutParams(1,u.dp(11)));
        LinearLayout actions = row(content,48);
        primary = action(actions,"recordingPrimary",true,this::activate);
        finish = action(actions,"recordingFinish",false,() -> {
            if (reading) return;
            if (recording.browsing()) {
                if (playable()) read(true); else dismiss();
            } else if (ended()) { review=null; follow(true); recording.newRecording(); }
            else confirm();
        });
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
        readErrorVisible=false;
        mapError.setText(host.fmt.problem(problem));
        mapError.setVisibility(View.VISIBLE);
    }

    private boolean ended() { return recording.ended(); }

    private void activate() {
        if (recording.storageError!=null) recording.retryStorage();
        else if (recording.running()) recording.stop(State.PAUSED);
        else if (recording.backgroundFailure()) chooseScope(true);
        else if (ended() && !recording.capture.reports.isEmpty()) read(!playable());
        else if (ended()) dismiss();
        else start();
    }

    private void chooseScope(boolean retry) {
        if (retry ? !recording.backgroundFailure() : recording.state != State.READY) return;
        sheet = new InspectorSheet(u,u.s(retry ? pv_recording_scope_retry : pv_recording_scope_title));
        if (retry) noticeLine(u.s(pv_recording_scope_retry_note),false);
        String[] titles = {u.s(retry ? pv_recording_scope_retry_pause : pv_recording_scope_pause),
                u.s(retry ? pv_recording_scope_retry_live : pv_recording_scope_live)};
        String[] hints = retry ? null : new String[]{u.s(pv_recording_scope_pause_note),u.s(pv_recording_scope_live_note)};
        sheet.content.addView(new InspectorChoiceOptions(new InspectorToolLayout(u,u.toolPages[1]),titles,
                new String[]{"recordingForeground","recordingBackground"},hints,
                retry ? -1 : recording.capture.backgroundAllowed ? 1 : 0, index -> {
            sheet.dialog.dismiss();
            if (!host.runtime.hasConsent() || (retry ? !recording.backgroundFailure() : recording.state != State.READY)) return;
            recording.selectBackground(index == 1);
            if (retry) start();
        }));
        sheet.show();
    }

    private void start() {
        if (!host.ready()) {
            dismiss();
            host.accessAction();
            return;
        }
        recording.start(host.runtime,host.requestPolicy,host.backgroundTask().delivery);
    }

    private void confirm() {
        confirm = new InspectorDialog(u);
        confirm.setTitle(pv_recording_end_title);
        confirm.setMessage(u.s(recording.persistent ? pv_recording_end_body : pv_recording_embedded_end));
        confirm.setButton(DialogInterface.BUTTON_NEGATIVE,u.s(pv_cancel),false,null);
        confirm.setButton(DialogInterface.BUTTON_POSITIVE,u.s(pv_recording_stop),false,
                (dialog,which) -> recording.stop(State.ENDED));
        confirm.show();
    }

    String recordingTitle() {
        InspectorRecording.Capture data=recording.capture;
        if (data.name!=null) return data.name;
        Locale locale=u.context.getResources().getConfiguration().getLocales().get(0);
        String pattern="zh".equals(locale.getLanguage()) ? "yyyy年M月d日  HH:mm" : "MMM d, yyyy  HH:mm";
        return new java.text.SimpleDateFormat(pattern,locale).format(new java.util.Date(data.started));
    }

    private boolean playable() { return recording.capture.distance()!=null; }

    private void updateNotice() {
        int count=recording.capture.interruptions.size();
        String text=recording.storageError!=null ? u.s(pv_recording_error_detail) :
                recording.nearLimit ? u.s(pv_recording_near_limit) : "";
        if (count>0) text+=(text.isEmpty() ? "" : "\n")+u.s(pv_recording_stops,count);
        notice.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        if (!text.contentEquals(notice.getText())) notice.setText(text);
        ViewGroup.LayoutParams layout=panel.getLayoutParams();
        int height=noticeHeight==-1 ? -1 : text.isEmpty() ? compactHeight : noticeHeight;
        if (height != -1 && scope.getVisibility() == View.VISIBLE) height += u.dp(22);
        if (layout.height!=height) { layout.height=height; panel.setLayoutParams(layout); }
    }

    private void noticeLine(String text,boolean heading) {
        TextView line=u.text(heading ? 15 : 14,heading ? u.ink : u.sub,heading);
        line.setPadding(0,u.dp(heading ? 16 : 6),0,u.dp(4));
        line.setText(text);
        sheet.content.addView(line,new LinearLayout.LayoutParams(-1,-2));
    }

    private void notices() {
        if (!host.runtime.hasConsent() || reading) return;
        sheet=new InspectorSheet(u,u.s(pv_recording_notices));
        if (recording.storageError!=null) {
            noticeLine(u.s(status(recording)),true);
            noticeLine(InspectorHistory.describe(recording.storageError),false);
            if (ended() && !recording.renameFailed()) noticeLine(u.s(pv_recording_write_hint),false);
        }
        if (recording.nearLimit) {
            noticeLine(u.s(pv_recording_near_limit),true);
            noticeLine(u.s(pv_recording_capacity_hint),false);
        }
        java.util.List<InspectorRecordingArchive.Event> issues=recording.capture.interruptions;
        if (!issues.isEmpty()) {
            noticeLine(u.s(pv_recording_stops,issues.size()),true);
            noticeLine(u.s(pv_recording_stop_hint),false);
            java.text.SimpleDateFormat stamp=new java.text.SimpleDateFormat("yyyy-MM-dd  HH:mm:ss.SSS",Locale.ROOT);
            for (int i=issues.size()-1;i>=0;i--) {
                InspectorRecordingArchive.Event issue=issues.get(i);
                noticeLine(stamp.format(new java.util.Date(issue.wall)),true);
                InspectorHistoryDatabase.Record row=issue.row;
                if (row==null) noticeLine(u.s(pv_recording_cause_missing),false);
                else {
                    String code=row.fields.get("nativeCode"), stage=row.fields.get("stage");
                    noticeLine(row.outcome+(code==null ? "" : " · "+code)+(stage==null ? "" : " · "+stage),false);
                }
            }
        }
        sheet.show();
    }

    private void manage() {
        if (reading || !ended() || !management.isEnabled()) return;
        sheet=new InspectorSheet(u,u.s(pv_recording_manage));
        if (!recording.saving && recording.storageError==null) {
            LinearLayout.LayoutParams pin=new LinearLayout.LayoutParams(-1,-2);
            pin.topMargin=u.dp(10);
            sheet.content.addView(InspectorArchivePin.action(host,u,recording.capture.id,true),pin);
        }
        manageAction(pv_recording_rename,"recordingRename",this::editName,false);
        if (recording.browsing()) manageAction(pv_library_delete,"libraryDelete",this::confirmDelete,true);
        else if (playable()) manageAction(pv_recording_reports,"recordingReports",() -> read(true),false);
        sheet.show();
    }

    private void manageAction(int text,String tag,Runnable action,boolean destructive) {
        TextView button=u.button(text,tag,() -> {
            sheet.dialog.dismiss();
            if (host.runtime.hasConsent()) action.run();
        });
        InspectorActionButton.style(button,u,false,destructive,10,InspectorActionButton.Elevation.NAVIGATION);
        LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(-1,u.dp(48));
        bounds.topMargin=u.dp(10);
        sheet.content.addView(button,bounds);
    }

    private void readPeriods(Long time) {
        if (reading || !ended() || recording.saving || recording.storageError != null) return;
        InspectorRecording.Capture capture = recording.capture;
        reading = true;
        host.recording.access(capture::distribution, (data, error) -> {
            if (!isShowing() || !host.runtime.hasConsent() || capture != recording.capture) return;
            reading = false;
            render();
            if (error != null) {
                readErrorVisible = true;
                mapError.setText(u.s(pv_recording_read_failed, InspectorHistory.describe(error)));
                mapError.setVisibility(View.VISIBLE);
                return;
            }
            if (readErrorVisible) { mapError.setVisibility(View.GONE); readErrorVisible = false; }
            if (visible && host.trackPlayer == null && (sheet == null || !sheet.dialog.isShowing()))
                showPeriods(data, data.backgroundIndex(time), false);
        });
    }

    private void showPeriods(InspectorBackgroundSnapshot data, int selected, boolean returning) {
        sheet = new InspectorSheet(u, u.s(pv_recording_periods));
        periods = InspectorBackgroundDetail.archived(host, this, sheet, data, selected, returning);
        InspectorBackgroundDetail showing = periods;
        sheet.onDismiss(() -> {
            showing.close();
            if (periods == showing) {
                periods = null;
                sheet = null;
                if(directReading && returnPeriod==null && host.trackPlayer==null && isShowing()) dismiss();
            }
        });
    }

    void restorePeriods(InspectorBackgroundDetail.Reading reading, boolean playing) {
        if (playing) returnPeriod = reading;
        else showPeriods(reading.data, reading.selected, true);
    }

    void openInterval(InspectorBackgroundSnapshot data,int index,InspectorTrack local,InspectorReviewMark.Position mark) {
        if(!isShowing() || !host.runtime.hasConsent() || recording.capture==null ||
                !data.id.equals(recording.capture.id) || host.trackPlayer!=null) return;
        if(local==null) { showPeriods(data,index,false); return; }
        returnPeriod=new InspectorBackgroundDetail.Reading(data,index);
        presentReview(local,null,mark);
        if(host.trackPlayer==null) returnPeriod=null;
    }

    void playPeriod(InspectorTrack track) {
        if (periods == null || sheet == null) return;
        returnPeriod = new InspectorBackgroundDetail.Reading(periods);
        sheet.dialog.dismiss();
        presentReview(track, null);
        if (host.trackPlayer == null) returnPeriod = null;
    }

    private void updateMarks(String id) {
        if(id==null) { marksOwner=null; marks.setVisibility(View.GONE); return; }
        if(id.equals(marksOwner) && marksRevision==host.recording.libraryRevision) return;
        marksOwner=id;
        marksRevision=host.recording.libraryRevision;
        host.recording.access(db->db.marks.read(new InspectorReviewMark.Target(id,true)).size(),(count,error)->{
            if(!host.runtime.hasConsent() || !id.equals(marksOwner)) return;
            marks.setVisibility(error!=null || count>0 ? View.VISIBLE : View.GONE);
            marks.setContentDescription(u.s(pv_review_marks)+(error==null ? " · "+count : ""));
        });
    }

    private void read(boolean reports) { read(reports,false); }

    private void read(boolean reports,boolean directory) {
        if (reading || !ended() || recording.saving || recording.storageError!=null) return;
        if (review!=null) { showReview(reports,directory); return; }
        InspectorRecording.Capture data=recording.capture;
        if (readErrorVisible) {
            mapError.setVisibility(View.GONE);
            readErrorVisible=false;
        }
        reading=true;
        // Avoid flashing a loading title for a local lookup that finishes before the next frame.
        canvas.postDelayed(loading,180);
        host.recording.access(data::review,(track,error) -> {
            if (!isShowing() || !host.runtime.hasConsent() || data!=recording.capture) return;
            canvas.removeCallbacks(loading);
            reading=false;
            render();
            if (error!=null) {
                readErrorVisible=true;
                mapError.setText(u.s(pv_recording_read_failed,InspectorHistory.describe(error)));
                mapError.setVisibility(View.VISIBLE);
                return;
            }
            review=track;
            if (visible && host.trackPlayer==null) showReview(reports,directory);
        });
    }

    private void showReview(boolean reports,boolean directory) {
        if(directory) {
            String id=review.recording.id;
            sheet=new InspectorMarkDirectory(host,new InspectorReviewMark.Target(id,true),review).showRecording(this,mark->{
                if(isShowing() && recording.capture!=null && id.equals(recording.capture.id)) presentReview(review,null,mark);
            },()->{ if(isShowing()) render(); });
            return;
        }
        if (reports || review.playback==null) {
            sheet=new InspectorSheet(u,u.s(pv_track_reports));
            new InspectorReportSheet(host,review,InspectorReviewScope.recording(recordingTitle()),sheet,null).timeline();
            sheet.show();
        } else presentReview(review,null);
    }

    void presentReview(InspectorTrack data, InspectorTrackPlayer.Session session) {
        presentReview(data,session,null);
    }

    private void presentReview(InspectorTrack data, InspectorTrackPlayer.Session session, InspectorReviewMark.Position mark) {
        if (host.trackPlayer!=null || !host.runtime.hasConsent()) return;
        if (!surface.canPlay(data)) {
            showError(new LocationProblem("mapUnavailable","recording","Recording positions unavailable"));
            return;
        }
        if (returnPeriod == null) review=data;
        scale.stopTransition();
        if (session!=null) frame.setVisibility(View.INVISIBLE);
        InspectorTrackPlayer.open(this,data,session,mark);
    }

    void compareInterval(InspectorTrackPlayer player,InspectorReviewMark mark) {
        if(returnPeriod==null || !host.runtime.hasConsent() || player!=host.trackPlayer) return;
        if(returnPeriod.localPlayback!=null) {
            InspectorTrackPlayer.Session prior=returnPeriod.localPlayback;
            if(!surface.canPlay(prior.focus.track)) { player.unavailable(); return; }
            returnPeriod.localPlayback=null;
            replacePlayer(player,prior.focus.track,prior,null);
            return;
        }
        if(mark==null || mark.period==null) { player.unavailable(); return; }
        if(review!=null) { compareInterval(player,mark,review); return; }
        InspectorRecording.Capture data=recording.capture;
        host.recording.access(data::review,(full,error)->{
            if(!isShowing() || !host.runtime.hasConsent() || player!=host.trackPlayer || data!=recording.capture) return;
            if(error!=null) { player.readFailure(InspectorHistory.describe(error)); return; }
            review=full;
            if(mark.matches(player.currentReading())) compareInterval(player,mark,full);
        });
    }

    private void compareInterval(InspectorTrackPlayer player,InspectorReviewMark mark,InspectorTrack full) {
        InspectorTrackPlayer.Session local=new InspectorTrackPlayer.Session(player);
        InspectorReviewMark.Position mapped=mark.inRecording(local.focus.track,full);
        if(mapped==null || full.playback==null || !surface.canPlay(full)) { player.unavailable(); return; }
        returnPeriod.localPlayback=local;
        replacePlayer(player,full,null,mapped);
    }

    private void replacePlayer(InspectorTrackPlayer player,InspectorTrack track,InspectorTrackPlayer.Session prior,
                               InspectorReviewMark.Position position) {
        if(handoff!=null) handoff.finish();
        handoff=null;
        player.release();
        presentReview(track,prior,position);
    }

    void transition(LinearLayout next,ScrollView destination,InspectorTrackRuler ruler,long received) {
        if(openingReading) { frame.setVisibility(View.INVISIBLE); return; }
        handoff=new InspectorReviewTransition(u,this,next);
        handoff.begin(panel,destination,scale,ruler,received);
    }

    void returnToSummary() {
        if(directReading) { dismiss(); return; }
        if (handoff!=null) handoff.finish();
        handoff=null;
        controls(frame);
        surface.endPlayback();
        frame.setVisibility(View.VISIBLE);
        frame.requestLayout();
        render();
        if (returnPeriod != null) {
            InspectorBackgroundDetail.Reading restore = returnPeriod;
            returnPeriod = null;
            if (visible && host.runtime.hasConsent()) restorePeriods(restore, false);
        }
    }

    private void collapse() {
        if (expansion==null || recording.ended()) dismiss();
        else if (!expansion.closing()) expansion.start(this::dismiss);
    }

    @Override public void onBackPressed() {
        if (host.trackPlayer!=null) host.trackPlayer.dismiss();
        else collapse();
    }

    private void confirmDelete() {
        if (recording.saving || !host.runtime.hasConsent()) return;
        InspectorRecording.Capture data=recording.capture;
        String stamp=new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.ROOT)
                .format(new java.util.Date(data.started));
        confirm=new InspectorDialog(u);
        confirm.setTitle(pv_library_delete_title);
        String identity=data.name==null ? stamp : data.name+"\n"+stamp;
        confirm.setMessage(identity+"\n\n"+u.s(pv_library_delete_body)+"\n"+u.s(pv_archive_remove_pin));
        confirm.setButton(DialogInterface.BUTTON_NEGATIVE,u.s(pv_cancel),false,null);
        confirm.setButton(DialogInterface.BUTTON_POSITIVE,u.s(pv_library_delete),true,(d,w) -> {
            if (!host.runtime.hasConsent()) return;
            recording.delete();
        });
        confirm.show();
    }

    private void editName() {
        if (reading || !ended() || !management.isEnabled()) return;
        String id=recording.capture.id;
        InspectorInputField field = new InspectorInputField(u,u.s(pv_recording_name),"").embedded().withoutLabel();
        EditText input = field.edit;
        input.setTag("puntivia.recordingInput");
        input.setText(name.getText());
        input.setSelection(input.length());
        InspectorDialog editor = new InspectorDialog(u);
        confirm = editor;
        editor.setTitle(pv_recording_rename);
        editor.setView(field);
        editor.setButton(DialogInterface.BUTTON_NEGATIVE,u.s(pv_cancel),false,null);
        editor.setButton(DialogInterface.BUTTON_POSITIVE,u.s(pv_save),false,(dialog,which) -> {
            if (id.equals(recording.capture.id)) recording.rename(input.getText().toString());
        });
        input.addTextChangedListener(new android.text.TextWatcher() {
            public void beforeTextChanged(CharSequence s,int start,int count,int after) {}
            public void onTextChanged(CharSequence s,int start,int before,int count) {}
            public void afterTextChanged(android.text.Editable text) {
                String title=text.toString().trim();
                editor.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(!title.isEmpty() && title.length()<=80);
            }
        });
        editor.show();
    }

    void render() {
        if (recording.deleted) { dismiss(); return; }
        if (host.trackPlayer!=null) return;
        if (recording.deletionError!=null) {
            mapError.setText(u.s(pv_library_delete_failed,recording.deletionError.getLocalizedMessage()));
            mapError.setVisibility(View.VISIBLE);
        }
        InspectorRecording.Capture data = recording.capture;
        State mode = recording.state;
        boolean blocked=recording.storageError!=null;
        boolean busy=recording.loading || recording.saving || reading;
        boolean choosing = mode == State.READY && !blocked && !busy;
        scope.setVisibility(choosing ? View.VISIBLE : View.GONE);
        scope.setText(data.backgroundAllowed ? pv_recording_scope_allowed : pv_recording_scope);
        age.setVisibility(choosing ? View.GONE : View.VISIBLE);
        int h = u.dp(choosing ? 44 : 22);
        if (statusRow.getLayoutParams().height != h) {
            statusRow.getLayoutParams().height = h;
            statusRow.requestLayout();
        }
        boolean withBadge = recording.running() && data.backgroundAllowed;
        background.setVisibility(withBadge ? View.VISIBLE : View.GONE);
        if (withBadge) background.setText(recording.deliveryReady ? pv_recording_scope_ready : pv_recording_scope_pending);
        LinearLayout.LayoutParams status = (LinearLayout.LayoutParams)state.getLayoutParams();
        if ((status.weight == 0) != withBadge) {
            status.width = withBadge ? LinearLayout.LayoutParams.WRAP_CONTENT : 0;
            status.weight = withBadge ? 0 : 1;
            state.setLayoutParams(status);
        }
        updateNotice();
        boolean saved=ended() && !blocked && !busy;
        updateMarks(saved && recording.capture!=null ? recording.capture.id : null);
        scale.setClickable(saved);
        state.setText(u.s(pv_recording_status,u.s(status(recording))));
        state.setTextColor(mode==State.FAILED || blocked ? u.bad :
                mode==State.INTERRUPTED || mode==State.FULL ? InspectorOptics.etch(u) :
                        recording.running() || saved ? u.success : u.sub);
        title.setText(ended() ? pv_recording_summary : pv_recording_title);
        primary.setText(blocked ? pv_recording_retry : ended() ? pv_recording_done : mode == State.READY ?
                pv_recording_start : mode == State.FAILED ? pv_recording_retry : recording.running() ? pv_recording_pause : pv_recording_resume);
        primary.setEnabled(!busy);
        finish.setVisibility(mode == State.READY || blocked ? View.GONE : View.VISIBLE);
        finish.setEnabled(!busy);
        finish.setTag(ended() ? "puntivia.recordingNew" : "puntivia.recordingFinish");
        finish.setText(ended() ? pv_recording_new : pv_recording_stop);
        primary.setTag("puntivia.recordingPrimary");
        if (ended() && !blocked) {
            boolean canPlay=playable(), hasReports=!data.reports.isEmpty();
            if (recording.browsing()) primary.setTag(canPlay ? "puntivia.recordingReview" : hasReports ? "puntivia.recordingReports" : "puntivia.recordingPrimary");
            primary.setText(reading ? pv_history_loading : canPlay ? pv_recording_replay :
                    hasReports ? pv_recording_reports : pv_recording_done);
            if (recording.browsing()) {
                finish.setText(canPlay ? pv_recording_reports : recording.sourceSection==null ? pv_library_return : pv_back);
                finish.setTag(canPlay ? "puntivia.recordingReports" : "puntivia.libraryReturn");
                finish.setVisibility(hasReports ? View.VISIBLE : View.GONE);
            }
        }
        metrics.setVisibility(ended() ? View.GONE : View.VISIBLE);
        identity.setVisibility(ended() ? View.VISIBLE : View.GONE);
        management.setEnabled(saved || recording.renameFailed());
        if (ended()) name.setText(recordingTitle());
        int controls = data.path.isEmpty() ? View.INVISIBLE : View.VISIBLE;
        follow.setVisibility(ended() ? View.INVISIBLE : controls);
        full.setVisibility(controls);
        Double length = data.distance();
        distance.setText(length == null ? "—" : host.fmt.distance(length));
        // Keep all three values visible when a large count competes with longer labels.
        total.setVisibility(data.reports.size()>=100 ? View.GONE : View.VISIBLE);
        accepted.setText(u.s(pv_recording_accepted,data.path.size()));
        discarded.setText(u.s(pv_recording_discarded,data.discarded));
        errors.setText(u.s(pv_recording_errors,data.errors));
        errors.setTextColor(data.errors == 0 ? u.sub : u.bad);
        InspectorTrackReports.Entry fix = data.latest;
        accuracy.setText(fix == null || fix.accuracy == null ? "—" : host.fmt.distance(fix.accuracy));
        speed.setText(fix == null || fix.speedMetersPerSecond == null ? "—" :
                String.format(Locale.ROOT,"%.1f m/s",fix.speedMetersPerSecond));
        source.setText(fix == null ? "—" : InspectorTrackSourcePlot.name(u,InspectorTrackSources.label(fix.source)));
        scale.presentSummary(visible && hasLiveFrame && !showingEnd);
        hasLiveFrame = visible && mode!=State.READY && !ended();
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
        if (recording.storageError!=null) age.setText(recording.storageError.getLocalizedMessage());
        else if (recording.backgroundFailure()) age.setText(pv_recording_scope_problem);
        else if (recording.state == State.READY) age.setText("");
        else if (recording.state == State.INTERRUPTED) age.setText(pv_recording_cutoff);
        else if (ended() && data.reports.isEmpty()) age.setText(pv_recording_no_reports);
        else if (ended() && !playable()) age.setText(data.path.isEmpty() ? pv_library_no_fix : pv_recording_solo);
        else if (ended()) age.setText(u.s(pv_recording_segments,data.sections(),data.pauseCount));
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
        age.setTextColor(recording.running() && data.latest!=null && !fresh ?
                InspectorOptics.etch(u) : u.sub);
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
        if (!active && expansion!=null) expansion.finish();
        if (host.trackPlayer!=null) {
            if (!active && handoff!=null) handoff.finish();
            return;
        }
        if (active) { surface.resume(); render(); }
        else {
            canvas.removeCallbacks(this);
            scale.stopTransition();
            scale.ticking(false);
            stopHeading();
            surface.pause();
        }
    }

    @Override protected void onStop() {
        canvas.removeCallbacks(loading);
        if (expansion!=null) expansion.finish();
        if (handoff!=null) handoff.finish();
        if (host.trackPlayer!=null) host.trackPlayer.release();
        foreground(false);
        if (sheet!=null) sheet.dialog.dismiss();
        if (confirm != null) confirm.dismiss();
        if (withdrawal != null) withdrawal.close();
        recording.changed = null;
        surface.close();
        if (onMap()) u.mapBackdrop.removeView(surface);
        host.leaveRecording(this);
    }
}
