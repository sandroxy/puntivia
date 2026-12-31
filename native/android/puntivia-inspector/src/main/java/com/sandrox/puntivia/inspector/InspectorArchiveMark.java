package com.sandrox.puntivia.inspector;

import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Same visual signature at preview, receipt and directory scales. */
final class InspectorArchiveMark extends FrameLayout {
    private final InspectorViews ui;
    private final int used,skip;

    InspectorArchiveMark(InspectorViews ui) {
        super(ui.context);
        this.ui=ui;
        used=ui.dark ? 0xff89dfc1 : 0xff126b59;
        skip=ui.dark ? 0xfff3b377 : 0xff914807;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    void display(InspectorSavedHistory.Summary s,boolean failed) {
        display(s,failed,false);
    }

    void display(InspectorSavedHistory.Summary s,boolean failed,boolean compact) {
        removeAllViews();
        if(s.preview!=null && s.count>0) {
            boolean signal=s.skipped>0 && s.skipped>=s.used;
            if(!signal && !s.same && s.preview.points()>0) {
                InspectorRecordingMarks sketch=new InspectorRecordingMarks(ui,false);
                sketch.display(s.preview);
                addView(sketch);
            } else addView(new Signal(s.preview.data,!signal && s.same));
            return;
        }
        int color=failed ? ui.bad : used;
        LinearLayout measure=ui.column();
        measure.setGravity(Gravity.CENTER);
        TextView value=ui.text(compact ? 16:26,color,false);
        value.setTypeface(ui.numericSerif);
        value.setGravity(Gravity.CENTER);
        value.setMaxLines(1);
        if(android.os.Build.VERSION.SDK_INT>=26) value.setAutoSizeTextTypeUniformWithConfiguration(compact ? 10:12,compact ? 18:28,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        boolean accuracy=s.accuracy!=null && !(failed && s.code!=null);
        value.setText(failed && s.code!=null ? s.code : accuracy ? String.format(Locale.ROOT,"±%.1f",s.accuracy)
                : s.request && s.total!=null && s.total==0 ? "0" : "—");
        measure.addView(value,new LinearLayout.LayoutParams(-1,ui.dp(compact ? 24:38)));
        if(accuracy) {
            TextView unit=ui.text(compact ? 10:11,color,true);
            unit.setGravity(Gravity.CENTER);
            unit.setMaxLines(1);
            if(android.os.Build.VERSION.SDK_INT>=26) {
                unit.setAutoSizeTextTypeUniformWithConfiguration(8,11,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            }
            unit.setText(compact && !InspectorOptics.chinese(ui) ? "m" : ui.s(pv_archive_accuracy)+" · m");
            measure.addView(unit,new LinearLayout.LayoutParams(-1,ui.dp(compact ? 16:21)));
        }
        addView(measure);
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
