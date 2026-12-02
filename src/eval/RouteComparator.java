package eval;

import algo.AStar;
import algo.Dijkstra;
import algo.PathResult;
import config.RoutePreferences;
import cost.CostCalculator;
import explain.RouteExplainer;
import explain.RouteExplanation;
import explain.RouteMetrics;
import model.RoadNetwork;
import routing.RoutePlanner;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compares SmartRoute with the plain shortest route for one trip (Module 8).
 *
 * For a trip and a setting (mode + limits) it:
 *   - finds the plain shortest route (the baseline)
 *   - finds the SmartRoute route with BOTH Dijkstra and A*, and checks they agree
 *   - measures both routes with RouteMetrics and records Module 7's verdict
 *
 * It also produces the side-by-side table (Shortest | SmartRoute) that the UI shows.
 */
public class RouteComparator {

    /** Two costs closer than this (relative) are treated as equal. */
    static final double COST_TOLERANCE = 1e-9;

    private final RoadNetwork network;
    private final RoutePlanner dijkstraPlanner;
    private final RoutePlanner aStarPlanner;
    private final RouteExplainer explainer;

    /** Uses the original Module 3 cost function. */
    public RouteComparator(RoadNetwork network) {
        this(network, new CostCalculator());
    }

    /** Uses the given cost function (e.g. PerSegmentCostCalculator for the before/after comparison) for routing and explanations. */
    public RouteComparator(RoadNetwork network, CostCalculator calculator) {
        if (network == null) throw new IllegalArgumentException("Network cannot be null.");
        if (calculator == null) throw new IllegalArgumentException("Cost calculator cannot be null.");
        this.network = network;
        this.dijkstraPlanner = new RoutePlanner(network, calculator, new Dijkstra());
        this.aStarPlanner = new RoutePlanner(network, calculator, new AStar());
        this.explainer = new RouteExplainer(calculator);
    }

    /** Evaluates one trip under one setting. */
    public TripResult compare(int sourceId, int destinationId, String settingLabel, RoutePreferences preferences) {
        PathResult shortest = dijkstraPlanner.findShortestRoute(sourceId, destinationId);
        PathResult viaDijkstra = dijkstraPlanner.findRoute(sourceId, destinationId, preferences);
        PathResult viaAStar = aStarPlanner.findRoute(sourceId, destinationId, preferences);

        RouteExplanation explanation = explainer.explain(viaDijkstra, shortest, preferences);
        boolean found = viaDijkstra.isFound();
        boolean same = found && viaDijkstra.getNodeIds().equals(shortest.getNodeIds());

        return new TripResult(
                settingLabel,
                sourceId, network.getNode(sourceId).getName(),
                destinationId, network.getNode(destinationId).getName(),
                found, same, explanation.getVerdict(),
                RouteMetrics.of(viaDijkstra), RouteMetrics.of(shortest),
                viaDijkstra.getNodesExplored(), viaAStar.getNodesExplored(),
                viaDijkstra.getRuntimeNanos(), viaAStar.getRuntimeNanos(),
                costsMatch(viaDijkstra, viaAStar));
    }

    /** Both found with the same cost, or both not found. */
    static boolean costsMatch(PathResult a, PathResult b) {
        if (a.isFound() != b.isFound()) return false;
        if (!a.isFound()) return true;
        double scale = Math.max(1.0, Math.abs(a.getTotalCost()));
        return Math.abs(a.getTotalCost() - b.getTotalCost()) <= COST_TOLERANCE * scale;
    }

    // ==================================================================
    // Side-by-side view (used by the console UI / frontend)
    // ==================================================================

    /**
     * Rows of {label, shortest value, SmartRoute value} comparing the two routes,
     * ready for a table in the UI. Empty if either route is missing.
     */
    public static List<String[]> sideBySideRows(PathResult shortest, PathResult chosen) {
        List<String[]> rows = new ArrayList<>();
        if (shortest == null || chosen == null || !shortest.isFound() || !chosen.isFound()) return rows;
        RouteMetrics s = RouteMetrics.of(shortest);
        RouteMetrics c = RouteMetrics.of(chosen);
        rows.add(row("Distance", fmt("%.2f km", s.getDistanceKm()), fmt("%.2f km", c.getDistanceKm())));
        rows.add(row("Time", fmt("%.1f min", s.getTimeMin()), fmt("%.1f min", c.getTimeMin())));
        rows.add(row("Pothole exposure", fmt("%.2f", s.getPotholeExposure()), fmt("%.2f", c.getPotholeExposure())));
        rows.add(row("Worst pothole", fmt("%.1f /10", s.getMaxPothole()), fmt("%.1f /10", c.getMaxPothole())));
        rows.add(row("Severe-pothole roads", String.valueOf(s.getSevereSegments()), String.valueOf(c.getSevereSegments())));
        rows.add(row("Road quality", fmt("%.1f /10", s.getAvgQuality()), fmt("%.1f /10", c.getAvgQuality())));
        rows.add(row("Safety", fmt("%.1f /10", s.getAvgSafety()), fmt("%.1f /10", c.getAvgSafety())));
        rows.add(row("Traffic", fmt("%.1f /10", s.getAvgTraffic()), fmt("%.1f /10", c.getAvgTraffic())));
        rows.add(row("Road segments", String.valueOf(s.getSegmentCount()), String.valueOf(c.getSegmentCount())));
        return rows;
    }

    /** Side-by-side table as text for one trip under the given preferences. */
    public String sideBySide(int sourceId, int destinationId, RoutePreferences preferences) {
        PathResult shortest = dijkstraPlanner.findShortestRoute(sourceId, destinationId);
        PathResult chosen = dijkstraPlanner.findRoute(sourceId, destinationId, preferences);
        StringBuilder sb = new StringBuilder();
        sb.append(network.getNode(sourceId).getName()).append(" -> ")
                .append(network.getNode(destinationId).getName()).append(System.lineSeparator());
        if (!chosen.isFound() || !shortest.isFound()) {
            sb.append("  No route found.").append(System.lineSeparator());
            return sb.toString();
        }
        String smartLabel = "SmartRoute (" + preferences.getMode().name() + ")";
        sb.append(String.format(Locale.ROOT, "  %-22s %-16s %-16s%n", "", "Shortest", smartLabel));
        for (String[] r : sideBySideRows(shortest, chosen)) {
            sb.append(String.format(Locale.ROOT, "  %-22s %-16s %-16s%n", r[0], r[1], r[2]));
        }
        return sb.toString();
    }

    private static String[] row(String label, String shortest, String smart) {
        return new String[]{label, shortest, smart};
    }

    private static String fmt(String pattern, double value) {
        return String.format(Locale.ROOT, pattern, value);
    }

    public RoadNetwork getNetwork() { return network; }
}
