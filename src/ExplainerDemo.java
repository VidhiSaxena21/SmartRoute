import algo.PathResult;
import config.RoutePreferences;
import cost.RoutingMode;
import data.SampleNetwork;
import explain.RouteExplainer;
import explain.RouteExplanation;
import explain.RouteExplanation.Verdict;
import explain.RouteMetrics;
import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;
import routing.RoutePlanner;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Demo and self-test for Module 7 (Explanation Engine).
 *
 * Run:
 *   javac -d out $(find src -name '*.java')
 *   java -cp out ExplainerDemo
 *
 * Every check prints PASS/FAIL; the program exits with status 1 if any check fails.
 */
public class ExplainerDemo {

    private static int passed = 0;
    private static int failed = 0;

    private static final RouteExplainer EXPLAINER = new RouteExplainer();

    public static void main(String[] args) {
        banner("SMARTROUTE - MODULE 7: EXPLANATION ENGINE");

        testHandCalculatedExplanation();
        testZeroPotholeBaseline();
        testEdgeCases();

        RoadNetwork campus = SampleNetwork.createCampusNetwork();
        RoutePlanner planner = new RoutePlanner(campus);
        demoModes(planner);
        demoLimits(planner);
        demoAlternatives(planner);
        testAllPairs(planner, campus);

        banner(String.format("RESULT: %d checks passed, %d failed", passed, failed));
        if (failed > 0) System.exit(1);
    }

    // ==================================================================
    // Tests on tiny graphs with known answers
    // ==================================================================

    /**
     * A --1.0 km, potholes 8, quality 3-- B        (short but rough)
     * A --0.6-- C --0.6-- B, potholes 1, quality 9  (longer but smooth)
     *
     * SMOOTHEST must take A-C-B. Expected numbers:
     *   distance 1.20 vs 1.00 km  -> 0.20 km (20%) longer
     *   exposure 1.0*1.2 = 1.20 vs 8.0*1.0 = 8.00 -> 85% lower
     */
    private static void testHandCalculatedExplanation() {
        section("TEST 1: Hand-calculated explanation (rough short road vs smooth detour)");
        RoadNetwork net = new RoadNetwork();
        Node a = node(net, 1, "A"), b = node(net, 2, "B"), c = node(net, 3, "C");
        net.addRoad(a, b, 1.0, 30.0, "Rough Lane", new RoadAttributes(8.0, 3.0, 2.0, 6.0));
        net.addRoad(a, c, 0.6, 30.0, "Smooth Road", new RoadAttributes(1.0, 9.0, 2.0, 9.0));
        net.addRoad(c, b, 0.6, 30.0, "Smooth Road", new RoadAttributes(1.0, 9.0, 2.0, 9.0));

        RoutePlanner planner = new RoutePlanner(net);
        RoutePreferences prefs = RoutePreferences.forMode(RoutingMode.SMOOTHEST);
        PathResult chosen = planner.findRoute(1, 2, prefs);
        PathResult shortest = planner.findShortestRoute(1, 2);
        RouteExplanation e = EXPLAINER.explain(chosen, shortest, prefs);
        print(e);

        check(chosen.getNodeIds().equals(List.of(1, 3, 2)), "SMOOTHEST takes the smooth detour A -> C -> B");
        check(e.getVerdict() == Verdict.TRADE_OFF, "verdict is TRADE_OFF (longer but smoother)");
        check(e.getHeadline().contains("0.20 km (20%) longer"), "headline states 0.20 km (20%) longer");
        check(e.getHeadline().contains("85% lower pothole exposure"), "headline states 85% lower pothole exposure");
        check(approx(e.getPotholeExposureChangePercent(), -85.0), "exposure change is -85%");
        check(approx(e.getDistanceDeltaKm(), 0.20), "distance delta is +0.20 km");
        check(e.getReasons().stream().anyMatch(r -> r.contains("Avoids Rough Lane")), "reason names the avoided Rough Lane");
        check(e.getReasons().stream().anyMatch(r -> r.contains("biggest savings")), "reason names the cost drivers");
        check(e.getSimpleSummary().get(0).contains("far fewer potholes"), "simple view says far fewer potholes");
        check(e.getSimpleSummary().get(1).equals("Only 200 m longer than the direct route"),
                "simple view says Only 200 m longer than the direct route");
        check(e.getSimpleSummary().get(2).equals("Avoids bad potholes on Rough Lane"),
                "simple view says why: Avoids bad potholes on Rough Lane");
        check(e.getTags().contains("+200 m") && e.getTags().contains("Fewer potholes"), "tags include +200 m and Fewer potholes");
        check(simpleIsSimple(e), "simple view has no %, /10 or jargon");
    }

