package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;
import android.view.*;
import android.widget.*;

final class InspectorRouteCards {
    private final PuntiviaInspectorActivity host;
    private final InspectorToolLayout layout;
    InspectorRouteCards(PuntiviaInspectorActivity host, InspectorToolLayout layout) { this.host=host;this.layout=layout; }
    void add(LinearLayout parent,InspectorRoutePlan plan,boolean selected,Runnable preview) {
        if (parent.getChildCount()>0) layout.gap(parent,12);
        LinearLayout card=layout.u.column();card.setPadding(layout.u.dp(16),layout.u.dp(14),layout.u.dp(16),layout.u.dp(8));
        card.setBackground(layout.u.shape(layout.u.surface,16,false));parent.addView(card);
        LinearLayout content=layout.u.column(); content.setTag("puntivia.route"+plan.id);content.setOnClickListener(v -> preview.run());
        content.setFocusable(true); card.addView(content);
        LinearLayout heading=layout.u.row();content.addView(heading);
        TextView time=layout.text(host.fmt.duration(plan.line.getDuration()),25,layout.u.ink,true);time.setFontFeatureSettings("tnum");
        heading.addView(time,new LinearLayout.LayoutParams(0,-2,1));
        TextView state=layout.text(layout.u.s(selected?pv_selected_route:pv_show_on_map),12,layout.u.accent,true);heading.addView(state);
        TextView summary=layout.text(layout.u.s(plan.mode)+" · "+plan.summary(host),13,layout.u.sub,false);summary.setFontFeatureSettings("tnum");summary.setPadding(0,layout.u.dp(8),0,layout.u.dp(8));content.addView(summary);
        content.addView(layout.text(plan.title,15,layout.u.ink,true));
        if (plan.mode==pv_plan_transit) {
            for (InspectorRoutePlan.Leg leg:plan.legs) if (!leg.walking()) {
                TextView badge=layout.text(leg.title,12,leg.color,true);badge.setPadding(layout.u.dp(8),layout.u.dp(5),layout.u.dp(8),layout.u.dp(5));
                badge.setBackground(layout.u.shape((leg.color&0xffffff)|0x18000000,6,false));
                LinearLayout.LayoutParams space=new LinearLayout.LayoutParams(-2,-2);space.topMargin=layout.u.dp(6);content.addView(badge,space);
            }
        }
        layout.gap(card,8);
        InspectorToolLayout.Row action=layout.row(card,"routeDetails"+plan.id,layout.u.s(pv_route_details),"",R.drawable.pv_down,0,() -> details(plan));
        action.name.setTextColor(layout.u.accent); action.icon.setColorFilter(layout.u.accent);
    }
    private void details(InspectorRoutePlan plan) {
        InspectorSheet sheet=new InspectorSheet(layout.u,layout.u.s(pv_route_details));
        sheet.content.addView(layout.text(plan.title,17,layout.u.ink,true));
        sheet.content.addView(layout.text(layout.u.s(plan.mode)+" · "+plan.summary(host),13,layout.u.sub,false));
        for (int i=0;i<plan.legs.size();i++) {
            InspectorRoutePlan.Leg leg=plan.legs.get(i);
            boolean compactDistance = (leg.mode == pv_plan_walk || leg.mode == pv_plan_cycle || leg.mode == pv_plan_drive)
                && leg.title.equals(layout.u.s(leg.mode));
            String distance = host.fmt.distance(leg.step.getDistance());
            boolean redundantDetail = compactDistance && (leg.detail.equals(leg.title)
                || InspectorRoutePlan.isDistanceOnly(leg.detail, leg.step.getDistance(), host.fmt::distance));
            java.util.List<String> lines = new java.util.ArrayList<>();
            if (!leg.detail.isEmpty() && !redundantDetail) lines.add(leg.detail);
            if (!compactDistance) lines.add(distance);
            if (!leg.alternatives.isEmpty()) lines.add(layout.u.s(pv_route_segment_alternatives)+" "+String.join(" / ",leg.alternatives));
            InspectorToolLayout.Row row=layout.row(sheet.content,"routeLeg"+i,
                compactDistance ? leg.title+" "+distance : leg.title, String.join("\n", lines),0,0,null);
            row.name.setFontFeatureSettings("tnum");
            row.name.setTextColor(leg.color);
        }
        sheet.show();
    }
}
