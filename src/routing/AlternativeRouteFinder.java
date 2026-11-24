package routing;

import algo.Dijkstra;
import algo.EdgeCostFunction;
import algo.PathFinder;
import algo.PathResult;
import model.Edge;
import model.RoadNetwork;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Generates the best route plus 2nd/3rd alternatives with the edge-penalty method (Module 6).
 *
 * Algorithm:
 *   1. Find the best route with the real costs.
 *   2. Multiply the cost of every road on routes found so far by a penalty factor
 *      (repeatedly used roads get penalised again: cost * factor^timesUsed).
 *   3. Search again. The penalised roads now look expensive, so the search is pushed
 *      onto different roads where reasonable ones exist.
 *   4. Recompute the candidate's TRUE cost (no penalties) and accept it only if it is
 *        - not identical to a route we already have,
 *        - not mostly overlapping one (overlap <= maxOverlap of its length), and
 *        - not absurdly worse (true cost <= best cost * maxCostStretch).
 *   5. Repeat until we have enough routes or run out of attempts.
 *
 * Penalties are soft: a road shared by every sensible route (e.g. a bridge, or the
 * only road out of a gate) can still be used; it just costs more during the search.
 */
public class AlternativeRouteFinder {

    /** Roads of earlier routes cost this many times more per use during re-search. */
    public static final double DEFAULT_PENALTY_FACTOR = 2.0;
    /** Reject an alternative if more than this share of its length is on one earlier route. */
    public static final double DEFAULT_MAX_OVERLAP = 0.80;
    /** Reject an alternative whose true cost is more than this multiple of the best cost. */
    public static final double DEFAULT_MAX_COST_STRETCH = 1.60;
    /** Re-search attempts allowed per requested route before giving up. */
    private static final int ATTEMPTS_PER_ROUTE = 4;

    private final PathFinder pathFinder;
    private final double penaltyFactor;
    private final double maxOverlap;
    private final double maxCostStretch;

    public AlternativeRouteFinder() {
        this(new Dijkstra());
    }

    public AlternativeRouteFinder(PathFinder pathFinder) {
        this(pathFinder, DEFAULT_PENALTY_FACTOR, DEFAULT_MAX_OVERLAP, DEFAULT_MAX_COST_STRETCH);
    }

    public AlternativeRouteFinder(PathFinder pathFinder, double penaltyFactor, double maxOverlap, double maxCostStretch) {
        if (pathFinder == null) throw new IllegalArgumentException("PathFinder cannot be null.");
        if (!(penaltyFactor > 1.0) || !Double.isFinite(penaltyFactor)) {
            throw new IllegalArgumentException("Penalty factor must be > 1, got " + penaltyFactor);
        }
        if (!(maxOverlap >= 0.0 && maxOverlap <= 1.0)) {
            throw new IllegalArgumentException("Max overlap must be in [0, 1], got " + maxOverlap);
        }
        if (!(maxCostStretch >= 1.0) || !Double.isFinite(maxCostStretch)) {
            throw new IllegalArgumentException("Max cost stretch must be >= 1, got " + maxCostStretch);
        }
        this.pathFinder = pathFinder;
        this.penaltyFactor = penaltyFactor;
        this.maxOverlap = maxOverlap;
        this.maxCostStretch = maxCostStretch;
    }

    /**
     * Finds up to {@code count} distinct routes, best first.
     *
     * @param baseCost the real cost function (from RoutePreferences or a RoutingMode)
     * @param count    total routes wanted, including the best one (e.g. 3)
     * @return the best route followed by alternatives sorted by true cost; may hold
     *         fewer than {@code count} routes if no good alternatives exist; empty if
     *         the destination is unreachable
     */
    public List<PathResult> findRoutes(RoadNetwork network, int sourceId, int destinationId,
                                       EdgeCostFunction baseCost, int count) {
        if (count < 1) throw new IllegalArgumentException("Route count must be at least 1.");

        PathResult best = pathFinder.findPath(network, sourceId, destinationId, baseCost);
        if (!best.isFound()) {
            return List.of();
        }

        List<PathResult> accepted = new ArrayList<>();
        accepted.add(best);
        if (count == 1 || sourceId == destinationId) {
            return accepted;
        }

        // How many accepted/rejected routes each edge has appeared on.
        // Edge does not override equals(), so identity is exactly what we want.
        Map<Edge, Integer> timesUsed = new IdentityHashMap<>();
        penalise(best, timesUsed);

        EdgeCostFunction penalisedCost = edge -> {
            double cost = baseCost.cost(edge);
            Integer uses = timesUsed.get(edge);
            if (uses == null || Double.isInfinite(cost)) return cost;
            return cost * Math.pow(penaltyFactor, uses);
        };

        double costLimit = best.getTotalCost() * maxCostStretch;
        int maxAttempts = (count - 1) * ATTEMPTS_PER_ROUTE;

        for (int attempt = 0; attempt < maxAttempts && accepted.size() < count; attempt++) {
            PathResult candidate = pathFinder.findPath(network, sourceId, destinationId, penalisedCost);
            if (!candidate.isFound()) {
                break;
            }
            // Penalise even rejected candidates, so the next search moves somewhere new.
            penalise(candidate, timesUsed);

            // The search ranked it with penalties; report what it really costs.
            PathResult real = candidate.withTotalCost(candidate.getCostUnder(baseCost));

            if (real.getTotalCost() > costLimit) continue;   // too much worse than the best
            if (isDuplicate(real, accepted)) continue;        // exact same road sequence
            if (maxOverlapWith(real, accepted) > maxOverlap) continue; // nearly the same route

            accepted.add(real);
        }

        // Keep the best route first, order the alternatives by true cost.
        List<PathResult> alternatives = new ArrayList<>(accepted.subList(1, accepted.size()));
        alternatives.sort(Comparator.comparingDouble(PathResult::getTotalCost));
        List<PathResult> result = new ArrayList<>();
        result.add(best);
        result.addAll(alternatives);
        return result;
    }

    private static void penalise(PathResult route, Map<Edge, Integer> timesUsed) {
        for (Edge edge : route.getEdges()) {
            timesUsed.merge(edge, 1, Integer::sum);
        }
    }

    private static boolean isDuplicate(PathResult candidate, List<PathResult> accepted) {
        for (PathResult route : accepted) {
            if (route.getNodeIds().equals(candidate.getNodeIds())) return true;
        }
        return false;
    }

    /**
     * Highest share (0..1) of the candidate's length that lies on any single
     * accepted route. A road counts as shared in either direction.
     */
    private static double maxOverlapWith(PathResult candidate, List<PathResult> accepted) {
        double candidateLength = candidate.getTotalDistance();
        if (candidateLength <= 0.0) return 1.0;

        double worst = 0.0;
        for (PathResult route : accepted) {
            Set<String> roadKeys = new HashSet<>();
            for (Edge edge : route.getEdges()) roadKeys.add(roadKey(edge));

            double shared = 0.0;
            for (Edge edge : candidate.getEdges()) {
                if (roadKeys.contains(roadKey(edge))) shared += edge.getDistance();
            }
            worst = Math.max(worst, shared / candidateLength);
        }
        return worst;
    }

    /** Same key for A->B and B->A. */
    private static String roadKey(Edge edge) {
        int a = edge.getSource().getId();
        int b = edge.getDestination().getId();
        return Math.min(a, b) + "-" + Math.max(a, b);
    }

    public double getPenaltyFactor() { return penaltyFactor; }
    public double getMaxOverlap() { return maxOverlap; }
    public double getMaxCostStretch() { return maxCostStretch; }
}
