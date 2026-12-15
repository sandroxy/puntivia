package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import java.util.*;

/** One journey hierarchy is shared by route results, the detail sheet and the map card. */
final class InspectorRouteCards {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    private final InspectorViews u;
    InspectorRouteCards(PuntiviaInspectorActivity host, InspectorToolLayout layout) { this.host=host;this.layout=layout;u=layout.u; }
    static int symbol(InspectorRoutePlan.Leg leg) {
        if (leg.mode==pv_plan_walk) return R.drawable.pv_route_walk;
        if (leg.mode==pv_plan_cycle) return R.drawable.pv_route_cycle;
        if (leg.mode==pv_plan_drive) return R.drawable.pv_route_drive;
        if (leg.mode==pv_route_rail) return R.drawable.pv_route_rail;
        if (leg.mode==pv_route_plane) return R.drawable.pv_route_plane;
        return R.drawable.pv_route_bus;
    }
    void add(LinearLayout parent,InspectorRoutePlan plan,boolean selected,Runnable preview) {
        if (parent.getChildCount()>0) layout.gap(parent,12);
        LinearLayout card = u.column();
        card.setBackground(selected ? InspectorOptics.material(u, InspectorOptics.Material.FACE, 18)
                : InspectorOptics.rule(u.outline, 1));
        card.setClipToOutline(selected);
        parent.addView(card);
        LinearLayout content=u.column();content.setPadding(u.dp(16),u.dp(16),u.dp(16),u.dp(16));
        layout.tap(content,"route"+plan.id,preview);card.addView(content);
        LinearLayout heading=u.row();content.addView(heading);
        TextView time=text(host.fmt.duration(plan.line.getDuration()),25,u.ink,true);
        time.setFontFeatureSettings("tnum");
        heading.addView(time,new LinearLayout.LayoutParams(0,-2,1));
        heading.addView(text(u.s(selected?pv_selected_route:pv_show_on_map),12,u.accent,true));
        layout.gap(content,10);
        if (plan.mode==pv_plan_transit) content.addView(journey(plan));
        else content.addView(text(plan.title,15,u.ink,true));
        layout.gap(content,10);content.addView(text(plan.summary(host),13,u.sub,false));
        InspectorToolLayout.Row action=layout.row(card,"routeDetails"+plan.id,u.s(pv_route_details),"",R.drawable.pv_down,() -> details(plan));
        action.view.setMinimumHeight(u.dp(48)); action.view.setPadding(u.dp(16),u.dp(10),u.dp(16),u.dp(10));
        action.name.setTextSize(13); action.name.setTextColor(u.accent); action.icon.setColorFilter(u.accent);
    }
    View journey(InspectorRoutePlan plan) {
        InspectorRouteFlow flow=new InspectorRouteFlow(u);
        if (plan.mode!=pv_plan_transit) { flow.setVisibility(View.GONE);return flow; }
        for (int i=0;i<plan.legs.size();i++) {
            InspectorRoutePlan.Leg leg=plan.legs.get(i);
            LinearLayout item=u.row();item.setGravity(Gravity.CENTER_VERTICAL);item.setTag("puntivia.routeBadge"+i);
            if (i>0) {
                ImageView arrow=u.icon(R.drawable.pv_chevron,u.muted);
                LinearLayout.LayoutParams size=layout.lp(9,9);size.rightMargin=u.dp(6);item.addView(arrow,size);
            }
            item.addView(badge(leg));flow.addView(item);
        }
        return flow;
    }
    private TextView badge(InspectorRoutePlan.Leg leg) {
        boolean filled=leg.mode==pv_route_rail;
        String label=leg.walking() ? (leg.step.getDuration()>0?host.fmt.duration(leg.step.getDuration()):host.fmt.distance(leg.step.getDistance())) : leg.title;
        int ink=filled?InspectorPalette.foreground(leg.color):leg.color;
        TextView badge=text(label,12,ink,true);badge.setMaxWidth(u.dp(164));badge.setSingleLine(true);badge.setEllipsize(android.text.TextUtils.TruncateAt.END);
        badge.setPadding(u.dp(8),u.dp(6),u.dp(8),u.dp(6));
        android.graphics.drawable.GradientDrawable shape=u.shape(filled?leg.color:(leg.color&0xffffff)|0x14000000,6,false);
        if (!filled&&!leg.walking()) shape.setStroke(u.dp(1),(leg.color&0xffffff)|0x8c000000);
        badge.setBackground(shape);
        Drawable icon=host.getDrawable(symbol(leg)).mutate();icon.setTint(ink);icon.setBounds(0,0,u.dp(14),u.dp(14));
        badge.setCompoundDrawables(icon,null,null,null);badge.setCompoundDrawablePadding(u.dp(5));
        badge.setContentDescription(leg.walking()?u.s(pv_plan_walk)+" "+host.fmt.distance(leg.step.getDistance()):leg.title);
        return badge;
    }
    LinearLayout timeline(InspectorRoutePlan plan) {
        LinearLayout content=u.column();content.setTag("puntivia.routeTimeline");
        for (int i=0;i<plan.legs.size();i++) {
            InspectorRoutePlan.Leg leg=plan.legs.get(i);
            LinearLayout row=u.row();row.setGravity(Gravity.TOP);row.setTag("puntivia.routeLeg"+i);
            FrameLayout axis=new FrameLayout(host);
            View line=new View(host) {
                private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
                @Override protected void onDraw(Canvas canvas) {
                    paint.setColor(leg.color);paint.setAlpha(leg.walking()?90:215);paint.setStrokeWidth(u.dp(leg.walking()?2:4));paint.setStrokeCap(Paint.Cap.ROUND);
                    paint.setPathEffect(leg.walking()?new DashPathEffect(new float[]{u.dp(2),u.dp(6)},0):null);
                    canvas.drawLine(getWidth()/2f,u.dp(28),getWidth()/2f,getHeight(),paint);
                }
            };
            axis.addView(line,new FrameLayout.LayoutParams(-1,-1));
            ImageView icon=u.icon(symbol(leg),leg.color);
            axis.addView(icon,new FrameLayout.LayoutParams(u.dp(18),u.dp(28),Gravity.TOP|Gravity.CENTER_HORIZONTAL));
            LinearLayout.LayoutParams bounds=layout.lp(28,-1);bounds.rightMargin=u.dp(12);row.addView(axis,bounds);
            LinearLayout words=u.column();words.setPadding(0,u.dp(3),0,u.dp(24));
            row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
            boolean ride=!leg.departure.isEmpty()||!leg.arrival.isEmpty();
            String distance=host.fmt.distance(leg.step.getDistance()),cleaned=InspectorRoutePlan.instructionDetail(leg.detail);
            boolean generic=(leg.mode==pv_plan_walk||leg.mode==pv_plan_cycle||leg.mode==pv_plan_drive)&&leg.title.equals(u.s(leg.mode));
            if (ride) {
                if (!leg.departure.isEmpty()) add(words,text(leg.departure,16,u.ink,true),0);
                LinearLayout service=u.row();service.setGravity(Gravity.CENTER_VERTICAL);service.addView(badge(leg));
                if (!leg.direction.isEmpty()) {
                    TextView direction=text(leg.direction,12,u.sub,false);direction.setPadding(u.dp(8),0,0,0);
                    service.addView(direction,new LinearLayout.LayoutParams(0,-2,1));
                }
                add(words,service,7);
                List<String> facts=new ArrayList<>();if(leg.stops!=null)facts.add(host.getString(pv_route_stops,leg.stops));
                if(leg.step.getDuration()>0)facts.add(host.fmt.duration(leg.step.getDuration()));facts.add(distance);
                add(words,text(String.join(" · ",facts),13,u.sub,false),7);
                if(!leg.arrival.isEmpty())add(words,text(leg.arrival,16,u.ink,true),17);
            } else {
                add(words,text(generic&&cleaned!=null?leg.title+" "+distance:leg.title,15,u.ink,true),0);
                String detail=cleaned==null?leg.detail:cleaned;
                if(!detail.isEmpty()&&!detail.equals(leg.title))add(words,text(detail,13,u.sub,false),7);
                List<String> facts=new ArrayList<>();if(!generic&&cleaned!=null)facts.add(distance);
                if(leg.step.getDuration()>0)facts.add(host.fmt.duration(leg.step.getDuration()));
                if(!facts.isEmpty())add(words,text(String.join(" · ",facts),12,u.sub,false),7);
            }
            if(!leg.alternatives.isEmpty())add(words,text(u.s(pv_route_segment_alternatives)+" "+String.join(" / ",leg.alternatives),12,u.sub,false),7);
            content.addView(row);
        }
        if(!plan.legs.isEmpty()) {
            LinearLayout end=u.row();end.setGravity(Gravity.CENTER_VERTICAL);
            FrameLayout point=new FrameLayout(host); View ring=new View(host);
            android.graphics.drawable.GradientDrawable border=u.shape(Color.TRANSPARENT,6,false);border.setStroke(u.dp(3),u.bad);ring.setBackground(border);
            point.addView(ring,new FrameLayout.LayoutParams(u.dp(12),u.dp(12),Gravity.CENTER));end.addView(point,layout.lp(28,28));
            TextView label=text(u.s(pv_route_end),15,u.ink,true);label.setPadding(u.dp(12),0,0,0);end.addView(label);content.addView(end);layout.gap(content,12);
        }
        if (plan.measuredGeometry != null) {
            TextView geometry = text(plan.measuredGeometry, 13, u.sub, false);
            geometry.setTag("puntivia.routeMeasuredGeometry");
            add(content, geometry, 8);
        }
        List<String> source=new ArrayList<>();
        for(int i=0;i<plan.legs.size();i++) {
            InspectorRoutePlan.Leg leg=plan.legs.get(i);
            source.add((i+1)+". "+leg.title+" · "+host.fmt.distance(leg.step.getDistance())+(leg.instruction.isEmpty()?"":"\n"+leg.instruction));
        }
        layout.technical(content,String.join("\n\n",source),"routeSourceDetails",pv_route_source_details);
        return content;
    }
    private void add(LinearLayout parent,View view,int gap) { if(parent.getChildCount()>0&&gap>0)layout.gap(parent,gap);parent.addView(view); }
    private TextView text(String value,int size,int color,boolean bold) {
        TextView text=layout.text(value,size,color,bold);text.setFontFeatureSettings("tnum");return text;
    }
    private void details(InspectorRoutePlan plan) {
        InspectorSheet sheet=new InspectorSheet(u,u.s(pv_route_details));
        sheet.content.addView(text(host.fmt.duration(plan.line.getDuration()),25,u.ink,true));layout.gap(sheet.content,12);
        sheet.content.addView(journey(plan));layout.gap(sheet.content,12);
        sheet.content.addView(text(plan.summary(host),13,u.sub,false));layout.gap(sheet.content,20);
        sheet.content.addView(timeline(plan));sheet.show();
    }
}
