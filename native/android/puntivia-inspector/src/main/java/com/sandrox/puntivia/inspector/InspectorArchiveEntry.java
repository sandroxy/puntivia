package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Shared directory and save preview. Only the right side is text; the left never invents a route. */
final class InspectorArchiveEntry extends LinearLayout {
    private final InspectorViews ui;
    private final InspectorHistoryText text;
    private final TextView kind,title,when,facts,aside;
    private final boolean navigable;
    private final FrameLayout mark;
    private final int used,skip;

    InspectorArchiveEntry(InspectorToolLayout layout, InspectorHistoryText text, boolean navigable) {
        super(layout.u.context);
        ui=layout.u;
        this.text=text;
        this.navigable=navigable;
        used=ui.dark ? 0xff89dfc1 : 0xff126b59;
        skip=ui.dark ? 0xfff3b377 : 0xff914807;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int v=ui.dp(navigable ? 16 : 4);
        setPadding(0,v,0,v);
        android.content.res.Configuration config=getResources().getConfiguration();
        boolean compact=config.fontScale>1.05 || config.screenWidthDp<365;
        mark=new FrameLayout(ui.context);
        LayoutParams box=layout.lp(compact ? 76 : 94,78);
        box.rightMargin=ui.dp(compact ? 10 : 15);
        addView(mark,box);
        LinearLayout column=ui.column(), label=ui.row();
        layout.flexible(this,column);
        kind=layout.text("",12,ui.ink,true);
        kind.setLetterSpacing(0.045f);
        layout.flexible(label,kind);
        aside=layout.text("",12,ui.sub,true);
        aside.setFontFeatureSettings("tnum");
        aside.setPadding(ui.dp(6),0,navigable ? ui.dp(6) : 0,0);
        label.addView(aside);
        if(navigable) {
            ImageView arrow=ui.icon(R.drawable.pv_chevron,ui.sub);
            arrow.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            label.addView(arrow,layout.lp(14,14));
        }
        column.addView(label);
        title=layout.text("",17,ui.ink,true);
        if(navigable) {
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
        }
        when=layout.text("",12,ui.sub,false);
        facts=layout.text("",13,ui.ink,true);
        for(TextView line:new TextView[]{title,when,facts}) {
            layout.gap(column,5);
            line.setFontFeatureSettings("tnum");
            column.addView(line);
        }
    }

    void show(InspectorSavedHistory.Summary s,long start,String name) {
        boolean failed="error".equals(s.category) || "failed".equals(s.outcome);
        kind.setTextColor(failed ? ui.bad : InspectorOptics.etch(ui));
        kind.setText(s.request ? pv_archive_request : pv_archive_receipt);
        title.setText(name==null ? caption(s,failed) : name);
        String span=text.readingTime(start,true);
        if(s.request) {
            boolean precise=s.end!=null && start/1000==s.end/1000;
            span=text.readingTime(start,precise);
            if(s.end==null) span+=" · "+ui.s(s.ongoing ? pv_archive_open_at_save : pv_archive_missing_end);
            else {
                String day=text.date(s.end,false);
                span+=" – "+(day.equals(text.date(start,false)) ? "" : day.substring(Math.max(0,day.length()-5))+" ")
                        +text.readingTime(s.end,precise);
            }
        }
        when.setText(span);
        facts.setTextColor(failed ? ui.bad : ui.ink);
        boolean split=s.request && s.skipped>0 && s.skipped>=s.used;
        aside.setText(navigable ? split ? count(s) : "" : text.date(start,false));
        aside.setVisibility(navigable && !split ? GONE : VISIBLE);
        facts.setText(split ? distribution(s) : details(s,name));
        drawMark(s,failed);
    }

    private String caption(InspectorSavedHistory.Summary s,boolean failed) {
        if(!s.request) {
            if(failed) return text.host.fmt.eventName(s.outcome);
            return s.category.equals("discarded") ? text.host.fmt.historyOutcome(s.outcome) : text.source(s.source);
        }
        if(failed) return ui.s(pv_history_failed);
        if(s.interrupted) return ui.s(pv_history_interrupted);
        return ui.s(s.single ? pv_profile_once : pv_profile_watch);
    }

    private String count(InspectorSavedHistory.Summary s) {
        return ui.s(s.count==1 ? pv_archive_one_count : pv_archive_count,s.count);
    }

