package cost;

/**
 * Defines the user-selectable routing optimization modes in SmartRoute (Module 3).
 */
public enum RoutingMode {

    /**
     * Minimizes strictly geographic distance (Baseline routing).
     */
    SHORTEST("Shortest Route", "Minimizes total geographical distance, disregarding road surface conditions."),

    /**
     * Minimizes travel time (which already includes slowdowns from traffic congestion).
     */
    FASTEST("Fastest Route", "Prioritizes minimum travel time (travel time already accounts for traffic congestion)."),

    /**
     * Prioritizes smooth asphalt, avoiding potholes and damaged road surfaces.
     */
    SMOOTHEST("Smoothest Route", "Prioritizes road quality and strictly minimizes pothole exposure."),

    /**
     * Intelligently balances distance, travel time, potholes, road quality, and safety.
     */
    BALANCED("Balanced Route", "Optimal trade-off balancing distance, travel time, comfort, and safety."),

    /**
     * User-defined custom weight distribution.
     */
    CUSTOM("Custom Preferences", "User-configured weights for specific routing priorities.");

    private final String displayName;
    private final String description;

    RoutingMode(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
