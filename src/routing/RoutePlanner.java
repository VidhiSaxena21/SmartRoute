package routing;

import algo.Dijkstra;
import algo.EdgeCostFunction;
import algo.PathFinder;
import algo.PathResult;
import config.RoutePreferences;
import cost.CostCalculator;
import cost.RoutingMode;
import model.RoadNetwork;

import java.util.List;

/**
 * Single entry point to Modules 4-6 for the rest of the system
 * (Explanation, Evaluation and UI modules).
 *
 * Usage:
 *   RoutePlanner planner = new RoutePlanner(network);
 *   PathResult best      = planner.findRoute(1, 10, RoutePreferences.forMode(RoutingMode.SMOOTHEST));
 *   PathResult shortest  = planner.findShortestRoute(1, 10);
 *   List<PathResult> top3 = planner.findAlternativeRoutes(1, 10, prefs, 3);
 */
public class RoutePlanner {

    private final RoadNetwork network;
    private final CostCalculator costCalculator;
    private final PathFinder pathFinder;
    private final AlternativeRouteFinder alternativeFinder;

    public RoutePlanner(RoadNetwork network) {
        this(network, new CostCalculator(), new Dijkstra());
    }

    public RoutePlanner(RoadNetwork network, CostCalculator costCalculator, PathFinder pathFinder) {
        if (network == null || costCalculator == null || pathFinder == null) {
            throw new IllegalArgumentException("Network, cost calculator and path finder are required.");
        }
        this.network = network;
        this.costCalculator = costCalculator;
        this.pathFinder = pathFinder;
        this.alternativeFinder = new AlternativeRouteFinder(pathFinder);
    }

    /** Best route under the given preferences (weights + hard constraints). */
    public PathResult findRoute(int sourceId, int destinationId, RoutePreferences preferences) {
        return pathFinder.findPath(network, sourceId, destinationId, costFunctionFor(preferences));
    }

    /** Best route under a preset mode with no constraints. */
    public PathResult findRoute(int sourceId, int destinationId, RoutingMode mode) {
        return findRoute(sourceId, destinationId, RoutePreferences.forMode(mode));
    }

    /** Plain shortest-distance route: the baseline that SmartRoute is compared against. */
    public PathResult findShortestRoute(int sourceId, int destinationId) {
        return findRoute(sourceId, destinationId, RoutingMode.SHORTEST);
    }

    /** Best route plus up to (count - 1) alternatives, best first. */
    public List<PathResult> findAlternativeRoutes(int sourceId, int destinationId,
                                                  RoutePreferences preferences, int count) {
        return alternativeFinder.findRoutes(network, sourceId, destinationId, costFunctionFor(preferences), count);
    }

    /** The cost function these preferences produce (useful for re-costing a route). */
    public EdgeCostFunction costFunctionFor(RoutePreferences preferences) {
        if (preferences == null) throw new IllegalArgumentException("Preferences cannot be null.");
        return preferences.toCostFunction(costCalculator);
    }

    public RoadNetwork getNetwork() { return network; }
    public CostCalculator getCostCalculator() { return costCalculator; }
    public PathFinder getPathFinder() { return pathFinder; }
}
