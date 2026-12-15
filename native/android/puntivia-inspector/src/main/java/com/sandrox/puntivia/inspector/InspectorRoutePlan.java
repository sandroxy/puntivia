package com.sandrox.puntivia.inspector;

import static com.sandrox.puntivia.inspector.R.string.*;
import com.baidu.mapapi.search.core.*;
import com.baidu.mapapi.search.route.*;
import java.util.*;

/** Provider legs and alternatives stay separate from the UI and map rendering. */
final class InspectorRoutePlan {
    String measuredGeometry;
    static final class Leg {
        final RouteStep step;
        final String title, detail, departure, arrival, direction, instruction;
        final Integer stops;
        final int mode, color;
        final List<String> alternatives;
        Leg(RouteStep step, int mode, String title, String detail, List<String> alternatives, String departure, String arrival, String direction, String instruction, Integer stops) {
            this.step=step; this.mode=mode; this.title=title; this.detail=detail; this.alternatives=alternatives;
            this.departure=departure; this.arrival=arrival; this.direction=direction; this.instruction=instruction; this.stops=stops;
            color = mode == pv_plan_walk ? 0xff4d6e96 : mode == pv_plan_cycle ? 0xff2e8c66 : mode == pv_route_rail ? 0xff7a5cb8 : mode == pv_route_plane ? 0xff3d87b0 : 0xff3375c4;
        }
        boolean walking() { return mode == pv_plan_walk; }
    }
    final int id, mode;
    final RouteLine<?> line;
    final String title;
    final List<Leg> legs = new ArrayList<>();
    InspectorRoutePlan(int id, RouteLine<?> line, int mode, Boolean sameCity, PuntiviaInspectorActivity host) {
        this.id=id; this.line=line; this.mode=mode;
        if (line instanceof MassTransitRouteLine) {
            List<List<MassTransitRouteLine.TransitStep>> groups=((MassTransitRouteLine)line).getNewSteps();
            if (groups != null) for (List<MassTransitRouteLine.TransitStep> group:groups) {
                if (group == null || group.isEmpty()) continue;
                if (Boolean.FALSE.equals(sameCity) || group.size()==1) for (RouteStep step:group) add(step, Collections.emptyList(), host);
                else if (Boolean.TRUE.equals(sameCity)) {
                    List<String> alternatives=new ArrayList<>();
                    for (MassTransitRouteLine.TransitStep step:group.subList(1,group.size())) {
                        TransitBaseInfo info=vehicle(step);
                        String name=info == null ? clean(step.getInstructions()) : clean(info.getName());
                        if (!name.isEmpty()) alternatives.add(name);
                    }
                    add(group.get(0),alternatives,host);
                }
                // Unknown city relation is not sufficient to guess whether a group is sequential.
            }
        } else if (line.getAllStep()!=null) for (RouteStep step:line.getAllStep()) add(step,Collections.emptyList(),host);
        List<String> labels=new ArrayList<>();
        for (Leg leg:legs) {
            if (mode==pv_plan_transit) { if (!leg.walking()) labels.add(leg.title); }
            else if (leg.step instanceof DrivingRouteLine.DrivingStep) {
                String road=clean(((DrivingRouteLine.DrivingStep)leg.step).getRoadName());
                if (!road.isEmpty() && !labels.contains(road)) labels.add(road);
            }
        }
        title=labels.isEmpty() ? host.getString(mode) : (mode==pv_plan_transit ? String.join(" → ", labels) : host.getString(pv_route_via)+" "+String.join(" · ",labels.subList(0,Math.min(3,labels.size()))));
    }
    private static TransitBaseInfo vehicle(MassTransitRouteLine.TransitStep step) {
        if (step.getBusInfo()!=null) return step.getBusInfo();
        if (step.getTrainInfo()!=null) return step.getTrainInfo();
        if (step.getPlaneInfo()!=null) return step.getPlaneInfo();
        return step.getCoachInfo();
    }
    private void add(RouteStep step, List<String> alternatives, PuntiviaInspectorActivity host) {
        int type=mode; String title="", detail="", departure="", arrival="", direction="", instruction=""; Integer stopCount=null;
        if (step instanceof MassTransitRouteLine.TransitStep) {
            MassTransitRouteLine.TransitStep leg=(MassTransitRouteLine.TransitStep)step;
            if (leg.getVehileType()!=null) switch (leg.getVehileType()) {
                case ESTEP_WALK: type=pv_plan_walk; break;
                case ESTEP_DRIVING: type=pv_plan_drive; break;
                case ESTEP_TRAIN: type=pv_route_rail; break;
                case ESTEP_PLANE: type=pv_route_plane; break;
                default: type=pv_plan_transit;
            }
            if (leg.getBusInfo()!=null) {
                int busType=leg.getBusInfo().getType();
                if (busType==1 || busType==3 || busType>=12 && busType<=14) type=pv_route_rail;
                direction=clean(leg.getBusInfo().getDirectText());
                if (leg.getBusInfo().getStopNum()>0) stopCount=leg.getBusInfo().getStopNum();
            }
            instruction=clean(leg.getInstructions());
            TransitBaseInfo info=vehicle(leg);
            if (info!=null) {
                title=clean(info.getName());
                departure=clean(info.getDepartureStation()); arrival=clean(info.getArriveStation());
                List<String> stops=new ArrayList<>();
                if (!clean(info.getDepartureStation()).isEmpty()) stops.add(clean(info.getDepartureStation()));
                if (!clean(info.getArriveStation()).isEmpty()) stops.add(clean(info.getArriveStation()));
                detail=String.join(" → ",stops);
                if (leg.getBusInfo()!=null && leg.getBusInfo().getStopNum()>0) detail+=" · "+host.getString(pv_route_stops,leg.getBusInfo().getStopNum());
            }
            if (detail.isEmpty()) detail=clean(leg.getInstructions());
        } else if (step instanceof DrivingRouteLine.DrivingStep) {
            DrivingRouteLine.DrivingStep leg=(DrivingRouteLine.DrivingStep)step;
            title=clean(leg.getRoadName()); detail=clean(leg.getInstructions());
        } else if (step instanceof WalkingRouteLine.WalkingStep) detail=clean(((WalkingRouteLine.WalkingStep)step).getInstructions());
        else if (step instanceof BikingRouteLine.BikingStep) detail=clean(((BikingRouteLine.BikingStep)step).getInstructions());
        legs.add(new Leg(step,type,title.isEmpty()?host.getString(type):title,detail,alternatives, departure, arrival, direction, instruction.isEmpty()?detail:instruction, stopCount));
    }
    String summary(PuntiviaInspectorActivity host) {
        String text=host.fmt.distance(line.getDistance());
        if (mode==pv_plan_transit && !legs.isEmpty()) {
            int rides=0,walking=0;
            for (Leg leg:legs) { if (leg.walking()) walking+=leg.step.getDistance(); else rides++; }
            text+=" · "+host.getString(pv_route_transfers,Math.max(0,rides-1));
            if (walking>0) text+=" · "+host.getString(pv_plan_walk)+" "+host.fmt.distance(walking);
        }
        return text;
    }
    static String clean(String value) { return value==null?"":value.replaceAll("<[^>]+>","").replace("&nbsp;"," ").replace("&amp;","&"); }
    private static final java.util.regex.Pattern ACTION_DISTANCE = java.util.regex.Pattern.compile(
        "(?:步行|骑行|骑车|驾车|行驶|walk(?:ing)?|cycl(?:e|ing)|rid(?:e|ing)|driv(?:e|ing))\\s*(?:约|大约|about\\s+|approximately\\s+)?[0-9]+(?:\\.[0-9]+)?\\s*(?:公里|千米|米|kilometers?|kilometres?|meters?|metres?|km|m)", java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final java.util.regex.Pattern DISTANCE_QUANTITY = java.util.regex.Pattern.compile(
        "[0-9]+(?:\\.[0-9]+)?\\s*(?:公里|千米|米|kilometers?|kilometres?|meters?|metres?|km|m)", java.util.regex.Pattern.CASE_INSENSITIVE);
    /** One structured leg distance owns the headline; ambiguous multi-action instructions remain intact. */
    static String instructionDetail(String instruction) {
        String text=clean(instruction).trim();
        java.util.regex.Matcher quantities=DISTANCE_QUANTITY.matcher(text); int count=0;
        while (quantities.find()) count++;
        if (count>1) return null;
        java.util.regex.Matcher match=ACTION_DISTANCE.matcher(text);
        if (!match.find()) return count==1?null:text;
        return (text.substring(0,match.start())+text.substring(match.end())).replaceAll("^[ ，,。.;；:：\\s]+|[ ，,。.;；:：\\s]+$", "");
    }
}
