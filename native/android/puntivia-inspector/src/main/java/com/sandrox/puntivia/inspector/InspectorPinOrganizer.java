package com.sandrox.puntivia.inspector;

import android.animation.ValueAnimator;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewTreeObserver;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import static com.sandrox.puntivia.inspector.InspectorArchivePins.Change;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;
import static com.sandrox.puntivia.inspector.R.string.*;

/** The sheet edits pin order, never the underlying archives or their reading positions. */
final class InspectorPinOrganizer {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews ui;
    private final InspectorToolLayout layout;
    private final InspectorSheet sheet;
    private final InspectorPinSummary summary;
    private final LinearLayout content;
    private final int start;
    private final Map<String,View> rows=new LinkedHashMap<>();
    private InspectorArchivePins.Page page;
    private Map<String,InspectorRecordingPreview> marks;
    private int limit=24;
    private boolean busy,writing,closed;
    private final Runnable promoted;
    private String selection;
    private Item undo;
    private int undoIndex;
    private View more;
    private final Runnable expire=()->{ undo=null; if(!busy && !closed && page!=null) render(); };

    InspectorPinOrganizer(PuntiviaInspectorActivity host,InspectorViews ui,int start,Runnable promoted,Runnable finish) {
        this.promoted=promoted;
        this.host=host;
        this.ui=ui;
        this.start=start;
        sheet=new InspectorSheet(ui,ui.s(pv_archive_organizer));
        sheet.tallReading(true);
        sheet.doneAction(pv_archive_pins_done,sheet::requestDismiss);
        sheet.onDismissRequest(()->{ if(!writing) sheet.closeReading(); });
        content=sheet.content;
        sheet.onDismiss(()->{
            closed=true;
            content.removeCallbacks(expire);
            finish.run();
        });
        sheet.observeReading(this::requestNext);
        layout=new InspectorToolLayout(ui,content);
        summary=new InspectorPinSummary(host,layout);
    }

    void show() {
        sheet.show();
        read(Math.max(0,start-5),limit,null);
    }

    private void requestNext() {
        if(!busy && !closed && more!=null && more.getTop()<sheet.readingOffset()+sheet.readingHeight()+ui.dp(128))
            read(page.index,limit+24,null);
    }

    private boolean alive() { return !closed && host.runtime.hasConsent() && sheet.dialog.isShowing(); }

    private void read(int index,int length,Item anchor) {
        if(!alive() || busy) return;
        busy=true;
        String active=host.recording.protectedID();
        Map<String,InspectorRecordingPreview> previews=new HashMap<>();
        host.recording.access(db->{
            var result=db.pins.read(index,active,null,length);
            for(Item item:result.items) if(item.saved==null) previews.put(item.id,db.cachedPreview(item));
            return result;
        },(fresh,error)->{
            if(!alive()) return;
            busy=false;
            if(error!=null) {
                if(page!=null) sheet.notify(InspectorNotification.Kind.ERROR,ui.s(pv_archive_pins_load)+" · "+InspectorHistory.describe(error));
                else {
                    content.removeAllViews();
                    content.addView(layout.text(ui.s(pv_archive_pins_load)+" · "+InspectorHistory.describe(error),14,ui.bad,false));
                    content.addView(ui.button(pv_retry,"pinsFailure",()->read(index,length,null)));
                }
                return;
            }
            boolean initial=page==null;
            if(!initial && undo!=null && undoIndex>0)
                undoIndex=Math.min(fresh.items.size(),Math.max(1,undoIndex+2*(page.index-fresh.index)));
            limit=length;
            marks=previews;
            page=fresh;
            render();
            if(anchor!=null) locate(anchor.id);
            else if(initial && start>0 && fresh.items.size()>1)
                locate(fresh.items.get(Math.min(fresh.items.size()-1,1+Math.max(0,start-fresh.index)*2)).id);
        });
    }

    private void locate(String id) {
        beforeDraw(()->{
            View target=rows.get(id);
            if(target!=null) sheet.restoreReading(target.getTop()-ui.dp(12));
        });
    }

