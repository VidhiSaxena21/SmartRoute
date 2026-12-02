import algo.Dijkstra;
import algo.EdgeCostFunction;
import algo.PathResult;
import config.RoutePreferences;
import cost.CostCalculator;
import cost.PerSegmentCostCalculator;
import cost.RoutingMode;
import cost.Weights;
import data.ConditionSimulator;
import data.MapCsv;
import data.OsmLoader;
import data.SampleNetwork;
import eval.EvaluationRunner;
import eval.EvaluationRunner.AlgorithmReport;
import eval.EvaluationRunner.AlgorithmTrip;
import eval.EvaluationRunner.ModeReport;
import eval.EvaluationRunner.ModeSummary;
import eval.RouteComparator;
import eval.TripResult;
import explain.RouteExplanation.Verdict;
import model.Edge;
import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Demo and self-test for Module 8 (Comparative Evaluation).
 *
 * Run from the SmartRoute folder:
 *   javac -d out $(find src -name '*.java')
 *   java -cp out EvaluationDemo [osmFile] [samples] [repeats]
 *
 * Defaults: data/patiala.osm.gz, 300 sampled Patiala trips, 3 timing runs per trip.
 * Patiala is loaded from data/patiala_nodes.csv + data/patiala_roads.csv (built by
 * PatialaMapBuilder from the OSM file if they are missing).
 *
 * Runs SmartRoute vs shortest with BOTH cost formulas (the old per-segment one, kept in
 * PerSegmentCostCalculator, and the current per-km CostCalculator) on both maps, and ends
 * with a before/after table.
 *
 * Writes to results/: campus_<cost>_trips.csv / _summary.csv, patiala_algorithms.csv,
 * patiala_simulated_<cost>_trips.csv / _summary.csv  (<cost> = per-segment or per-km).
 * Every check prints PASS/FAIL; the program exits with status 1 if any check fails.
 */
public class EvaluationDemo {

    private static int passed = 0;
    private static int failed = 0;

    private static final Path RESULTS = Path.of("results");

    public static void main(String[] args) throws IOException {
        String osmFile = args.length > 0 ? args[0] : "data/patiala.osm.gz";
        int samples = args.length > 1 ? Integer.parseInt(args[1]) : 300;
        int repeats = args.length > 2 ? Integer.parseInt(args[2]) : 3;

        banner("SMARTROUTE - MODULE 8: COMPARATIVE EVALUATION");
        testPerKmCostCalculator();
        testOsmLoaderOnTinyMap();

        EvaluationRunner runner = new EvaluationRunner();
        evaluateCampus(runner);
        evaluatePatiala(runner, osmFile, samples, repeats);
        printDecisionTable();

        banner(String.format("RESULT: %d checks passed, %d failed", passed, failed));
        if (failed > 0) System.exit(1);
    }

    // ==================================================================
    // OSM loader test on a hand-made map
    // ==================================================================

