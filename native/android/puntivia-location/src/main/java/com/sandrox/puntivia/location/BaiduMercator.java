package com.sandrox.puntivia.location;

/** Local BD-09LL / BD-09MC polynomial projection, distinct from EPSG:3857.
 * Coefficients adapted from gcoord; see native/THIRD_PARTY_NOTICES.md. */
public final class BaiduMercator {
    private BaiduMercator() {}
    public static final class Point {
        public final double easting, northing;
        public Point(double easting, double northing) {
            if (!Double.isFinite(easting) || !Double.isFinite(northing)) throw new IllegalArgumentException("Expected finite metres");
            this.easting = easting; this.northing = northing;
        }
    }
    /** Latitudes must be within ±74 degrees; input is never silently clamped. */
    public static Point project(GeoPoint point) {
        if (point.coordinateSystem != CoordinateSystem.BD09LL) throw new LocationProblem("coordinateSystemMismatch", "projectionAlgorithm", "Expected BD-09LL");
        if (Math.abs(point.latitude) > 74) throw new LocationProblem("coordinateSystemUnavailable", "projectionAlgorithm", "Latitude exceeds the projection domain");
        double[] value = polynomial(point.longitude, point.latitude, FORWARD[band(Math.abs(point.latitude), new double[]{75,60,45,30,15,0})]);
        return new Point(value[0], value[1]);
    }
    public static GeoPoint unproject(Point point) {
        // Validate metre input before the approximate inverse, which can overshoot the latitude boundary.
        if (Math.abs(point.northing) > polynomial(0, 74, FORWARD[1])[1])
            throw new LocationProblem("coordinateSystemUnavailable", "projectionAlgorithm", "Northing exceeds the projection domain");
        double[] value = polynomial(point.easting, point.northing, INVERSE[band(Math.abs(point.northing), new double[]{12890594.86,8362377.87,5591021,3481989.83,1678043.12,0})]);
        for(int i=0;i<32;i++) {
            double[] projected = forwardValue(value[0], value[1]);
            double dx = projected[0]-point.easting, dy = projected[1]-point.northing;
            if (Math.max(Math.abs(dx),Math.abs(dy)) < 1e-5) return new GeoPoint(value[1],value[0],CoordinateSystem.BD09LL);
            double derivative = (forwardValue(value[0],value[1]+1e-5)[1]-forwardValue(value[0],value[1]-1e-5)[1])/2e-5;
            if (!Double.isFinite(derivative) || Math.abs(derivative)<1) break;
            value = new double[]{value[0]-dx/111320.702,value[1]-dy/derivative};
        }
        throw new LocationProblem("conversionDidNotConverge","projectionAlgorithm","The inverse did not converge");
    }
    private static double[] forwardValue(double x,double y) { return polynomial(x,y,FORWARD[band(Math.abs(y),new double[]{75,60,45,30,15,0})]); }
    private static int band(double value, double[] bands) { for(int i=0;i<bands.length;i++) if(value>=bands[i]) return i; throw new IllegalArgumentException("Invalid projection value"); }
    private static double[] polynomial(double x, double y, double[] f) {
        double scaled = Math.abs(y)/f[9], north = f[8];
        for(int i=7;i>=2;i--) north = north*scaled + f[i];
        return new double[]{(f[0]+f[1]*Math.abs(x))*(x<0?-1:1),north*(y<0?-1:1)};
    }
    private static final double[][] FORWARD = {
        {-0.0015702102444, 111320.7020616939, 1704480524535203.0, -1.033898737604234e+16, 2.611266785660388e+16, -3.51496691766537e+16, 2.659570071840392e+16, -1.072501245418824e+16, 1800819912950474.0, 82.5},
        {0.0008277824516172526, 111320.7020463578, 647795574.6671607, -4082003173.641316, 10774905663.51142, -15171875531.51559, 12053065338.62167, -5124939663.577472, 913311935.9512032, 67.5},
        {0.00337398766765, 111320.7020202162, 4481351.045890365, -23393751.19931662, 79682215.47186455, -115964993.2797253, 97236711.15602145, -43661946.33752821, 8477230.501135234, 52.5},
        {0.00220636496208, 111320.7020209128, 51751.86112841131, 3796837.749470245, 992013.7397791013, -1221952.21711287, 1340652.697009075, -620943.6990984312, 144416.9293806241, 37.5},
        {-0.0003441963504368392, 111320.7020576856, 278.2353980772752, 2485758.690035394, 6070.750963243378, 54821.18345352118, 9540.606633304236, -2710.55326746645, 1405.483844121726, 22.5},
        {-0.0003218135878613132, 111320.7020701615, 0.00369383431289, 823725.6402795718, 0.46104986909093, 2351.343141331292, 1.58060784298199, 8.77738589078284, 0.37238884252424, 7.45}
    };
    private static final double[][] INVERSE = {
        {1.410526172116255e-08, 8.98305509648872e-06, -1.9939833816331, 200.9824383106796, -187.2403703815547, 91.6087516669843, -23.38765649603339, 2.57121317296198, -0.03801003308653, 17337981.2},
        {-7.435856389565537e-09, 8.983055097726239e-06, -0.78625201886289, 96.32687599759846, -1.85204757529826, -59.36935905485877, 47.40033549296737, -16.50741931063887, 2.28786674699375, 10260144.86},
        {-3.030883460898826e-08, 8.98305509983578e-06, 0.30071316287616, 59.74293618442277, 7.357984074871, -25.38371002664745, 13.45380521110908, -3.29883767235584, 0.32710905363475, 6856817.37},
        {-1.981981304930552e-08, 8.983055099779535e-06, 0.03278182852591, 40.31678527705744, 0.65659298677277, -4.44255534477492, 0.85341911805263, 0.12923347998204, -0.04625736007561, 4482777.06},
        {3.09191371068437e-09, 8.983055096812155e-06, 6.995724062e-05, 23.10934304144901, -0.00023663490511, -0.6321817810242, -0.00663494467273, 0.03430082397953, -0.00466043876332, 2555164.4},
        {2.890871144776878e-09, 8.983055095805407e-06, -3.068298e-08, 7.47137025468032, -3.53937994e-06, -0.02145144861037, -1.234426596e-05, 0.00010322952773, -3.23890364e-06, 826088.5}
    };
}
