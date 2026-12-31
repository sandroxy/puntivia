package com.sandrox.puntivia.inspector;

import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Edit the selected reading in place, without closing its detail sheet or seeking the player. */
final class InspectorMarkEditor {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews u;
    private final InspectorReviewMark.Target target;
    private final InspectorReviewMark mark;
    private InspectorReviewMark previous;
    private final LinearLayout body;
    private final Runnable changed;

    static void add(PuntiviaInspectorActivity host,LinearLayout parent,InspectorTrack track,
                    InspectorReviewScope scope,InspectorReviewMark mark) {
        if(mark==null || scope.local || !host.runtime.hasConsent()) return;
        InspectorReviewMark.Target target;
        if(scope.savedID!=null) target=new InspectorReviewMark.Target(scope.savedID,false);
        else if(track.recording!=null) target=new InspectorReviewMark.Target(track.recording.id,true);
        else return;
        new InspectorMarkEditor(host,parent,target,mark,null);
    }

    InspectorMarkEditor(PuntiviaInspectorActivity host,LinearLayout parent,InspectorReviewMark.Target target,
                        InspectorReviewMark mark,Runnable changed) {
        this.host=host;
        this.u=host.ui;
        this.mark=mark;
        this.target=target;
        this.changed=changed;
        body=u.column();
        parent.addView(body,new LinearLayout.LayoutParams(-1,-2));
        if(changed!=null) {
            previous=mark;
            show();
        } else load();
    }

    private void load() {
        body.removeAllViews();
        host.recording.access(db->db.marks.read(target),(items,error)->{
            if(!host.runtime.hasConsent()) return;
            if(error!=null) {
                body.addView(button(pv_retry,"reviewMarkRetry",false,this::load));
                warning(error);
                return;
            }
            previous=null;
            for(InspectorReviewMark item:items) if(item.matches(mark)) { previous=item; break; }
            show();
        });
    }

    static void bookmark(TextView view,InspectorViews u,boolean filled,int color) {
        Drawable glyph=u.context.getDrawable(filled ? R.drawable.pv_bookmark_filled : R.drawable.pv_bookmark).mutate();
        glyph.setTint(color);
        glyph.setBounds(0,0,u.dp(17),u.dp(17));
        view.setCompoundDrawablePadding(u.dp(7));
        view.setCompoundDrawables(glyph,null,null,null);
    }

    private TextView button(int key,String id,boolean primary,Runnable action) {
        TextView view=u.text(14,u.ink,true);
        view.setText(key);
        view.setTag("puntivia."+id);
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(u.dp(46));
        view.setPadding(u.dp(10),u.dp(8),u.dp(10),u.dp(8));
        view.setOnClickListener(v->action.run());
        InspectorActionButton.style(view,u,primary,false,10,InspectorActionButton.Elevation.NAVIGATION);
        return view;
    }

    private void show() {
        body.removeAllViews();
        body.setPadding(0,u.dp(10),0,u.dp(6));
        int key=changed!=null ? pv_review_rename : previous!=null ? pv_review_edit :
                mark.frame>=0 || mark.first==mark.last ? pv_review_add : pv_review_pair;
        TextView view=button(key,"reviewMark",false,this::edit);
        if(changed==null && previous!=null && !previous.name.isEmpty()) {
            view.setText(u.s(key)+"  ·  "+previous.name);
            view.setMaxLines(2);
            view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        if(changed==null) InspectorActionButton.leadingIcon(view,u,
                previous==null ? R.drawable.pv_bookmark : R.drawable.pv_bookmark_filled,17,7);
        body.addView(view,new LinearLayout.LayoutParams(-1,-2));
    }

    private void edit() {
        body.removeAllViews();
        InspectorInputField input=new InspectorInputField(u,u.s(pv_review_name),u.s(pv_review_name)).withoutLabel();
        input.edit.setTag("puntivia.reviewMarkName");
        input.edit.setText(previous==null ? "" : previous.name);
        body.addView(input);
        LinearLayout row=u.row();
        body.addView(row);
        row.addView(button(pv_cancel,"reviewMarkCancel",false,this::show),new LinearLayout.LayoutParams(0,-2,1));
        row.addView(new View(u.context),new LinearLayout.LayoutParams(u.dp(8),1));
        row.addView(button(pv_review_saved,"reviewMarkSave",true,()->write(input.edit.getText().toString())),
                new LinearLayout.LayoutParams(0,-2,1));
        if(previous!=null) {
            TextView remove=u.text(14,u.bad,true);
            remove.setText(pv_review_remove);
            remove.setGravity(Gravity.CENTER);
            u.makeAction(remove,"reviewMarkRemove",10,android.graphics.Color.TRANSPARENT);
            remove.setOnClickListener(v->{
                remove.setText(pv_review_confirm);
                remove.setOnClickListener(confirm->write(null));
            });
            body.addView(remove,new LinearLayout.LayoutParams(-1,u.dp(46)));
        }
    }

    private void warning(Exception issue) {
        TextView error=u.text(13,u.bad,false);
        error.setText(InspectorHistory.describe(issue));
        error.setTag("puntivia.reviewMarkError");
        body.addView(error);
    }

    private void write(String name) {
        if(!host.runtime.hasConsent()) return;
        View warning=body.findViewWithTag("puntivia.reviewMarkError");
        if(warning!=null) body.removeView(warning);
        InspectorReviewMark old=previous;
        String active=host.recording.protectedID();
        setEnabled(body,false);
        host.recording.access(db->{
            db.marks.edit(target,mark,old,name,active);
            return true;
        },(value,error)->{
            if(!host.runtime.hasConsent()) return;
            if(error==null) host.recording.libraryChanged();
            if(!body.isAttachedToWindow()) return;
            setEnabled(body,true);
            if(error!=null) { warning(error); return; }
            if(changed!=null) changed.run();
            else load();
        });
    }

    private static void setEnabled(View v,boolean value) {
        v.setEnabled(value);
        if(v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)v;
            for(int i=0;i<group.getChildCount();i++) setEnabled(group.getChildAt(i),value);
        }
    }
}
