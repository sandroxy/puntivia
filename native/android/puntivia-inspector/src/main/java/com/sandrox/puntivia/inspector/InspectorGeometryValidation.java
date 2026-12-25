package com.sandrox.puntivia.inspector;

import com.sandrox.puntivia.location.GeoPoint;
import java.util.List;

/** Validates on Finish without sorting vertices or replacing a concave boundary with a convex hull. */
final class InspectorGeometryValidation {
    static List<GeoPoint> circleBounds(GeoPoint center,double radius){
        return circlePoints(center,radius,4);
    }
    static List<GeoPoint> circlePoints(GeoPoint center,double radius,int count) {
        double d=radius/6371008.8,lat=Math.toRadians(center.latitude),lon=Math.toRadians(center.longitude);
        java.util.ArrayList<GeoPoint> points=new java.util.ArrayList<>();
        for(int i=0;i<count;i++){double angle=i*2*Math.PI/count;double y=Math.asin(Math.max(-1,Math.min(1,Math.sin(lat)*Math.cos(d)+Math.cos(lat)*Math.sin(d)*Math.cos(angle))));
            double x=lon+Math.atan2(Math.sin(angle)*Math.sin(d)*Math.cos(lat),Math.cos(d)-Math.sin(lat)*Math.sin(y));
            points.add(new GeoPoint(Math.toDegrees(y),(Math.toDegrees(x)+540)%360-180,center.coordinateSystem));}
        return points;
    }
    private static final double EPSILON = 1e-15;

    static boolean same(GeoPoint a, GeoPoint b) {
        return a.latitude == b.latitude && a.longitude == b.longitude && a.coordinateSystem == b.coordinateSystem;
    }

    static boolean valid(List<GeoPoint> points, boolean polygon) {
        if (points.size() < (polygon ? 3 : 2)) return false;
        GeoPoint first = points.get(0);
        for (GeoPoint point : points) if (point.coordinateSystem != first.coordinateSystem) return false;
        for (int i = 1; i < points.size(); i++) if (same(points.get(i - 1), points.get(i))) return false;
        if (!polygon) return true;

        // Relative coordinates avoid cancellation for small shapes; unwrap across the date line.
        double[][] local = new double[points.size()][2];
        for (int i = 0; i < local.length; i++) {
            double x = points.get(i).longitude - first.longitude;
            if (x > 180) x -= 360;
            if (x < -180) x += 360;
            local[i][0] = x; local[i][1] = points.get(i).latitude - first.latitude;
        }
        double area = 0;
        for (int i = 0; i < local.length; i++) {
            double[] a = local[i], b = local[(i + 1) % local.length];
            area += a[0] * b[1] - b[0] * a[1];
        }
        if (Math.abs(area) <= EPSILON) return false;
        for (int i = 0; i < local.length; i++) {
            double[] a = local[i], b = local[(i + 1) % local.length];
            for (int j = i + 1; j < local.length; j++) {
                if (j == (i + 1) % local.length || (j + 1) % local.length == i) continue;
                if (intersects(a, b, local[j], local[(j + 1) % local.length])) return false;
            }
        }
        return true;
    }

    private static boolean intersects(double[] a, double[] b, double[] c, double[] d) {
        if (Math.max(a[0], b[0]) < Math.min(c[0], d[0]) || Math.max(c[0], d[0]) < Math.min(a[0], b[0])
                || Math.max(a[1], b[1]) < Math.min(c[1], d[1]) || Math.max(c[1], d[1]) < Math.min(a[1], b[1])) return false;
        if (cross(a,b,c) * cross(a,b,d) < 0 && cross(c,d,a) * cross(c,d,b) < 0) return true;
        return onSegment(a,b,c) || onSegment(a,b,d) || onSegment(c,d,a) || onSegment(c,d,b);
    }

    private static double cross(double[] a, double[] b, double[] c) {
        return (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0]);
    }

    private static boolean onSegment(double[] a, double[] b, double[] c) {
        return Math.abs(cross(a,b,c)) <= EPSILON
                && c[0] >= Math.min(a[0], b[0]) && c[0] <= Math.max(a[0], b[0])
                && c[1] >= Math.min(a[1], b[1]) && c[1] <= Math.max(a[1], b[1]);
    }

    private InspectorGeometryValidation() {}
}
