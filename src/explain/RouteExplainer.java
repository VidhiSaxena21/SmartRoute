package explain;

import algo.PathResult;
import config.RoutePreferences;
import cost.CostCalculator;
import cost.RoutingMode;
import cost.Weights;
import explain.RouteExplanation.Verdict;
import model.Edge;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Explanation Engine (Module 7).
 *
 * Compares the route SmartRoute chose with the plain shortest route (or an
 * alternative with the best route) and produces a plain-language explanation:
 *
 *   "Recommended route is 0.24 km (20%) longer but 6.5 min faster, with 45% lower
 *    pothole exposure and lighter traffic."
 *
 * What it reports:
 *   - Headline: what you give up ("but") and what you gain, honest about downsides.
 *   - Details: one line per factor with both values and the difference.
 *   - Reasons: the problem roads of the shortest route that this route avoids, and
 *     which cost factors drove the choice under the selected mode's weights.
 *   - Notes: active user limits, roads those limits excluded, rough roads this route
 *     still uses.
 *
 * Tiny differences (e.g. 0.01 km, 0.1 quality points) count as "about the same" so
 * the explanation does not list meaningless gains.
 *
 * Usage:
 *   RouteExplainer explainer = new RouteExplainer();
 *   RouteExplanation e = explainer.explain(chosen, shortest, preferences);
 *   System.out.println(e.format());
 */
public class RouteExplainer {

    // Differences smaller than these are treated as "about the same".
    static final double MIN_DISTANCE_DIFF_KM = 0.02;
    static final double MIN_DISTANCE_DIFF_PERCENT = 2.0;
    static final double MIN_TIME_DIFF_MIN = 0.3;
    static final double MIN_EXPOSURE_DIFF = 0.05;
    static final double MIN_EXPOSURE_DIFF_PERCENT = 5.0;
    static final double MIN_SCORE_DIFF = 0.3;

    // A road is called out as a "problem road" when it crosses one of these.
    static final double PROBLEM_POTHOLE = 6.0;
    static final double PROBLEM_TRAFFIC = 7.0;
    static final double PROBLEM_QUALITY = 4.0;
    static final double PROBLEM_SAFETY = 5.0;

    /** Maximum number of roads listed in each "avoids"/"watch out" section. */
    static final int MAX_ROADS_LISTED = 3;

    private final CostCalculator costCalculator;

    public RouteExplainer() {
        this(new CostCalculator());
    }

    public RouteExplainer(CostCalculator costCalculator) {
        if (costCalculator == null) throw new IllegalArgumentException("CostCalculator cannot be null.");
        this.costCalculator = costCalculator;
    }

    // ==================================================================
    // Public API
    // ==================================================================

    /** Explains {@code chosen} against the plain shortest route, with no preferences context. */
    public RouteExplanation explain(PathResult chosen, PathResult shortest) {
        return explain(chosen, shortest, null);
    }

    /**
     * Explains the route SmartRoute chose against the plain shortest route.
     *
     * @param chosen      route found under the user's mode/preferences
     * @param shortest    route found by SHORTEST mode with no limits (the baseline)
     * @param preferences the preferences used for {@code chosen}; may be null
     */
    public RouteExplanation explain(PathResult chosen, PathResult shortest, RoutePreferences preferences) {
        requireSameTrip(chosen, shortest);

        if (!chosen.isFound()) {
            return explainNoRoute(chosen, shortest, preferences);
        }
        if (chosen.getSegmentCount() == 0) {
            return samePlace(chosen);
        }

        RouteMetrics c = RouteMetrics.of(chosen);
        RouteMetrics b = RouteMetrics.of(shortest);
        List<String> notes = new ArrayList<>();
        addConstraintNotes(notes, shortest, preferences);

        if (!shortest.isFound()) {
            // Cannot happen with an unconstrained shortest search on the same graph,
            // but stay safe: describe the chosen route on its own.
            notes.add("No shortest route was available to compare with.");
            return new RouteExplanation(Verdict.BETTER_ON_ALL_COUNTS, "Recommended route: " + c,
                    List.of(), List.of(), notes,
                    List.of(String.format("%s, about %s", formatDistance(c.getDistanceKm()),
                            formatMinutes(c.getTimeMin()))),
                    List.of(), c, b);
        }

        if (chosen.getNodeIds().equals(shortest.getNodeIds())) {
            String modeText = (preferences == null) ? "your settings"
                    : (preferences.getMode() == RoutingMode.CUSTOM ? "your custom weights"
                    : preferences.getMode().getDisplayName() + " mode");
            String headline = String.format("The shortest route is already the best choice for %s "
                    + "(%.2f km, %.1f min).", modeText, c.getDistanceKm(), c.getTimeMin());
            addWatchOutNotes(notes, chosen, shortest);

            List<String> simple = new ArrayList<>();
            simple.add("This is already the best route");
            Edge worst = worstProblemRoad(chosen.getEdges());
            if (worst != null) simple.add("Expect " + simpleIssue(worst) + " on " + worst.getRoadName());
            return new RouteExplanation(Verdict.SAME_AS_SHORTEST, headline,
                    detailLines(c, b, "shortest"), List.of(), notes, simple, List.of("Best route"), c, b);
        }

        Comparison cmp = compare(c, b);
        String headline = buildHeadline("Recommended route", "the shortest route", cmp);

        List<String> reasons = new ArrayList<>();
        addAvoidedRoadReasons(reasons, chosen, shortest);
        addCostDriverReason(reasons, chosen, shortest, preferences);
        addWatchOutNotes(notes, chosen, shortest);

        String why = simpleWhy(chosen, shortest, preferences);
        return new RouteExplanation(cmp.verdict(), headline, detailLines(c, b, "shortest"),
                reasons, notes, simpleSummary(cmp, "the direct route", why), simpleTags(cmp), c, b);
    }