    private void change(Item item,Change action) {
        if(busy || !alive()) return;
        writing=busy=true;
        String active=host.recording.protectedID();
        int original=action==Change.RESTORE ? undoIndex:page.items.indexOf(item);
        boolean local=sheet.readingOffset()<ui.dp(36) && original<8 && page.index==0;
        int index=action==Change.PROMOTE ? 0:page.index;
        int size=action==Change.PROMOTE && !local ? 24:limit;
        host.recording.access(db->{ db.pins.change(item,action,active); return true; },(ok,error)->{
            if(error==null) {
                if(action==Change.PROMOTE) promoted.run();
                host.recording.libraryChanged();
            }
            if(!alive()) return;
            if(error!=null) {
                busy=writing=false;
                sheet.notify(InspectorNotification.Kind.ERROR,ui.s(pv_archive_pin_change)+" · "+InspectorHistory.describe(error));
                return;
            }
            content.removeCallbacks(expire);
            selection=null;
            undo=null;
            Map<String,InspectorRecordingPreview> previews=new HashMap<>();
            host.recording.access(db->{
                var fresh=db.pins.read(index,active,null,size);
                for(Item entry:fresh.items) if(entry.saved==null) previews.put(entry.id,db.cachedPreview(entry));
                return fresh;
            },(fresh,issue)->{
                if(!alive()) return;
                writing=busy=false;
                if(issue!=null) {
                    // The write committed. The only valid retry now is a read.
                    page=null;
                    more=null;
                    content.removeAllViews();
                    content.addView(layout.text(ui.s(pv_archive_pins_load)+" · "+InspectorHistory.describe(issue),14,ui.bad,false));
                    content.addView(ui.button(pv_retry,"pinsFailure",()->read(index,size,null)));
                    return;
                }
                Map<String,Integer> old=positions();
                marks=previews;
                page=fresh;
                limit=size;
                if(action==Change.UNPIN) {
                    undo=item;
                    undoIndex=Math.min(original,page.items.size());
                    android.view.accessibility.AccessibilityManager a11y=(android.view.accessibility.AccessibilityManager)
                            ui.context.getSystemService(android.content.Context.ACCESSIBILITY_SERVICE);
                    content.postDelayed(expire,a11y.isTouchExplorationEnabled()?18000:9000);
                }
                render();
                if(action==Change.PROMOTE) {
                    if(local) animateRows(old,item.id);
                    else {
                        sheet.restoreReading(0);
                        View row=rows.get(item.id);
                        if(row!=null) { row.setAlpha(.5f); row.animate().alpha(1f).setDuration(240); }
                    }
                    content.announceForAccessibility(ui.s(pv_archive_moved));
                } else {
                    animateRows(old,null);
                    if(action==Change.UNPIN) content.announceForAccessibility(ui.s(pv_archive_unlinked));
                }
            });
        });
    }

    private Map<String,Integer> positions() {
        Map<String,Integer> result=new HashMap<>();
        int[] location=new int[2];
        for(Map.Entry<String,View> entry:rows.entrySet()) {
            entry.getValue().getLocationOnScreen(location);
            result.put(entry.getKey(),location[1]);
        }
        return result;
    }