    /**
     * Shortest road has zero potholes, the chosen one has some.
     * The percentage would be infinite, so the explainer must not print NaN/Infinity.
     */
    private static void testZeroPotholeBaseline() {
        section("TEST 2: Baseline with zero potholes (no divide-by-zero)");
        RoadNetwork net = new RoadNetwork();
        Node a = node(net, 1, "A"), b = node(net, 2, "B"), c = node(net, 3, "C");
        net.addRoad(a, b, 1.0, 30.0, "Jammed Street", new RoadAttributes(0.0, 9.0, 9.5, 9.0));
        net.addRoad(a, c, 0.6, 30.0, "Bumpy Bypass", new RoadAttributes(3.0, 8.0, 0.5, 9.0));
        net.addRoad(c, b, 0.6, 30.0, "Bumpy Bypass", new RoadAttributes(3.0, 8.0, 0.5, 9.0));

        RoutePlanner planner = new RoutePlanner(net);
        RoutePreferences trafficOnly = RoutePreferences.builder().customWeights(0, 0, 0, 0, 1, 0).build();
        PathResult chosen = planner.findRoute(1, 2, trafficOnly);
        PathResult shortest = planner.findShortestRoute(1, 2);
        RouteExplanation e = EXPLAINER.explain(chosen, shortest, trafficOnly);
        print(e);

        check(chosen.getNodeIds().equals(List.of(1, 3, 2)), "traffic-only weights take the bypass");
        check(Double.isNaN(e.getPotholeExposureChangePercent()), "exposure % is NaN (undefined), not infinite");
        check(e.getHeadline().contains("some pothole exposure"), "headline says it adds some pothole exposure");
        check(cleanText(e), "no NaN/Infinity in the text");
    }

    private static void testEdgeCases() {
        section("TEST 3: Edge cases (same place, unreachable, limits block everything, bad input)");
        RoadNetwork net = new RoadNetwork();
        Node a = node(net, 1, "A"), b = node(net, 2, "B");
        node(net, 3, "Island");
        net.addRoad(a, b, 0.5, 30.0, "Only Road", new RoadAttributes(8.0, 5.0, 2.0, 8.0));
        RoutePlanner planner = new RoutePlanner(net);

        // Same place
        RouteExplanation same = EXPLAINER.explain(planner.findRoute(1, 1, RoutingMode.BALANCED),
                planner.findShortestRoute(1, 1));
        System.out.println("  " + same);
        check(same.getVerdict() == Verdict.SAME_PLACE, "source = destination gives SAME_PLACE");
        check(same.getSimpleText().equals("You're already here"), "simple view: You're already here");

        // Unreachable island
        RouteExplanation island = EXPLAINER.explain(planner.findRoute(1, 3, RoutingMode.BALANCED),
                planner.findShortestRoute(1, 3));
        System.out.println("  " + island);
        check(island.getVerdict() == Verdict.NO_ROUTE, "unreachable node gives NO_ROUTE");
        check(island.getNotes().stream().anyMatch(n -> n.contains("not connected")), "says the places are not connected");

        // Limits block the only road
        RoutePreferences strict = RoutePreferences.builder().mode(RoutingMode.BALANCED).avoidPotholesAbove(5).build();
        RouteExplanation blocked = EXPLAINER.explain(planner.findRoute(1, 2, strict),
                planner.findShortestRoute(1, 2), strict);
        print(blocked);
        check(blocked.getVerdict() == Verdict.NO_ROUTE, "limits blocking every road gives NO_ROUTE");
        check(blocked.getNotes().stream().anyMatch(n -> n.contains("exists without your limits")),
                "tells the user their limits are the cause");
        check(blocked.getNotes().stream().anyMatch(n -> n.contains("Only Road")), "names the blocked road");
        check(blocked.getSimpleSummary().get(1).startsWith("Your limits block every road"),
                "simple view tells the driver the limits block every road");

        // Mismatched trips
        boolean threw = false;
        try {
            EXPLAINER.explain(planner.findShortestRoute(1, 2), planner.findShortestRoute(2, 1));
        } catch (IllegalArgumentException ex) {
            threw = true;
        }
        check(threw, "comparing routes of different trips is rejected");
    }