    /**
     * Explains how an alternative route (2nd, 3rd, ...) differs from the best route.
     *
     * @param alternative the alternative route
     * @param best        the best route for the same trip
     * @param rank        position shown to the user (2 for the 2nd route, ...)
     */
    public RouteExplanation explainAlternative(PathResult alternative, PathResult best, int rank) {
        requireSameTrip(alternative, best);
        if (rank < 2) throw new IllegalArgumentException("Alternative rank must be 2 or more, got " + rank);

        String subject = "Route " + rank;
        if (!alternative.isFound()) {
            return new RouteExplanation(Verdict.NO_ROUTE, subject + ": no route found.",
                    List.of(), List.of(), List.of(), List.of("No route found"), List.of(),
                    null, best.isFound() ? RouteMetrics.of(best) : null);
        }
        if (alternative.getSegmentCount() == 0) {
            return samePlace(alternative);
        }

        RouteMetrics a = RouteMetrics.of(alternative);
        if (!best.isFound()) {
            return new RouteExplanation(Verdict.BETTER_ON_ALL_COUNTS, subject + ": " + a,
                    List.of(), List.of(), List.of(),
                    List.of(String.format("%s, about %s", formatDistance(a.getDistanceKm()),
                            formatMinutes(a.getTimeMin()))),
                    List.of(), a, null);
        }
        RouteMetrics b = RouteMetrics.of(best);

        List<String> notes = new ArrayList<>();
        notes.add(String.format("Shares %.0f%% of its length with the best route.",
                100.0 * sharedLengthFraction(alternative, best)));
        addWatchOutNotes(notes, alternative, best);

        if (alternative.getNodeIds().equals(best.getNodeIds())) {
            return new RouteExplanation(Verdict.SAME_AS_SHORTEST, subject + " is identical to the best route.",
                    detailLines(a, b, "best"), List.of(), notes,
                    List.of("Same as the best route"), List.of("Same route"), a, b);
        }

        Comparison cmp = compare(a, b);
        String headline = buildHeadline(subject, "the best route", cmp);
        List<String> reasons = new ArrayList<>();
        addAvoidedRoadReasons(reasons, alternative, best);

        // For alternatives the useful "why" is a warning about what it adds.
        List<Edge> added = problemRoadsOnlyIn(alternative, best);
        String why = added.isEmpty() ? null
                : "Has " + simpleIssue(added.get(0)) + " on " + added.get(0).getRoadName();
        return new RouteExplanation(cmp.verdict(), headline, detailLines(a, b, "best"), reasons, notes,
                simpleSummary(cmp, "the best route", why), simpleTags(cmp), a, b);
    }

    // ==================================================================
    // Special cases
    // ==================================================================

