package cost;

import model.Edge;

/**
 * The ORIGINAL Module 3 cost function, kept only so Module 8 can show the before/after
 * comparison. Do not use it for routing.
 *
 * It adds the pothole, road quality, traffic and safety penalties once per road SEGMENT,
 * whatever the segment's length:
 *
 *   C(e) = wd*D(e) + wt*T(e) + wp*P(e) + wq*Q(e) + wc*G(e) + ws*S(e)
 *
 * On the campus map (segments 100-400 m) this hardly matters. On a real city map
 * (segments from a few metres to several km) it makes the router avoid junctions instead
 * of bad roads, which is why CostCalculator now charges those penalties per km.
 */
public class PerSegmentCostCalculator extends CostCalculator {

    private final double referenceDistanceKm;
    private final double referenceTimeMin;

    public PerSegmentCostCalculator() {
        this(DEFAULT_REFERENCE_DISTANCE_KM, DEFAULT_REFERENCE_TIME_MIN);
    }

    public PerSegmentCostCalculator(double referenceDistanceKm, double referenceTimeMin) {
        super(referenceDistanceKm, referenceTimeMin);
        this.referenceDistanceKm = (referenceDistanceKm > 0) ? referenceDistanceKm : DEFAULT_REFERENCE_DISTANCE_KM;
        this.referenceTimeMin = (referenceTimeMin > 0) ? referenceTimeMin : DEFAULT_REFERENCE_TIME_MIN;
    }

    @Override
    public double calculateCost(Edge edge, Weights weights) {
        if (edge == null || weights == null) {
            throw new IllegalArgumentException("Edge and Weights cannot be null.");
        }
        Double maxPothole = getMaxPotholeThreshold();
        if (maxPothole != null && edge.getPotholeSeverity() > maxPothole) {
            return Double.POSITIVE_INFINITY;
        }
        if (weights.getDistanceWeight() == 1.00 && weights.getTotalWeight() == 1.00) {
            return edge.getDistance();
        }
        return Math.max(MIN_POSITIVE_COST, getCostBreakdown(edge, weights).totalCost());
    }

    @Override
    public CostBreakdown getCostBreakdown(Edge edge, Weights weights) {
        double normD = edge.getDistance() / referenceDistanceKm;
        double normT = edge.getEstimatedTime() / referenceTimeMin;
        double normP = edge.getPotholeSeverity() / 10.0;
        double normQ = 1.0 - (edge.getRoadQuality() / 10.0);
        double normG = edge.getTrafficLevel() / 10.0;
        double normS = 1.0 - (edge.getSafetyScore() / 10.0);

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
}
