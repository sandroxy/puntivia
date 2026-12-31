package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.view.View;
import android.widget.*;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Both the compact strip and the organiser display the same stored evidence. */
final class InspectorPinSummary {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorViews ui;

    InspectorPinSummary(PuntiviaInspectorActivity host,InspectorToolLayout layout) {
        this.host=host;
        this.layout=layout;
        this.ui=layout.u;
    }

    LinearLayout row(Item item,InspectorRecordingPreview preview) {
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
        labels.addView(new Metadata(layout,12,InspectorHistoryActivity.date(item.started,"MM/dd HH:mm:ss"),detail,ui.sub));
        String stamp=snapshotStamp(item);
        if(stamp!=null) {
            layout.gap(labels,3);
            labels.addView(new Metadata(layout,12,ui.s(pv_archive_time),stamp,InspectorOptics.etch(ui)));
        }
        return row;
    }

    private String snapshotStamp(Item item) {
        if(!item.showSavedTime) return null;
        boolean precise=item.showMilliseconds;
        boolean sameDay=InspectorHistoryActivity.date(item.started,"yyyyMMdd").equals(
                InspectorHistoryActivity.date(item.updated,"yyyyMMdd"));
        return InspectorHistoryActivity.date(item.updated,(sameDay ? "" : "MM/dd ") + (precise ? "HH:mm:ss.SSS" : "HH:mm:ss"));
    }

    static final class Metadata extends LinearLayout {
        final TextView heading,caption;
        final int together;
        final String detail;
        Metadata(InspectorToolLayout layout,int size,String title,String detail,int color) {
            super(layout.u.context);
            heading=layout.text(title,size,color,true);
            caption=layout.text(detail==null ? "" : " · "+detail,size,color,true);
            heading.setFontFeatureSettings("tnum");
            caption.setFontFeatureSettings("tnum");
            addView(heading,new LayoutParams(-2,-2));
            addView(caption,new LayoutParams(-2,-2));
            if(detail==null) caption.setVisibility(GONE);
            together=(int)Math.ceil(heading.getPaint().measureText(title)+caption.getPaint().measureText(caption.getText().toString()))+2;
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

}
