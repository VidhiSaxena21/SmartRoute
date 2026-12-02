package eval;

import algo.AStar;
import algo.Dijkstra;
import algo.EdgeCostFunction;
import algo.PathFinder;
import algo.PathResult;
import config.RoutePreferences;
import cost.CostCalculator;
import cost.PerSegmentCostCalculator;
import cost.RoutingMode;
import explain.RouteExplanation.Verdict;
import model.Edge;
import model.Node;
import model.RoadNetwork;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.function.Predicate;

/**
 * Comparative Evaluation (Module 8).
 *
 * Part A - SmartRoute vs plain shortest path (campus: every trip; big maps: a fixed random sample):
 *   Runs every source -> destination pair on the campus map under each setting
 *   (FASTEST, SMOOTHEST, BALANCED, BALANCED + avoid potholes > 7) and compares the
 *   chosen route with the shortest route: distance, time, pothole exposure, severe
 *   pothole roads, quality, safety, and Dijkstra vs A* nodes explored.
 *
 *   Totals are "sum over trips" ratios, e.g. pothole exposure change =
 *   (sum of chosen exposure - sum of shortest exposure) / sum of shortest exposure.
 *   This avoids dividing by zero on trips whose shortest route has no potholes and
 *   weights long trips more than short ones, like real driving.
 *   Every figure is reported over ALL trips and over only the trips where the route
 *   CHANGED, because trips where SmartRoute agrees with shortest dilute the effect.
 *
 * Part B - Dijkstra vs A* on a real city map (Patiala, from OpenStreetMap):
 *   Picks a fixed random sample of trips (same seed = same trips every run), runs both
 *   algorithms with plain distance cost, checks they return the same distance, and
 *   compares nodes explored (the main measure) and runtime (median of repeats).
 *
 * Results are written as CSV files to the results/ folder.
 */
public class EvaluationRunner {

    // ==================================================================
    // Settings
    // ==================================================================

    /** A named routing setting to evaluate against the shortest route. */
    public record Setting(String label, RoutePreferences preferences) {
    }

    /** FASTEST, SMOOTHEST, BALANCED, and BALANCED with "avoid potholes > 7". */
    public static List<Setting> defaultSettings() {
        return List.of(
                new Setting("FASTEST", RoutePreferences.forMode(RoutingMode.FASTEST)),
                new Setting("SMOOTHEST", RoutePreferences.forMode(RoutingMode.SMOOTHEST)),
                new Setting("BALANCED", RoutePreferences.forMode(RoutingMode.BALANCED)),
                new Setting("BALANCED + potholes<=7",
                        RoutePreferences.builder().mode(RoutingMode.BALANCED).avoidPotholesAbove(7).build()));
    }

    // ==================================================================
    // Cost models
    // ==================================================================

    /** A cost function to evaluate, with a short id used in tables and file names. */
    public record CostModel(String id, String description, CostCalculator calculator) {
    }

    /** The original Module 3 formula (PerSegmentCostCalculator): condition penalties once per road segment. */
    public static CostModel perSegment() {
        return new CostModel("per-segment", "OLD formula (PerSegmentCostCalculator): condition penalties per road segment",
                new PerSegmentCostCalculator());
    }

    /** The project's cost function (CostCalculator): condition penalties per km of road. */
    public static CostModel perKm() {
        return new CostModel("per-km", "CURRENT CostCalculator: condition penalties per km of road",
                new CostCalculator());
    }

    public static List<CostModel> bothCostModels() {
        return List.of(perSegment(), perKm());
    }

    // ==================================================================
    // Part A: SmartRoute vs shortest
    // ==================================================================

