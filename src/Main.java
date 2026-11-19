import cost.CostCalculator;
import cost.RoutingMode;
import cost.Weights;
import data.SampleNetwork;
import model.Edge;
import model.RoadNetwork;

public class Main {

    public static void main(String[] args) {
        System.out.println("========================================================================================================");
        System.out.println("                     SMARTROUTE - MODULE 3: COST CALCULATION ENGINE                                     ");
        System.out.println("              Multi-Criteria Weighted Objective Function & Routing Modes                               ");
        System.out.println("========================================================================================================\n");

        // 1. Initialize Network and Cost Calculator
        RoadNetwork campusNetwork = SampleNetwork.createCampusNetwork();
        CostCalculator costCalculator = new CostCalculator();

        // 2. Display Calibrated Weight Configurations (From User Specification)
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.println("CALIBRATED WEIGHT CONFIGURATIONS (Module 3 Spec):");
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.printf("%-12s | %-8s | %-11s | %-8s | %-15s | %-7s | %-14s | %-5s%n",
                "Mode", "Distance", "Travel Time", "Potholes", "Quality Penalty", "Traffic", "Safety Penalty", "Total");
        System.out.println("--------------------------------------------------------------------------------------------------------");

        for (RoutingMode mode : new RoutingMode[]{RoutingMode.SHORTEST, RoutingMode.FASTEST, RoutingMode.SMOOTHEST, RoutingMode.BALANCED}) {
            Weights w = Weights.forMode(mode);
            System.out.printf("%-12s | %8.2f | %11.2f | %8.2f | %15.2f | %7.2f | %14.2f | %5.2f%n",
                    mode.name(),
                    w.getDistanceWeight(),
                    w.getTravelTimeWeight(),
                    w.getPotholeWeight(),
                    w.getRoadQualityWeight(),
                    w.getTrafficWeight(),
                    w.getSafetyWeight(),
                    w.getTotalWeight());
        }
        System.out.println("--------------------------------------------------------------------------------------------------------\n");

        // 3. Compare Multi-Criteria Edge Costs Across Different Modes
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.println("EDGE COST EVALUATIONS ACROSS MODES (C(e) = wd*D + wt*T + wp*P + wq*Q + wc*G + ws*S):");
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.printf("%-26s | %-20s | %-8s | %-8s | %-9s | %-8s%n",
                "Road Segment", "Key Condition", "SHORTEST", "FASTEST", "SMOOTHEST", "BALANCED");
        System.out.println("--------------------------------------------------------------------------------------------------------");

        // Select key segments representing different conditions
        Edge[] testEdges = {
                campusNetwork.getEdge(8, 2),   // Central Spine: Smooth, low traffic
                campusNetwork.getEdge(13, 14), // Southern Corridor: Heavy traffic
                campusNetwork.getEdge(18, 19), // SBOP/Audi: Severe potholes (9.0/10)
                campusNetwork.getEdge(6, 7),   // North Campus: Moderate potholes (6.0/10)
                campusNetwork.getEdge(2, 3)    // Academic Walkway: Excellent quality
        };

        for (Edge e : testEdges) {
            String conditionDesc = getConditionSummary(e);
            double cShort = costCalculator.calculateCost(e, RoutingMode.SHORTEST);
            double cFast = costCalculator.calculateCost(e, RoutingMode.FASTEST);
            double cSmooth = costCalculator.calculateCost(e, RoutingMode.SMOOTHEST);
            double cBal = costCalculator.calculateCost(e, RoutingMode.BALANCED);

            System.out.printf("%-26s | %-20s | %8.4f | %8.4f | %9.4f | %8.4f%n",
                    e.getRoadName() + " (" + e.getSource().getId() + "->" + e.getDestination().getId() + ")",
                    conditionDesc,
                    cShort, cFast, cSmooth, cBal);
        }
        System.out.println("--------------------------------------------------------------------------------------------------------\n");

        // 4. Detailed Factor-by-Factor Cost Breakdown
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.println("FACTOR-BY-FACTOR COST BREAKDOWN (Explaining Mode Trade-offs):");
        System.out.println("--------------------------------------------------------------------------------------------------------");

        Edge potholeEdge = campusNetwork.getEdge(18, 19); // Auditorium Approach Road
        System.out.println("Analyzing: " + potholeEdge.getRoadName() + " [" + potholeEdge.getSource().getName() + " -> " + potholeEdge.getDestination().getName() + "]");
        System.out.printf("  Attributes: Dist=%.2f km, Time=%.1f min, Potholes=%.1f/10, Quality=%.1f/10, Traffic=%.1f/10, Safety=%.1f/10%n%n",
                potholeEdge.getDistance(), potholeEdge.getEstimatedTime(), potholeEdge.getPotholeSeverity(),
                potholeEdge.getRoadQuality(), potholeEdge.getTrafficLevel(), potholeEdge.getSafetyScore());

        for (RoutingMode mode : new RoutingMode[]{RoutingMode.SHORTEST, RoutingMode.FASTEST, RoutingMode.SMOOTHEST, RoutingMode.BALANCED}) {
            CostCalculator.CostBreakdown bd = costCalculator.getCostBreakdown(potholeEdge, Weights.forMode(mode));
            System.out.printf("  [%-9s] Total Cost = %6.4f | (wd*D=%.3f, wt*T=%.3f, wp*P=%.3f, wq*Q=%.3f, wc*G=%.3f, ws*S=%.3f)%n",
                    mode.name(), bd.totalCost(),
                    bd.weightedDistance(), bd.weightedTime(), bd.weightedPotholes(),
                    bd.weightedQuality(), bd.weightedTraffic(), bd.weightedSafety());
        }
        System.out.println();

        // 5. Test Hard Constraint Threshold (Avoid Potholes > 7.0)
        System.out.println("--------------------------------------------------------------------------------------------------------");
        System.out.println("HARD CONSTRAINT FILTERING TEST (Avoid Potholes > 7.0):");
        System.out.println("--------------------------------------------------------------------------------------------------------");
        costCalculator.setMaxPotholeThreshold(7.0);
        System.out.println("  Configured max allowable pothole threshold: 7.0 / 10");

        double costNormal = costCalculator.calculateCost(campusNetwork.getEdge(8, 2), RoutingMode.SMOOTHEST);
        double costPothole = costCalculator.calculateCost(potholeEdge, RoutingMode.SMOOTHEST);

        System.out.printf("  Central Spine (Potholes: %.1f) -> Cost: %.4f (Allowed)%n",
                campusNetwork.getEdge(8, 2).getPotholeSeverity(), costNormal);
        System.out.printf("  Audi Approach (Potholes: %.1f) -> Cost: %s (Filtered / Prohibited)%n",
                potholeEdge.getPotholeSeverity(), costPothole == Double.POSITIVE_INFINITY ? "INFINITY [EDGE EXCLUDED]" : String.valueOf(costPothole));

        // Reset constraint
        costCalculator.setMaxPotholeThreshold(null);

        // 6. Custom User Preferences Test
        System.out.println("\n--------------------------------------------------------------------------------------------------------");
        System.out.println("CUSTOM USER PREFERENCES TEST (Custom Weights):");
        System.out.println("--------------------------------------------------------------------------------------------------------");
        // User sets custom weights: e.g. 50% safety, 50% road quality
        Weights customSafetyWeights = Weights.custom(0.0, 0.0, 0.0, 0.50, 0.0, 0.50);
        System.out.println("  Custom Safety-First Weights: " + customSafetyWeights);
        double customCostSpine = costCalculator.calculateCost(campusNetwork.getEdge(8, 2), customSafetyWeights);
        double customCostAudi = costCalculator.calculateCost(potholeEdge, customSafetyWeights);
        System.out.printf("  Safe Spine Road Cost: %.4f | Hazardous Audi Road Cost: %.4f%n", customCostSpine, customCostAudi);

        System.out.println("\n>>> Module 3: Cost Calculation Engine successfully completed and calibrated!");
    }

    private static String getConditionSummary(Edge e) {
        if (e.getPotholeSeverity() >= 8.0) return "Potholes: " + e.getPotholeSeverity();
        if (e.getTrafficLevel() >= 8.0) return "Traffic: " + e.getTrafficLevel();
        if (e.getRoadQuality() >= 9.0) return "Smooth Quality: " + e.getRoadQuality();
        if (e.getPotholeSeverity() >= 5.0) return "Warning: " + e.getPotholeSeverity();
        return "Normal";
    }
}
