package cost;

import model.Edge;

/**
 * Calculates the combined multi-criteria traversal cost for an edge (Module 3).
 *
 * Implements the normalized cost function (road conditions charged PER KM of road):
 * C(e) = wd * D(e) + wt * T(e) + D(e) * (wp * P(e) + wq * Q(e) + wc * G(e) + ws * S(e))
 *
 * The four condition penalties are multiplied by D(e), the segment's length in reference
 * distances, so 1 km of potholes costs ten times more than 100 m of potholes. An earlier
 * version added them once per road segment whatever its length; on real maps (segments
 * from a few metres to several km) that made routes avoid junctions instead of bad roads.
 * The old formula is kept in PerSegmentCostCalculator for the Module 8 before/after
 * comparison. A segment exactly one reference distance long costs the same in both.
 *
 * Where:
 * - D(e) = Normalized distance [distance / referenceDistance]
 * - T(e) = Normalized travel time [effectiveTime / referenceTime]
 * - P(e) = Pothole penalty [potholeSeverity / 10.0]
 * - Q(e) = Road quality penalty [1.0 - (roadQuality / 10.0)]
 * - G(e) = Traffic congestion penalty [trafficLevel / 10.0]
 * - S(e) = Safety penalty [1.0 - (safetyScore / 10.0)]
 */
public class CostCalculator {

    // Default reference scales calibrated for campus graph segments
    public static final double DEFAULT_REFERENCE_DISTANCE_KM = 0.50;
    public static final double DEFAULT_REFERENCE_TIME_MIN = 3.00;
    public static final double MIN_POSITIVE_COST = 0.0001;

    private final double referenceDistanceKm;
    private final double referenceTimeMin;
    private Double maxPotholeThreshold = null; // Hard constraint if specified

    public CostCalculator() {
        this(DEFAULT_REFERENCE_DISTANCE_KM, DEFAULT_REFERENCE_TIME_MIN);
    }

    public CostCalculator(double referenceDistanceKm, double referenceTimeMin) {
        this.referenceDistanceKm = (referenceDistanceKm > 0) ? referenceDistanceKm : DEFAULT_REFERENCE_DISTANCE_KM;
        this.referenceTimeMin = (referenceTimeMin > 0) ? referenceTimeMin : DEFAULT_REFERENCE_TIME_MIN;
    }

    /**
     * Sets a hard constraint threshold for maximum allowable pothole severity.
     * Any road exceeding this threshold receives an infinite cost.
     */
    public void setMaxPotholeThreshold(Double maxPotholeThreshold) {
        this.maxPotholeThreshold = maxPotholeThreshold;
    }

    public Double getMaxPotholeThreshold() {
        return maxPotholeThreshold;
    }

    /**
     * Calculates the cumulative cost for an entire path/route under a given mode.
     */
    public double calculatePathCost(Iterable<Edge> path, RoutingMode mode) {
        return calculatePathCost(path, Weights.forMode(mode));
    }

    /**
     * Calculates the cumulative cost for an entire path/route under given weights.
     */
    public double calculatePathCost(Iterable<Edge> path, Weights weights) {
        if (path == null) return 0.0;
        double total = 0.0;
        for (Edge edge : path) {
            double c = calculateCost(edge, weights);
            if (Double.isInfinite(c)) return Double.POSITIVE_INFINITY;
            total += c;
        }
        return total;
    }

    /**
     * Calculates the combined cost for a road segment given a RoutingMode.
     */
    public double calculateCost(Edge edge, RoutingMode mode) {
        return calculateCost(edge, Weights.forMode(mode));
    }

