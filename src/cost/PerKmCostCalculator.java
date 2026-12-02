package cost;

import model.Edge;

/**
 * Alternative multi-criteria cost function that charges road CONDITIONS per km.
 *
 * The original CostCalculator (Module 3) charges distance and time per km, but adds
 * the pothole, road quality, traffic and safety penalties once per road SEGMENT,
 * whatever its length:
 *
 *   original:  C(e) = wd*D(e) + wt*T(e) + wp*P(e) + wq*Q(e) + wc*G(e) + ws*S(e)
 *
 * On the campus map all segments are a similar length (100-400 m), so this hardly
 * matters. On a real city map segments range from a few metres to several km, and a
 * per-segment penalty makes the router avoid JUNCTIONS (many short segments) instead
 * of avoiding BAD ROADS. This class multiplies the four condition penalties by the
 * segment's length, measured in the same reference distance used for D(e):
 *
 *   per-km:    C(e) = wd*D(e) + wt*T(e) + D(e) * (wp*P(e) + wq*Q(e) + wc*G(e) + ws*S(e))
 *
 * where D(e) = distance / referenceDistanceKm. A segment exactly one reference distance
 * long (0.5 km by default) costs the same under both versions; a 1 km stretch of potholes
 * now costs ten times more than a 100 m one.
 *
 * Everything else is unchanged: same weights, same normalisation of each factor, same
 * SHORTEST special case and same pothole hard limit. It extends CostCalculator, so it can
 * be passed anywhere a CostCalculator is expected (RoutePlanner, RouteExplainer, ...).
 */
public class PerKmCostCalculator extends CostCalculator {

    private final double referenceDistanceKm;
    private final double referenceTimeMin;

    public PerKmCostCalculator() {
        this(DEFAULT_REFERENCE_DISTANCE_KM, DEFAULT_REFERENCE_TIME_MIN);
    }

    public PerKmCostCalculator(double referenceDistanceKm, double referenceTimeMin) {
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
        // Same special case as the original: pure SHORTEST is plain distance in km.
        if (weights.getDistanceWeight() == 1.00 && weights.getTotalWeight() == 1.00) {
            return edge.getDistance();
        }
        return Math.max(MIN_POSITIVE_COST, getCostBreakdown(edge, weights).totalCost());
    }

    @Override
    public CostBreakdown getCostBreakdown(Edge edge, Weights weights) {
        double normD = edge.getDistance() / referenceDistanceKm;
        double normT = edge.getEstimatedTime() / referenceTimeMin;

        // Condition penalties per reference distance of road (0..1 per 0.5 km by default).
        double normP = (edge.getPotholeSeverity() / 10.0) * normD;
        double normQ = (1.0 - edge.getRoadQuality() / 10.0) * normD;
        double normG = (edge.getTrafficLevel() / 10.0) * normD;
        double normS = (1.0 - edge.getSafetyScore() / 10.0) * normD;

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