    /**
     *   1 ----- 2 ----- 3        way A: 1-2-3, two-way (2 is only a bend)
     *   |               |        way B: 3 -> 4, one-way
     *   |               |        way C: 4-1, two-way
     *   4 ---------------        way D: 3-5, service road (skipped)
     *                            way E: 6-7, two-way, not connected (dropped)
     * Expected graph: intersections 1, 3, 4; edges 1<->3, 3->4, 4<->1 = 5 directed edges, 1 one-way.
     */
    private static void testOsmLoaderOnTinyMap() throws IOException {
        section("TEST 1: OSM loader on a hand-made map (bends, one-way, service road, cut-off road)");
        String xml = """
                <?xml version='1.0' encoding='UTF-8'?>
                <osm version="0.6">
                  <node id="1" lat="30.000" lon="76.000"/>
                  <node id="2" lat="30.000" lon="76.001"/>
                  <node id="3" lat="30.000" lon="76.002"/>
                  <node id="4" lat="29.999" lon="76.000"/>
                  <node id="5" lat="30.001" lon="76.002"/>
                  <node id="6" lat="30.010" lon="76.010"/>
                  <node id="7" lat="30.010" lon="76.011"/>
                  <way id="10"><nd ref="1"/><nd ref="2"/><nd ref="3"/><tag k="highway" v="residential"/><tag k="name" v="Top Road"/></way>
                  <way id="11"><nd ref="3"/><nd ref="4"/><tag k="highway" v="residential"/><tag k="oneway" v="yes"/><tag k="name" v="Diagonal"/></way>
                  <way id="12"><nd ref="4"/><nd ref="1"/><tag k="highway" v="tertiary"/><tag k="name" v="Side Road"/></way>
                  <way id="13"><nd ref="3"/><nd ref="5"/><tag k="highway" v="service"/></way>
                  <way id="14"><nd ref="6"/><nd ref="7"/><tag k="highway" v="residential"/></way>
                  <way id="15"><nd ref="1"/><nd ref="4"/><tag k="building" v="yes"/></way>
                </osm>
                """;
        Path tmp = Files.createTempFile("smartroute-tiny", ".osm");
        Files.writeString(tmp, xml, StandardCharsets.UTF_8);
        try {
            OsmLoader.Result result = OsmLoader.load(tmp);
            RoadNetwork net = result.network();
            System.out.println("  " + result.stats());

            check(net.getTotalNodes() == 3, "3 intersections kept (bend 2 merged, service road and cut-off road dropped)");
            check(net.getTotalEdges() == 5, "5 directed road segments (two-way roads count twice, one-way once)");
            check(result.stats().oneWayEdges() == 1, "1 one-way segment");
            check(result.stats().roadWaysSkipped() == 1, "1 road skipped (the service road)");

            Node n1 = byCoordinates(net, 30.000, 76.000);
            Node n3 = byCoordinates(net, 30.000, 76.002);
            Node n4 = byCoordinates(net, 29.999, 76.000);
            Edge top = findEdge(net, n1, n3);
            double expectedKm = haversine(30.0, 76.0, 30.0, 76.001) + haversine(30.0, 76.001, 30.0, 76.002);
            check(top != null && Math.abs(top.getDistance() - expectedKm) < 1e-9,
                    String.format("Top Road length includes the bend: %.4f km", expectedKm));
            check(findEdge(net, n3, n4) != null && findEdge(net, n4, n3) == null, "one-way Diagonal only goes 3 -> 4");
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ==================================================================
    // Per-km cost calculator test
    // ==================================================================

    /** The current (per-km) CostCalculator must agree with the old formula on a 0.5 km road and scale with length otherwise. */
    private static void testPerKmCostCalculator() {
        section("TEST 0: CostCalculator (per km, current) vs PerSegmentCostCalculator (old) on hand-made roads");
        Node a = new Node(1, "A", 30.0, 76.0);
        Node b = new Node(2, "B", 30.0, 76.01);
        RoadAttributes rough = new RoadAttributes(8.0, 3.0, 6.0, 4.0);
        Edge half = new Edge(a, b, 0.50, 30.0, "Reference road", rough);
        Edge quarter = new Edge(a, b, 0.25, 30.0, "Short road", rough);
        CostCalculator perKm = new CostCalculator();
        CostCalculator old = new PerSegmentCostCalculator();
        Weights balanced = Weights.forMode(RoutingMode.BALANCED);

        double o = old.calculateCost(half, balanced);
        double k = perKm.calculateCost(half, balanced);
        System.out.printf(Locale.ROOT, "  0.50 km rough road, BALANCED: old %.4f, per-km %.4f%n", o, k);
        check(Math.abs(o - k) < 1e-12, "a 0.5 km (reference length) road costs the same under both");

        CostCalculator.CostBreakdown oq = old.getCostBreakdown(quarter, balanced);
        CostCalculator.CostBreakdown kq = perKm.getCostBreakdown(quarter, balanced);
        double oConditions = oq.weightedPotholes() + oq.weightedQuality() + oq.weightedTraffic() + oq.weightedSafety();
        double kConditions = kq.weightedPotholes() + kq.weightedQuality() + kq.weightedTraffic() + kq.weightedSafety();
        System.out.printf(Locale.ROOT, "  0.25 km rough road, condition part: old %.4f, per-km %.4f%n", oConditions, kConditions);
        check(Math.abs(kConditions - oConditions / 2.0) < 1e-12,
                "half the length -> half the condition penalty (the old formula charges the full penalty anyway)");
        check(Math.abs(kq.weightedDistance() - oq.weightedDistance()) < 1e-12
                        && Math.abs(kq.weightedTime() - oq.weightedTime()) < 1e-12,
                "distance and time parts are identical in both");
        check(Math.abs(perKm.calculateCost(quarter, balanced) - kq.totalCost()) < 1e-12,
                "cost equals its own breakdown total (explanations stay consistent)");
        check(perKm.calculateCost(quarter, Weights.forMode(RoutingMode.SHORTEST)) == 0.25,
                "SHORTEST still costs plain km");
        Weights fastest = Weights.forMode(RoutingMode.FASTEST);
        check(fastest.getTrafficWeight() == 0.0 && Math.abs(fastest.getTravelTimeWeight() - 0.9) < 1e-12,
                "FASTEST weights: time 0.9, distance 0.1, no separate traffic weight (time already includes traffic)");
        perKm.setMaxPotholeThreshold(7.0);
        check(Double.isInfinite(perKm.calculateCost(quarter, balanced)), "pothole hard limit still blocks the road");
    }

    // ==================================================================
    // Part A: campus
    // ==================================================================

    private static void evaluateCampus(EvaluationRunner runner) throws IOException {
        section("PART A: Campus - SmartRoute vs plain shortest path (all 380 trips per setting), both cost functions");
        RoadNetwork campus = SampleNetwork.createCampusNetwork();
        List<EvaluationRunner.Setting> settings = EvaluationRunner.defaultSettings();
        int pairs = campus.getTotalNodes() * (campus.getTotalNodes() - 1);

        List<ModeReport> reports = new java.util.ArrayList<>();
        for (EvaluationRunner.CostModel model : EvaluationRunner.bothCostModels()) {
            ModeReport report = runner.runCampus(campus, settings, model);
            reports.add(report);
            System.out.println();
            System.out.println("  >> Cost function: " + model.description());
            System.out.print(EvaluationRunner.formatModeSummary(report));
            System.out.println("  For the report:");
            for (String line : EvaluationRunner.modeHeadlines(report, "[Campus, " + model.id() + "] ")) {
                System.out.println("    - " + line);
            }
            writeAndCheckModeReport(report, "campus_" + model.id(), settings.size() * pairs, true);
        }

        System.out.println();
        System.out.println("  Campus: both cost functions side by side (change vs plain shortest, all trips):");
        System.out.print(EvaluationRunner.formatCostModelComparison(reports));
        CAMPUS_REPORTS.clear();
        CAMPUS_REPORTS.addAll(reports);

        System.out.println();
        System.out.println("  Side-by-side example (what the UI will show):");
        RouteComparator comparator = new RouteComparator(campus);
        for (String line : comparator.sideBySide(12, 1, RoutePreferences.forMode(RoutingMode.BALANCED)).split("\\R")) {
            System.out.println("    " + line);
        }
        ModeSummary balanced = summary(reports.get(reports.size() - 1), "BALANCED");
        check(balanced.changed() > 0 && !Double.isNaN(balanced.exposureChangePctChanged()),
                "BALANCED changes some campus routes and has defined changed-trip figures");
    }

    private static final List<ModeReport> CAMPUS_REPORTS = new java.util.ArrayList<>();
    private static final List<ModeReport> PATIALA_REPORTS = new java.util.ArrayList<>();

    /** Writes the two CSVs for one report and runs the checks every report must pass. */
    private static void writeAndCheckModeReport(ModeReport report, String fileStem, int expectedTrips,
                                                boolean allReachableWithoutLimits) throws IOException {
        Path tripsCsv = RESULTS.resolve(fileStem + "_trips.csv");
        Path summaryCsv = RESULTS.resolve(fileStem + "_summary.csv");
        EvaluationRunner.writeModeTrips(report, tripsCsv);
        EvaluationRunner.writeModeSummary(report, summaryCsv);
        System.out.println("  Wrote " + tripsCsv + " and " + summaryCsv);

        String tag = "[" + fileStem + "] ";
        check(report.trips().size() == expectedTrips, tag + "evaluated " + report.trips().size() + " trip/setting rows");
        for (ModeSummary m : report.summaries()) {
            check(m.shortestBeatenOnDistance() == 0, tag + m.setting() + ": never shorter than the shortest route");
            check(m.aStarMismatches() == 0, tag + m.setting() + ": A* cost equals Dijkstra cost on every trip");
            long sameVerdicts = EvaluationRunner.countVerdict(report, m.setting(), Verdict.SAME_AS_SHORTEST);
            check(sameVerdicts == m.reachable() - m.changed(), tag + m.setting() + ": Module 7 verdicts agree with which routes changed");
            if (allReachableWithoutLimits && !m.setting().contains("potholes")) {
                check(m.unreachable() == 0, tag + m.setting() + ": every trip reachable without limits");
            }
        }
        boolean limitRespected = true;
        for (TripResult t : report.trips()) {
            if (t.setting().contains("potholes") && t.found() && t.chosen().getMaxPothole() > 7.0) limitRespected = false;
        }
        check(limitRespected, tag + "with the pothole limit, no chosen route has a pothole above 7");
        check(lines(tripsCsv) == 1 + report.trips().size(), tag + "trips CSV has one row per trip (+ header)");
        check(!Files.readString(summaryCsv).contains("NaN"), tag + "no NaN in the summary CSV");
    }

    // ==================================================================
    // Parts B and C: Patiala
    // ==================================================================

    /**
     * Loads Patiala from data/patiala_nodes.csv + data/patiala_roads.csv (real layout,
     * simulated conditions). If the CSVs are missing but the OSM file exists, builds them first.
     * Returns null if neither is available.
     */
    private static RoadNetwork loadPatiala(String osmFile) throws IOException {
        Path osm = Path.of(osmFile);
        boolean haveCsv = Files.exists(PatialaMapBuilder.NODES) && Files.exists(PatialaMapBuilder.ROADS);
        if (!haveCsv && !Files.exists(osm)) {
            System.out.println("  Skipped: neither " + PatialaMapBuilder.ROADS + " nor " + osm + " was found.");
            System.out.println("  Download the map with the BBBike link in the README, save it as data/patiala.osm.gz,");
            System.out.println("  then run: java -cp out PatialaMapBuilder");
            return null;
        }
        if (!haveCsv) {
            System.out.println("  " + PatialaMapBuilder.ROADS + " not found, building it from " + osm + " ...");
            OsmLoader.Result loaded = OsmLoader.load(osm);
            ConditionSimulator.Summary sim = ConditionSimulator.apply(loaded.network(), loaded.roadTags());
            PatialaMapBuilder.build(loaded.network(), sim, PatialaMapBuilder.NODES, PatialaMapBuilder.ROADS);
        }
        long start = System.nanoTime();
        RoadNetwork network = MapCsv.load(PatialaMapBuilder.NODES, PatialaMapBuilder.ROADS);
        System.out.printf(Locale.ROOT, "  Loaded %s in %.1f s: %,d intersections, %,d directed road segments%n",
                PatialaMapBuilder.ROADS, (System.nanoTime() - start) / 1e9, network.getTotalNodes(), network.getTotalEdges());
        return network;
    }

    /** Checks that the CSV map is exactly the OSM map plus the seeded simulation. */
    private static void checkPatialaMapFiles(RoadNetwork fromCsv, String osmFile) throws IOException {
        section("TEST 2: Patiala map files (real OSM layout + simulated conditions)");
        Path osm = Path.of(osmFile);
        if (!Files.exists(osm)) {
            System.out.println("  " + osm + " not found; skipping the comparison with the original OSM data.");
            return;
        }
        OsmLoader.Result fresh = OsmLoader.load(osm);
        ConditionSimulator.Summary sim = ConditionSimulator.apply(fresh.network(), fresh.roadTags());
        System.out.println("  " + sim);
        OsmLoader.Result again = OsmLoader.load(osm);
        ConditionSimulator.apply(again.network(), again.roadTags());

        check(fromCsv.getTotalNodes() == fresh.network().getTotalNodes()
                        && fromCsv.getTotalEdges() == fresh.network().getTotalEdges(),
                "CSV map has the same intersections and road segments as the OSM map");

        boolean sameAsSimulation = true;
        boolean deterministic = true;
        boolean inRange = true;
        for (Node n : fresh.network().getAllNodes()) {
            List<Edge> a = fresh.network().getNeighbors(n.getId());
            List<Edge> b = again.network().getNeighbors(n.getId());
            List<Edge> c = fromCsv.getNeighbors(n.getId());
            if (a.size() != b.size() || a.size() != c.size()) {
                sameAsSimulation = false;
                continue;
            }
            for (int i = 0; i < a.size(); i++) {
                Edge e = a.get(i);
                if (!sameConditions(e, b.get(i))) deterministic = false;
                if (!sameConditions(e, c.get(i)) || Math.abs(e.getDistance() - c.get(i).getDistance()) > 1e-6
                        || e.getDestination().getId() != c.get(i).getDestination().getId()) {
                    sameAsSimulation = false;
                }
                for (double v : new double[]{e.getPotholeSeverity(), e.getRoadQuality(), e.getTrafficLevel(), e.getSafetyScore()}) {
                    if (v < 0.0 || v > 10.0) inRange = false;
                }
            }
        }
        check(deterministic, "same seed gives exactly the same simulated conditions on every run");
        check(sameAsSimulation, "every road in the CSV matches the OSM road + seeded simulation");
        check(inRange, "every condition value is within 0-10");
        check(sim.severePotholeRoads() > 0 && sim.roadsInDamageZones() > 0, "simulation created severe roads and damage zones");
        check(Files.readString(PatialaMapBuilder.ROADS).startsWith("# Patiala road network")
                        && Files.readString(PatialaMapBuilder.ROADS).contains("SIMULATED"),
                "patiala_roads.csv is labelled as simulated conditions");
    }

    private static boolean sameConditions(Edge a, Edge b) {
        return a.getPotholeSeverity() == b.getPotholeSeverity() && a.getRoadQuality() == b.getRoadQuality()
                && a.getTrafficLevel() == b.getTrafficLevel() && a.getSafetyScore() == b.getSafetyScore();
    }

    private static void evaluatePatiala(EvaluationRunner runner, String osmFile, int samples, int repeats)
            throws IOException {
        section("PATIALA: real road layout from OpenStreetMap");
        RoadNetwork patiala = loadPatiala(osmFile);
        if (patiala == null) return;
        checkPatialaMapFiles(patiala, osmFile);
        evaluatePatialaAlgorithms(runner, patiala, samples, repeats);
        evaluatePatialaModes(runner, patiala, samples);
    }

    private static void evaluatePatialaAlgorithms(EvaluationRunner runner, RoadNetwork patiala, int samples, int repeats)
            throws IOException {
        section("PART B: Dijkstra vs A* on Patiala (plain distance; road conditions not used)");
        System.out.printf("  Running %d random trips x 2 algorithms x %d runs...%n", samples, repeats);
        long start = System.nanoTime();
        AlgorithmReport report = runner.runAlgorithmComparison(patiala, "Patiala", samples, repeats, 42L);
        System.out.printf("  Done in %.1f s%n%n", (System.nanoTime() - start) / 1e9);

        System.out.print(EvaluationRunner.formatAlgorithmSummary(report));
        System.out.println();
        System.out.println("  For the report:");
        for (String line : EvaluationRunner.algorithmHeadlines(report)) System.out.println("    - " + line);

        Path csv = RESULTS.resolve("patiala_algorithms.csv");
        EvaluationRunner.writeAlgorithmTrips(report, csv);
        System.out.println("  Wrote " + csv);
        System.out.println();

        int notFound = 0;
        int aStarMore = 0;
        int detourBelowStraight = 0;
        for (AlgorithmTrip t : report.trips()) {
            if (Double.isNaN(t.routeKm())) notFound++;
            else if (t.routeKm() + 1e-9 < t.straightLineKm()) detourBelowStraight++;
            if (t.aStarNodes() > t.dijkstraNodes()) aStarMore++;
        }
        check(patiala.getTotalNodes() > 10_000, String.format("Patiala graph is large (%,d intersections)", patiala.getTotalNodes()));
        check(notFound == 0, "every sampled trip has a route (largest connected network kept)");
        check(report.summaries().get(0).mismatches() == 0, "A* distance equals Dijkstra distance on every trip");
        check(detourBelowStraight == 0, "no road route is shorter than the straight line (distances are consistent)");
        check(report.summaries().get(0).avgAStarNodes() < report.summaries().get(0).avgDijkstraNodes(),
                "A* explores fewer nodes than Dijkstra on average");
        System.out.printf("    (A* explored more nodes than Dijkstra on %d of %d trips)%n", aStarMore, report.trips().size());
        check(lines(csv) == 1 + samples, "patiala_algorithms.csv has one row per trip (+ header)");

        AlgorithmTrip first = report.trips().get(0);
        PathResult route = new Dijkstra().findPath(patiala, first.sourceId(), first.destinationId(),
                EdgeCostFunction.distanceOnly());
        boolean connected = true;
        for (int i = 1; i < route.getEdges().size(); i++) {
            if (route.getEdges().get(i - 1).getDestination().getId() != route.getEdges().get(i).getSource().getId()) {
                connected = false;
            }
        }
        check(connected && route.isFound(), String.format("sample route is a connected chain of %d road segments (%.2f km)",
                route.getSegmentCount(), route.getTotalDistance()));
    }

    private static void evaluatePatialaModes(EvaluationRunner runner, RoadNetwork patiala, int samples) throws IOException {
        section("PART C: SmartRoute vs plain shortest path on Patiala (SIMULATED road conditions), both cost functions");
        List<EvaluationRunner.Setting> settings = EvaluationRunner.defaultSettings();
        System.out.println("  NOTE: real Patiala road layout, SIMULATED road conditions (see data/patiala_roads.csv).");

        List<ModeReport> reports = new java.util.ArrayList<>();
        for (EvaluationRunner.CostModel model : EvaluationRunner.bothCostModels()) {
            System.out.printf("%n  >> Cost function: %s%n  Running %d random trips x %d settings...%n",
                    model.description(), samples, settings.size());
            long start = System.nanoTime();
            ModeReport report = runner.runSampledTrips(patiala, settings, samples, 7L, model);
            System.out.printf("  Done in %.1f s%n", (System.nanoTime() - start) / 1e9);
            reports.add(report);
            System.out.print(EvaluationRunner.formatModeSummary(report));
            System.out.println("  For the report:");
            for (String line : EvaluationRunner.modeHeadlines(report,
                    "[Patiala, simulated road conditions, " + model.id() + "] ")) {
                System.out.println("    - " + line);
            }
            writeAndCheckModeReport(report, "patiala_simulated_" + model.id(), settings.size() * samples, false);
        }
        System.out.println();
        System.out.println("  Patiala: both cost functions side by side (change vs plain shortest, all trips):");
        System.out.print(EvaluationRunner.formatCostModelComparison(reports));
        PATIALA_REPORTS.clear();
        PATIALA_REPORTS.addAll(reports);
    }

    /** Final table: both cost functions on both maps, to decide which one the project keeps. */
    private static void printDecisionTable() {
        if (CAMPUS_REPORTS.isEmpty()) return;
        section("BEFORE / AFTER: old per-segment cost formula vs current per-km CostCalculator");
        System.out.println("  Change vs plain shortest path, summed over all evaluated trips (negative = less).");
        System.out.println();
        System.out.println("  CAMPUS (real conditions data, all 380 trips):");
        System.out.print(EvaluationRunner.formatCostModelComparison(CAMPUS_REPORTS));
        if (!PATIALA_REPORTS.isEmpty()) {
            System.out.println();
            System.out.println("  PATIALA (real layout, SIMULATED conditions, 300 random trips):");
            System.out.print(EvaluationRunner.formatCostModelComparison(PATIALA_REPORTS));
        }
        System.out.println();
        System.out.println("  per-segment = old formula (condition penalties once per road segment)");
        System.out.println("  per-km      = current CostCalculator (condition penalties per km of road)");
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private static ModeSummary summary(ModeReport report, String setting) {
        return report.summaries().stream().filter(m -> m.setting().equals(setting)).findFirst().orElseThrow();
    }

    private static Node byCoordinates(RoadNetwork net, double lat, double lon) {
        for (Node n : net.getAllNodes()) {
            if (Math.abs(n.getLatitude() - lat) < 1e-9 && Math.abs(n.getLongitude() - lon) < 1e-9) return n;
        }
        return null;
    }

    private static Edge findEdge(RoadNetwork net, Node from, Node to) {
        if (from == null || to == null) return null;
        for (Edge e : net.getNeighbors(from.getId())) {
            if (e.getDestination().getId() == to.getId()) return e;
        }
        return null;
    }

    private static double haversine(double lat1, double lon1, double lat2, double lon2) {
        return new Node(-1, "a", lat1, lon1).distanceTo(new Node(-2, "b", lat2, lon2));
    }

    private static long lines(Path file) throws IOException {
        try (var stream = Files.lines(file, StandardCharsets.UTF_8)) {
            return stream.count();
        }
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
