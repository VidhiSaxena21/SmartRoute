package cost;

import java.util.Objects;

/**
 * Encapsulates the multi-criteria weight distribution for route cost calculation (Module 3).
 * Represents the weights in:
 * C(e) = wd*D(e) + wt*T(e) + wp*P(e) + wq*Q(e) + wc*G(e) + ws*S(e)
 */
public class Weights {

    private final double distanceWeight;   // wd
    private final double travelTimeWeight; // wt
    private final double potholeWeight;    // wp
    private final double roadQualityWeight;// wq
    private final double trafficWeight;    // wc
    private final double safetyWeight;     // ws

    public Weights(double distanceWeight, double travelTimeWeight, double potholeWeight,
                   double roadQualityWeight, double trafficWeight, double safetyWeight) {
        validateNonNegative(distanceWeight, "Distance weight");
        validateNonNegative(travelTimeWeight, "Travel time weight");
        validateNonNegative(potholeWeight, "Pothole weight");
        validateNonNegative(roadQualityWeight, "Road quality weight");
        validateNonNegative(trafficWeight, "Traffic weight");
        validateNonNegative(safetyWeight, "Safety weight");

        double sum = distanceWeight + travelTimeWeight + potholeWeight + roadQualityWeight + trafficWeight + safetyWeight;
        if (sum <= 0.0) {
            throw new IllegalArgumentException("At least one weight must be strictly positive.");
        }

        // Normalize weights to sum exactly to 1.0 if not already normalized
        this.distanceWeight = distanceWeight / sum;
        this.travelTimeWeight = travelTimeWeight / sum;
        this.potholeWeight = potholeWeight / sum;
        this.roadQualityWeight = roadQualityWeight / sum;
        this.trafficWeight = trafficWeight / sum;
        this.safetyWeight = safetyWeight / sum;
    }

    private static void validateNonNegative(double val, String name) {
        if (!Double.isFinite(val) || val < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative.");
        }
    }

    /**
     * Factory method retrieving pre-calibrated weights for a given routing mode.
     */
    public static Weights forMode(RoutingMode mode) {
        if (mode == null) {
            return balanced();
        }
        return switch (mode) {
            case SHORTEST  -> shortest();
            case FASTEST   -> fastest();
            case SMOOTHEST -> smoothest();
            case BALANCED, CUSTOM -> balanced();
        };
    }

    public static Weights shortest() {
        return new Weights(1.00, 0.00, 0.00, 0.00, 0.00, 0.00);
    }

    /**
     * Travel time already includes traffic slowdowns (RoadAttributes.getEffectiveSpeed), so
     * FASTEST gives traffic no separate weight; earlier weights (time 0.60, traffic 0.30)
     * counted congestion twice and could pick slower routes on real maps.
     */
    public static Weights fastest() {
        return new Weights(0.10, 0.90, 0.00, 0.00, 0.00, 0.00);
    }

    public static Weights smoothest() {
        return new Weights(0.10, 0.10, 0.35, 0.25, 0.10, 0.10);
    }

    public static Weights balanced() {
        return new Weights(0.20, 0.20, 0.20, 0.15, 0.15, 0.10);
    }

    public static Weights custom(double wd, double wt, double wp, double wq, double wc, double ws) {
        return new Weights(wd, wt, wp, wq, wc, ws);
    }

    public double getDistanceWeight() {
        return distanceWeight;
    }

    public double getTravelTimeWeight() {
        return travelTimeWeight;
    }

    public double getPotholeWeight() {
        return potholeWeight;
    }

    public double getRoadQualityWeight() {
        return roadQualityWeight;
    }

    public double getTrafficWeight() {
        return trafficWeight;
    }

    public double getSafetyWeight() {
        return safetyWeight;
    }

    public double getTotalWeight() {
        return distanceWeight + travelTimeWeight + potholeWeight + roadQualityWeight + trafficWeight + safetyWeight;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o == null || getClass() != o.getClass()) return false;
        Weights weights = (Weights) o;
        return Double.compare(weights.distanceWeight, distanceWeight) == 0 &&
                Double.compare(weights.travelTimeWeight, travelTimeWeight) == 0 &&
                Double.compare(weights.potholeWeight, potholeWeight) == 0 &&
                Double.compare(weights.roadQualityWeight, roadQualityWeight) == 0 &&
                Double.compare(weights.trafficWeight, trafficWeight) == 0 &&
                Double.compare(weights.safetyWeight, safetyWeight) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(distanceWeight, travelTimeWeight, potholeWeight, roadQualityWeight, trafficWeight, safetyWeight);
    }

    @Override
    public String toString() {
        return String.format("[Dist: %.2f, Time: %.2f, Potholes: %.2f, Quality: %.2f, Traffic: %.2f, Safety: %.2f]",
                distanceWeight, travelTimeWeight, potholeWeight, roadQualityWeight, trafficWeight, safetyWeight);
    }
}
