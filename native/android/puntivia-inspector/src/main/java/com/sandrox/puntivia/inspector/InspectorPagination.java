package com.sandrox.puntivia.inspector;

import android.view.Gravity;
import android.widget.*;
import java.util.function.IntConsumer;
import static com.sandrox.puntivia.inspector.R.string.*;

/** Shared page control. Invalid or dismissed input never moves the reader. */
final class InspectorPagination extends LinearLayout {
    InspectorPagination(InspectorToolLayout layout,int page,int pages,boolean loading,String id,IntConsumer jump){
        this(layout.u,page,pages,loading,id,jump);
    }
    InspectorPagination(InspectorViews ui,int page,int pages,boolean loading,String id,IntConsumer jump){
        super(ui.context);setGravity(Gravity.CENTER_VERTICAL);
        TextView previous=ui.button(pv_history_previous,id+"Previous",()->jump.accept(page-1));
        TextView next=ui.button(pv_history_next,id+"Next",()->jump.accept(page+1));
        for(TextView b:new TextView[]{previous,next}){
            boolean back=b==previous;b.setText("");b.setContentDescription(ui.s(back?pv_history_previous:pv_history_next));
            android.graphics.drawable.Drawable icon=ui.context.getDrawable(R.drawable.pv_chevron).mutate();icon.setTint(ui.accent);
            if(back){android.graphics.drawable.RotateDrawable rotated=new android.graphics.drawable.RotateDrawable();rotated.setDrawable(icon);rotated.setFromDegrees(180);rotated.setToDegrees(180);rotated.setLevel(10000);icon=rotated;}
            icon.setBounds(0,0,ui.dp(16),ui.dp(16));b.setCompoundDrawables(icon,null,null,null);b.setPadding(ui.dp(16),0,ui.dp(16),0);b.setMinHeight(ui.dp(48));
            InspectorActionButton.style(b,ui,false,false,24,InspectorActionButton.Elevation.NAVIGATION);
        }
        previous.setEnabled(!loading&&page>0);next.setEnabled(!loading&&page+1<pages);
        addView(previous,new LayoutParams(ui.dp(48),ui.dp(48)));
        TextView position=ui.text(13,ui.accent,true);position.setText((page+1)+" / "+Math.max(1,pages));position.setFontFeatureSettings("tnum");position.setGravity(Gravity.CENTER);position.setMinHeight(ui.dp(48));
        android.graphics.drawable.Drawable down=ui.context.getDrawable(R.drawable.pv_down).mutate();down.setTint(ui.accent);down.setBounds(0,0,ui.dp(11),ui.dp(11));
        position.setCompoundDrawables(null,null,down,null);position.setCompoundDrawablePadding(ui.dp(6));position.setPadding(ui.dp(16),0,ui.dp(16),0);
        position.setContentDescription(ui.s(pv_pagination_jump));InspectorToolLayout.tap(ui,position,id+"PageRange",()->{
            InspectorSheet sheet=new InspectorSheet(ui,ui.s(pv_pagination_jump));
            InspectorInputField input=new InspectorInputField(ui,ui.s(pv_pagination_page),String.format(ui.s(pv_pagination_hint),pages));
            input.edit.setTag("puntivia."+id+"JumpInput");input.edit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);input.edit.setText(Integer.toString(page+1));sheet.content.addView(input);
            sheet.confirmAction(()->{try{int n=Integer.parseInt(input.edit.getText().toString().trim());if(n<1||n>pages)throw new NumberFormatException();sheet.dialog.dismiss();jump.accept(n-1);}catch(NumberFormatException error){input.error(ui.s(pv_pagination_invalid));}});sheet.show();
        });position.setEnabled(!loading);FrameLayout center=new FrameLayout(ui.context);center.addView(position,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));addView(center,new LayoutParams(0,-2,1));addView(next,new LayoutParams(ui.dp(48),ui.dp(48)));
    }
}
