package automation.testing.speedoh.core;

import java.util.List;

/** Read-only and thread-safe: many simulated users share one instance. */
public final class RouteSimulator {

    private final List<double[]> points;   // each {lat, lng}
    private final double[] cumulative;     // cumulative distance in metres at each point
    private final double totalLength;

    public RouteSimulator(List<double[]> waypoints) {
        if (waypoints.size() < 2) throw new IllegalArgumentException("Route needs at least 2 points");
        this.points = waypoints;
        this.cumulative = new double[points.size()];
        for (int i = 1; i < points.size(); i++) {
            cumulative[i] = cumulative[i - 1] + distanceMetres(points.get(i - 1), points.get(i));
        }
        this.totalLength = cumulative[points.size() - 1];
    }

    public double totalLength() {
        return totalLength;
    }

    /** Returns {lat, lng} at the given distance along the route. Wraps around for looping. */
    public double[] at(double distance) {
        double d = distance % totalLength;
        int i = 1;
        while (i < cumulative.length - 1 && cumulative[i] < d) i++;

        double segStart = cumulative[i - 1];
        double segLength = cumulative[i] - segStart;
        double t = segLength == 0 ? 0 : (d - segStart) / segLength;

        double[] a = points.get(i - 1);
        double[] b = points.get(i);
        return new double[]{
                a[0] + (b[0] - a[0]) * t,
                a[1] + (b[1] - a[1]) * t
        };
    }

    /** Equirectangular approximation. Accurate enough for city-scale routes. */
    private static double distanceMetres(double[] a, double[] b) {
        double latMid = Math.toRadians((a[0] + b[0]) / 2.0);
        double dLatM = (b[0] - a[0]) * 111_320.0;
        double dLngM = (b[1] - a[1]) * 111_320.0 * Math.cos(latMid);
        return Math.hypot(dLatM, dLngM);
    }
}