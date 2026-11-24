package algo;

import model.Edge;
import model.RoadNetwork;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Helpers shared by Dijkstra and A* (package-private, not part of the public API).
 */
final class SearchSupport {

    private SearchSupport() {
    }

    /**
     * Priority queue entry: a node and the priority it was queued with
     * (g for Dijkstra, f = g + h for A*).
     */
    record QueueEntry(int nodeId, double priority) {
    }

    /**
     * Lowest priority first. Ties are broken by node ID so runs are deterministic.
     */
    static final Comparator<QueueEntry> QUEUE_ORDER =
            Comparator.comparingDouble(QueueEntry::priority).thenComparingInt(QueueEntry::nodeId);

    static void validateInputs(RoadNetwork network, int sourceId, int destinationId, EdgeCostFunction costFunction) {
        if (network == null) {
            throw new IllegalArgumentException("Road network cannot be null.");
        }
        if (costFunction == null) {
            throw new IllegalArgumentException("Cost function cannot be null.");
        }
        if (!network.containsNode(sourceId)) {
            throw new IllegalArgumentException("Source node " + sourceId + " does not exist in the network.");
        }
        if (!network.containsNode(destinationId)) {
            throw new IllegalArgumentException("Destination node " + destinationId + " does not exist in the network.");
        }
    }

    /**
     * Gets an edge's cost and enforces the EdgeCostFunction contract.
     * Infinity is allowed and means the edge is blocked.
     */
    static double edgeCost(EdgeCostFunction costFunction, Edge edge) {
        double cost = costFunction.cost(edge);
        if (Double.isNaN(cost) || cost < 0.0) {
            throw new IllegalStateException("Edge cost must be non-negative, got " + cost
                    + " for " + edge.getSource().getName() + " -> " + edge.getDestination().getName());
        }
        return cost;
    }

    /**
     * Path reconstruction from the parent map.
     *
     * parentEdge.get(v) is the edge we used to reach v on its best route. Starting at
     * the destination and following these edges backwards leads to the source; then
     * the list is reversed to read source -> destination.
     *
     * Storing the parent EDGE instead of only the parent node keeps the exact road
     * used, which the route metrics need.
     */
    static List<Edge> reconstructPath(Map<Integer, Edge> parentEdge, int sourceId, int destinationId) {
        List<Edge> path = new ArrayList<>();
        int current = destinationId;
        while (current != sourceId) {
            Edge edge = parentEdge.get(current);
            if (edge == null) {
                throw new IllegalStateException("Broken parent chain at node " + current);
            }
            path.add(edge);
            current = edge.getSource().getId();
        }
        Collections.reverse(path);
        return path;
    }
}
