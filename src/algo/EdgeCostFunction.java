package algo;

import cost.CostCalculator;
import cost.Weights;
import model.Edge;

import java.util.Objects;

/**
 * Supplies the traversal cost of an edge to a path-finding algorithm (Module 4).
 *
 * The algorithms only ever ask "how much does this edge cost?". Everything that
 * changes the answer -- routing mode weights, user constraints (Module 5) or
 * alternative-route penalties (Module 6) -- is wrapped inside one of these
 * functions, so Dijkstra and A* never need to change.
 *
 * Contract:
 *  - return a non-negative finite value for a usable edge
 *  - return Double.POSITIVE_INFINITY for an edge that must not be used (blocked)
 *  - never return a negative number or NaN (Dijkstra is only correct for costs >= 0)
 */
@FunctionalInterface
public interface EdgeCostFunction {

    double cost(Edge edge);

    /**
     * Cost function backed by the Module 3 multi-criteria cost engine.
     */
    static EdgeCostFunction of(CostCalculator calculator, Weights weights) {
        Objects.requireNonNull(calculator, "CostCalculator cannot be null.");
        Objects.requireNonNull(weights, "Weights cannot be null.");
        return edge -> calculator.calculateCost(edge, weights);
    }

    /**
     * Plain geographic distance in km (classic shortest path).
     */
    static EdgeCostFunction distanceOnly() {
        return Edge::getDistance;
    }
}
