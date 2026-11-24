package algo;

import model.Edge;
import model.Node;
import model.RoadNetwork;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Dijkstra's shortest-path algorithm with a binary-heap PriorityQueue (Module 4).
 *
 * Idea: always expand the unsettled node with the smallest known cost from the
 * source. Because every edge cost is >= 0, once a node is taken out of the queue
 * its cost can never get lower, so it is "settled" and final.
 *
 * "Shortest" here means "cheapest under the given cost function": with distance
 * it is the shortest route, with BALANCED weights it is the best balanced route.
 *
 * Complexity: O((V + E) log V).
 */
public class Dijkstra implements PathFinder {

    @Override
    public String getName() {
        return "Dijkstra";
    }

    @Override
    public PathResult findPath(RoadNetwork network, int sourceId, int destinationId, EdgeCostFunction costFunction) {
        SearchSupport.validateInputs(network, sourceId, destinationId, costFunction);
        long startTime = System.nanoTime();

        Node source = network.getNode(sourceId);
        Node destination = network.getNode(destinationId);

        // bestCost.get(v) = cheapest cost found so far from source to v (missing = infinity)
        Map<Integer, Double> bestCost = new HashMap<>();
        // parentEdge.get(v) = edge used to reach v on that cheapest route
        Map<Integer, Edge> parentEdge = new HashMap<>();
        // nodes whose cost is final
        Set<Integer> settled = new HashSet<>();

        PriorityQueue<SearchSupport.QueueEntry> queue = new PriorityQueue<>(SearchSupport.QUEUE_ORDER);
        bestCost.put(sourceId, 0.0);
        queue.add(new SearchSupport.QueueEntry(sourceId, 0.0));

        int nodesExplored = 0;

        while (!queue.isEmpty()) {
            SearchSupport.QueueEntry current = queue.poll();
            int u = current.nodeId();

            // Lazy deletion: Java's PriorityQueue cannot lower a key, so a node may be
            // queued several times. Only its first (cheapest) removal counts.
            if (!settled.add(u)) {
                continue;
            }
            nodesExplored++;

            // Early exit: the destination's cost is final as soon as it is settled.
            if (u == destinationId) {
                break;
            }

            double costToU = bestCost.get(u);
            for (Edge edge : network.getNeighbors(u)) {
                int v = edge.getDestination().getId();
                if (settled.contains(v)) {
                    continue;
                }

                double edgeCost = SearchSupport.edgeCost(costFunction, edge);
                if (Double.isInfinite(edgeCost)) {
                    continue; // blocked road (e.g. violates a user constraint)
                }

                // Relaxation: is going through u a cheaper way to reach v?
                double candidate = costToU + edgeCost;
                if (candidate < bestCost.getOrDefault(v, Double.POSITIVE_INFINITY)) {
                    bestCost.put(v, candidate);
                    parentEdge.put(v, edge);
                    queue.add(new SearchSupport.QueueEntry(v, candidate));
                }
            }
        }

        long elapsed = System.nanoTime() - startTime;

        if (!settled.contains(destinationId)) {
            return PathResult.notFound(getName(), source, destination, nodesExplored, elapsed);
        }

        // For source == destination this is an empty list with cost 0.
        List<Edge> path = SearchSupport.reconstructPath(parentEdge, sourceId, destinationId);
        return PathResult.found(getName(), source, destination, path, bestCost.get(destinationId), nodesExplored, elapsed);
    }
}
