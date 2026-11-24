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
 * A* search with a straight-line (Haversine) distance heuristic (Module 4).
 *
 * A* works like Dijkstra, but orders the queue by f(n) = g(n) + h(n):
 *   g(n) = actual cost from the source to n
 *   h(n) = estimate of the remaining cost from n to the destination
 * Nodes that lie towards the destination are expanded first, so A* usually
 * explores fewer nodes than Dijkstra while returning the same optimal cost.
 *
 * The heuristic must never overestimate. Our costs are not in km (BALANCED cost
 * mixes distance, potholes, traffic...), so straight-line km alone is the wrong
 * unit. We scale it:
 *
 *   h(n) = straightLineKm(n, destination) * minCostPerKm
 *   minCostPerKm = min over all usable edges e of cost(e) / straightLineKm(e)
 *
 * Why this is safe: every edge costs at least minCostPerKm per straight-line km,
 * and any route from n to the destination covers at least straightLineKm(n, dest)
 * of straight-line distance (triangle inequality). So the true remaining cost is
 * always >= h(n). The same argument makes h consistent, so a settled node never
 * needs to be reopened.
 *
 * Using each edge's straight-line length (not its road length) keeps this correct
 * even if a road's recorded distance is shorter than its endpoints' coordinates suggest.
 */
public class AStar implements PathFinder {

    private static final double EPSILON_KM = 1e-9;

    @Override
    public String getName() {
        return "A*";
    }

    @Override
    public PathResult findPath(RoadNetwork network, int sourceId, int destinationId, EdgeCostFunction costFunction) {
        SearchSupport.validateInputs(network, sourceId, destinationId, costFunction);
        long startTime = System.nanoTime();

        Node source = network.getNode(sourceId);
        Node destination = network.getNode(destinationId);

        // Computed per search, because it depends on the cost function in use.
        double minCostPerKm = computeMinCostPerKm(network, costFunction);

        Map<Integer, Double> gScore = new HashMap<>();
        Map<Integer, Edge> parentEdge = new HashMap<>();
        Set<Integer> closed = new HashSet<>();

        PriorityQueue<SearchSupport.QueueEntry> queue = new PriorityQueue<>(SearchSupport.QUEUE_ORDER);
        gScore.put(sourceId, 0.0);
        queue.add(new SearchSupport.QueueEntry(sourceId, heuristic(source, destination, minCostPerKm)));

        int nodesExplored = 0;

        while (!queue.isEmpty()) {
            SearchSupport.QueueEntry current = queue.poll();
            int u = current.nodeId();

            if (!closed.add(u)) {
                continue; // stale queue entry (lazy deletion, same as Dijkstra)
            }
            nodesExplored++;

            if (u == destinationId) {
                break;
            }

            double gU = gScore.get(u);
            for (Edge edge : network.getNeighbors(u)) {
                Node vNode = edge.getDestination();
                int v = vNode.getId();
                if (closed.contains(v)) {
                    continue;
                }

                double edgeCost = SearchSupport.edgeCost(costFunction, edge);
                if (Double.isInfinite(edgeCost)) {
                    continue; // blocked road
                }

                double tentativeG = gU + edgeCost;
                if (tentativeG < gScore.getOrDefault(v, Double.POSITIVE_INFINITY)) {
                    gScore.put(v, tentativeG);
                    parentEdge.put(v, edge);
                    double f = tentativeG + heuristic(vNode, destination, minCostPerKm);
                    queue.add(new SearchSupport.QueueEntry(v, f));
                }
            }
        }

        long elapsed = System.nanoTime() - startTime;

        if (!closed.contains(destinationId)) {
            return PathResult.notFound(getName(), source, destination, nodesExplored, elapsed);
        }

        List<Edge> path = SearchSupport.reconstructPath(parentEdge, sourceId, destinationId);
        return PathResult.found(getName(), source, destination, path, gScore.get(destinationId), nodesExplored, elapsed);
    }

    private static double heuristic(Node from, Node destination, double minCostPerKm) {
        return from.distanceTo(destination) * minCostPerKm;
    }

    /**
     * Smallest cost per straight-line km over all usable edges.
     * Returns 0 if there is nothing to measure, which turns A* into plain Dijkstra
     * (still correct, just without the speed-up).
     */
    static double computeMinCostPerKm(RoadNetwork network, EdgeCostFunction costFunction) {
        double min = Double.POSITIVE_INFINITY;
        for (Edge edge : network.getAllEdges()) {
            double straightLineKm = edge.getSource().distanceTo(edge.getDestination());
            if (straightLineKm < EPSILON_KM) {
                continue; // endpoints share coordinates; puts no limit on the ratio
            }
            double cost = SearchSupport.edgeCost(costFunction, edge);
            if (Double.isInfinite(cost)) {
                continue; // blocked edges can never be on a route
            }
            min = Math.min(min, cost / straightLineKm);
        }
        return Double.isInfinite(min) ? 0.0 : min;
    }
}