    private CharSequence distribution(InspectorSavedHistory.Summary s) {
        android.text.SpannableStringBuilder result=new android.text.SpannableStringBuilder();
        add(result,ui.s(pv_archive_used,s.used),used);
        add(result,ui.s(pv_archive_skip,s.skipped),skip);
        int errors=s.count-s.used-s.skipped;
        if(errors>0) add(result,ui.s(pv_archive_error,errors),ui.bad);
        if(!navigable) result.append("\n").append(count(s));
        return result;
    }
    private static void add(android.text.SpannableStringBuilder text,String value,int color) {
        if(text.length()>0) text.append("    ");
        text.append(value,new android.text.style.ForegroundColorSpan(color),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private String details(InspectorSavedHistory.Summary s,String name) {
        if(!s.request) {
            boolean accepted=s.category.equals("accepted");
            String state=ui.s(accepted ? pv_history_accepted : s.category.equals("discarded") ? pv_history_discarded : pv_history_error);
            return s.source!=null && (name!=null || !accepted) ? state+" · "+text.source(s.source) : state;
        }
        if(s.count==0) return ui.s(s.total!=null && s.total==0 ? pv_archive_no_reports : pv_archive_no_details);
        List<String> labels=new ArrayList<>();
        labels.add(count(s));
        if(s.same) labels.add(ui.s(pv_reading_same));
        if(s.skipped>0) labels.add(ui.s(pv_archive_skip,s.skipped));
        int errors=s.count-s.used-s.skipped;
        if(errors>0) labels.add(ui.s(pv_archive_error,errors));
        if(labels.size()==1 && s.count==1 && s.source!=null) labels.add(text.source(s.source));
        return TextUtils.join(" · ",labels);
    }

    private void drawMark(InspectorSavedHistory.Summary s,boolean failed) {
        mark.removeAllViews();
        if(s.preview!=null && s.count>0) {
            boolean signal=s.skipped>0 && s.skipped>=s.used;
            if(!signal && !s.same && s.preview.points()>0) {
                InspectorRecordingMarks sketch=new InspectorRecordingMarks(ui,false);
                sketch.display(s.preview);
                mark.addView(sketch);
            } else mark.addView(new Signal(s.preview.data,!signal && s.same));
            return;
        }
        int color=failed ? ui.bad : used;
        LinearLayout measure=ui.column();
        measure.setGravity(Gravity.CENTER);
        TextView value=ui.text(26,color,false);
        value.setTypeface(ui.numericSerif);
        value.setGravity(Gravity.CENTER);
        value.setMaxLines(1);
        if(android.os.Build.VERSION.SDK_INT>=26) value.setAutoSizeTextTypeUniformWithConfiguration(12,28,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        boolean accuracy=s.accuracy!=null && !(failed && s.code!=null);
        value.setText(failed && s.code!=null ? s.code : accuracy ? String.format(Locale.ROOT,"±%.1f",s.accuracy)
                : s.request && s.total!=null && s.total==0 ? "0" : "—");
        measure.addView(value,new LayoutParams(-1,ui.dp(38)));
        if(accuracy) {
            TextView unit=ui.text(11,color,true);
            unit.setGravity(Gravity.CENTER);
            unit.setMaxLines(1);
            if(android.os.Build.VERSION.SDK_INT>=26) {
                unit.setAutoSizeTextTypeUniformWithConfiguration(8,11,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            }
            unit.setText(ui.s(pv_archive_accuracy)+" · m");
            measure.addView(unit,new LayoutParams(-1,ui.dp(21)));
        }
        mark.addView(measure);
    }

    private final class Signal extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        private final byte[] data;
        private final boolean same;
        private final Shader halo;
        private final Shader upper=new LinearGradient(0,0,0,-1,used&0xffffff|0x4d000000,used,Shader.TileMode.CLAMP);
        private final Shader lower=new LinearGradient(0,0,0,1,skip&0xffffff|0x4d000000,skip,Shader.TileMode.CLAMP);
        Signal(byte[] data,boolean same) {
            super(ui.context);
            this.data=data;
            this.same=same;
            halo=same ? new RadialGradient(0,0,27,used&0xffffff|0x3d000000,used&0xffffff,Shader.TileMode.CLAMP) : null;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }
        @Override protected void onDraw(Canvas c) {
            float d=getResources().getDisplayMetrics().density;
            c.scale(d,d);
            float width=getWidth()/d, unit=width/32f;
            if(same) {
                c.save();
                c.translate(width/2f,30);
                paint.setAlpha(255);
                paint.setShader(halo);
                c.drawCircle(0,0,27,paint);
                paint.setShader(null);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeCap(Paint.Cap.ROUND);
                paint.setColor(used);
                for(int i=0;i<4;i++) {
                    paint.setStrokeWidth(1.6f); paint.setAlpha(188);
                    c.drawLine(0,11,0,18,paint);
                    paint.setStrokeWidth(1); paint.setAlpha(100);
                    c.drawArc(-15,-15,15,15,13,64,false,paint);
                    c.rotate(90);
                }
                paint.setAlpha(140);
                c.drawCircle(0,0,6,paint);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(used);
                c.drawCircle(0,0,3.4f,paint);
                c.restore();
            }
            float y=same ? 66 : 39;
            paint.setColor(ui.outline);
            c.drawRect(0,y-0.5f,width,y+0.5f,paint);
            for(int i=0;i<32;i++) {
                int j=4*i;
                float x=(i+0.5f)*unit;
                pulse(c,x,y,(data[j]&63)+(data[j+2]&63),-1,unit,upper);
                pulse(c,x,y,(data[j+1]&255)+(data[j+3]&255),1,unit,lower);
                if(((data[j]|data[j+2])&64)!=0) {
                    paint.setColor(ui.bad);
                    c.drawCircle(x,y,1.5f,paint);
                }
            }
        }
        private void pulse(Canvas c,float x,float y,int count,int side,float unit,Shader gradient) {
            if(count==0) return;
            float h=(same ? 9 : 37)*(float)Math.min(1,0.20+0.15*Math.log1p(count)/Math.log(2));
            // Scale a shared gradient per bar without allocating shaders while the list scrolls.
            float inverse=1f/h, top=side>0 ? inverse : -1-inverse;
            c.save();
            c.translate(x,y);
            c.scale(1,h);
            paint.setAlpha(255);
            paint.setShader(gradient);
            c.drawRoundRect(-unit*0.33f,top,unit*0.33f,top+1,1,inverse,paint);
            paint.setShader(null);
            c.restore();
        }
    }
}