    // ==================================================================
    // Campus demos
    // ==================================================================

    private static void demoModes(RoutePlanner planner) {
        section("DEMO 1: M-Hostel Junction to Main Gate (East), every mode");
        PathResult shortest = planner.findShortestRoute(12, 1);
        for (RoutingMode mode : new RoutingMode[]{RoutingMode.SHORTEST, RoutingMode.FASTEST,
                RoutingMode.SMOOTHEST, RoutingMode.BALANCED}) {
            RoutePreferences prefs = RoutePreferences.forMode(mode);
            RouteExplanation e = EXPLAINER.explain(planner.findRoute(12, 1, prefs), shortest, prefs);
            System.out.println("  >> " + mode);
            print(e);
            if (mode == RoutingMode.SHORTEST) {
                check(e.getVerdict() == Verdict.SAME_AS_SHORTEST, "SHORTEST mode is explained as SAME_AS_SHORTEST");
                check(e.getSimpleSummary().get(0).equals("This is already the best route"),
                        "simple view: This is already the best route");
            }
            if (mode == RoutingMode.BALANCED) {
                check(e.getVerdict() != Verdict.SAME_AS_SHORTEST, "BALANCED explains a different route");
                check(e.getHeadline().contains("longer") && e.getHeadline().contains("faster"),
                        "BALANCED headline mentions the extra distance and the time saved");
                check(e.getReasons().stream().anyMatch(r -> r.startsWith("Avoids")),
                        "BALANCED names the hostel roads it avoids");
                check(e.getSimpleSummary().get(0).startsWith("7 min faster"), "simple view leads with 7 min faster");
                check(e.getSimpleSummary().get(1).equals("Only 240 m longer than the direct route"),
                        "simple view: Only 240 m longer than the direct route");
            }
        }
    }

    private static void demoLimits(RoutePlanner planner) {
        section("DEMO 2: Library Roundabout to Guest House & SBOP Lawns, avoid potholes > 7");
        RoutePreferences prefs = RoutePreferences.builder().mode(RoutingMode.SHORTEST).avoidPotholesAbove(7).build();
        PathResult shortest = planner.findShortestRoute(2, 18);
        RouteExplanation e = EXPLAINER.explain(planner.findRoute(2, 18, prefs), shortest, prefs);
        print(e);
        check(e.getNotes().stream().anyMatch(n -> n.startsWith("Your limits")), "lists the active limits");
        check(e.getNotes().stream().anyMatch(n -> n.startsWith("Shortest route not allowed")),
                "names the shortest-route road the limit excluded");
        check(e.getChosenMetrics().getMaxPothole() <= 7.0, "chosen route really has no pothole above 7");
    }

    private static void demoAlternatives(RoutePlanner planner) {
        section("DEMO 3: Alternatives, M-Hostel Junction to Main Gate (East), BALANCED");
        RoutePreferences prefs = RoutePreferences.forMode(RoutingMode.BALANCED);
        List<PathResult> routes = planner.findAlternativeRoutes(12, 1, prefs, 3);
        System.out.println("  Best: " + routes.get(0).getPathString());
        for (int i = 1; i < routes.size(); i++) {
            RouteExplanation e = EXPLAINER.explainAlternative(routes.get(i), routes.get(0), i + 1);
            System.out.println("  Route " + (i + 1) + ": " + routes.get(i).getPathString());
            print(e);
            check(e.getHeadline().startsWith("Route " + (i + 1)), "alternative headline is labelled Route " + (i + 1));
            check(e.getNotes().stream().anyMatch(n -> n.startsWith("Shares")), "states the overlap with the best route");
        }
        check(routes.size() >= 2, "at least one alternative exists for this trip");
    }

