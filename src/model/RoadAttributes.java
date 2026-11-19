package model;

/**
 * Encapsulates multi-criteria road condition attributes for a road segment (Module 2).
 * All scores are scaled on a standardized [0.0, 10.0] range.
 */
public class RoadAttributes {

    private double potholeSeverity; // 0.0 = smooth/none, 10.0 = severe potholes
    private double roadQuality;     // 10.0 = excellent/paved, 0.0 = severely damaged
    private double trafficLevel;    // 0.0 = free flow/empty, 10.0 = heavy congestion
    private double safetyScore;     // 10.0 = very safe/well-lit, 0.0 = poorly lit/hazardous

    public RoadAttributes() {
        this(0.0, 8.0, 1.0, 8.0); // Default favorable campus conditions
    }

    public RoadAttributes(double potholeSeverity, double roadQuality, double trafficLevel, double safetyScore) {
        this.potholeSeverity = clamp(potholeSeverity);
        this.roadQuality = clamp(roadQuality);
        this.trafficLevel = clamp(trafficLevel);
        this.safetyScore = clamp(safetyScore);
    }

    private double clamp(double value) {
        return Math.max(0.0, Math.min(10.0, value));
    }

    public double getPotholeSeverity() {
        return potholeSeverity;
    }

    public void setPotholeSeverity(double potholeSeverity) {
        this.potholeSeverity = clamp(potholeSeverity);
    }

    public double getRoadQuality() {
        return roadQuality;
    }

    public void setRoadQuality(double roadQuality) {
        this.roadQuality = clamp(roadQuality);
    }

    public double getTrafficLevel() {
        return trafficLevel;
    }

    public void setTrafficLevel(double trafficLevel) {
        this.trafficLevel = clamp(trafficLevel);
    }

    public double getSafetyScore() {
        return safetyScore;
    }

    public void setSafetyScore(double safetyScore) {
        this.safetyScore = clamp(safetyScore);
    }

    /**
     * Calculates the congestion-adjusted effective speed (in km/h).
     * High traffic congestion reduces traversal speed significantly.
     */
    public double getEffectiveSpeed(double speedLimit) {
        double validSpeedLimit = (speedLimit > 0) ? speedLimit : Edge.DEFAULT_CAMPUS_SPEED_LIMIT_KMH;
        // Congestion reduces speed down to a minimum of 20% of limit
        double congestionFactor = Math.max(0.20, 1.0 - (trafficLevel * 0.08));
        // Severe potholes slightly reduce speed further
        double potholeSlowdown = Math.max(0.60, 1.0 - (potholeSeverity * 0.04));
        return validSpeedLimit * congestionFactor * potholeSlowdown;
    }

    /**
     * Computes effective travel time in minutes based on distance, speed limit, and condition delays.
     */
    public double computeEffectiveTravelTime(double distance, double speedLimit) {
        double effSpeed = getEffectiveSpeed(speedLimit);
        return (distance / effSpeed) * 60.0;
    }

    @Override
    public String toString() {
        return String.format("[Potholes: %.1f/10, Quality: %.1f/10, Traffic: %.1f/10, Safety: %.1f/10]",
                potholeSeverity, roadQuality, trafficLevel, safetyScore);
    }
}
