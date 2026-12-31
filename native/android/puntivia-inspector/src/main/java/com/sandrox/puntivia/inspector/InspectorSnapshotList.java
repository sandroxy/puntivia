package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.List;
import java.util.function.Consumer;
import static com.sandrox.puntivia.inspector.R.string.*;
import static com.sandrox.puntivia.inspector.InspectorRecordingArchive.Item;

/** Each visible group shares one receive-time axis. The illuminated marker is its last receipt. */
final class InspectorSnapshotList extends LinearLayout {
    private final InspectorHistoryText text;
    private final InspectorViews ui;
    private final List<InspectorSnapshotTimeline> rows;

    InspectorSnapshotList(InspectorToolLayout layout,InspectorHistoryText text,List<InspectorSnapshotTimeline> rows,
                          String current,Consumer<Item> open,boolean animate) {
        super(layout.u.context);
        setOrientation(VERTICAL);
        this.text=text;
        this.rows=rows;
        ui=layout.u;
        long start=Long.MAX_VALUE,end=Long.MIN_VALUE;
        for(InspectorSnapshotTimeline value:rows) {
            start=Math.min(start,value.start);
            end=Math.max(end,value.end);
        }
        if(end>start) {
            LinearLayout axis=ui.row();
            layout.pad(axis,6,0);
            layout.flexible(axis,layout.text(clock(start,end),11,ui.sub,true));
            axis.addView(layout.text(clock(end,start),11,ui.sub,true));
            addView(axis);
        }
        int order=0;
        for(InspectorSnapshotTimeline value:rows) {
            Item item=value.item;
            boolean here=item.id.equals(current);
            InspectorSavedHistory.Summary summary=item.saved;
            int ink=InspectorOptics.etch(ui);
            LinearLayout line=ui.column(),head=ui.row();
            layout.pad(line,0,12);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView title=layout.text(item.name==null ? InspectorArchiveSearch.caption(summary,text.host.fmt) : item.name,
                    15,ui.ink,true);
            title.setMaxLines(2);
            title.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if(!here) InspectorArchivePin.indicate(title,ui,item.pinned);
            layout.flexible(head,title);
            TextView count=layout.text(ui.s(summary.count==1 ? pv_archive_one_count : pv_archive_count,summary.count),13,ink,true);
            layout.pad(count,8,0);
            head.addView(count);
            if(!here) {
                head.addView(ui.icon(R.drawable.pv_chevron,ui.sub),layout.lp(14,14));
                layout.tap(line,"snapshot."+item.id,()->open.accept(item));
            }
            line.addView(head);
            layout.gap(line,4);
            if(value.last!=null) {
                line.addView(new Plot(value,start,end),layout.lp(-1,32));
                layout.gap(line,4);
            }
            String report=value.last==null ? ui.s(summary.total!=null && summary.total==0 ?
                    pv_archive_no_reports : pv_archive_no_details) : ui.s(pv_archive_last)+"  "+clock(value.last,start);
            TextView last=layout.text(report,12,ui.sub,false);
            TextView stored=layout.text(ui.s(pv_archive_time)+"  "+clock(item.updated,start),12,ui.sub,false);
            line.addView(new Times(last,stored));
            if(summary.incomplete()) {
                layout.gap(line,4);
                line.addView(layout.text(ui.s(pv_archive_retained,summary.count,summary.total),12,ui.bad,false));
            }
            if(here) {
                layout.gap(line,4);
                line.addView(layout.text(ui.s(pv_archive_current),12,ink,false));
            }
            addView(line);
            if(animate) InspectorArchiveLinks.reveal(line,45*order++,false);
            layout.line(this,0);
        }
    }

    private String clock(long value,long base) {
        String day=text.date(value,false);
        String other=text.date(base,false);
        String prefix=day.equals(other) ? "" : (day.regionMatches(0,other,0,4) ? day.substring(Math.max(0,day.length()-5)) : day)+" ";
        boolean precise=value/1000==base/1000;
        for(InspectorSnapshotTimeline row:rows) {
            if(row.last!=null && row.last!=value && row.last/1000==value/1000 ||
                    row.item.updated!=value && row.item.updated/1000==value/1000) precise=true;
        }
        return prefix+text.readingTime(value,precise);
    }

