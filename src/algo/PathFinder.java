package algo;

import model.RoadNetwork;

/**
 * Common interface for route search algorithms (Module 4).
 *
 * Dijkstra and A* both implement it, so the alternative route finder (Module 6)
 * and the evaluation runner (Module 8) can work with either one interchangeably.
 */
public interface PathFinder {

    /** Algorithm name for display, e.g. "Dijkstra" or "A*". */
    String getName();

    /**
     * Finds the minimum-cost route from source to destination.
     *
     * @return a found PathResult, or PathResult.notFound(...) if the destination
     *         cannot be reached
     * @throws IllegalArgumentException if the network, cost function or a node ID is invalid
     */
    PathResult findPath(RoadNetwork network, int sourceId, int destinationId, EdgeCostFunction costFunction);
}
