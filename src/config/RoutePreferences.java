package config;

import algo.EdgeCostFunction;
import cost.CostCalculator;
import cost.RoutingMode;
import cost.Weights;
import model.Edge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * User routing preferences and configuration (Module 5).
 *
 * Two kinds of preference:
 *
 *  1. SOFT preferences: the weights. They say how much each factor matters and
 *     are traded off against each other ("potholes matter twice as much as distance").
 *     Taken from a preset RoutingMode, or set freely in CUSTOM mode.
 *
 *  2. HARD constraints: limits that a road must satisfy or it is never used
 *     ("never take a road with pothole severity above 7"). A road breaking a limit
 *     gets infinite cost, which the algorithms treat as blocked.
 *
 * Objects are immutable and built with RoutePreferences.builder().
 */
public final class RoutePreferences {

    private final RoutingMode mode;
    private final Weights weights;
    private final Double maxPotholeSeverity;
    private final Double maxTrafficLevel;
    private final Double minRoadQuality;
    private final Double minSafetyScore;
    private final Set<String> avoidedRoadNames; // stored lower-case for case-insensitive matching

    private RoutePreferences(Builder builder) {
        this.mode = builder.mode;
        this.weights = (builder.mode == RoutingMode.CUSTOM) ? builder.customWeights : Weights.forMode(builder.mode);
        this.maxPotholeSeverity = builder.maxPotholeSeverity;
        this.maxTrafficLevel = builder.maxTrafficLevel;
        this.minRoadQuality = builder.minRoadQuality;
        this.minSafetyScore = builder.minSafetyScore;
        this.avoidedRoadNames = Collections.unmodifiableSet(new LinkedHashSet<>(builder.avoidedRoadNames));
    }

    /** Preset mode with no hard constraints. */
    public static RoutePreferences forMode(RoutingMode mode) {
        return builder().mode(mode).build();
    }

    public static Builder builder() {
        return new Builder();
    }

    // ------------------------------------------------------------------
    // Applying the preferences
    // ------------------------------------------------------------------

    /**
     * Returns null if the road satisfies every hard constraint, otherwise the
     * reason it is excluded. The explanation module can show this text to the user.
     */
    public String getViolationReason(Edge edge) {
        if (maxPotholeSeverity != null && edge.getPotholeSeverity() > maxPotholeSeverity) {
            return String.format("pothole severity %.1f exceeds limit %.1f", edge.getPotholeSeverity(), maxPotholeSeverity);
        }
        if (maxTrafficLevel != null && edge.getTrafficLevel() > maxTrafficLevel) {
            return String.format("traffic level %.1f exceeds limit %.1f", edge.getTrafficLevel(), maxTrafficLevel);
        }
        if (minRoadQuality != null && edge.getRoadQuality() < minRoadQuality) {
            return String.format("road quality %.1f is below minimum %.1f", edge.getRoadQuality(), minRoadQuality);
        }
        if (minSafetyScore != null && edge.getSafetyScore() < minSafetyScore) {
            return String.format("safety score %.1f is below minimum %.1f", edge.getSafetyScore(), minSafetyScore);
        }
        if (avoidedRoadNames.contains(normalise(edge.getRoadName()))) {
            return "road '" + edge.getRoadName() + "' is on the avoid list";
        }
        return null;
    }

    public boolean isEdgeAllowed(Edge edge) {
        return getViolationReason(edge) == null;
    }

    /**
     * Builds the edge cost function the algorithms use: allowed roads get their
     * normal multi-criteria cost, blocked roads get infinity.
     */
    public EdgeCostFunction toCostFunction(CostCalculator calculator) {
        if (calculator == null) {
            throw new IllegalArgumentException("CostCalculator cannot be null.");
        }
        final Weights w = this.weights;
        return edge -> isEdgeAllowed(edge) ? calculator.calculateCost(edge, w) : Double.POSITIVE_INFINITY;
    }

