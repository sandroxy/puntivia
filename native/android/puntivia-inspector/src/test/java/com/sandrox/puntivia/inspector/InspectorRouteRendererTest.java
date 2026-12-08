package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.*;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public final class InspectorRouteRendererTest {
    private GeoPoint point(double longitude) { return new GeoPoint(31.23,longitude,CoordinateSystem.GCJ02); }
    private InspectorRouteRenderer.Segment segment(int index,boolean connection,double start,double end) {
        InspectorRoutePlan.Leg leg=new InspectorRoutePlan.Leg(null,R.string.pv_plan_walk,"","",Collections.emptyList(),"","","","",null);
        return new InspectorRouteRenderer.Segment(index,Arrays.asList(point(start),point(end)),leg,connection);
    }
    @Test public void adjacentWalkingGapsFollowTravelOrderInBothDirections() {
        List<InspectorRouteRenderer.Segment> parts=Arrays.asList(segment(0,false,121.47,121.48),segment(1,false,121.49,121.50));
        List<InspectorRouteRenderer.Segment> links=InspectorRouteRenderer.walkingConnections(parts);
        assertEquals(1,links.size());assertTrue(links.get(0).walkingConnection);
        assertEquals(121.48,links.get(0).points.get(0).longitude,0);assertEquals(121.49,links.get(0).points.get(1).longitude,0);
        links=InspectorRouteRenderer.walkingConnections(Arrays.asList(segment(0,false,121.50,121.49),segment(1,false,121.48,121.47)));
        assertEquals(121.49,links.get(0).points.get(0).longitude,0);assertEquals(121.48,links.get(0).points.get(1).longitude,0);
    }
    @Test public void continuousMissingAndTransitStepsAreNotBridged() {
        assertTrue(InspectorRouteRenderer.walkingConnections(Arrays.asList(segment(0,false,121.47,121.48),segment(1,false,121.48,121.49))).isEmpty());
        assertTrue(InspectorRouteRenderer.walkingConnections(Arrays.asList(segment(0,false,121.47,121.48),segment(2,false,121.49,121.50))).isEmpty());
        assertTrue(InspectorRouteRenderer.walkingConnections(Arrays.asList(segment(0,true,121.47,121.48),segment(1,true,121.49,121.50))).isEmpty());
    }
    @Test public void singlePointWalkingStepsRetainTheirAnchorBetweenConnections() {
        InspectorRouteRenderer.Segment source=segment(1,false,121.49,121.49);
        InspectorRouteRenderer.Segment anchor=new InspectorRouteRenderer.Segment(1,Collections.singletonList(point(121.49)),source.leg,false);
        List<InspectorRouteRenderer.Segment> links=InspectorRouteRenderer.walkingConnections(Arrays.asList(segment(0,false,121.47,121.48),anchor,segment(2,false,121.50,121.51)));
        assertEquals(2,links.size());
        assertEquals(121.48,links.get(0).points.get(0).longitude,0);assertEquals(121.49,links.get(0).points.get(1).longitude,0);
        assertEquals(121.49,links.get(1).points.get(0).longitude,0);assertEquals(121.50,links.get(1).points.get(1).longitude,0);
    }
}
