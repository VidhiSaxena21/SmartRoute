package algo;

import model.Edge;
import model.Node;

import java.util.ArrayList;
import java.util.List;
import java.util.function.ToDoubleFunction;

/**
 * Immutable result of a route search (Module 4).
 *
 * Holds the route itself (nodes + edges), the cost the algorithm optimised, and
 * search statistics (nodes explored, runtime). It also derives the real-world
 * metrics that the Explanation (Module 7) and Evaluation (Module 8) modules need:
 * total distance, travel time, pothole exposure, average quality and safety.
 */
public final class PathResult {

    private final String algorithmName;
    private final Node source;
    private final Node destination;
    private final boolean found;
    private final List<Edge> edges;
    private final List<Node> nodes;
    private final double totalCost;
    private final int nodesExplored;
    private final long runtimeNanos;

    private PathResult(String algorithmName, Node source, Node destination, boolean found,
                       List<Edge> edges, double totalCost, int nodesExplored, long runtimeNanos) {
        this.algorithmName = algorithmName;
        this.source = source;
        this.destination = destination;
        this.found = found;
        this.edges = List.copyOf(edges);
        this.nodes = buildNodeList(source, this.edges, found);
        this.totalCost = totalCost;
        this.nodesExplored = nodesExplored;
        this.runtimeNanos = runtimeNanos;
    }

    /**
     * A successful route. An empty edge list means source == destination.
     */
    public static PathResult found(String algorithmName, Node source, Node destination, List<Edge> edges,
                                   double totalCost, int nodesExplored, long runtimeNanos) {
        return new PathResult(algorithmName, source, destination, true, edges, totalCost, nodesExplored, runtimeNanos);
    }

    /**
     * No route exists (disconnected graph, or every route is blocked by constraints).
     */
    public static PathResult notFound(String algorithmName, Node source, Node destination,
                                      int nodesExplored, long runtimeNanos) {
        return new PathResult(algorithmName, source, destination, false, List.of(),
                Double.POSITIVE_INFINITY, nodesExplored, runtimeNanos);
    }

    private static List<Node> buildNodeList(Node source, List<Edge> edges, boolean found) {
        if (!found) return List.of();
        List<Node> list = new ArrayList<>(edges.size() + 1);
        list.add(source);
        for (Edge edge : edges) {
            list.add(edge.getDestination());
        }
        return List.copyOf(list);
    }

    /**
     * Same route, re-labelled with a different total cost. Used by the alternative
     * route finder, which searches with penalised costs but reports the true cost.
     */
    public PathResult withTotalCost(double newTotalCost) {
        return new PathResult(algorithmName, source, destination, found, edges, newTotalCost, nodesExplored, runtimeNanos);
    }

    /**
     * Cost of this exact route under a different cost function, e.g. how expensive
     * the shortest route would be under BALANCED weights. Infinity if any edge is blocked.
     */
    public double getCostUnder(EdgeCostFunction costFunction) {
        if (!found) return Double.POSITIVE_INFINITY;
        double total = 0.0;
        for (Edge edge : edges) {
            total += costFunction.cost(edge);
        }
        return total;
    }

    // ------------------------------------------------------------------
    // Basic accessors
    // ------------------------------------------------------------------

    public String getAlgorithmName() { return algorithmName; }
    public Node getSource() { return source; }
    public Node getDestination() { return destination; }
    public boolean isFound() { return found; }
    public List<Edge> getEdges() { return edges; }
    public List<Node> getNodes() { return nodes; }
    public double getTotalCost() { return totalCost; }
    public int getNodesExplored() { return nodesExplored; }
    public long getRuntimeNanos() { return runtimeNanos; }
    public double getRuntimeMillis() { return runtimeNanos / 1_000_000.0; }
    public int getSegmentCount() { return edges.size(); }

    public List<Integer> getNodeIds() {
        List<Integer> ids = new ArrayList<>(nodes.size());
        for (Node node : nodes) {
            ids.add(node.getId());
        }
        return ids;
    }

    // ------------------------------------------------------------------
    // Real-world route metrics (for Modules 7 and 8)
    // ------------------------------------------------------------------

    /** Total length in km. */
    public double getTotalDistance() {
        double total = 0.0;
        for (Edge edge : edges) total += edge.getDistance();
        return total;
    }

    /** Estimated travel time in minutes, including traffic and pothole slowdowns. */
    public double getTotalTime() {
        double total = 0.0;
        for (Edge edge : edges) total += edge.getEstimatedTime();
        return total;
    }

    /** Worst pothole severity encountered anywhere on the route (0-10). */
    public double getMaxPotholeSeverity() {
        double max = 0.0;
        for (Edge edge : edges) max = Math.max(max, edge.getPotholeSeverity());
        return max;
    }

    /** Number of road segments whose pothole severity is strictly above the threshold. */
    public int countSegmentsWithPotholesAbove(double threshold) {
        int count = 0;
        for (Edge edge : edges) {
            if (edge.getPotholeSeverity() > threshold) count++;
        }
        return count;
    }

    /** Distance-weighted average pothole severity (0-10). 0 for an empty route. */
    public double getAveragePotholeSeverity() {
        return distanceWeightedAverage(Edge::getPotholeSeverity);
    }

    /** Distance-weighted average road quality (0-10, higher is better). 0 for an empty route. */
    public double getAverageRoadQuality() {
        return distanceWeightedAverage(Edge::getRoadQuality);
    }

    /** Distance-weighted average traffic level (0-10, higher is worse). 0 for an empty route. */
    public double getAverageTrafficLevel() {
        return distanceWeightedAverage(Edge::getTrafficLevel);
    }

    /** Distance-weighted average safety score (0-10, higher is better). 0 for an empty route. */
    public double getAverageSafetyScore() {
        return distanceWeightedAverage(Edge::getSafetyScore);
    }

    /**
     * A long road matters more than a short one: 1 km of potholes is worse than
     * 100 m of potholes, so each segment's value is weighted by its length.
     */
    private double distanceWeightedAverage(ToDoubleFunction<Edge> attribute) {
        double weightedSum = 0.0;
        double totalDistance = 0.0;
        for (Edge edge : edges) {
            weightedSum += attribute.applyAsDouble(edge) * edge.getDistance();
            totalDistance += edge.getDistance();
        }
        return (totalDistance > 0.0) ? weightedSum / totalDistance : 0.0;
    }

    // ------------------------------------------------------------------
    // Display
    // ------------------------------------------------------------------

    /** "Main Gate (East) -> Workshop & East Parking -> ..." */
    public String getPathString() {
        if (!found) return "No route found";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < nodes.size(); i++) {
            if (i > 0) sb.append(" -> ");
            sb.append(nodes.get(i).getName());
        }
        return sb.toString();
    }

    @Override
    public String toString() {
        if (!found) {
            return String.format("[%s] %s -> %s: NO ROUTE (explored %d nodes)",
                    algorithmName, source.getName(), destination.getName(), nodesExplored);
        }
        return String.format("[%s] %s%n  Distance: %.2f km | Time: %.1f min | Cost: %.4f | Segments: %d | "
                        + "Max pothole: %.1f | Avg quality: %.1f | Avg safety: %.1f | Explored: %d nodes",
                algorithmName, getPathString(), getTotalDistance(), getTotalTime(), totalCost,
                getSegmentCount(), getMaxPotholeSeverity(), getAverageRoadQuality(),
                getAverageSafetyScore(), nodesExplored);
    }
}
