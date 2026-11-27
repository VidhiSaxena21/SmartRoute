package explain;

import algo.PathResult;
import model.Edge;

/**
 * Immutable snapshot of the real-world numbers of one route (Module 7).
 *
 * Shared by the Explanation module (7) and the Evaluation module (8) so both
 * report exactly the same figures for the same route.
 *
 * Pothole measures (all on the 0-10 severity scale):
 *   - potholeExposure : sum of (severity x km) over the route. The headline measure:
 *                       it grows with BOTH how bad the potholes are AND how long you
 *                       drive on them (0.3 km at severity 9 = 2.7).
 *   - maxPothole      : worst single road on the route ("is there any terrible stretch?").
 *   - avgPothole      : distance-weighted average severity (exposure / distance).
 *   - severeKm        : km driven on roads with severity above SEVERE_POTHOLE_THRESHOLD.
 *   - severeSegments  : number of such roads.
 */
public final class RouteMetrics {

    /** A road with pothole severity strictly above this counts as "severe". */
    public static final double SEVERE_POTHOLE_THRESHOLD = 7.0;

    private final boolean found;
    private final int segmentCount;
    private final double distanceKm;
    private final double timeMin;
    private final double potholeExposure;
    private final double maxPothole;
    private final double avgPothole;
    private final double severeKm;
    private final int severeSegments;
    private final double avgQuality;
    private final double avgSafety;
    private final double avgTraffic;

    private RouteMetrics(PathResult route) {
        this.found = route.isFound();
        this.segmentCount = route.getSegmentCount();
        this.distanceKm = route.getTotalDistance();
        this.timeMin = route.getTotalTime();
        this.maxPothole = route.getMaxPotholeSeverity();
        this.avgPothole = route.getAveragePotholeSeverity();
        this.avgQuality = route.getAverageRoadQuality();
        this.avgSafety = route.getAverageSafetyScore();
        this.avgTraffic = route.getAverageTrafficLevel();

        double exposure = 0.0;
        double severe = 0.0;
        int severeCount = 0;
        for (Edge edge : route.getEdges()) {
            exposure += edge.getPotholeSeverity() * edge.getDistance();
            if (edge.getPotholeSeverity() > SEVERE_POTHOLE_THRESHOLD) {
                severe += edge.getDistance();
                severeCount++;
            }
        }
        this.potholeExposure = exposure;
        this.severeKm = severe;
        this.severeSegments = severeCount;
    }

    public static RouteMetrics of(PathResult route) {
        if (route == null) throw new IllegalArgumentException("Route cannot be null.");
        return new RouteMetrics(route);
    }

    public boolean isFound() { return found; }
    public int getSegmentCount() { return segmentCount; }
    public double getDistanceKm() { return distanceKm; }
    public double getTimeMin() { return timeMin; }
    public double getPotholeExposure() { return potholeExposure; }
    public double getMaxPothole() { return maxPothole; }
    public double getAvgPothole() { return avgPothole; }
    public double getSevereKm() { return severeKm; }
    public int getSevereSegments() { return severeSegments; }
    public double getAvgQuality() { return avgQuality; }
    public double getAvgSafety() { return avgSafety; }
    public double getAvgTraffic() { return avgTraffic; }

    @Override
    public String toString() {
        if (!found) return "No route";
        return String.format("%.2f km | %.1f min | pothole exposure %.2f (max %.1f, %d severe road(s)) | "
                        + "quality %.1f | safety %.1f | traffic %.1f",
                distanceKm, timeMin, potholeExposure, maxPothole, severeSegments,
                avgQuality, avgSafety, avgTraffic);
    }
}
