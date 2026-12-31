package com.sandrox.puntivia.inspector;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.HashMap;
import java.util.Map;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;
import static com.sandrox.puntivia.inspector.R.string.*;

/** A bounded directory in the scrolling header, separate from the live query and its counters. */
final class InspectorHistoryPins extends LinearLayout {
    private final PuntiviaInspectorActivity host;
    private final InspectorTools tools;
    private final InspectorToolLayout layout;
    private final InspectorViews ui;
    private final Runnable refresh=()->load(0);
    private InspectorArchivePins.Page page;
    private LinearLayout leaves;
    private ImageView chevron;
    private View handle;
    private ValueAnimator motion;
    private boolean expanded,opening,loading;
    private long revision=-1;
    private int generation;

    InspectorHistoryPins(PuntiviaInspectorActivity host,InspectorTools tools,InspectorToolLayout layout) {
        super(layout.u.context);
        this.host=host;
        this.tools=tools;
        this.layout=layout;
        ui=layout.u;
        setOrientation(VERTICAL);
        setTag("puntivia.historyPins");
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        host.recording.libraryReaders.add(refresh);
        if(revision!=host.recording.libraryRevision) load(page==null ? 0 : page.index);
    }

    @Override protected void onDetachedFromWindow() {
        generation++;
        host.recording.libraryReaders.remove(refresh);
        opening=loading=false;
        if(motion!=null) motion.end();
        super.onDetachedFromWindow();
    }

    private void load(int index) {
        if(!host.runtime.hasConsent()) return;
        int token=++generation;
        long version=host.recording.libraryRevision;
        String active=host.recording.protectedID();
        loading=true;
        opening=false;
        Map<String,InspectorRecordingPreview> previews=new HashMap<>();
        host.recording.access(db->{
            InspectorArchivePins.Page result=db.pins.page(index,active);
            for(Item item:result.items) if(item.saved==null) previews.put(item.id,db.cachedPreview(item));
            return result;
        },(result,error)->{
            if(token!=generation || !host.runtime.hasConsent()) return;
            loading=false;
            if(motion!=null) motion.end();
            removeAllViews();
            if(error!=null) {
                revision=-1;
                TextView failure=layout.text(InspectorHistory.describe(error)+" · "+ui.s(pv_retry),13,ui.bad,false);
                failure.setMinHeight(ui.dp(48));
                layout.tap(failure,"historyPinsRetry",refresh);
                addView(failure);
                return;
            }
            revision=version;
            display(result,previews,expanded);
        });
    }