    public boolean hasHardConstraints() {
        return maxPotholeSeverity != null || maxTrafficLevel != null || minRoadQuality != null
                || minSafetyScore != null || !avoidedRoadNames.isEmpty();
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public RoutingMode getMode() { return mode; }
    public Weights getWeights() { return weights; }
    public Double getMaxPotholeSeverity() { return maxPotholeSeverity; }
    public Double getMaxTrafficLevel() { return maxTrafficLevel; }
    public Double getMinRoadQuality() { return minRoadQuality; }
    public Double getMinSafetyScore() { return minSafetyScore; }
    public Set<String> getAvoidedRoadNames() { return avoidedRoadNames; }

    /** Human-readable list of the active hard constraints. */
    public List<String> describeConstraints() {
        List<String> lines = new ArrayList<>();
        if (maxPotholeSeverity != null) lines.add(String.format("Avoid roads with potholes > %.1f", maxPotholeSeverity));
        if (maxTrafficLevel != null) lines.add(String.format("Avoid roads with traffic > %.1f", maxTrafficLevel));
        if (minRoadQuality != null) lines.add(String.format("Avoid roads with quality < %.1f", minRoadQuality));
        if (minSafetyScore != null) lines.add(String.format("Avoid roads with safety < %.1f", minSafetyScore));
        for (String road : avoidedRoadNames) lines.add("Avoid road: " + road);
        return lines;
    }

    @Override
    public String toString() {
        String constraints = hasHardConstraints() ? String.join("; ", describeConstraints()) : "none";
        return "Mode: " + mode.name() + " | Weights: " + weights + " | Constraints: " + constraints;
    }

    private static String normalise(String roadName) {
        return roadName == null ? "" : roadName.trim().toLowerCase(Locale.ROOT);
    }

    // ------------------------------------------------------------------
    // Builder
    // ------------------------------------------------------------------

    public static final class Builder {

        private RoutingMode mode = RoutingMode.BALANCED;
        private Weights customWeights;
        private Double maxPotholeSeverity;
        private Double maxTrafficLevel;
        private Double minRoadQuality;
        private Double minSafetyScore;
        private final Set<String> avoidedRoadNames = new LinkedHashSet<>();

        private Builder() {
        }

        /** Choose a preset mode. For CUSTOM, also call customWeights(...). */
        public Builder mode(RoutingMode mode) {
            if (mode == null) throw new IllegalArgumentException("Routing mode cannot be null.");
            this.mode = mode;
            return this;
        }

        /** User-defined weights; switches the mode to CUSTOM. Weights are normalised to sum to 1. */
        public Builder customWeights(double distance, double time, double potholes,
                                     double quality, double traffic, double safety) {
            return customWeights(Weights.custom(distance, time, potholes, quality, traffic, safety));
        }

        public Builder customWeights(Weights weights) {
            if (weights == null) throw new IllegalArgumentException("Custom weights cannot be null.");
            this.customWeights = weights;
            this.mode = RoutingMode.CUSTOM;
            return this;
        }

        /** Never use a road whose pothole severity is above this (0-10). */
        public Builder avoidPotholesAbove(double maxSeverity) {
            this.maxPotholeSeverity = checkScale(maxSeverity, "Max pothole severity");
            return this;
        }

        /** Never use a road whose traffic level is above this (0-10). */
        public Builder avoidTrafficAbove(double maxTraffic) {
            this.maxTrafficLevel = checkScale(maxTraffic, "Max traffic level");
            return this;
        }

        /** Never use a road whose quality is below this (0-10). */
        public Builder requireRoadQualityAtLeast(double minQuality) {
            this.minRoadQuality = checkScale(minQuality, "Min road quality");
            return this;
        }

        /** Never use a road whose safety score is below this (0-10). */
        public Builder requireSafetyAtLeast(double minSafety) {
            this.minSafetyScore = checkScale(minSafety, "Min safety score");
            return this;
        }

        /** Never use roads with this name (case-insensitive), e.g. a closed road. */
        public Builder avoidRoad(String roadName) {
            if (roadName == null || roadName.isBlank()) {
                throw new IllegalArgumentException("Road name cannot be empty.");
            }
            this.avoidedRoadNames.add(normalise(roadName));
            return this;
        }

        public RoutePreferences build() {
            if (mode == RoutingMode.CUSTOM && customWeights == null) {
                throw new IllegalStateException("CUSTOM mode requires custom weights; call customWeights(...).");
            }
            return new RoutePreferences(this);
        }

        private static double checkScale(double value, String name) {
            if (!Double.isFinite(value) || value < 0.0 || value > 10.0) {
                throw new IllegalArgumentException(name + " must be between 0 and 10, got " + value);
            }
            return value;
        }
    }
}