    private RouteExplanation explainNoRoute(PathResult chosen, PathResult shortest, RoutePreferences preferences) {
        String headline = String.format("No route found from %s to %s.",
                chosen.getSource().getName(), chosen.getDestination().getName());
        List<String> notes = new ArrayList<>();
        List<String> simple = new ArrayList<>();
        simple.add("No route found");
        boolean limitsActive = preferences != null && preferences.hasHardConstraints();

        if (limitsActive && shortest.isFound()) {
            notes.add(String.format("A route exists without your limits (shortest: %.2f km), "
                    + "so your limits block every way there.", shortest.getTotalDistance()));
            notes.add("Your limits: " + String.join("; ", preferences.describeConstraints()));
            addBlockedRoadNotes(notes, shortest, preferences);
            notes.add("Try relaxing one of the limits.");
            simple.add("Your limits block every road there. Try relaxing them");
        } else if (limitsActive) {
            notes.add("Your limits: " + String.join("; ", preferences.describeConstraints()));
            notes.add("The two places are not connected by any road, even without limits.");
            simple.add("These places are not connected by any road");
        } else {
            notes.add("The two places are not connected by any road in the network.");
            simple.add("These places are not connected by any road");
        }
        RouteMetrics b = shortest.isFound() ? RouteMetrics.of(shortest) : null;
        return new RouteExplanation(Verdict.NO_ROUTE, headline, List.of(), List.of(), notes,
                simple, List.of("No route"), null, b);
    }

    private static RouteExplanation samePlace(PathResult route) {
        RouteMetrics m = RouteMetrics.of(route);
        return new RouteExplanation(Verdict.SAME_PLACE,
                "You are already at " + route.getSource().getName() + "; no travel needed.",
                List.of(), List.of(), List.of(), List.of("You're already here"), List.of(), m, m);
    }

    // ==================================================================
    // Factor-by-factor comparison
    // ==================================================================

    private enum Direction { BETTER, WORSE, SAME }

    /** Adjectives follow "is" ("0.2 km longer"); nouns follow "with"/"has" ("lighter traffic"). */
    private enum Kind { ADJECTIVE, NOUN }

    // Order in which gains are shown to a driver (most interesting first).
    private static final int P_TIME = 0, P_POTHOLES = 1, P_QUALITY = 2, P_TRAFFIC = 3, P_SAFETY = 4, P_DISTANCE = 5;

    /**
     * One difference between two routes.
     * text/kind: detailed wording for the headline; simple/tag: plain wording for drivers.
     */
    private record Phrase(String text, Kind kind, String simple, String tag, int priority) { }

    private record Comparison(List<Phrase> gains, List<Phrase> costs, Verdict verdict, double distancePercent) { }

    private static Comparison compare(RouteMetrics c, RouteMetrics b) {
        List<Phrase> gains = new ArrayList<>();
        List<Phrase> costs = new ArrayList<>();

        // Distance (lower is better)
        double dKm = c.getDistanceKm() - b.getDistanceKm();
        double dPct = b.getDistanceKm() > 0 ? 100.0 * dKm / b.getDistanceKm() : 0.0;
        Direction distance = (Math.abs(dKm) < MIN_DISTANCE_DIFF_KM || Math.abs(dPct) < MIN_DISTANCE_DIFF_PERCENT)
                ? Direction.SAME : (dKm > 0 ? Direction.WORSE : Direction.BETTER);
        boolean longer = dKm > 0;
        add(distance, new Phrase(
                String.format("%.2f km (%.0f%%) %s", Math.abs(dKm), Math.abs(dPct), longer ? "longer" : "shorter"),
                Kind.ADJECTIVE,
                formatDistance(Math.abs(dKm)) + (longer ? " longer" : " shorter"),
                (longer ? "+" : "-") + formatDistance(Math.abs(dKm)),
                P_DISTANCE), gains, costs);

        // Time (lower is better)
        double dMin = c.getTimeMin() - b.getTimeMin();
        Direction time = Math.abs(dMin) < MIN_TIME_DIFF_MIN ? Direction.SAME
                : (dMin > 0 ? Direction.WORSE : Direction.BETTER);
        String timeSimple = simpleTime(Math.abs(dMin), dMin > 0 ? "slower" : "faster");
        add(time, new Phrase(String.format("%.1f min %s", Math.abs(dMin), dMin > 0 ? "slower" : "faster"),
                Kind.ADJECTIVE, timeSimple, capitalise(timeSimple), P_TIME), gains, costs);

        // Pothole exposure (lower is better)
        double cExp = c.getPotholeExposure();
        double bExp = b.getPotholeExposure();
        if (bExp > 0.0) {
            double ePct = 100.0 * (cExp - bExp) / bExp;
            Direction exposure = (Math.abs(cExp - bExp) < MIN_EXPOSURE_DIFF
                    || Math.abs(ePct) < MIN_EXPOSURE_DIFF_PERCENT)
                    ? Direction.SAME : (cExp > bExp ? Direction.WORSE : Direction.BETTER);
            String text = String.format("%.0f%% %s pothole exposure", Math.abs(ePct), cExp > bExp ? "higher" : "lower");
            String simple;
            if (cExp > bExp) simple = ePct >= 100 ? "many more potholes" : "more potholes";
            else simple = ePct <= -50 ? "far fewer potholes" : "fewer potholes";
            add(exposure, new Phrase(text, Kind.NOUN, simple,
                    cExp > bExp ? "More potholes" : "Fewer potholes", P_POTHOLES), gains, costs);
        } else if (cExp >= MIN_EXPOSURE_DIFF) {
            // Baseline has no potholes at all: a percentage would be infinite.
            costs.add(new Phrase(String.format("some pothole exposure (%.2f vs none)", cExp), Kind.NOUN,
                    "some potholes", "Some potholes", P_POTHOLES));
        }

        // Quality and safety (higher is better), traffic (lower is better)
        addScore(c.getAvgQuality() - b.getAvgQuality(), true,
                "better road quality", "worse road quality",
                "smoother road", "rougher road", "Smoother", "Rougher", P_QUALITY, gains, costs);
        addScore(c.getAvgSafety() - b.getAvgSafety(), true,
                "safer roads", "less safe roads",
                "safer roads", "less safe roads", "Safer", "Less safe", P_SAFETY, gains, costs);
        addScore(c.getAvgTraffic() - b.getAvgTraffic(), false,
                "lighter traffic", "heavier traffic",
                "less traffic", "more traffic", "Less traffic", "More traffic", P_TRAFFIC, gains, costs);

        Verdict verdict;
        if (costs.isEmpty() && gains.isEmpty()) verdict = Verdict.EQUIVALENT;
        else if (costs.isEmpty()) verdict = Verdict.BETTER_ON_ALL_COUNTS;
        else verdict = Verdict.TRADE_OFF;
        return new Comparison(gains, costs, verdict, dPct);
    }

