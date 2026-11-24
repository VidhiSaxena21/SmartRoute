import algo.AStar;
import algo.Dijkstra;
import algo.EdgeCostFunction;
import algo.PathFinder;
import algo.PathResult;
import config.RoutePreferences;
import cost.CostCalculator;
import cost.RoutingMode;
import data.SampleNetwork;
import model.Node;
import model.RoadNetwork;
import routing.RoutePlanner;

import java.util.List;

/**
 * Demo and self-test for Modules 4-6 (routing algorithms, preferences, alternative routes).
 *
 * Run: java -cp out RoutingDemo
 * Every check prints PASS/FAIL; the program exits with status 1 if any check fails.
 */
public class RoutingDemo {

    private static final RoutingMode[] PRESET_MODES = {
            RoutingMode.SHORTEST, RoutingMode.FASTEST, RoutingMode.SMOOTHEST, RoutingMode.BALANCED
    };
    private static final double TOLERANCE = 1e-9;

    private static int passed = 0;
    private static int failed = 0;

    public static void main(String[] args) {
        banner("SMARTROUTE - MODULES 4-6: ROUTING, PREFERENCES & ALTERNATIVE ROUTES");

        testHandCalculatedGraph();
        testEdgeCases();

        RoadNetwork campus = SampleNetwork.createCampusNetwork();
        testDijkstraMatchesAStar(campus);

        RoutePlanner planner = new RoutePlanner(campus);
        demoModeComparison(planner);
        demoPreferences(planner);
        demoAlternativeRoutes(planner);

        banner(String.format("RESULT: %d checks passed, %d failed", passed, failed));
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ==================================================================
    // Module 4 tests
    // ==================================================================

    /**
     * Tiny graph whose answer can be worked out by hand:
     *
     *        A --4-- B
     *        |     / |
     *        2   1   5
     *        | /     |
     *        C --8-- D        E (isolated)
     *
     * Routes A to D: A-B-D = 9, A-C-D = 10, A-C-B-D = 2+1+5 = 8  -> best is A-C-B-D, cost 8.
     */
    private static void testHandCalculatedGraph() {
        section("TEST 1: Hand-calculated tiny graph (A to D)");
        RoadNetwork tiny = buildTinyGraph();

        for (PathFinder finder : List.of(new Dijkstra(), new AStar())) {
            PathResult r = finder.findPath(tiny, 1, 4, EdgeCostFunction.distanceOnly());
            System.out.println("  " + finder.getName() + ": " + r.getPathString() + " = " + r.getTotalDistance() + " km");
            check(r.isFound(), finder.getName() + " finds a route");
            check(r.getNodeIds().equals(List.of(1, 3, 2, 4)), finder.getName() + " path is A -> C -> B -> D");
            check(near(r.getTotalCost(), 8.0), finder.getName() + " cost is 8.0");
        }
    }

    private static void testEdgeCases() {
        section("TEST 2: Edge cases (source = destination, unreachable, invalid ID)");
        RoadNetwork tiny = buildTinyGraph();

        for (PathFinder finder : List.of(new Dijkstra(), new AStar())) {
            String n = finder.getName();

            PathResult same = finder.findPath(tiny, 2, 2, EdgeCostFunction.distanceOnly());
            check(same.isFound() && same.getSegmentCount() == 0 && near(same.getTotalCost(), 0.0)
                    && same.getNodeIds().equals(List.of(2)), n + " source = destination gives a 0-cost route [B]");

            PathResult unreachable = finder.findPath(tiny, 1, 5, EdgeCostFunction.distanceOnly());
            check(!unreachable.isFound() && Double.isInfinite(unreachable.getTotalCost()),
                    n + " isolated node E is reported unreachable");

            boolean threw = false;
            try {
                finder.findPath(tiny, 1, 99, EdgeCostFunction.distanceOnly());
            } catch (IllegalArgumentException expected) {
                threw = true;
            }
            check(threw, n + " unknown node ID 99 is rejected");
        }
    }

    /**
     * A* must give exactly the same optimal cost as Dijkstra for every pair, in every
     * mode, with and without hard constraints, while exploring fewer nodes.
     */
    private static void testDijkstraMatchesAStar(RoadNetwork campus) {
        section("TEST 3: Dijkstra vs A* on every campus pair, all modes, with/without constraints");
        CostCalculator calculator = new CostCalculator();
        PathFinder dijkstra = new Dijkstra();
        PathFinder aStar = new AStar();

        System.out.printf("  %-26s | %-7s | %-9s | %-14s | %-10s%n",
                "Mode", "Pairs", "Matching", "Dijkstra nodes", "A* nodes");
        System.out.println("  " + "-".repeat(78));

        for (boolean constrained : new boolean[]{false, true}) {
            for (RoutingMode mode : PRESET_MODES) {
                RoutePreferences.Builder b = RoutePreferences.builder().mode(mode);
                if (constrained) b.avoidPotholesAbove(7.0);
                EdgeCostFunction cost = b.build().toCostFunction(calculator);

                int pairs = 0, matching = 0;
                long dNodes = 0, aNodes = 0;
                for (Node s : campus.getAllNodes()) {
                    for (Node d : campus.getAllNodes()) {
                        PathResult rd = dijkstra.findPath(campus, s.getId(), d.getId(), cost);
                        PathResult ra = aStar.findPath(campus, s.getId(), d.getId(), cost);
                        pairs++;
                        if (rd.isFound() == ra.isFound() && near(rd.getTotalCost(), ra.getTotalCost())) matching++;
                        dNodes += rd.getNodesExplored();
                        aNodes += ra.getNodesExplored();
                    }
                }
                String label = mode.name() + (constrained ? " + potholes<=7" : "");
                System.out.printf("  %-26s | %7d | %9d | %14d | %10d%n", label, pairs, matching, dNodes, aNodes);
                check(matching == pairs, "A* cost equals Dijkstra cost for all pairs [" + label + "]");
                check(aNodes <= dNodes, "A* explores no more nodes than Dijkstra [" + label + "]");
            }
        }
    }

    // ==================================================================
    // Module 4 demo: same source/destination, different modes
    // ==================================================================

    private static void demoModeComparison(RoutePlanner planner) {
        int src = 12, dst = 1;
        section("DEMO 1: Same trip, different modes (" + name(planner, src) + " to " + name(planner, dst) + ")");

        PathResult shortest = null, balanced = null;
        for (RoutingMode mode : PRESET_MODES) {
            PathResult r = planner.findRoute(src, dst, mode);
            printRoute(mode.name(), r);
            if (mode == RoutingMode.SHORTEST) shortest = r;
            if (mode == RoutingMode.BALANCED) balanced = r;
        }

        System.out.println();
        System.out.printf("  BALANCED vs SHORTEST: %+.2f km distance, %+.1f min time, traffic %.1f -> %.1f%n",
                balanced.getTotalDistance() - shortest.getTotalDistance(),
                balanced.getTotalTime() - shortest.getTotalTime(),
                shortest.getAverageTrafficLevel(), balanced.getAverageTrafficLevel());
        check(!shortest.getNodeIds().equals(balanced.getNodeIds()), "BALANCED picks a different route from SHORTEST");
        check(shortest.getTotalDistance() <= balanced.getTotalDistance() + TOLERANCE, "SHORTEST really is the shortest");
        check(balanced.getTotalTime() < shortest.getTotalTime(), "BALANCED is faster here (avoids hostel traffic)");
    }

    // ==================================================================
    // Module 5 demo: preferences
    // ==================================================================

    private static void demoPreferences(RoutePlanner planner) {
        int src = 2, dst = 18;
        section("DEMO 2: User preferences (" + name(planner, src) + " to " + name(planner, dst) + ")");

        PathResult plain = planner.findRoute(src, dst, RoutingMode.SHORTEST);
        printRoute("SHORTEST, no limits", plain);

        RoutePreferences noBadPotholes = RoutePreferences.builder()
                .mode(RoutingMode.SHORTEST)
                .avoidPotholesAbove(7.0)
                .build();
        PathResult avoided = planner.findRoute(src, dst, noBadPotholes);
        printRoute("SHORTEST, potholes<=7", avoided);
        check(avoided.isFound() && avoided.getMaxPotholeSeverity() <= 7.0, "Pothole limit is respected on the route");
        check(plain.getMaxPotholeSeverity() > 7.0, "Without the limit, the route crosses a bad pothole road");

        RoutePreferences safetyFirst = RoutePreferences.builder()
                .customWeights(0.1, 0.0, 0.0, 0.3, 0.0, 0.6) // distance, time, potholes, quality, traffic, safety
                .build();
        PathResult safe = planner.findRoute(src, dst, safetyFirst);
        printRoute("CUSTOM safety-first", safe);
        check(safe.getAverageSafetyScore() >= plain.getAverageSafetyScore(), "Safety-first route is at least as safe");

        RoutePreferences avoidRoad = RoutePreferences.builder()
                .mode(RoutingMode.BALANCED)
                .avoidRoad("Central Spine Avenue")
                .build();
        PathResult detour = planner.findRoute(12, 1, avoidRoad);
        printRoute("BALANCED 12->1, no Spine", detour);
        boolean usesSpine = detour.getEdges().stream().anyMatch(e -> e.getRoadName().equals("Central Spine Avenue"));
        check(detour.isFound() && !usesSpine, "Avoided road name is never used");

        RoutePreferences impossible = RoutePreferences.builder()
                .mode(RoutingMode.BALANCED)
                .avoidPotholesAbove(5.0) // every road into K-Hostel has potholes > 5
                .build();
        PathResult none = planner.findRoute(1, 7, impossible);
        printRoute("BALANCED 1->7, potholes<=5", none);
        check(!none.isFound(), "Over-strict limits report 'no route' instead of breaking a limit");

        boolean threw = false;
        try {
            RoutePreferences.builder().mode(RoutingMode.CUSTOM).build();
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw, "CUSTOM mode without weights is rejected");
    }

    // ==================================================================
    // Module 6 demo: alternative routes
    // ==================================================================

    private static void demoAlternativeRoutes(RoutePlanner planner) {
        for (int[] trip : new int[][]{{1, 7}, {12, 1}}) {
            int src = trip[0], dst = trip[1];
            section("DEMO 3: Top 3 BALANCED routes (" + name(planner, src) + " to " + name(planner, dst) + ")");
            RoutePreferences prefs = RoutePreferences.forMode(RoutingMode.BALANCED);
            List<PathResult> routes = planner.findAlternativeRoutes(src, dst, prefs, 3);

            for (int i = 0; i < routes.size(); i++) {
                printRoute(i == 0 ? "Best route" : "Alternative " + i, routes.get(i));
            }

            PathResult best = planner.findRoute(src, dst, prefs);
            check(routes.size() == 3, "Three routes were produced");
            check(near(routes.get(0).getTotalCost(), best.getTotalCost()), "First route is the optimal one");
            boolean distinct = true, ordered = true;
            for (int i = 1; i < routes.size(); i++) {
                for (int j = 0; j < i; j++) {
                    if (routes.get(i).getNodeIds().equals(routes.get(j).getNodeIds())) distinct = false;
                }
                if (routes.get(i).getTotalCost() < routes.get(i - 1).getTotalCost() - TOLERANCE) ordered = false;
            }
            check(distinct, "All routes are different");
            check(ordered, "Routes are sorted by true cost");
        }
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private static RoadNetwork buildTinyGraph() {
        RoadNetwork g = new RoadNetwork();
        Node a = new Node(1, "A", 30.000, 76.000);
        Node b = new Node(2, "B", 30.000, 76.030);
        Node c = new Node(3, "C", 29.985, 76.010);
        Node d = new Node(4, "D", 29.980, 76.050);
        Node e = new Node(5, "E", 30.100, 76.100);
        g.addNode(a);
        g.addNode(b);
        g.addNode(c);
        g.addNode(d);
        g.addNode(e);
        g.addRoad(a, b, 4.0, "A-B");
        g.addRoad(a, c, 2.0, "A-C");
        g.addRoad(c, b, 1.0, "C-B");
        g.addRoad(b, d, 5.0, "B-D");
        g.addRoad(c, d, 8.0, "C-D");
        return g;
    }

    private static void printRoute(String label, PathResult r) {
        if (!r.isFound()) {
            System.out.printf("  %-24s : NO ROUTE (constraints block every path)%n", label);
            return;
        }
        System.out.printf("  %-24s : %s%n", label, r.getPathString());
        System.out.printf("  %-24s   %.2f km | %.1f min | max pothole %.1f | avg quality %.1f | "
                        + "avg traffic %.1f | avg safety %.1f | cost %.4f%n",
                "", r.getTotalDistance(), r.getTotalTime(), r.getMaxPotholeSeverity(),
                r.getAverageRoadQuality(), r.getAverageTrafficLevel(), r.getAverageSafetyScore(), r.getTotalCost());
    }

    private static String name(RoutePlanner planner, int id) {
        return planner.getNetwork().getNode(id).getName();
    }

    private static boolean near(double a, double b) {
        if (Double.isInfinite(a) || Double.isInfinite(b)) return a == b;
        return Math.abs(a - b) <= TOLERANCE * Math.max(1.0, Math.abs(a));
    }

    private static void check(boolean condition, String description) {
        if (condition) {
            passed++;
            System.out.println("    [PASS] " + description);
        } else {
            failed++;
            System.out.println("    [FAIL] " + description);
        }
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.println(title);
        System.out.println("--------------------------------------------------------------------------------------------------------");
    }

    private static void banner(String title) {
        System.out.println("========================================================================================================");
        System.out.println("  " + title);
        System.out.println("========================================================================================================");
    }
}
