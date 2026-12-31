package com.sandrox.puntivia.inspector;

import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import static com.sandrox.puntivia.inspector.R.string.*;

/** An action on a specific saved copy or a finished recording, never on an incoming live request. */
final class InspectorArchivePin {
    private final PuntiviaInspectorActivity host;
    private final InspectorViews ui;
    private final String id;
    private final boolean recording;
    private final View button;
    private Boolean state;

    static void indicate(TextView kind,InspectorViews ui,boolean pinned) {
        Drawable mark=null;
        if(pinned) {
            mark=ui.context.getDrawable(R.drawable.pv_pushpin_filled).mutate();
            mark.setTint(InspectorOptics.etch(ui));
            mark.setBounds(0,0,ui.dp(16),ui.dp(16));
        }
        kind.setCompoundDrawablePadding(ui.dp(5));
        kind.setCompoundDrawables(null,null,mark,null);
        kind.setContentDescription(pinned ? kind.getText()+" · "+ui.s(pv_archive_pinned) : null);
    }

    static View action(PuntiviaInspectorActivity host,InspectorViews ui,String id,boolean recording) {
        return new InspectorArchivePin(host,ui,id,recording).button;
    }

    private InspectorArchivePin(PuntiviaInspectorActivity host,InspectorViews ui,String id,boolean recording) {
        this.host=host;
        this.ui=ui;
        this.id=id;
        this.recording=recording;
        if(recording) {
            TextView label=ui.text(15,ui.ink,true);
            label.setGravity(Gravity.CENTER);
            label.setMinHeight(ui.dp(48));
            label.setPadding(ui.dp(10),ui.dp(8),ui.dp(10),ui.dp(8));
            InspectorActionButton.leadingIcon(label,ui,R.drawable.pv_pushpin_filled,18,8);
            button=label;
        } else {
            button=ui.icon(R.drawable.pv_pushpin,ui.ink);
            int inset=ui.dp(11);
            button.setPadding(inset,inset,inset,inset);
        }
        button.setTag("puntivia.archivePin");
        button.setOnClickListener(v->update(state==null ? null : !state));
        render();
        button.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            final Runnable refresh=()->{ if(button.isEnabled()) update(null); };
            @Override public void onViewAttachedToWindow(View v) {
                host.recording.libraryReaders.add(refresh);
                refresh.run();
            }
            @Override public void onViewDetachedFromWindow(View v) { host.recording.libraryReaders.remove(refresh); }
        });
    }

    private void render() {
        boolean selected=Boolean.TRUE.equals(state);
        String label=ui.s(selected ? pv_archive_unpin : pv_archive_pin);
        button.setSelected(selected);
        button.setContentDescription(label);
        if(recording) {
            TextView text=(TextView)button;
            text.setText(label);
        } else ((ImageView)button).setImageResource(selected ? R.drawable.pv_pushpin_filled : R.drawable.pv_pushpin);
        InspectorActionButton.style(button,ui,!recording && selected,false,10,InspectorActionButton.Elevation.NAVIGATION);
    }

    private void update(Boolean target) {
        if(!host.runtime.hasConsent()) return;
        String active=host.recording.protectedID();
        button.setEnabled(false);
        host.recording.access(db->{
            if(target==null) return db.pins.pinned(id,recording);
            db.pins.set(id,recording,target,active);
            return target;
        },(value,error)->{
            if(!host.runtime.hasConsent()) return;
            if(error==null && target!=null) host.recording.libraryChanged();
            button.setEnabled(true);
            if(error==null) state=value;
            render();
            if(button.isShown() && error==null && target!=null)
                button.announceForAccessibility(ui.s(target ? pv_archive_pinned : pv_archive_unlinked));
            if(button.isShown() && error!=null)
                host.notification.show(button,InspectorNotification.Kind.ERROR,InspectorHistory.describe(error));
        });
    }
}
