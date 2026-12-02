package eval;

import explain.RouteExplanation.Verdict;
import explain.RouteMetrics;

/**
 * Result of evaluating one trip (source -> destination) under one setting (Module 8).
 *
 * Holds the chosen route's metrics next to the plain shortest route's metrics
 * (both from Module 7's RouteMetrics, so the numbers match the explanations), the
 * explanation verdict, and how Dijkstra and A* performed on the chosen setting.
 *
 * Sign convention of the helpers: chosen minus shortest, so for distance and pothole
 * exposure a negative value is an improvement; timeSavedMin is positive when the
 * chosen route is faster.
 */
public record TripResult(
        String setting,
        int sourceId,
        String sourceName,
        int destinationId,
        String destinationName,
        boolean found,
        boolean sameAsShortest,
        Verdict verdict,
        RouteMetrics chosen,
        RouteMetrics shortest,
        int dijkstraNodes,
        int aStarNodes,
        long dijkstraNanos,
        long aStarNanos,
        boolean aStarMatchesDijkstra) {

    /** Extra km driven compared with the shortest route (0 if no route). */
    public double extraKm() {
        return found ? chosen.getDistanceKm() - shortest.getDistanceKm() : 0.0;
    }

    /** Minutes saved compared with the shortest route (negative = slower). */
    public double timeSavedMin() {
        return found ? shortest.getTimeMin() - chosen.getTimeMin() : 0.0;
    }

    /** Pothole exposure (severity x km) avoided compared with the shortest route. */
    public double exposureAvoided() {
        return found ? shortest.getPotholeExposure() - chosen.getPotholeExposure() : 0.0;
    }

    /** Km on severe-pothole roads (severity > 7) avoided compared with the shortest route. */
    public double severeKmAvoided() {
        return found ? shortest.getSevereKm() - chosen.getSevereKm() : 0.0;
    }

    public double qualityGain() {
        return found ? chosen.getAvgQuality() - shortest.getAvgQuality() : 0.0;
    }

    public double safetyGain() {
        return found ? chosen.getAvgSafety() - shortest.getAvgSafety() : 0.0;
    }

    /** True when SmartRoute picked different roads from the shortest route. */
    public boolean changed() {
        return found && !sameAsShortest;
    }
}
