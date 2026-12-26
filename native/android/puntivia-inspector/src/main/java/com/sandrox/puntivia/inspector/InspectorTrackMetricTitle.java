package com.sandrox.puntivia.inspector;

import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The metric and its chevron form one control. The adjacent point numbers are context. */
final class InspectorTrackMetricTitle extends LinearLayout {
    private final TextView name, reference;
    private final TextPaint measure = new TextPaint();
    private final InspectorViews u;
    private final int inset;

    boolean fixedReference;
    private final String widestPair, widestPoint;
    private String title = "", points = "", shortTitle;

    InspectorTrackMetricTitle(InspectorViews u,int count) {
        super(u.context);
        this.u = u;
        widestPoint = u.s(R.string.pv_track_report_point,count);
        widestPair = Math.max(1,count-1)+" → "+count;
        name = u.text(12,InspectorOptics.etch(u),true);
        reference = u.text(12,u.sub,true);
        setGravity(Gravity.CENTER_VERTICAL);
        setBaselineAligned(false);
        for (TextView label : new TextView[]{name,reference}) {
            label.setSingleLine();
            label.setIncludeFontPadding(false);
            label.setGravity(Gravity.CENTER_VERTICAL);
        }
        name.setPadding(u.dp(7),0,u.dp(3),0);
        Drawable arrow = u.context.getDrawable(R.drawable.pv_down).mutate();
        arrow.setTint(name.getCurrentTextColor());
        arrow.setBounds(0,0,u.dp(16),u.dp(16));
        name.setCompoundDrawables(null,null,arrow,null);
        name.setBackground(u.shape(u.dark ? 0x29ffdbad : 0x1d703b12,11,false));
        reference.setPadding(u.dp(6),0,0,0);
        reference.setFontFeatureSettings("tnum");
        inset = name.getCompoundPaddingLeft()+name.getCompoundPaddingRight()+reference.getPaddingLeft()+u.dp(2);
        addView(name,new LayoutParams(-2,-1));
        addView(reference,new LayoutParams(0,-1,1));
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    void show(String title,String points,String compact) {
        this.title = title;
        this.points = points;
        shortTitle = compact;
        requestLayout();
    }

    private boolean fits(String label,String numbers,float size,int available) {
        measure.set(name.getPaint());
        measure.setTextSize(size);
        double width = Math.ceil(measure.measureText(label));
        measure.set(reference.getPaint());
        measure.setTextSize(size);
        return width+Math.ceil(measure.measureText(numbers)) <= available;
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        // Measure at fixed sizes so font hinting on the previous frame cannot move the chevron.
        int available = MeasureSpec.getSize(widthSpec)-inset;
        String ids = fixedReference ? points : points.contains("→") ? widestPair : (points.isEmpty() ? "" : widestPoint);
        float target = u.dp(21)/2f;
        String label = shortTitle != null && !fits(title,ids,target,available) ? shortTitle : title;
        boolean tight = !fits(label,ids,target,available);
        String numbers = tight ? points.replace(" → ","→") : points;
        if (tight) ids = ids.replace(" → ","→");
        if (!label.contentEquals(name.getText())) name.setText(label);
        if (!numbers.contentEquals(reference.getText())) reference.setText(numbers);
        int size = u.dp(12);
        while (size > u.dp(9) && !fits(label,ids,size,available)) size--;
        // Keep the same type and arrow size on compact phones. Only reduce the surrounding insets.
        boolean packed = !fits(label,ids,size,available);
        name.setPadding(u.dp(packed ? 5 : 7),0,u.dp(packed ? 1 : 3),0);
        reference.setPadding(u.dp(packed ? 3 : 6),0,0,0);
        name.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
        reference.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);
        super.onMeasure(widthSpec,heightSpec);
    }
}