    private static void addScore(double delta, boolean higherIsBetter, String betterText, String worseText,
                                 String betterSimple, String worseSimple, String betterTag, String worseTag,
                                 int priority, List<Phrase> gains, List<Phrase> costs) {
        if (Math.abs(delta) < MIN_SCORE_DIFF) return;
        boolean improved = higherIsBetter ? delta > 0 : delta < 0;
        Phrase phrase = improved
                ? new Phrase(betterText, Kind.NOUN, betterSimple, betterTag, priority)
                : new Phrase(worseText, Kind.NOUN, worseSimple, worseTag, priority);
        add(improved ? Direction.BETTER : Direction.WORSE, phrase, gains, costs);
    }

    private static void add(Direction direction, Phrase phrase, List<Phrase> gains, List<Phrase> costs) {
        if (direction == Direction.BETTER) gains.add(phrase);
        else if (direction == Direction.WORSE) costs.add(phrase);
    }

    // ==================================================================
    // Simple (driver) view
    // ==================================================================

    /** Most gains / costs shown on one simple line. */
    static final int MAX_SIMPLE_ITEMS = 3;

    /**
     * Builds at most 3 plain lines:
     *   1. what you gain           "6 min faster, smoother road, less traffic"
     *   2. what you give up        "Only 240 m longer than the direct route"
     *   3. why (optional)          "Avoids heavy traffic on Hostel South Promenade"
     */
    private static List<String> simpleSummary(Comparison cmp, String baselineWord, String why) {
        List<String> lines = new ArrayList<>();
        if (cmp.verdict() == Verdict.EQUIVALENT) {
            lines.add("Different roads, about the same trip as " + baselineWord);
            return lines;
        }

        List<Phrase> gains = top(cmp.gains(), GAIN_ORDER);
        List<Phrase> costs = top(cmp.costs(), COST_ORDER);

        if (!gains.isEmpty()) {
            lines.add(capitalise(joinSimple(gains, ", ")));
        }
        if (!costs.isEmpty()) {
            boolean onlySmallDetour = costs.size() == 1 && costs.get(0).priority() == P_DISTANCE
                    && cmp.distancePercent() <= 25.0;
            String costLine = simpleCostLine(costs, baselineWord);
            lines.add(onlySmallDetour ? "Only " + costLine : capitalise(costLine));
        } else if (!gains.isEmpty()) {
            lines.add("No downside compared with " + baselineWord);
        }
        if (why != null && lines.size() < 3) {
            lines.add(why);
        }
        return lines;
    }

    /** All gains then all costs as short chip labels (not truncated). */
    private static List<String> simpleTags(Comparison cmp) {
        List<String> tags = new ArrayList<>();
        for (Phrase p : sorted(cmp.gains(), GAIN_ORDER)) tags.add(p.tag());
        for (Phrase p : sorted(cmp.costs(), COST_ORDER)) tags.add(p.tag());
        return tags;
    }