    private void beforeDraw(Runnable work) {
        content.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                content.getViewTreeObserver().removeOnPreDrawListener(this);
                if(alive()) work.run();
                return true;
            }
        });
    }

    // Resolve positions after the sheet has measured its new height. Existing lines slide intact.
    private void animateRows(Map<String,Integer> old,String promotedId) {
        if(android.os.Build.VERSION.SDK_INT>=26 && !ValueAnimator.areAnimatorsEnabled()) return;
        beforeDraw(()->{
            int[] location=new int[2];
            for(Map.Entry<String,View> entry:rows.entrySet()) {
                Integer top=old.get(entry.getKey());
                if(top==null) continue;
                View row=entry.getValue();
                row.getLocationOnScreen(location);
                float delta=top-location[1];
                if(Math.abs(delta)>sheet.readingHeight() || delta==0) continue;
                boolean raised=entry.getKey().equals(promotedId);
                row.setTranslationY(delta);
                if(raised) row.setTranslationZ(ui.dp(7));
                row.animate().translationY(0).translationZ(0).setDuration(promotedId==null ? 210:390)
                        .setInterpolator(new PathInterpolator(.32f,0,.18f,1)).start();
            }
        });
    }

    private void render() {
        rows.clear();
        more=null;
        content.removeAllViews();
        if(page.items.isEmpty()) {
            TextView none=layout.text(ui.s(pv_archive_no_pins),15,ui.sub,false);
            none.setGravity(Gravity.CENTER_VERTICAL);
            none.setMinHeight(ui.dp(56));
            content.addView(none);
        } else heading(pv_archive_first,0);
        for(int i=0;i<page.items.size();i++) {
            if(i==1) {
                layout.gap(content,10);
                heading(pv_archive_other_pins,page.total-1);
                if(page.index>0) content.addView(ui.button(pv_archive_pins_before,"pinsBefore",()->{
                    if(busy) return;
                    int next=Math.max(0,page.index-12);
                    read(next,limit+2*(page.index-next),page.items.get(1));
                }));
            }
            if(undo!=null && undoIndex==i) undoRow();
            if(i>1) layout.line(content,10);
            Item item=page.items.get(i);
            boolean first=i==0,selected=item.id.equals(selection);
            LinearLayout row=summary.row(item,marks.get(item.id));
            rows.put(item.id,row);
            row.setMinimumHeight(ui.dp(66));
            int ink=InspectorOptics.etch(ui);
            if(first) {
                ImageView pin=ui.icon(R.drawable.pv_pushpin_filled,ink);
                pin.setContentDescription(ui.s(pv_archive_pinned));
                row.addView(pin,layout.lp(18,18));
                row.addView(new View(ui.context),layout.lp(6,1));
            }
            ImageView icon=ui.icon(selected ? R.drawable.pv_up:R.drawable.pv_more,selected ? ink:ui.sub);
            int pad=selected ? 5:3;
            layout.pad(icon,pad,pad+2);
            row.addView(icon,layout.lp(26,30));
            row.setSelected(selected);
            int tint=ink&0xffffff;
            int from=first ? tint(ui.surface,ink,.14f):ui.surface;
            int to=first ? tint(ui.surface,ui.dark ? 0xff6ecbb8:0xff557d77,.08f):ui.surface;
            if(selected) {
                from=tint(from,ink,.09f);
                to=tint(to,ink,.09f);
            }
            GradientDrawable paper=new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT,new int[]{from,to});
            paper.setCornerRadius(ui.dp(16));
            if(first || selected) paper.setStroke(Math.max(1,ui.dp(1)),0x3b000000|tint);
            row.setBackground(paper);
            layout.tap(row,"pinOptions."+i,()->{
                if(busy || !alive()) return;
                Map<String,Integer> old=positions();
                selection=selected ? null:item.id;
                render();
                animateRows(old,null);
                if(selection!=null) {
                    View commands=content.findViewWithTag("puntivia.pinActions");
                    beforeDraw(()->{
                        int bottom=commands.getBottom()+ui.dp(10);
                        if(bottom>sheet.readingOffset()+sheet.readingHeight())
                            sheet.restoreReading(bottom-sheet.readingHeight());
                    });
                }
            });
            content.addView(row,layout.lp(-1,-2));
            if(selected) actions(item,first);
        }
        if(undo!=null && undoIndex==page.items.size()) undoRow();
        if(selection==null && !page.items.isEmpty() && page.total==page.index*2+page.items.size()) {
            TextView hint=layout.text(ui.s(pv_archive_pin_hint),13,ui.sub,false);
            hint.setGravity(Gravity.CENTER_VERTICAL);
            layout.pad(hint,6,4);
            hint.setMinHeight(ui.dp(66));
            content.addView(hint,layout.lp(-1,-2));
        }
        if(page.total>page.index*2+page.items.size()) {
            more=ui.button(pv_archive_pins_after,"pinsAfter",()->read(page.index,limit+24,null));
            content.addView(more);
        }
    }

    private static int tint(int base,int overlay,float opacity) {
        float rest=1f-opacity;
        return Color.rgb(Math.round(Color.red(base)*rest+Color.red(overlay)*opacity),
                Math.round(Color.green(base)*rest+Color.green(overlay)*opacity),
                Math.round(Color.blue(base)*rest+Color.blue(overlay)*opacity));
    }

    private void heading(int text,int count) {
        LinearLayout row=ui.row();
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(ui.dp(34));
        row.addView(layout.text(ui.s(text),13,count==0 ? InspectorOptics.etch(ui):ui.sub,true));
        View line=new View(ui.context);
        line.setBackgroundColor((ui.sub&0xffffff)|0x2e000000);
        LinearLayout.LayoutParams bounds=new LinearLayout.LayoutParams(0,Math.max(1,ui.dp(1)),1);
        bounds.leftMargin=ui.dp(10);
        if(count>0) bounds.rightMargin=ui.dp(10);
        row.addView(line,bounds);
        if(count>0) row.addView(layout.text(String.valueOf(count),13,ui.sub,true));
        content.addView(row,layout.lp(-1,-2));
    }

    private void actions(Item item,boolean first) {
        LinearLayout actions=ui.row();
        actions.setTag("puntivia.pinActions");
        actions.setPadding(0,ui.dp(8),0,ui.dp(10));
        if(!first) {
            TextView move=ui.button(pv_archive_move_first,"pinPromote",()->change(item,Change.PROMOTE));
            InspectorActionButton.style(move,ui,true,false,10,InspectorActionButton.Elevation.NAVIGATION);
            layout.flexible(actions,move);
            actions.addView(new View(ui.context),layout.lp(8,1));
        }
        TextView unpin=ui.button(pv_archive_unpin,"pinRemove",()->change(item,Change.UNPIN));
        InspectorActionButton.style(unpin,ui,false,false,10,InspectorActionButton.Elevation.NAVIGATION);
        layout.flexible(actions,unpin);
        content.addView(actions,layout.lp(-1,-2));
    }

    private void undoRow() {
        LinearLayout bar=ui.row();
        layout.pad(bar,10,10);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackground(ui.shape(0x14000000|(InspectorOptics.etch(ui)&0xffffff),14,false));
        layout.flexible(bar,layout.text(ui.s(pv_archive_unlinked),14,ui.ink,false));
        bar.addView(new View(ui.context),layout.lp(8,1));
        TextView restore=ui.button(pv_archive_undo,"pinUndo",()->{ if(undo!=null) change(undo,Change.RESTORE); });
        restore.setTextSize(14);
        restore.setMinHeight(ui.dp(44));
        InspectorActionButton.style(restore,ui,false,false,10,InspectorActionButton.Elevation.ON_FACE);
        bar.addView(restore);
        content.addView(bar,layout.lp(-1,-2));
    }
}