    /** Every campus pair in every mode: no crashes, no NaN text, verdicts consistent with the routes. */
    private static void testAllPairs(RoutePlanner planner, RoadNetwork campus) {
        section("TEST 4: All campus pairs x all modes (incl. CUSTOM and limits)");
        List<RoutePreferences> settings = List.of(
                RoutePreferences.forMode(RoutingMode.SHORTEST),
                RoutePreferences.forMode(RoutingMode.FASTEST),
                RoutePreferences.forMode(RoutingMode.SMOOTHEST),
                RoutePreferences.forMode(RoutingMode.BALANCED),
                RoutePreferences.builder().customWeights(0.3, 0.1, 0.4, 0.1, 0.05, 0.05).build(),
                RoutePreferences.builder().mode(RoutingMode.BALANCED).avoidPotholesAbove(7).build());

        Map<Verdict, Integer> counts = new EnumMap<>(Verdict.class);
        int explained = 0, crashes = 0, dirty = 0, inconsistent = 0, notSimple = 0;
        for (RoutePreferences prefs : settings) {
            for (Node s : campus.getAllNodes()) {
                for (Node d : campus.getAllNodes()) {
                    try {
                        PathResult chosen = planner.findRoute(s.getId(), d.getId(), prefs);
                        PathResult shortest = planner.findShortestRoute(s.getId(), d.getId());
                        RouteExplanation e = EXPLAINER.explain(chosen, shortest, prefs);
                        explained++;
                        counts.merge(e.getVerdict(), 1, Integer::sum);
                        if (!cleanText(e) || e.getHeadline().isBlank()) dirty++;
                        if (!simpleIsSimple(e)) {
                            notSimple++;
                            if (notSimple <= 3) System.out.println("    not simple: " + e.getSimpleSummary());
                        }
                        boolean samePath = chosen.isFound() && chosen.getNodeIds().equals(shortest.getNodeIds());
                        boolean sameVerdict = e.getVerdict() == Verdict.SAME_AS_SHORTEST
                                || e.getVerdict() == Verdict.SAME_PLACE;
                        if (samePath != sameVerdict) inconsistent++;
                    } catch (RuntimeException ex) {
                        crashes++;
                        System.out.println("    crash " + s.getId() + "->" + d.getId() + ": " + ex);
                    }
                }
            }
        }
        System.out.println("  Explanations generated: " + explained);
        System.out.println("  Verdicts: " + counts);
        check(crashes == 0, "no exceptions across all pairs");
        check(dirty == 0, "no NaN/Infinity or empty headlines");
        check(notSimple == 0, "every simple view is 1-3 lines with no %, /10 or jargon");
        check(inconsistent == 0, "SAME_AS_SHORTEST is reported exactly when the route equals the shortest");
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private static Node node(RoadNetwork net, int id, String name) {
        Node n = new Node(id, name, 30.35 + id * 0.001, 76.36 + id * 0.001);
        net.addNode(n);
        return n;
    }

    private static boolean cleanText(RouteExplanation e) {
        String all = e.format() + e.getSimpleText() + e.getTags();
        return !all.contains("NaN") && !all.contains("Infinity");
    }

    /** The driver view must be short and free of numbers-heavy jargon. */
    private static boolean simpleIsSimple(RouteExplanation e) {
        if (e.getSimpleSummary().isEmpty() || e.getSimpleSummary().size() > 3) return false;
        String text = (e.getSimpleText() + e.getTags()).toLowerCase();
        return !text.contains("%") && !text.contains("/10") && !text.contains("exposure")
                && !text.contains("score") && !text.contains("severity");
    }

    private static boolean approx(double actual, double expected) {
        return Math.abs(actual - expected) < 0.01;
    }

    /** Prints what the driver sees first (simple view), then the "Show details" text. */
    private static void print(RouteExplanation e) {
        System.out.println("    SIMPLE VIEW:");
        for (String line : e.getSimpleSummary()) {
            System.out.println("      | " + line);
        }
        if (!e.getTags().isEmpty()) System.out.println("      tags: " + e.getTags());
        System.out.println("    DETAILS:");
        for (String line : e.format().split("\\R")) {
            System.out.println("      " + line);
        }
        RouteMetrics m = e.getChosenMetrics();
        if (m != null && m.isFound()) System.out.println("      [" + m + "]");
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

    private static void banner(String title) {
        String line = "=".repeat(100);
        System.out.println(line + System.lineSeparator() + "  " + title + System.lineSeparator() + line);
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("-".repeat(100));
        System.out.println(title);
        System.out.println("-".repeat(100));
    }
}
