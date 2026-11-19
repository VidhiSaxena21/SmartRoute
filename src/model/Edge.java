package model;

/**
 * Represents a directed road segment connecting two nodes in the road network,
 * enriched with multi-criteria road condition data (Module 2).
 */
public class Edge {

    private final Node source;
    private final Node destination;
    private final double distance; // in kilometers
    private final double speedLimit; // in km/h
    private final String roadName;
    private RoadAttributes attributes;

    public static final double DEFAULT_CAMPUS_SPEED_LIMIT_KMH = 30.0;

    public Edge(Node source, Node destination, double distance) {
        this(source, destination, distance, DEFAULT_CAMPUS_SPEED_LIMIT_KMH, "Road Segment", new RoadAttributes());
    }

    public Edge(Node source, Node destination, double distance, String roadName) {
        this(source, destination, distance, DEFAULT_CAMPUS_SPEED_LIMIT_KMH, roadName, new RoadAttributes());
    }

    public Edge(Node source, Node destination, double distance, double speedLimit, String roadName) {
        this(source, destination, distance, speedLimit, roadName, new RoadAttributes());
    }

    public Edge(Node source, Node destination, double distance, double speedLimit, String roadName, RoadAttributes attributes) {
        if (source == null || destination == null) {
            throw new IllegalArgumentException("Source and destination nodes cannot be null.");
        }
        if (!Double.isFinite(distance) || distance <= 0) {
            throw new IllegalArgumentException("Distance must be positive and finite.");
        }
        this.source = source;
        this.destination = destination;
        this.distance = distance;
        this.speedLimit = (speedLimit > 0 && Double.isFinite(speedLimit)) ? speedLimit : DEFAULT_CAMPUS_SPEED_LIMIT_KMH;
        this.roadName = (roadName != null && !roadName.trim().isEmpty()) ? roadName : "Road Segment";
        this.attributes = (attributes != null) ? attributes : new RoadAttributes();
    }

    public Node getSource() {
        return source;
    }

    public Node getDestination() {
        return destination;
    }

    public double getDistance() {
        return distance;
    }

    public double getSpeedLimit() {
        return speedLimit;
    }

    public String getRoadName() {
        return roadName;
    }

    public RoadAttributes getAttributes() {
        return attributes;
    }

    public void setAttributes(RoadAttributes attributes) {
        if (attributes != null) {
            this.attributes = attributes;
        }
    }

    // Direct accessors for multi-criteria attributes
    public double getPotholeSeverity() {
        return attributes.getPotholeSeverity();
    }

    public double getRoadQuality() {
        return attributes.getRoadQuality();
    }

    public double getTrafficLevel() {
        return attributes.getTrafficLevel();
    }

    public double getSafetyScore() {
        return attributes.getSafetyScore();
    }

    /**
     * Estimated base travel time assuming ideal free-flow conditions (minutes).
     */
    public double getBaseTravelTime() {
        return (distance / speedLimit) * 60.0;
    }

    /**
     * Effective travel time accounting for traffic congestion and road surface conditions (minutes).
     */
    public double getEstimatedTime() {
        return attributes.computeEffectiveTravelTime(distance, speedLimit);
    }

    @Override
    public String toString() {
        return String.format("%s -> %s [%s] (%.2f km, ~%.1f min) %s",
                source.getName(), destination.getName(), roadName, distance, getEstimatedTime(), attributes);
    }
}