    /** Aggregated results for one setting. NaN means "not defined" (e.g. no changed trips). */
    public record ModeSummary(
            String setting,
            int trips,
            int reachable,
            int unreachable,
            int changed,
            double changedPercent,
            double totalShortestKm,
            double totalChosenKm,
            double distanceChangePctAll,
            double distanceChangePctChanged,
            double avgExtraMetresChanged,
            double timeChangePctAll,
            double avgTimeSavedMinChanged,
            double exposureChangePctAll,
            double exposureChangePctChanged,
            double severeKmAvoidedTotal,
            int tripsWithSevereRoadsAvoided,
            double avgQualityGainChanged,
            double avgSafetyGainChanged,
            double avgDijkstraNodes,
            double avgAStarNodes,
            double aStarNodeSavingPct,
            int aStarMismatches,
            int shortestBeatenOnDistance) {
    }

    /** Results of one cost model on one map. */
    public record ModeReport(String costModel, List<TripResult> trips, List<ModeSummary> summaries) {
    }

    /** Evaluates every ordered pair of distinct nodes under every setting (used for the small campus map). */
    public ModeReport runCampus(RoadNetwork network, List<Setting> settings) {
        return runCampus(network, settings, perKm());
    }

    public ModeReport runCampus(RoadNetwork network, List<Setting> settings, CostModel model) {
        List<Node> nodes = sortedNodes(network);
        List<int[]> pairs = new ArrayList<>();
        for (Node s : nodes) {
            for (Node d : nodes) {
                if (s.getId() != d.getId()) pairs.add(new int[]{s.getId(), d.getId()});
            }
        }
        return runTrips(network, settings, pairs, model);
    }

    /**
     * Evaluates {@code samples} random trips under every setting (used for big maps like Patiala,
     * where all pairs would be hundreds of millions of trips). The same seed gives the same trips,
     * and every setting is evaluated on exactly the same trips.
     */
    public ModeReport runSampledTrips(RoadNetwork network, List<Setting> settings, int samples, long seed) {
        return runSampledTrips(network, settings, samples, seed, perKm());
    }

