package com.sandrox.puntivia.location;

import java.util.Objects;

/** Local synchronous mathematics, without SDK initialization, consent or network access.
 * Numerical inversion preserves the forward model, not surveyed or provider accuracy. */
public final class CoordinateTransforms {
    private CoordinateTransforms() {}
    /** Actual transform coverage supplied by the caller, never guessed from a country bounding box. */
    public enum Region { DOMESTIC, OVERSEAS }

    /** Overseas coordinates remain WGS-84; unavailable target systems fail rather than relabel a point. */
    public static GeoPoint convert(GeoPoint point, CoordinateSystem target, Region region) {
        Objects.requireNonNull(point); Objects.requireNonNull(target); Objects.requireNonNull(region);
        if (point.coordinateSystem == target) return point;
        if (region != Region.DOMESTIC)
            throw new LocationProblem("coordinateSystemUnavailable", "coordinateAlgorithm", "The target system is unavailable in this region");
        double[] input = {point.longitude, point.latitude}, gcj;
        switch (point.coordinateSystem) {
            case WGS84: gcj = shifted(input); break;
            case GCJ02: gcj = input; break;
            case BD09LL: gcj = invert(input, new double[]{input[0] - .0065, input[1] - .006}, CoordinateTransforms::baidu); break;
            default: throw new AssertionError(point.coordinateSystem);
        }
        double[] result;
        switch (target) {
            case WGS84: result = invert(gcj, gcj, CoordinateTransforms::shifted); break;
            case GCJ02: result = gcj; break;
            case BD09LL: result = baidu(gcj); break;
            default: throw new AssertionError(target);
        }
        return new GeoPoint(result[1], result[0], target);
    }

    private interface Forward { double[] apply(double[] point); }
    private static double[] invert(double[] target, double[] initial, Forward forward) {
        double[] result = initial.clone();
        for (int i = 0; i < 32; i++) {
            double[] value = forward.apply(result);
            double dx = value[0] - target[0], dy = value[1] - target[1];
            if (!Double.isFinite(dx) || !Double.isFinite(dy)) break;
            if (Math.max(Math.abs(dx), Math.abs(dy)) <= 1e-11) return result;
            result = new double[]{result[0] - dx, result[1] - dy};
        }
        throw new LocationProblem("conversionDidNotConverge", "coordinateAlgorithm", "The inverse did not converge");
    }

    private static double[] shifted(double[] point) {
        double x = point[0] - 105, y = point[1] - 35, pi = Math.PI;
        double lat = -100 + 2*x + 3*y + .2*y*y + .1*x*y + .2*Math.sqrt(Math.abs(x));
        double lon = 300 + x + 2*y + .1*x*x + .1*x*y + .1*Math.sqrt(Math.abs(x));
        double common = (20*Math.sin(6*x*pi) + 20*Math.sin(2*x*pi))*2/3;
        lat += common + (20*Math.sin(y*pi) + 40*Math.sin(y/3*pi))*2/3 + (160*Math.sin(y/12*pi) + 320*Math.sin(y*pi/30))*2/3;
        lon += common + (20*Math.sin(x*pi) + 40*Math.sin(x/3*pi))*2/3 + (150*Math.sin(x/12*pi) + 300*Math.sin(x/30*pi))*2/3;
        double rad = point[1]*pi/180, magic = 1 - .00669342162296594323*Math.pow(Math.sin(rad), 2);
        lat = lat*180/((6378245*(1 - .00669342162296594323))/(magic*Math.sqrt(magic))*pi);
        lon = lon*180/(6378245/Math.sqrt(magic)*Math.cos(rad)*pi);
        return new double[]{point[0] + lon, point[1] + lat};
    }
    private static double[] baidu(double[] point) {
        double xpi = Math.PI*3000/180;
        double radius = Math.hypot(point[0], point[1]) + .00002*Math.sin(point[1]*xpi);
        double angle = Math.atan2(point[1], point[0]) + .000003*Math.cos(point[0]*xpi);
        return new double[]{radius*Math.cos(angle) + .0065, radius*Math.sin(angle) + .006};
    }
}