    // Gains: time and comfort first. Costs: time and extra distance first, a driver must see those.
    private static final int[] GAIN_ORDER = {P_TIME, P_POTHOLES, P_QUALITY, P_TRAFFIC, P_SAFETY, P_DISTANCE};
    private static final int[] COST_ORDER = {P_TIME, P_DISTANCE, P_POTHOLES, P_TRAFFIC, P_QUALITY, P_SAFETY};

    private static List<Phrase> sorted(List<Phrase> phrases, int[] order) {
        List<Phrase> result = new ArrayList<>(phrases);
        result.sort(Comparator.comparingInt(p -> rank(p.priority(), order)));
        return result;
    }

    private static int rank(int priority, int[] order) {
        for (int i = 0; i < order.length; i++) if (order[i] == priority) return i;
        return order.length;
    }

    private static List<Phrase> top(List<Phrase> phrases, int[] order) {
        List<Phrase> result = sorted(phrases, order);
        return result.size() > MAX_SIMPLE_ITEMS ? result.subList(0, MAX_SIMPLE_ITEMS) : result;
    }

    /**
     * "1 min slower and 360 m longer than the direct route, with more traffic"
     * "More potholes and rougher road than the best route"
     */
    private static String simpleCostLine(List<Phrase> costs, String baselineWord) {
        List<String> adjectives = new ArrayList<>();
        List<String> nouns = new ArrayList<>();
        for (Phrase p : costs) (p.kind() == Kind.ADJECTIVE ? adjectives : nouns).add(p.simple());
        if (adjectives.isEmpty()) return joinWithAnd(nouns) + " than " + baselineWord;
        String line = joinWithAnd(adjectives) + " than " + baselineWord;
        if (!nouns.isEmpty()) line += ", with " + joinWithAnd(nouns);
        return line;
    }

    private static List<String> simpleTexts(List<Phrase> phrases) {
        List<String> texts = new ArrayList<>();
        for (Phrase p : phrases) texts.add(p.simple());
        return texts;
    }

    private static String joinSimple(List<Phrase> phrases, String separator) {
        return String.join(separator, simpleTexts(phrases));
    }

    /** One plain "why" line: the worst problem road avoided, or the limit that ruled the direct route out. */
    private static String simpleWhy(PathResult chosen, PathResult shortest, RoutePreferences preferences) {
        List<Edge> avoided = problemRoadsOnlyIn(shortest, chosen);
        if (!avoided.isEmpty()) {
            Edge worst = avoided.get(0);
            return "Avoids " + simpleIssue(worst) + " on " + worst.getRoadName();
        }
        if (preferences != null && preferences.hasHardConstraints()) {
            for (Edge edge : shortest.getEdges()) {
                if (preferences.getViolationReason(edge) != null) {
                    return "Skips " + edge.getRoadName() + " because of your limits";
                }
            }
        }
        return null;
    }

    /** Plain words for a road's worst problem: "bad potholes", "heavy traffic", ... */
    private static String simpleIssue(Edge edge) {
        double pothole = edge.getPotholeSeverity() >= PROBLEM_POTHOLE ? edge.getPotholeSeverity() : -1;
        double traffic = edge.getTrafficLevel() >= PROBLEM_TRAFFIC ? edge.getTrafficLevel() : -1;
        double quality = edge.getRoadQuality() <= PROBLEM_QUALITY ? 10.0 - edge.getRoadQuality() : -1;
        double safety = edge.getSafetyScore() <= PROBLEM_SAFETY ? 10.0 - edge.getSafetyScore() : -1;
        double max = Math.max(Math.max(pothole, traffic), Math.max(quality, safety));
        if (max == pothole) return "bad potholes";
        if (max == traffic) return "heavy traffic";
        if (max == quality) return "a broken road surface";
        return "an unsafe stretch";
    }

    private static Edge worstProblemRoad(List<Edge> edges) {
        Edge worst = null;
        for (Edge edge : edges) {
            if (issuesOf(edge).isEmpty()) continue;
            if (worst == null || worstBadness(edge) > worstBadness(worst)) worst = edge;
        }
        return worst;
    }

    /** "240 m" under 1 km (rounded to 10 m), otherwise "1.4 km". */
    static String formatDistance(double km) {
        if (km < 1.0) {
            long metres = Math.max(10, Math.round(km * 100.0) * 10);
            return metres + " m";
        }
        return String.format("%.1f km", km);
    }

