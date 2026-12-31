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
    private final Runnable refresh=this::refresh;
    private boolean managing,promoted;
    private boolean reopen;
    private View retry;
    private LinearLayout lead;
    private InspectorArchivePins.Page page;
    private LinearLayout leaves;
    private ImageView chevron;
    private View handle;
    private ValueAnimator motion;
    private boolean expanded,opening,loading,refreshOnReturn;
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
        if(revision!=host.recording.libraryRevision) refresh();
    }

    @Override protected void onDetachedFromWindow() {
        generation++;
        host.recording.libraryReaders.remove(refresh);
        opening=loading=false;
        if(motion!=null) motion.end();
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if(focused && refreshOnReturn && isAttachedToWindow()) refresh();
    }

    private void refresh() {
        // The recording window covers History without detaching it. Preserve the
        // previous row until the user can see its shortcut unfold on return.
        refreshOnReturn=page!=null && !managing && !hasWindowFocus();
        if(refreshOnReturn) return;
        int index=expanded && page!=null && !promoted ? page.index : 0;
        load(index,index>0 && page.items.size()>1 ? page.items.get(1) : null);
    }

    private void load(int index) { load(index,null); }
    private void load(int index,Item anchor) {
        if(!host.runtime.hasConsent()) return;
        int token=++generation;
        long version=host.recording.libraryRevision;
        String active=host.recording.protectedID();
        loading=true;
        opening=false;
        Map<String,InspectorRecordingPreview> previews=new HashMap<>();
        host.recording.access(db->{
            InspectorArchivePins.Page result=db.pins.read(index,active,anchor,2);
            for(Item item:result.items) if(item.saved==null) previews.put(item.id,db.cachedPreview(item));
            return result;
        },(result,error)->{
            if(token!=generation || !host.runtime.hasConsent()) return;
            loading=false;
            if(motion!=null) motion.end();
            if(error!=null) {
                revision=-1;
                failure(pv_archive_pins_load,error,()->load(index,anchor));
                return;
            }
            retry=null;
            removeAllViews();
            revision=version;
            display(result,previews,expanded || (managing && reopen));
        });
    }

    private void failure(int title,Exception error,Runnable again) {
        if(retry!=null) removeView(retry);
        TextView message=layout.text(ui.s(title)+" · "+InspectorHistory.describe(error)+" · "+ui.s(pv_retry),13,ui.bad,false);
        message.setMinHeight(ui.dp(48));
        layout.tap(message,"historyPinsRetry",()->{ if(!loading && !opening) again.run(); });
        addView(message);
        retry=message;
    }

    void display(InspectorArchivePins.Page result,Map<String,InspectorRecordingPreview> previews,boolean unfold) {
        lead=null;
        leaves=null;
        handle=chevron=null;
        InspectorArchivePins.Page previous=page;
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
        lead=top;
        top.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(top,layout.lp(-1,-2));
        Item first=page.items.get(0);
        layout.flexible(top,row(first,0,previews.get(first.id)));
        attachShortcut(card,first,0,previous);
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
            attachShortcut(leaves,item,i,previous);
        }
        layout.line(leaves,14);
        LinearLayout footer=new Footer(page);
        leaves.addView(footer,layout.lp(-1,-2));
        card.addView(leaves,layout.lp(-1,-2));
        leaves.setVisibility(expanded ? VISIBLE : GONE);
        updateHandle();
    }

    /** Move the action to its own line before squeezing the jump field or reducing its hit target. */
    private final class Footer extends LinearLayout {
        private final InspectorPagination pages;
        private final TextView button;
        private final int preferred;
        Footer(InspectorArchivePins.Page data) {
            super(ui.context);
            setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            layout.pad(this,10,6);
            button=ui.button(pv_archive_organize,"organizePins",InspectorHistoryPins.this::organize);
            button.setContentDescription(ui.s(pv_archive_organizer));
            button.setMinHeight(ui.dp(44));
            layout.pad(button,14,6);
            button.setTextSize(14);
            InspectorActionButton.style(button,ui,false,false,22,InspectorActionButton.Elevation.ON_FACE);
            pages=data.pages>1 ? new InspectorPagination(layout,data.index,data.pages,false,"pins",
                    i->{ if(!loading && !opening) load(i); }) : null;
            if(pages!=null) {
                addView(pages,new LayoutParams(0,-2,1));
                View jump=pages.findViewWithTag("puntivia.pinsPageRange");
                jump.measure(0,0);
                button.measure(0,0);
                preferred=ui.dp(96+10+20)+jump.getMeasuredWidth()+button.getMeasuredWidth();
            } else {
                preferred=0;
                button.setText(pv_archive_sort_pins);
                button.setTextColor(InspectorOptics.etch(ui));
                int tint=InspectorOptics.etch(ui)&0xffffff;
                button.setBackground(ui.shape(0x16000000|tint,11,false));
            }
            LayoutParams edge=new LayoutParams(pages==null ? -1:-2,-2);
            if(pages!=null) edge.leftMargin=ui.dp(10);
            addView(button,edge);
        }
        @Override protected void onMeasure(int width,int height) {
            boolean stack=MeasureSpec.getMode(width)!=MeasureSpec.UNSPECIFIED && MeasureSpec.getSize(width)<preferred;
            int mode=stack ? VERTICAL:HORIZONTAL;
            if(pages!=null && getOrientation()!=mode) {
                setOrientation(mode);
                pages.setLayoutParams(new LayoutParams(stack ? -1:0,-2,stack ? 0:1));
                LayoutParams edge=(LayoutParams)button.getLayoutParams();
                edge.leftMargin=stack ? 0:ui.dp(10);
                edge.topMargin=stack ? ui.dp(6):0;
            }
            super.onMeasure(width,height);
        }
    }

    private void organize() {
        if(managing || opening || loading || page==null || !host.runtime.hasConsent()) return;
        managing=true;
        reopen=expanded;
        new InspectorPinOrganizer(host,ui,page.index,()->promoted=true,()->{
            managing=false;
            promoted=false;
            if(!loading && revision!=host.recording.libraryRevision && isAttachedToWindow()) refresh();
        }).show();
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
        lead.setBackgroundColor(expanded ? (0x11000000|(InspectorOptics.etch(ui)&0xffffff)) : 0);
    }

    private View row(Item item,int index,InspectorRecordingPreview preview) {
        LinearLayout row=new InspectorPinSummary(host,layout).row(item,preview);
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

    private void attachShortcut(LinearLayout parent,Item item,int index,InspectorArchivePins.Page previous) {
        InspectorPinFocus old=null;
        if(previous!=null) for(Item entry:previous.items) {
            if(entry.id.equals(item.id) && (entry.saved==null)==(item.saved==null)) old=entry.shortcut;
        }
        InspectorPinFocus focus=item.shortcut;
        if(focus==null && old==null) return;
        InspectorPinBranch branch=new InspectorPinBranch(layout,focus==null ? old : focus);
        parent.addView(branch,layout.lp(-1,-2));
        if(focus!=null) layout.tap(branch,"historyFocus."+index,()->openFocus(item));
        if((index==0 || expanded) && isAttachedToWindow()) {
            if(focus==null || old==null) branch.unfold(focus!=null);
            else if(!old.mark.id.equals(focus.mark.id)) branch.replace();
        } else if(focus==null) parent.removeView(branch);
    }

    private void openFocus(Item item) {
        if(opening || loading || host.tools!=tools || tools.page!=InspectorTools.Page.HISTORY ||
                !host.runtime.hasConsent() || item.id.equals(host.recording.protectedID())) return;
        int token=generation;
        opening=true;
        host.recording.access(db->InspectorPinDestination.read(db,item),(destination,error)->{
            if(token!=generation || !host.runtime.hasConsent()) return;
            opening=false;
            if(error!=null) { failure(pv_archive_pin_open,error,()->openFocus(item)); return; }
            if(retry!=null) { removeView(retry); retry=null; }
            if(!isShown() || !hasWindowFocus() || host.tools!=tools || tools.page!=InspectorTools.Page.HISTORY) return;
            if(destination==null) {
                host.notification.show(this,InspectorNotification.Kind.ERROR,ui.s(pv_pin_focus_missing));
                refresh();
            } else destination.open(host);
        });
    }

    private void open(Item item) {
        if(opening || loading || host.tools!=tools || tools.page!=InspectorTools.Page.HISTORY ||
                !host.runtime.hasConsent() || item.id.equals(host.recording.protectedID())) return;
        int token=generation;
        opening=true;
        InspectorRecordingLibrary.openArchive(host,item,()->generation==token,this,error->{
            opening=false;
            if(error!=null) failure(pv_archive_pin_open,error,()->open(item));
            else if(retry!=null) { removeView(retry); retry=null; }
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
            lead.setBackgroundColor((Math.round(17*p)<<24)|(InspectorOptics.etch(ui)&0xffffff));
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