    /**
     * Calculates the combined multi-criteria cost C(e) for a road segment given specific weights.
     */
    public double calculateCost(Edge edge, Weights weights) {
        if (edge == null || weights == null) {
            throw new IllegalArgumentException("Edge and Weights cannot be null.");
        }

        // Hard constraint check: exclude edges violating pothole threshold
        if (maxPotholeThreshold != null && edge.getPotholeSeverity() > maxPotholeThreshold) {
            return Double.POSITIVE_INFINITY;
        }

        // Special case optimization: strictly shortest distance
        if (weights.getDistanceWeight() == 1.00 && weights.getTotalWeight() == 1.00) {
            return edge.getDistance();
        }

        // 1. Normalized distance D(e)
        double normDistance = edge.getDistance() / referenceDistanceKm;

        // 2. Normalized travel time T(e)
        double normTime = edge.getEstimatedTime() / referenceTimeMin;

        // 3. Pothole penalty P(e) in [0.0, 1.0]
        double potholePenalty = edge.getPotholeSeverity() / 10.0;

        // 4. Road quality penalty Q(e) in [0.0, 1.0] (higher quality = lower penalty)
        double qualityPenalty = 1.0 - (edge.getRoadQuality() / 10.0);

        // 5. Traffic congestion penalty G(e) in [0.0, 1.0]
        double trafficPenalty = edge.getTrafficLevel() / 10.0;

        // 6. Safety penalty S(e) in [0.0, 1.0] (higher safety = lower penalty)
        double safetyPenalty = 1.0 - (edge.getSafetyScore() / 10.0);

        // Weighted summation: condition penalties scale with the segment's length (per km)
        double totalCost = (weights.getDistanceWeight() * normDistance)
                + (weights.getTravelTimeWeight() * normTime)
                + normDistance * ((weights.getPotholeWeight() * potholePenalty)
                + (weights.getRoadQualityWeight() * qualityPenalty)
                + (weights.getTrafficWeight() * trafficPenalty)
                + (weights.getSafetyWeight() * safetyPenalty));

        // Ensure non-negative cost for graph algorithms
        return Math.max(MIN_POSITIVE_COST, totalCost);
    }

    /**
     * Returns a detailed breakdown of each weighted factor for a road segment.
     */
    public CostBreakdown getCostBreakdown(Edge edge, Weights weights) {
        double normD = edge.getDistance() / referenceDistanceKm;
        double normT = edge.getEstimatedTime() / referenceTimeMin;
        // Condition penalties per reference distance of road, matching calculateCost.
        double normP = (edge.getPotholeSeverity() / 10.0) * normD;
        double normQ = (1.0 - (edge.getRoadQuality() / 10.0)) * normD;
        double normG = (edge.getTrafficLevel() / 10.0) * normD;
        double normS = (1.0 - (edge.getSafetyScore() / 10.0)) * normD;

        double wdD = weights.getDistanceWeight() * normD;
        double wtT = weights.getTravelTimeWeight() * normT;
        double wpP = weights.getPotholeWeight() * normP;
        double wqQ = weights.getRoadQualityWeight() * normQ;
        double wcG = weights.getTrafficWeight() * normG;
        double wsS = weights.getSafetyWeight() * normS;
        double total = wdD + wtT + wpP + wqQ + wcG + wsS;

        return new CostBreakdown(edge, weights, normD, normT, normP, normQ, normG, normS,
                wdD, wtT, wpP, wqQ, wcG, wsS, Math.max(MIN_POSITIVE_COST, total));
    }

    /**
     * Encapsulates detailed component-by-component cost analysis for explanation and debugging.
     */
    public record CostBreakdown(
            Edge edge,
            Weights weights,
            double normalizedDistance,
            double normalizedTime,
            double potholePenalty,
            double qualityPenalty,
            double trafficPenalty,
            double safetyPenalty,
            double weightedDistance,
            double weightedTime,
            double weightedPotholes,
            double weightedQuality,
            double weightedTraffic,
            double weightedSafety,
            double totalCost
    ) {
        @Override
        public String toString() {
            return String.format(
                    "CostBreakdown for %s [%s]:%n" +
                    "  Total Cost = %.4f%n" +
                    "  Factors: Dist=%.4f (w=%.2f), Time=%.4f (w=%.2f), Potholes=%.4f (w=%.2f), Quality=%.4f (w=%.2f), Traffic=%.4f (w=%.2f), Safety=%.4f (w=%.2f)",
                    edge.getRoadName(), edge.getSource().getName() + " -> " + edge.getDestination().getName(),
                    totalCost,
                    weightedDistance, weights.getDistanceWeight(),
                    weightedTime, weights.getTravelTimeWeight(),
                    weightedPotholes, weights.getPotholeWeight(),
                    weightedQuality, weights.getRoadQualityWeight(),
                    weightedTraffic, weights.getTrafficWeight(),
                    weightedSafety, weights.getSafetyWeight()
            );
        }
    }
}