    static String formatMinutes(double minutes) {
        long rounded = Math.round(minutes);
        return rounded < 1 ? "1 min" : rounded + " min";
    }

    /** "6 min faster", or "slightly faster" when the difference rounds to under a minute. */
    private static String simpleTime(double minutes, String word) {
        long rounded = Math.round(minutes);
        return rounded < 1 ? "slightly " + word : rounded + " min " + word;
    }

    private static String capitalise(String text) {
        if (text == null || text.isEmpty()) return text;
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static String buildHeadline(String subject, String baselineLabel, Comparison cmp) {
        switch (cmp.verdict()) {
            case EQUIVALENT:
                return subject + " uses different roads but is practically the same as "
                        + baselineLabel + " on every measure.";
            case BETTER_ON_ALL_COUNTS:
                return subject + " " + render(cmp.gains()) + ", with no downside compared with "
                        + baselineLabel + ".";
            default:
                String costPart = render(cmp.costs());
                String gainPart = render(cmp.gains());
                if (gainPart.isEmpty()) {
                    return subject + " " + costPart + " than " + baselineLabel + ".";
                }
                // "is 0.2 km longer but is 3 min faster" -> "is 0.2 km longer but 3 min faster"
                if (costPart.startsWith("is ") && gainPart.startsWith("is ")) {
                    gainPart = gainPart.substring(3);
                }
                return subject + " " + costPart + " but " + gainPart + ".";
        }
    }

    /** "is 0.24 km longer and 1.0 min slower with lighter traffic" or "has 45% lower pothole exposure". */
    private static String render(List<Phrase> phrases) {
        List<String> adjectives = new ArrayList<>();
        List<String> nouns = new ArrayList<>();
        for (Phrase p : phrases) {
            (p.kind() == Kind.ADJECTIVE ? adjectives : nouns).add(p.text());
        }
        if (adjectives.isEmpty() && nouns.isEmpty()) return "";
        if (adjectives.isEmpty()) return "has " + joinWithAnd(nouns);
        String text = "is " + joinWithAnd(adjectives);
        if (!nouns.isEmpty()) text += ", with " + joinWithAnd(nouns);
        return text;
    }

    private static String joinWithAnd(List<String> items) {
        if (items.size() == 1) return items.get(0);
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
    }

    private static List<String> detailLines(RouteMetrics c, RouteMetrics b, String baselineLabel) {
        List<String> lines = new ArrayList<>();
        double dKm = c.getDistanceKm() - b.getDistanceKm();
        String pct = b.getDistanceKm() > 0 ? String.format(", %+.0f%%", 100.0 * dKm / b.getDistanceKm()) : "";
        lines.add(String.format("Distance: %.2f km vs %.2f km %s (%+.2f km%s)",
                c.getDistanceKm(), b.getDistanceKm(), baselineLabel, dKm, pct));
        lines.add(String.format("Time: %.1f min vs %.1f min (%+.1f min)",
                c.getTimeMin(), b.getTimeMin(), c.getTimeMin() - b.getTimeMin()));

        String expChange;
        if (b.getPotholeExposure() > 0) {
            expChange = String.format("%+.0f%%",
                    100.0 * (c.getPotholeExposure() - b.getPotholeExposure()) / b.getPotholeExposure());
        } else {
            expChange = String.format("%+.2f", c.getPotholeExposure() - b.getPotholeExposure());
        }
        lines.add(String.format("Pothole exposure (severity x km): %.2f vs %.2f (%s); worst road %.1f vs %.1f; "
                        + "severe roads (>%.0f) %d vs %d",
                c.getPotholeExposure(), b.getPotholeExposure(), expChange, c.getMaxPothole(), b.getMaxPothole(),
                RouteMetrics.SEVERE_POTHOLE_THRESHOLD, c.getSevereSegments(), b.getSevereSegments()));
        lines.add(String.format("Road quality: %.1f vs %.1f /10 (%+.1f)",
                c.getAvgQuality(), b.getAvgQuality(), c.getAvgQuality() - b.getAvgQuality()));
        lines.add(String.format("Safety: %.1f vs %.1f /10 (%+.1f)",
                c.getAvgSafety(), b.getAvgSafety(), c.getAvgSafety() - b.getAvgSafety()));
        lines.add(String.format("Traffic: %.1f vs %.1f /10 (%+.1f)",
                c.getAvgTraffic(), b.getAvgTraffic(), c.getAvgTraffic() - b.getAvgTraffic()));
        return lines;
    }

    // ==================================================================
    // Reasons: which roads were avoided, which factors drove the choice
    // ==================================================================

    /** One problem with a road and how bad it is (higher = worse), used for ranking. */
    private record Issue(String text, double badness) { }

    private static List<Issue> issuesOf(Edge edge) {
        List<Issue> issues = new ArrayList<>();
        if (edge.getPotholeSeverity() >= PROBLEM_POTHOLE) {
            issues.add(new Issue(String.format("potholes %.1f/10", edge.getPotholeSeverity()), edge.getPotholeSeverity()));
        }
        if (edge.getTrafficLevel() >= PROBLEM_TRAFFIC) {
            issues.add(new Issue(String.format("traffic %.1f/10", edge.getTrafficLevel()), edge.getTrafficLevel()));
        }
        if (edge.getRoadQuality() <= PROBLEM_QUALITY) {
            issues.add(new Issue(String.format("poor surface (quality %.1f/10)", edge.getRoadQuality()),
                    10.0 - edge.getRoadQuality()));
        }
        if (edge.getSafetyScore() <= PROBLEM_SAFETY) {
            issues.add(new Issue(String.format("low safety (%.1f/10)", edge.getSafetyScore()),
                    10.0 - edge.getSafetyScore()));
        }
        issues.sort(Comparator.comparingDouble(Issue::badness).reversed());
        return issues;
    }

    private static double worstBadness(Edge edge) {
        List<Issue> issues = issuesOf(edge);
        return issues.isEmpty() ? 0.0 : issues.get(0).badness();
    }

    private static String describeRoad(Edge edge) {
        StringBuilder issueText = new StringBuilder();
        for (Issue issue : issuesOf(edge)) {
            if (issueText.length() > 0) issueText.append(", ");
            issueText.append(issue.text());
        }
        return String.format("%s (%s -> %s): %s", edge.getRoadName(),
                edge.getSource().getName(), edge.getDestination().getName(), issueText);
    }

    /** Problem roads that are on {@code from} but not on {@code route}, worst first. */
    private static List<Edge> problemRoadsOnlyIn(PathResult from, PathResult route) {
        Set<String> routeKeys = roadKeys(route);
        List<Edge> result = new ArrayList<>();
        for (Edge edge : from.getEdges()) {
            if (!routeKeys.contains(roadKey(edge)) && !issuesOf(edge).isEmpty()) {
                result.add(edge);
            }
        }
        result.sort(Comparator.comparingDouble(RouteExplainer::worstBadness).reversed());
        return result;
    }

    private static void addAvoidedRoadReasons(List<String> reasons, PathResult route, PathResult baseline) {
        List<Edge> avoided = problemRoadsOnlyIn(baseline, route);
        for (int i = 0; i < Math.min(MAX_ROADS_LISTED, avoided.size()); i++) {
            reasons.add("Avoids " + describeRoad(avoided.get(i)));
        }
        if (avoided.size() > MAX_ROADS_LISTED) {
            reasons.add(String.format("...and %d more problem road(s).", avoided.size() - MAX_ROADS_LISTED));
        }
    }

    private static void addWatchOutNotes(List<String> notes, PathResult route, PathResult baseline) {
        List<Edge> added = problemRoadsOnlyIn(route, baseline);
        if (route.getNodeIds().equals(baseline.getNodeIds())) {
            // Same route: warn about any problem roads it has.
            added = new ArrayList<>();
            for (Edge edge : route.getEdges()) {
                if (!issuesOf(edge).isEmpty()) added.add(edge);
            }
            added.sort(Comparator.comparingDouble(RouteExplainer::worstBadness).reversed());
        }
        for (int i = 0; i < Math.min(MAX_ROADS_LISTED, added.size()); i++) {
            notes.add("Watch out: this route still uses " + describeRoad(added.get(i)));
        }
    }

    /**
     * Uses the cost breakdown to say which factors made the chosen route cheaper than the
     * shortest one under the selected weights, e.g. "biggest savings: traffic and travel time".
     */
    private void addCostDriverReason(List<String> reasons, PathResult chosen, PathResult shortest,
                                     RoutePreferences preferences) {
        if (preferences == null || preferences.getMode() == RoutingMode.SHORTEST) return;
        Weights weights = preferences.getWeights();

        String[] names = {"distance", "travel time", "potholes", "road quality", "traffic", "safety"};
        double[] chosenParts = factorTotals(chosen, weights);
        double[] shortestParts = factorTotals(shortest, weights);

        List<Integer> savings = new ArrayList<>();
        List<Integer> extras = new ArrayList<>();
        double chosenTotal = 0.0;
        double shortestTotal = 0.0;
        for (int i = 0; i < names.length; i++) {
            chosenTotal += chosenParts[i];
            shortestTotal += shortestParts[i];
            double saving = shortestParts[i] - chosenParts[i];
            if (saving > 1e-6) savings.add(i);
            else if (saving < -1e-6) extras.add(i);
        }
        if (savings.isEmpty()) return;
        savings.sort(Comparator.comparingDouble(i -> -(shortestParts[i] - chosenParts[i])));
        extras.sort(Comparator.comparingDouble(i -> shortestParts[i] - chosenParts[i]));

        List<String> top = new ArrayList<>();
        for (int k = 0; k < Math.min(2, savings.size()); k++) top.add(names[savings.get(k)]);

        String line = String.format("Under %s this route scores %.2f vs %.2f for the shortest route "
                        + "(lower is better); the biggest savings come from %s",
                modeLabel(preferences), chosenTotal, shortestTotal, joinWithAnd(top));
        if (!extras.isEmpty()) {
            line += ", while " + names[extras.get(0)] + " costs a bit more";
        }
        reasons.add(line + ".");
    }

    /** Weighted cost contributed by each factor, summed over the route. */
    private double[] factorTotals(PathResult route, Weights weights) {
        double[] totals = new double[6];
        for (Edge edge : route.getEdges()) {
            CostCalculator.CostBreakdown b = costCalculator.getCostBreakdown(edge, weights);
            totals[0] += b.weightedDistance();
            totals[1] += b.weightedTime();
            totals[2] += b.weightedPotholes();
            totals[3] += b.weightedQuality();
            totals[4] += b.weightedTraffic();
            totals[5] += b.weightedSafety();
        }
        return totals;
    }

    // ==================================================================
    // Notes about user limits
    // ==================================================================

    private static void addConstraintNotes(List<String> notes, PathResult shortest, RoutePreferences preferences) {
        if (preferences == null || !preferences.hasHardConstraints()) return;
        notes.add("Your limits: " + String.join("; ", preferences.describeConstraints()));
        addBlockedRoadNotes(notes, shortest, preferences);
    }

    /** Lists the roads of the shortest route that the user's limits exclude. */
    private static void addBlockedRoadNotes(List<String> notes, PathResult shortest, RoutePreferences preferences) {
        if (!shortest.isFound()) return;
        int listed = 0;
        int blocked = 0;
        for (Edge edge : shortest.getEdges()) {
            String reason = preferences.getViolationReason(edge);
            if (reason == null) continue;
            blocked++;
            if (listed < MAX_ROADS_LISTED) {
                notes.add(String.format("Shortest route not allowed: %s (%s -> %s) - %s", edge.getRoadName(),
                        edge.getSource().getName(), edge.getDestination().getName(), reason));
                listed++;
            }
        }
        if (blocked > listed) {
            notes.add(String.format("...and %d more blocked road(s) on the shortest route.", blocked - listed));
        }
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private static String modeLabel(RoutePreferences preferences) {
        RoutingMode mode = preferences.getMode();
        return (mode == RoutingMode.CUSTOM) ? "your custom weights" : mode.getDisplayName() + " weights";
    }

    private static void requireSameTrip(PathResult route, PathResult baseline) {
        if (route == null || baseline == null) {
            throw new IllegalArgumentException("Both routes are required.");
        }
        if (route.getSource().getId() != baseline.getSource().getId()
                || route.getDestination().getId() != baseline.getDestination().getId()) {
            throw new IllegalArgumentException("Routes must have the same source and destination.");
        }
    }

    /** Fraction (0..1) of {@code route}'s length that lies on roads also used by {@code other}. */
    static double sharedLengthFraction(PathResult route, PathResult other) {
        double length = route.getTotalDistance();
        if (length <= 0.0) return 1.0;
        Set<String> otherKeys = roadKeys(other);
        double shared = 0.0;
        for (Edge edge : route.getEdges()) {
            if (otherKeys.contains(roadKey(edge))) shared += edge.getDistance();
        }
        return shared / length;
    }

    private static Set<String> roadKeys(PathResult route) {
        Set<String> keys = new HashSet<>();
        for (Edge edge : route.getEdges()) keys.add(roadKey(edge));
        return keys;
    }

    /** Same key for A->B and B->A, so a road counts in either direction. */
    private static String roadKey(Edge edge) {
        int a = edge.getSource().getId();
        int b = edge.getDestination().getId();
        return Math.min(a, b) + "-" + Math.max(a, b);
    }
}