    void display(InspectorArchivePins.Page result,Map<String,InspectorRecordingPreview> previews,boolean unfold) {
        page=result;
        expanded=page.total>1 && unfold;
        if(page.items.isEmpty()) return;
        LinearLayout card=ui.column();
        GradientDrawable paper=new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,
            ui.dark ? new int[]{0xff39382f,0xff213234} : new int[]{0xfff6f1e4,0xffeff3ea});
        paper.setCornerRadius(ui.dp(16));
        paper.setStroke(Math.max(1,ui.dp(1)),ui.dark ? 0x38d6b58e : 0x38795735);
        card.setBackground(paper);
        card.setClipToOutline(true);
        addView(card,layout.lp(-1,-2));
        layout.gap(this,12);
        LinearLayout top=ui.row();
        top.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(top,layout.lp(-1,-2));
        Item first=page.items.get(0);
        layout.flexible(top,row(first,0,previews.get(first.id)));
        if(page.total==1) return;
        handle=handle();
        LayoutParams inset=layout.lp(-2,-2);
        inset.rightMargin=ui.dp(9);
        top.addView(handle,inset);
        leaves=ui.column();
        for(int i=1;i<page.items.size();i++) {
            Item item=page.items.get(i);
            layout.line(leaves,14);
            leaves.addView(row(item,i,previews.get(item.id)),layout.lp(-1,-2));
        }
        if(page.pages>1) {
            InspectorPagination pages=new InspectorPagination(layout,page.index,page.pages,false,"pins",this::load);
            pages.setPadding(ui.dp(10),0,ui.dp(10),0);
            leaves.addView(pages,layout.lp(-1,-2));
        }
        card.addView(leaves,layout.lp(-1,-2));
        leaves.setVisibility(expanded ? VISIBLE : GONE);
        updateHandle();
    }

    private View handle() {
        LinearLayout badge=ui.row();
        badge.setGravity(Gravity.CENTER);
        badge.setMinimumHeight(ui.dp(44));
        layout.pad(badge,10,0);
        badge.setBackground(ui.shape(ui.dark ? 0x1cd6b58e : 0x1c795735,22,false));
        int ink=InspectorOptics.etch(ui);
        badge.addView(ui.icon(R.drawable.pv_pushpin_filled,ink),layout.lp(17,17));
        TextView count=layout.text(String.valueOf(page.total),14,ink,true);
        layout.pad(count,5,0);
        badge.addView(count);
        chevron=ui.icon(R.drawable.pv_down,ink);
        badge.addView(chevron,layout.lp(12,12));
        layout.tap(badge,"historyPinExpand",this::toggle);
        return badge;
    }

    private void updateHandle() {
        handle.setContentDescription(ui.s(pv_archive_pin_count,page.total)+" · "+
                ui.s(expanded ? pv_archive_pins_hide : pv_archive_pins_show));
        chevron.setRotation(expanded ? 180 : 0);
    }

    private View row(Item item,int index,InspectorRecordingPreview preview) {
        LinearLayout row=ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(64));
        layout.pad(row,10,8);
        String title=item.name;
        String detail=null;
        if(item.saved!=null) {
            InspectorSavedHistory.Summary s=item.saved;
            FrameLayout box=new FrameLayout(ui.context);
            InspectorArchiveMark mark=new InspectorArchiveMark(ui);
            boolean chart=s.preview!=null && s.count>0;
            mark.display(s,"failed".equals(s.outcome) || "error".equals(s.category),!chart);
            if(chart) {
                mark.setScaleX(0.60f);
                mark.setScaleY(0.60f);
                box.addView(mark,new FrameLayout.LayoutParams(ui.dp(80),ui.dp(78),Gravity.CENTER));
            } else box.addView(mark);
            row.addView(box,layout.lp(48,44));
            if(title==null) title=InspectorArchiveSearch.caption(s,host.fmt);
            detail=s.request ? ui.s(s.count==1 ? pv_archive_one_count : pv_archive_count,s.count)
                    : ui.s(pv_archive_receipt);
        } else {
            if(preview!=null) {
                InspectorRecordingMarks marks=new InspectorRecordingMarks(ui,false);
                marks.display(preview);
                row.addView(marks,layout.lp(48,44));
            } else {
                ImageView clock=ui.icon(R.drawable.pv_history,ui.sub);
                layout.pad(clock,13,11);
                row.addView(clock,layout.lp(48,44));
            }
            if(title==null) title=ui.s(pv_archive_recordings);
            if(preview!=null && preview.distance!=null) detail=host.fmt.distance(preview.distance);
            else if(item.name!=null) detail=ui.s(pv_archive_recordings);
        }
        LinearLayout labels=ui.column();
        labels.setPadding(ui.dp(9),0,0,0);
        layout.flexible(row,labels);
        TextView name=layout.text(title,16,ui.ink,true);
        name.setMaxLines(2);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        labels.addView(name);
        layout.gap(labels,4);
        labels.addView(new Metadata(InspectorHistoryActivity.date(item.started,"MM/dd HH:mm:ss"),detail,ui.sub));
        String stamp=snapshotStamp(item);
        if(stamp!=null) {
            layout.gap(labels,3);
            labels.addView(new Metadata(ui.s(pv_archive_time),stamp,InspectorOptics.etch(ui)));
        }
        if(page.total==1 || index>0) {
            ImageView icon=page.total==1 ? ui.icon(R.drawable.pv_pushpin_filled,InspectorOptics.etch(ui))
                    : ui.icon(R.drawable.pv_chevron,ui.sub);
            if(page.total==1) icon.setContentDescription(ui.s(pv_archive_pinned));
            LayoutParams edge=layout.lp(page.total==1 ? 18 : 14,page.total==1 ? 18 : 14);
            edge.leftMargin=edge.rightMargin=ui.dp(8);
            row.addView(icon,edge);
        }
        layout.tap(row,"historyPin."+index,()->open(item));
        return row;
    }

    // Only add a second clock when two visible copies would otherwise show the same time and count.
    private String snapshotStamp(Item item) {
        if(item.saved==null || !item.saved.request) return null;
        boolean same=false,precise=false;
        for(Item other:page.items) {
            if(item!=other && other.saved!=null && other.saved.request && other.started==item.started
                    && other.saved.count==item.saved.count) {
                same=true;
                if(other.updated!=item.updated && other.updated/1000==item.updated/1000) precise=true;
            }
        }
        if(!same) return null;
        boolean sameDay=InspectorHistoryActivity.date(item.started,"yyyyMMdd").equals(
                InspectorHistoryActivity.date(item.updated,"yyyyMMdd"));
        return InspectorHistoryActivity.date(item.updated,(sameDay ? "" : "MM/dd ") + (precise ? "HH:mm:ss.SSS" : "HH:mm:ss"));
    }

    private final class Metadata extends LinearLayout {
        final TextView date,caption;
        final int together;
        final String detail;
        Metadata(String time,String detail,int color) {
            super(ui.context);
            date=layout.text(time,12,color,true);
            caption=layout.text(detail==null ? "" : " · "+detail,12,color,true);
            addView(date,new LayoutParams(-2,-2));
            addView(caption,new LayoutParams(-2,-2));
            if(detail==null) caption.setVisibility(GONE);
            together=(int)Math.ceil(date.getPaint().measureText(time)+caption.getPaint().measureText(caption.getText().toString()))+2;
            this.detail=detail;
        }
        @Override protected void onMeasure(int width,int height) {
            boolean stacked=MeasureSpec.getMode(width)!=MeasureSpec.UNSPECIFIED && together>MeasureSpec.getSize(width);
            int mode=stacked ? VERTICAL : HORIZONTAL;
            if(getOrientation()!=mode) {
                setOrientation(mode);
                if(caption.getVisibility()==VISIBLE) caption.setText((stacked ? "" : " · ")+detail);
            }
            super.onMeasure(width,height);
        }
    }

    private void open(Item item) {
        if(opening || loading || host.tools!=tools || tools.page!=InspectorTools.Page.HISTORY ||
                !host.runtime.hasConsent() || item.id.equals(host.recording.protectedID())) return;
        int token=generation;
        opening=true;
        InspectorRecordingLibrary.openArchive(host,item,()->generation==token,this,error->{
            opening=false;
            if(error!=null) host.notification.show(layout.surface.navigation,InspectorNotification.Kind.ERROR,
                    InspectorHistory.describe(error));
        });
    }

    private void toggle() {
        if(loading || opening) return;
        expanded=!expanded;
        if(motion!=null) { motion.reverse(); return; }
        int width=getWidth();
        leaves.setVisibility(VISIBLE);
        leaves.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),MeasureSpec.UNSPECIFIED);
        int height=leaves.getMeasuredHeight();
        motion=ValueAnimator.ofFloat(expanded ? 0 : 1,expanded ? 1 : 0);
        motion.setDuration(expanded ? 320 : 200);
        motion.addUpdateListener(animator->{
            float p=(float)animator.getAnimatedValue();
            chevron.setRotation(180*p);
            leaves.getLayoutParams().height=Math.round(height*p);
            leaves.requestLayout();
            for(int i=0;i<leaves.getChildCount();i++) {
                View leaf=leaves.getChildAt(i);
                float progress=Math.max(0,Math.min(1,(p-i/2*0.19f)/0.62f));
                leaf.setAlpha(progress);
                leaf.setTranslationY(-ui.dp(12)*(1-progress));
            }
        });
        motion.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator animator) {
                motion=null;
                updateHandle();
                leaves.getLayoutParams().height=LayoutParams.WRAP_CONTENT;
                leaves.setVisibility(expanded ? VISIBLE : GONE);
                leaves.requestLayout();
                if(!expanded && page.index!=0 && isAttachedToWindow()) load(0);
            }
        });
        motion.start();
    }
}
