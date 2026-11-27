package explain;

import java.util.List;

/**
 * Result of explaining one route against a baseline route (Module 7).
 *
 * Contains both human-readable text (headline, details, reasons, notes) and the raw
 * differences as numbers, so the UI (Module 9) and Evaluation (Module 8) can use the
 * figures without parsing text.
 *
 * Sign convention for all deltas: chosen minus baseline.
 *   distance/time/exposure/traffic: negative = chosen is better
 *   quality/safety:                 positive = chosen is better
 */
public final class RouteExplanation {

    public enum Verdict {
        /** Chosen route is exactly the baseline route. */
        SAME_AS_SHORTEST,
        /** Chosen route is at least as good on every factor and better on some. */
        BETTER_ON_ALL_COUNTS,
        /** Chosen route gains on some factors and gives up something on others. */
        TRADE_OFF,
        /** Different roads, but practically identical numbers on every factor. */
        EQUIVALENT,
        /** No route exists (disconnected graph or every route blocked by limits). */
        NO_ROUTE,
        /** Source and destination are the same place. */
        SAME_PLACE
    }

    private final Verdict verdict;
    private final String headline;
    private final List<String> details;
    private final List<String> reasons;
    private final List<String> notes;
    private final List<String> simpleSummary;
    private final List<String> tags;
    private final RouteMetrics chosen;
    private final RouteMetrics baseline;

    RouteExplanation(Verdict verdict, String headline, List<String> details, List<String> reasons,
                     List<String> notes, List<String> simpleSummary, List<String> tags,
                     RouteMetrics chosen, RouteMetrics baseline) {
        this.verdict = verdict;
        this.simpleSummary = List.copyOf(simpleSummary);
        this.tags = List.copyOf(tags);
        this.headline = headline;
        this.details = List.copyOf(details);
        this.reasons = List.copyOf(reasons);
        this.notes = List.copyOf(notes);
        this.chosen = chosen;
        this.baseline = baseline;
    }

    public Verdict getVerdict() { return verdict; }

    // ------------------------------------------------------------------
    // Simple view: what the driver sees by default in the UI
    // ------------------------------------------------------------------

    /**
     * Driver-friendly summary, at most 3 short lines, plain words, no percentages,
     * scores or jargon. Example:
     *   "6 min faster, smoother ride, less traffic"
     *   "Only 240 m longer than the direct route"
     *   "Avoids heavy traffic on Hostel South Promenade"
     */
    public List<String> getSimpleSummary() { return simpleSummary; }

    /** The simple summary as one block of text, one line per entry. */
    public String getSimpleText() { return String.join(System.lineSeparator(), simpleSummary); }

    /** Short labels for UI chips, e.g. ["6 min faster", "Smoother", "Less traffic", "+240 m"]. */
    public List<String> getTags() { return tags; }

    // ------------------------------------------------------------------
    // Detailed view: shown behind a "Show details" option
    // ------------------------------------------------------------------

    /** One-sentence summary, e.g. "Recommended route is 0.24 km longer but 6.5 min faster ..." */
    public String getHeadline() { return headline; }
    /** One line per factor (distance, time, potholes, quality, safety, traffic). */
    public List<String> getDetails() { return details; }
    /** Why the route was chosen: roads it avoids and the factors that drove the choice. */
    public List<String> getReasons() { return reasons; }
    /** Extra context: active user limits, roads the limits excluded. */
    public List<String> getNotes() { return notes; }
    /** Metrics of the explained route; null when there is no route. */
    public RouteMetrics getChosenMetrics() { return chosen; }
    /** Metrics of the route it is compared with; may be null. */
    public RouteMetrics getBaselineMetrics() { return baseline; }

    public boolean hasComparison() {
        return chosen != null && baseline != null && chosen.isFound() && baseline.isFound();
    }

    // ------------------------------------------------------------------
    // Raw differences (NaN when there is nothing to compare)
    // ------------------------------------------------------------------

    public double getDistanceDeltaKm() {
        return hasComparison() ? chosen.getDistanceKm() - baseline.getDistanceKm() : Double.NaN;
    }

    /** Percentage change in distance; NaN if the baseline has zero length. */
    public double getDistanceDeltaPercent() {
        if (!hasComparison() || baseline.getDistanceKm() <= 0.0) return Double.NaN;
        return 100.0 * getDistanceDeltaKm() / baseline.getDistanceKm();
    }

    public double getTimeDeltaMin() {
        return hasComparison() ? chosen.getTimeMin() - baseline.getTimeMin() : Double.NaN;
    }

    public double getPotholeExposureDelta() {
        return hasComparison() ? chosen.getPotholeExposure() - baseline.getPotholeExposure() : Double.NaN;
    }

    /**
     * Percentage change in pothole exposure (negative = fewer potholes).
     * NaN when the baseline has no pothole exposure (a percentage is meaningless then).
     */
    public double getPotholeExposureChangePercent() {
        if (!hasComparison() || baseline.getPotholeExposure() <= 0.0) return Double.NaN;
        return 100.0 * getPotholeExposureDelta() / baseline.getPotholeExposure();
    }

    public double getQualityDelta() {
        return hasComparison() ? chosen.getAvgQuality() - baseline.getAvgQuality() : Double.NaN;
    }

    public double getSafetyDelta() {
        return hasComparison() ? chosen.getAvgSafety() - baseline.getAvgSafety() : Double.NaN;
    }

    public double getTrafficDelta() {
        return hasComparison() ? chosen.getAvgTraffic() - baseline.getAvgTraffic() : Double.NaN;
    }

    // ------------------------------------------------------------------
    // Display
    // ------------------------------------------------------------------

    /** Full detailed explanation (headline, every factor, reasons, notes) for "Show details". */
    public String format() {
        StringBuilder sb = new StringBuilder();
        sb.append(headline).append(System.lineSeparator());
        appendSection(sb, "Comparison", details);
        appendSection(sb, "Why this route", reasons);
        appendSection(sb, "Notes", notes);
        return sb.toString();
    }

    private static void appendSection(StringBuilder sb, String title, List<String> lines) {
        if (lines.isEmpty()) return;
        sb.append("  ").append(title).append(':').append(System.lineSeparator());
        for (String line : lines) {
            sb.append("    - ").append(line).append(System.lineSeparator());
        }
    }

    @Override
    public String toString() {
        return "[" + verdict + "] " + headline;
    }
}