    private final class Times extends LinearLayout {
        Times(TextView last,TextView stored) {
            super(ui.context);
            addView(last,new LayoutParams(-2,-2));
            addView(stored,new LayoutParams(-2,-2));
        }
        @Override protected void onMeasure(int widthSpec,int heightSpec) {
            TextView last=(TextView)getChildAt(0),stored=(TextView)getChildAt(1);
            int required=(int)Math.ceil(last.getPaint().measureText(last.getText().toString())+
                    stored.getPaint().measureText(stored.getText().toString()))+ui.dp(12);
            boolean stack=required>MeasureSpec.getSize(widthSpec);
            if(stack!=(getOrientation()==VERTICAL) || ((LayoutParams)last.getLayoutParams()).weight==0 && !stack) {
                setOrientation(stack ? VERTICAL : HORIZONTAL);
                last.setLayoutParams(stack ? new LayoutParams(-1,-2) : new LayoutParams(0,-2,1));
                stored.setPadding(0,stack ? ui.dp(4):0,0,0);
            }
            super.onMeasure(widthSpec,heightSpec);
        }
    }

    private final class Plot extends View {
        final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        final InspectorSnapshotTimeline row;
        final long start,end;
        final int tip=InspectorOptics.etch(ui);
        final Shader glow=new RadialGradient(0,0,14,tip&0xffffff|0x4f000000,tip&0xffffff,Shader.TileMode.CLAMP);
        final Shader used=ink(ui.dark ? 0xff89dfc1 : 0xff126b59);
        final Shader skip=ink(ui.dark ? 0xfff3b377 : 0xff914807);
        Plot(InspectorSnapshotTimeline row,long start,long end) {
            super(ui.context);
            this.row=row;
            this.start=start;
            this.end=end;
        }
        private Shader ink(int color) {
            return new LinearGradient(0,0,0,1,color&0xffffff|0x61000000,color,Shader.TileMode.CLAMP);
        }
        private float x(long value,float width) {
            return 6+width*(float)InspectorSnapshotTimeline.fraction(value,start,end);
        }
        @Override protected void onDraw(Canvas canvas) {
            if(row.last==null) return;
            float d=getResources().getDisplayMetrics().density;
            float width=getWidth()/d-12;
            canvas.scale(d,d);
            canvas.translate(0,16);
            paint.setColor(ui.outline);
            canvas.drawRect(6,-0.5f,width+6,0.5f,paint);
            for(int i=0;i<=8;i++) {
                float p=6+width*i/8;
                canvas.drawRect(p-0.5f,-3,p+0.5f,3,paint);
            }
            for(int i=0;i<row.bins.length;i++) {
                InspectorRequestEvidence.Bin bin=row.bins[i];
                if(bin==null) continue;
                float p=x(row.times[i],width);
                stroke(canvas,p,bin.used,-1,used);
                stroke(canvas,p,bin.skipped,1,skip);
                if(bin.errors>0) {
                    paint.setColor(ui.bad);
                    canvas.drawCircle(p,0,1.8f,paint);
                }
            }
            canvas.translate(x(row.last,width),0);
            paint.setColor(tip);
            paint.setShader(glow);
            canvas.drawCircle(0,0,14,paint);
            paint.setShader(null);
            canvas.drawRect(-0.65f,-14,0.65f,14,paint);
            canvas.drawCircle(0,0,3.5f,paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(0,0,1.6f,paint);
        }
        private void stroke(Canvas canvas,float x,int n,int side,Shader ink) {
            if(n==0) return;
            float height=(float)Math.min(15,3+3*Math.log1p(n)/Math.log(2));
            canvas.save();
            canvas.translate(x,0);
            canvas.scale(1,side*height);
            paint.setAlpha(255);
            paint.setShader(ink);
            canvas.drawRoundRect(-1.45f,0,1.45f,1,1.2f,1.2f/height,paint);
            paint.setShader(null);
            canvas.restore();
        }
    }
}