    public ModeReport runSampledTrips(RoadNetwork network, List<Setting> settings, int samples, long seed,
                                      CostModel model) {
        if (samples < 1) throw new IllegalArgumentException("samples must be >= 1");
        List<Node> nodes = sortedNodes(network);
        if (nodes.size() < 2) throw new IllegalArgumentException("Network needs at least 2 nodes.");
        Random random = new Random(seed);
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < samples; i++) {
            int s = nodes.get(random.nextInt(nodes.size())).getId();
            int d;
            do {
                d = nodes.get(random.nextInt(nodes.size())).getId();
            } while (d == s);
            pairs.add(new int[]{s, d});
        }
        return runTrips(network, settings, pairs, model);
    }

    /** Evaluates the given (source, destination) pairs under every setting with one cost model. */
    public ModeReport runTrips(RoadNetwork network, List<Setting> settings, List<int[]> pairs, CostModel model) {
        RouteComparator comparator = new RouteComparator(network, model.calculator());
        List<TripResult> all = new ArrayList<>();
        List<ModeSummary> summaries = new ArrayList<>();
        for (Setting setting : settings) {
            List<TripResult> trips = new ArrayList<>();
            for (int[] pair : pairs) {
                trips.add(comparator.compare(pair[0], pair[1], setting.label(), setting.preferences()));
            }
            all.addAll(trips);
            summaries.add(summarise(setting.label(), trips));
        }
        return new ModeReport(model.id(), all, summaries);
    }

    static ModeSummary summarise(String label, List<TripResult> trips) {
        List<TripResult> reachable = filter(trips, TripResult::found);
        List<TripResult> changed = filter(trips, TripResult::changed);

        double shortestKm = sum(reachable, t -> t.shortest().getDistanceKm());
        double chosenKm = sum(reachable, t -> t.chosen().getDistanceKm());
        double changedShortestKm = sum(changed, t -> t.shortest().getDistanceKm());
        double changedChosenKm = sum(changed, t -> t.chosen().getDistanceKm());

        double shortestMin = sum(reachable, t -> t.shortest().getTimeMin());
        double chosenMin = sum(reachable, t -> t.chosen().getTimeMin());

        double shortestExp = sum(reachable, t -> t.shortest().getPotholeExposure());
        double chosenExp = sum(reachable, t -> t.chosen().getPotholeExposure());
        double changedShortestExp = sum(changed, t -> t.shortest().getPotholeExposure());
        double changedChosenExp = sum(changed, t -> t.chosen().getPotholeExposure());

        int severeAvoidedTrips = 0;
        int shortestBeaten = 0;
        for (TripResult t : reachable) {
            if (t.severeKmAvoided() > 1e-9) severeAvoidedTrips++;
            if (t.extraKm() < -1e-9) shortestBeaten++;
        }

        double avgDijkstra = avg(trips, t -> t.dijkstraNodes());
        double avgAStar = avg(trips, t -> t.aStarNodes());
        int mismatches = 0;
        for (TripResult t : trips) if (!t.aStarMatchesDijkstra()) mismatches++;

        return new ModeSummary(
                label,
                trips.size(),
                reachable.size(),
                trips.size() - reachable.size(),
                changed.size(),
                pct(changed.size(), reachable.size()),
                shortestKm,
                chosenKm,
                changePct(chosenKm, shortestKm),
                changePct(changedChosenKm, changedShortestKm),
                changed.isEmpty() ? Double.NaN : 1000.0 * avg(changed, TripResult::extraKm),
                changePct(chosenMin, shortestMin),
                changed.isEmpty() ? Double.NaN : avg(changed, TripResult::timeSavedMin),
                changePct(chosenExp, shortestExp),
                changePct(changedChosenExp, changedShortestExp),
                sum(reachable, TripResult::severeKmAvoided),
                severeAvoidedTrips,
                changed.isEmpty() ? Double.NaN : avg(changed, TripResult::qualityGain),
                changed.isEmpty() ? Double.NaN : avg(changed, TripResult::safetyGain),
                avgDijkstra,
                avgAStar,
                avgDijkstra > 0 ? 100.0 * (avgDijkstra - avgAStar) / avgDijkstra : Double.NaN,
                mismatches,
                shortestBeaten);
    }

    // ==================================================================
    // Part B: Dijkstra vs A* on a large real map
    // ==================================================================

    /** One sampled trip: both algorithms' work and median runtime. */
    public record AlgorithmTrip(int sourceId, int destinationId, double straightLineKm, double routeKm,
                                int dijkstraNodes, int aStarNodes, double dijkstraMs, double aStarMs,
                                boolean sameDistance) {
    }

    /** Aggregates for a group of trips (all trips, or one straight-line distance band). */
    public record AlgorithmSummary(String group, int trips, double avgDijkstraNodes, double avgAStarNodes,
                                   double nodeSavingPct, double medianDijkstraMs, double medianAStarMs,
                                   int mismatches) {
    }

    public record AlgorithmReport(String mapName, int nodes, int directedEdges, int repeats,
                                  double aStarSetupMs, List<AlgorithmTrip> trips,
                                  List<AlgorithmSummary> summaries) {
    }

    /**
     * Runs Dijkstra and A* (plain distance cost) on {@code samples} random trips.
     *
     * @param repeats runs per algorithm per trip; the median runtime is kept (reduces timer noise)
     * @param seed    random seed, so the same trips are used every run
     */
    public AlgorithmReport runAlgorithmComparison(RoadNetwork network, String mapName, int samples,
                                                  int repeats, long seed) {
        if (samples < 1 || repeats < 1) throw new IllegalArgumentException("samples and repeats must be >= 1");
        List<Node> nodes = sortedNodes(network);
        if (nodes.size() < 2) throw new IllegalArgumentException("Network needs at least 2 nodes.");

        PathFinder dijkstra = new Dijkstra();
        PathFinder aStar = new AStar();
        EdgeCostFunction distance = EdgeCostFunction.distanceOnly();
        Random random = new Random(seed);

        // Warm-up so the JIT compiler has optimised both algorithms before we time them.
        Random warm = new Random(seed ^ 0x5DEECE66DL);
        for (int i = 0; i < Math.min(60, samples * 2); i++) {
            int s = nodes.get(warm.nextInt(nodes.size())).getId();
            int d = nodes.get(warm.nextInt(nodes.size())).getId();
            dijkstra.findPath(network, s, d, distance);
            aStar.findPath(network, s, d, distance);
        }

        List<AlgorithmTrip> trips = new ArrayList<>();
        for (int i = 0; i < samples; i++) {
            Node s = nodes.get(random.nextInt(nodes.size()));
            Node d;
            do {
                d = nodes.get(random.nextInt(nodes.size()));
            } while (d.getId() == s.getId());

            long[] dTimes = new long[repeats];
            long[] aTimes = new long[repeats];
            PathResult dr = null;
            PathResult ar = null;
            for (int r = 0; r < repeats; r++) {
                // Alternate the order so neither algorithm always benefits from a warm cache.
                if (r % 2 == 0) {
                    dr = dijkstra.findPath(network, s.getId(), d.getId(), distance);
                    ar = aStar.findPath(network, s.getId(), d.getId(), distance);
                } else {
                    ar = aStar.findPath(network, s.getId(), d.getId(), distance);
                    dr = dijkstra.findPath(network, s.getId(), d.getId(), distance);
                }
                dTimes[r] = dr.getRuntimeNanos();
                aTimes[r] = ar.getRuntimeNanos();
            }
            trips.add(new AlgorithmTrip(s.getId(), d.getId(), s.distanceTo(d),
                    dr.isFound() ? dr.getTotalDistance() : Double.NaN,
                    dr.getNodesExplored(), ar.getNodesExplored(),
                    median(dTimes) / 1e6, median(aTimes) / 1e6,
                    RouteComparator.costsMatch(dr, ar)));
        }

        List<AlgorithmSummary> summaries = new ArrayList<>();
        summaries.add(summariseAlgorithms("All trips", trips));
        summaries.add(summariseAlgorithms("Under 2 km", filter(trips, t -> t.straightLineKm() < 2.0)));
        summaries.add(summariseAlgorithms("2 to 5 km", filter(trips, t -> t.straightLineKm() >= 2.0 && t.straightLineKm() < 5.0)));
        summaries.add(summariseAlgorithms("Over 5 km", filter(trips, t -> t.straightLineKm() >= 5.0)));

        return new AlgorithmReport(mapName, network.getTotalNodes(), network.getTotalEdges(), repeats,
                measureAStarSetupMs(network), trips, summaries);
    }

    static AlgorithmSummary summariseAlgorithms(String group, List<AlgorithmTrip> trips) {
        if (trips.isEmpty()) {
            return new AlgorithmSummary(group, 0, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, 0);
        }
        double dNodes = avg(trips, t -> t.dijkstraNodes());
        double aNodes = avg(trips, t -> t.aStarNodes());
        int mismatches = 0;
        double[] dMs = new double[trips.size()];
        double[] aMs = new double[trips.size()];
        for (int i = 0; i < trips.size(); i++) {
            if (!trips.get(i).sameDistance()) mismatches++;
            dMs[i] = trips.get(i).dijkstraMs();
            aMs[i] = trips.get(i).aStarMs();
        }
        return new AlgorithmSummary(group, trips.size(), dNodes, aNodes, 100.0 * (dNodes - aNodes) / dNodes,
                median(dMs), median(aMs), mismatches);
    }

    /**
     * Rajat's AStar recomputes its heuristic scale (minimum cost per km over EVERY edge)
     * at the start of each search. This repeats the same work to estimate how much of
     * A*'s runtime is that setup step rather than the search itself.
     */
    static double measureAStarSetupMs(RoadNetwork network) {
        EdgeCostFunction distance = EdgeCostFunction.distanceOnly();
        int runs = 25;
        long[] times = new long[runs];
        double sink = 0.0;
        for (int r = 0; r < runs + 10; r++) {
            long start = System.nanoTime();
            double min = Double.POSITIVE_INFINITY;
            for (Edge e : network.getAllEdges()) {
                double straight = e.getSource().distanceTo(e.getDestination());
                if (straight > 1e-9) min = Math.min(min, distance.cost(e) / straight);
            }
            long elapsed = System.nanoTime() - start;
            sink += min;
            if (r >= 10) times[r - 10] = elapsed; // first 10 runs are warm-up
        }
        if (Double.isNaN(sink)) System.out.print(""); // keep the loop from being optimised away
        return median(times) / 1e6;
    }

    // ==================================================================
    // CSV output
    // ==================================================================

    public static void writeModeTrips(ModeReport report, Path file) throws IOException {
        try (PrintWriter out = writer(file)) {
            out.println("cost_model,setting,source_id,source,destination_id,destination,found,same_as_shortest,verdict,"
                    + "shortest_km,chosen_km,extra_km,shortest_min,chosen_min,time_saved_min,"
                    + "shortest_pothole_exposure,chosen_pothole_exposure,shortest_max_pothole,chosen_max_pothole,"
                    + "shortest_severe_km,chosen_severe_km,shortest_quality,chosen_quality,"
                    + "shortest_safety,chosen_safety,shortest_traffic,chosen_traffic,"
                    + "dijkstra_nodes,astar_nodes,dijkstra_us,astar_us,astar_matches_dijkstra");
            for (TripResult t : report.trips()) {
                var s = t.shortest();
                var c = t.chosen();
                boolean f = t.found();
                out.println(String.join(",",
                        csv(report.costModel()), csv(t.setting()), String.valueOf(t.sourceId()), csv(t.sourceName()),
                        String.valueOf(t.destinationId()), csv(t.destinationName()),
                        String.valueOf(f), String.valueOf(t.sameAsShortest()), t.verdict().name(),
                        num(s.getDistanceKm()), f ? num(c.getDistanceKm()) : "", f ? num(t.extraKm()) : "",
                        num(s.getTimeMin()), f ? num(c.getTimeMin()) : "", f ? num(t.timeSavedMin()) : "",
                        num(s.getPotholeExposure()), f ? num(c.getPotholeExposure()) : "",
                        num(s.getMaxPothole()), f ? num(c.getMaxPothole()) : "",
                        num(s.getSevereKm()), f ? num(c.getSevereKm()) : "",
                        num(s.getAvgQuality()), f ? num(c.getAvgQuality()) : "",
                        num(s.getAvgSafety()), f ? num(c.getAvgSafety()) : "",
                        num(s.getAvgTraffic()), f ? num(c.getAvgTraffic()) : "",
                        String.valueOf(t.dijkstraNodes()), String.valueOf(t.aStarNodes()),
                        num(t.dijkstraNanos() / 1000.0), num(t.aStarNanos() / 1000.0),
                        String.valueOf(t.aStarMatchesDijkstra())));
            }
        }
    }

    public static void writeModeSummary(ModeReport report, Path file) throws IOException {
        try (PrintWriter out = writer(file)) {
            out.println("cost_model,setting,trips,reachable,unreachable,changed,changed_pct,total_shortest_km,total_chosen_km,"
                    + "distance_change_pct_all,distance_change_pct_changed,avg_extra_m_changed,"
                    + "time_change_pct_all,avg_time_saved_min_changed,"
                    + "pothole_exposure_change_pct_all,pothole_exposure_change_pct_changed,"
                    + "severe_km_avoided_total,trips_avoiding_severe_roads,"
                    + "avg_quality_gain_changed,avg_safety_gain_changed,"
                    + "avg_dijkstra_nodes,avg_astar_nodes,astar_node_saving_pct,astar_mismatches,shortest_beaten_on_distance");
            for (ModeSummary m : report.summaries()) {
                out.println(String.join(",",
                        csv(report.costModel()), csv(m.setting()), String.valueOf(m.trips()), String.valueOf(m.reachable()),
                        String.valueOf(m.unreachable()), String.valueOf(m.changed()), num(m.changedPercent()),
                        num(m.totalShortestKm()), num(m.totalChosenKm()),
                        num(m.distanceChangePctAll()), num(m.distanceChangePctChanged()), num(m.avgExtraMetresChanged()),
                        num(m.timeChangePctAll()), num(m.avgTimeSavedMinChanged()),
                        num(m.exposureChangePctAll()), num(m.exposureChangePctChanged()),
                        num(m.severeKmAvoidedTotal()), String.valueOf(m.tripsWithSevereRoadsAvoided()),
                        num(m.avgQualityGainChanged()), num(m.avgSafetyGainChanged()),
                        num(m.avgDijkstraNodes()), num(m.avgAStarNodes()), num(m.aStarNodeSavingPct()),
                        String.valueOf(m.aStarMismatches()), String.valueOf(m.shortestBeatenOnDistance())));
            }
        }
    }

    public static void writeAlgorithmTrips(AlgorithmReport report, Path file) throws IOException {
        try (PrintWriter out = writer(file)) {
            out.println("map,source_id,destination_id,straight_line_km,route_km,dijkstra_nodes,astar_nodes,"
                    + "node_saving_pct,dijkstra_ms,astar_ms,same_distance");
            for (AlgorithmTrip t : report.trips()) {
                double saving = 100.0 * (t.dijkstraNodes() - t.aStarNodes()) / Math.max(1, t.dijkstraNodes());
                out.println(String.join(",",
                        csv(report.mapName()), String.valueOf(t.sourceId()), String.valueOf(t.destinationId()),
                        num(t.straightLineKm()), num(t.routeKm()),
                        String.valueOf(t.dijkstraNodes()), String.valueOf(t.aStarNodes()), num(saving),
                        num(t.dijkstraMs()), num(t.aStarMs()), String.valueOf(t.sameDistance())));
            }
        }
    }

    // ==================================================================
    // Printed summaries
    // ==================================================================

    public static String formatModeSummary(ModeReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "  %-24s %8s %9s %10s %11s %10s %10s %10s%n",
                "Setting", "Changed", "Distance", "Time", "Potholes", "Dijkstra", "A*", "A* saves"));
        sb.append(String.format(Locale.ROOT, "  %-24s %8s %9s %10s %11s %10s %10s %10s%n",
                "", "trips", "(all)", "(all)", "(all)", "nodes", "nodes", "nodes"));
        for (ModeSummary m : report.summaries()) {
            sb.append(String.format(Locale.ROOT, "  %-24s %7.0f%% %+8.1f%% %+9.1f%% %+10.1f%% %10.1f %10.1f %9.0f%%%n",
                    m.setting(), m.changedPercent(), m.distanceChangePctAll(), m.timeChangePctAll(),
                    m.exposureChangePctAll(), m.avgDijkstraNodes(), m.avgAStarNodes(), m.aStarNodeSavingPct()));
        }
        sb.append(System.lineSeparator()).append("  Only the trips where the route changed:").append(System.lineSeparator());
        sb.append(String.format(Locale.ROOT, "  %-24s %8s %10s %11s %11s %9s %9s %11s%n",
                "Setting", "Trips", "Extra", "Time saved", "Potholes", "Quality", "Safety", "Unreachable"));
        for (ModeSummary m : report.summaries()) {
            sb.append(String.format(Locale.ROOT, "  %-24s %8d %8.0f m %7.1f min %+10.1f%% %+9.2f %+9.2f %11d%n",
                    m.setting(), m.changed(), nan0(m.avgExtraMetresChanged()), nan0(m.avgTimeSavedMinChanged()),
                    nan0(m.exposureChangePctChanged()), nan0(m.avgQualityGainChanged()),
                    nan0(m.avgSafetyGainChanged()), m.unreachable()));
        }
        return sb.toString();
    }

    /**
     * Plain sentences for the report, one per setting.
     *
     * @param prefix put before each sentence, e.g. "[Simulated road conditions] " for Patiala; may be ""
     */
    public static List<String> modeHeadlines(ModeReport report, String prefix) {
        List<String> lines = new ArrayList<>();
        for (ModeSummary m : report.summaries()) {
            if (m.changed() == 0) {
                lines.add(String.format(Locale.ROOT, "%s%s picked the same route as plain shortest path on every trip.",
                        prefix, m.setting()));
                continue;
            }
            StringBuilder s = new StringBuilder(prefix);
            s.append(String.format(Locale.ROOT, "%s chose a different route from plain shortest path on %.0f%% of trips "
                    + "(%d of %d).", m.setting(), m.changedPercent(), m.changed(), m.reachable()));
            s.append(String.format(Locale.ROOT, " Across all trips it %s total distance by %.1f%% and %s total travel time by %.1f%%, "
                            + "and %s total pothole exposure by %.0f%%.",
                    m.distanceChangePctAll() >= 0 ? "increases" : "reduces", Math.abs(m.distanceChangePctAll()),
                    m.timeChangePctAll() <= 0 ? "cuts" : "adds to", Math.abs(m.timeChangePctAll()),
                    m.exposureChangePctAll() <= 0 ? "cuts" : "raises", Math.abs(m.exposureChangePctAll())));
            s.append(String.format(Locale.ROOT, " On the trips it changed, the route is on average %.0f m longer, %.1f min %s, "
                            + "with %.0f%% %s pothole exposure.",
                    m.avgExtraMetresChanged(), Math.abs(m.avgTimeSavedMinChanged()),
                    m.avgTimeSavedMinChanged() >= 0 ? "faster" : "slower",
                    Math.abs(m.exposureChangePctChanged()), m.exposureChangePctChanged() <= 0 ? "less" : "more"));
            if (m.unreachable() > 0) {
                s.append(String.format(Locale.ROOT, " %d trips had no route because the limits block every road there.",
                        m.unreachable()));
            }
            lines.add(s.toString());
        }
        return lines;
    }

    /**
     * Side-by-side table of several cost models on the same map and trips:
     * distance, time and pothole exposure change vs shortest, over all trips.
     */
    public static String formatCostModelComparison(List<ModeReport> reports) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "  %-24s", "Setting (all trips)"));
        for (ModeReport r : reports) sb.append(String.format(Locale.ROOT, " | %-32s", r.costModel()));
        sb.append(System.lineSeparator());
        sb.append(String.format(Locale.ROOT, "  %-24s", ""));
        for (int i = 0; i < reports.size(); i++) {
            sb.append(String.format(Locale.ROOT, " | %9s %10s %11s", "Distance", "Time", "Potholes"));
        }
        sb.append(System.lineSeparator());
        int rows = reports.get(0).summaries().size();
        for (int i = 0; i < rows; i++) {
            sb.append(String.format(Locale.ROOT, "  %-24s", reports.get(0).summaries().get(i).setting()));
            for (ModeReport r : reports) {
                ModeSummary m = r.summaries().get(i);
                sb.append(String.format(Locale.ROOT, " | %+8.1f%% %+9.1f%% %+10.1f%%",
                        m.distanceChangePctAll(), m.timeChangePctAll(), m.exposureChangePctAll()));
            }
            sb.append(System.lineSeparator());
        }
        return sb.toString();
    }

    public static String formatAlgorithmSummary(AlgorithmReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.ROOT, "  Map: %s (%,d intersections, %,d directed road segments), "
                + "median of %d runs per trip%n", report.mapName(), report.nodes(), report.directedEdges(), report.repeats()));
        sb.append(String.format(Locale.ROOT, "  %-12s %6s %14s %10s %10s %13s %10s %10s%n",
                "Trips", "Count", "Dijkstra nodes", "A* nodes", "A* saves", "Dijkstra ms", "A* ms", "Mismatch"));
        for (AlgorithmSummary s : report.summaries()) {
            if (s.trips() == 0) continue;
            sb.append(String.format(Locale.ROOT, "  %-12s %6d %14.0f %10.0f %9.0f%% %13.2f %10.2f %10d%n",
                    s.group(), s.trips(), s.avgDijkstraNodes(), s.avgAStarNodes(), s.nodeSavingPct(),
                    s.medianDijkstraMs(), s.medianAStarMs(), s.mismatches()));
        }
        sb.append(String.format(Locale.ROOT, "  A* setup per search (recomputing the heuristic scale over all %,d edges): ~%.2f ms%n",
                report.directedEdges(), report.aStarSetupMs()));
        return sb.toString();
    }

    public static List<String> algorithmHeadlines(AlgorithmReport report) {
        AlgorithmSummary all = report.summaries().get(0);
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "On %d random trips across %s (%,d intersections), A* returned exactly the same "
                        + "shortest distance as Dijkstra %s, while exploring %.0f%% fewer nodes on average (%,.0f vs %,.0f).",
                all.trips(), report.mapName(), report.nodes(),
                all.mismatches() == 0 ? "on every trip" : ("on all but " + all.mismatches() + " trips"),
                all.nodeSavingPct(), all.avgAStarNodes(), all.avgDijkstraNodes()));
        double searchOnly = Math.max(0.0, all.medianAStarMs() - report.aStarSetupMs());
        lines.add(String.format(Locale.ROOT, "Median runtime: Dijkstra %.2f ms, A* %.2f ms. About %.2f ms of each A* run is a setup "
                        + "step that rescans every edge to scale the heuristic; without it A* would take roughly %.2f ms "
                        + "(caching that value once per cost function would remove it).",
                all.medianDijkstraMs(), all.medianAStarMs(), report.aStarSetupMs(), searchOnly));
        return lines;
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private static List<Node> sortedNodes(RoadNetwork network) {
        List<Node> nodes = new ArrayList<>(network.getAllNodes());
        nodes.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        return nodes;
    }

    private static <T> List<T> filter(List<T> items, Predicate<T> keep) {
        List<T> out = new ArrayList<>();
        for (T item : items) if (keep.test(item)) out.add(item);
        return out;
    }

    private static <T> double sum(List<T> items, java.util.function.ToDoubleFunction<T> f) {
        double total = 0.0;
        for (T item : items) total += f.applyAsDouble(item);
        return total;
    }

    private static <T> double avg(List<T> items, java.util.function.ToDoubleFunction<T> f) {
        return items.isEmpty() ? Double.NaN : sum(items, f) / items.size();
    }

    /** Percentage change from base to value; NaN if base is zero. */
    static double changePct(double value, double base) {
        return base > 0 ? 100.0 * (value - base) / base : Double.NaN;
    }

    private static double pct(int part, int whole) {
        return whole > 0 ? 100.0 * part / whole : Double.NaN;
    }

    static double median(long[] values) {
        long[] sorted = values.clone();
        Arrays.sort(sorted);
        int n = sorted.length;
        return (n % 2 == 1) ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int n = sorted.length;
        return (n % 2 == 1) ? sorted[n / 2] : (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0;
    }

    private static double nan0(double v) {
        return Double.isNaN(v) ? 0.0 : v;
    }

    private static PrintWriter writer(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        return new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8));
    }

    /** Numbers with a dot as decimal separator whatever the computer's locale; blank for NaN. */
    private static String num(double v) {
        if (Double.isNaN(v) || Double.isInfinite(v)) return "";
        return String.format(Locale.ROOT, "%.4f", v);
    }

    /** Quotes text so commas and quotes inside names don't break the CSV. */
    private static String csv(String text) {
        return "\"" + (text == null ? "" : text.replace("\"", "\"\"")) + "\"";
    }

    /** Count of trips with a given verdict, used by the demo checks. */
    public static long countVerdict(ModeReport report, String setting, Verdict verdict) {
        return report.trips().stream().filter(t -> t.setting().equals(setting) && t.verdict() == verdict).count();
    }
}
