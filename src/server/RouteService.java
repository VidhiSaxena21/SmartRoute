package server;

import algo.PathResult;
import config.RoutePreferences;
import cost.RoutingMode;
import cost.Weights;
import explain.RouteExplainer;
import explain.RouteExplanation;
import explain.RouteMetrics;
import model.Edge;
import model.Node;
import routing.RoutePlanner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns one route request from the web page into a JSON-ready answer, using only the
 * existing Java engine: RoutePlanner (Dijkstra / A*), RoutePreferences, the cost
 * function, AlternativeRouteFinder and the Module 7 explanation engine.
 *
 * Request parameters (all strings, from the URL query):
 *   map        campus | patiala
 *   from, to   intersection IDs
 *   mode       SHORTEST | FASTEST | SMOOTHEST | BALANCED | CUSTOM   (default BALANCED)
 *   w          CUSTOM weights "distance,time,potholes,quality,traffic,safety" (normalised by Weights)
 *   maxPothole, maxTraffic, minSafety    optional hard limits on a 0-10 scale
 *   algorithm  astar | dijkstra  (default astar): which search finds the routes
 *   alternatives  how many alternative routes to look for (0-3, default 2)
 */
public final class RouteService {

    private final MapRegistry maps;

    public RouteService(MapRegistry maps) {
        this.maps = maps;
    }

    /** Thrown for bad input; becomes HTTP 400. */
    public static final class BadRequest extends RuntimeException {
        private static final long serialVersionUID = 1L;

        public BadRequest(String message) {
            super(message);
        }
    }

    public Map<String, Object> route(Map<String, String> q) throws Exception {
        String mapId = q.getOrDefault("map", MapRegistry.CAMPUS);
        if (!maps.ids().contains(mapId)) throw new BadRequest("Unknown map '" + mapId + "'.");
        MapRegistry.MapInfo map = maps.get(mapId);

        int from = intParam(q, "from");
        int to = intParam(q, "to");
        Node source = map.network().getNode(from);
        Node destination = map.network().getNode(to);
        if (source == null) throw new BadRequest("Unknown start location " + from + ".");
        if (destination == null) throw new BadRequest("Unknown destination " + to + ".");

        RoutePreferences preferences = preferences(q);
        boolean useDijkstra = "dijkstra".equalsIgnoreCase(q.getOrDefault("algorithm", "astar"));
        RoutePlanner planner = useDijkstra ? map.dijkstra() : map.aStar();
        int alternativeCount = Math.max(0, Math.min(3, (int) doubleParam(q, "alternatives", 2)));

        // Main searches with the selected algorithm.
        PathResult shortest = planner.findShortestRoute(from, to);
        PathResult chosen = planner.findRoute(from, to, preferences);

        // Same searches with the other algorithm, only for the engine statistics.
        RoutePlanner other = useDijkstra ? map.aStar() : map.dijkstra();
        PathResult chosenOther = other.findRoute(from, to, preferences);
        PathResult shortestOther = other.findShortestRoute(from, to);

        RouteExplainer explainer = new RouteExplainer(planner.getCostCalculator());
        RouteExplanation explanation = explainer.explain(chosen, shortest, preferences);

        List<Map<String, Object>> alternatives = new ArrayList<>();
        if (chosen.isFound() && from != to && alternativeCount > 0) {
            List<PathResult> routes = planner.findAlternativeRoutes(from, to, preferences, alternativeCount + 1);
            int rank = 2;
            for (PathResult alt : routes) {
                if (alt.getNodeIds().equals(chosen.getNodeIds())) continue;
                if (alternatives.size() >= alternativeCount) break;
                RouteExplanation altExplanation = explainer.explainAlternative(alt, chosen, rank++);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("route", routeJson(alt));
                entry.put("explanation", explanationJson(altExplanation));
                alternatives.add(entry);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("map", mapId);
        out.put("simulatedConditions", map.simulatedConditions());
        out.put("from", nodeJson(source));
        out.put("to", nodeJson(destination));
        out.put("mode", preferences.getMode().name());
        out.put("modeLabel", preferences.getMode().getDisplayName());
        out.put("weights", weightsJson(preferences.getWeights()));
        out.put("constraints", preferences.describeConstraints());
        out.put("algorithm", useDijkstra ? "Dijkstra" : "A*");
        out.put("found", chosen.isFound());
        out.put("recommended", routeJson(chosen));
        out.put("shortest", routeJson(shortest));
        out.put("explanation", explanationJson(explanation));
        out.put("alternatives", alternatives);

        Map<String, Object> engine = new LinkedHashMap<>();
        PathResult dChosen = useDijkstra ? chosen : chosenOther;
        PathResult aChosen = useDijkstra ? chosenOther : chosen;
        PathResult dShort = useDijkstra ? shortest : shortestOther;
        PathResult aShort = useDijkstra ? shortestOther : shortest;
        engine.put("recommended", Map.of("dijkstra", stats(dChosen), "astar", stats(aChosen)));
        engine.put("shortest", Map.of("dijkstra", stats(dShort), "astar", stats(aShort)));
        engine.put("networkNodes", map.network().getTotalNodes());
        engine.put("networkEdges", map.network().getTotalEdges());
        out.put("engine", engine);
        return out;
    }

    // ==================================================================
    // Request parsing
    // ==================================================================

    static RoutePreferences preferences(Map<String, String> q) {
        String modeText = q.getOrDefault("mode", "BALANCED").trim().toUpperCase();
        RoutingMode mode;
        try {
            mode = RoutingMode.valueOf(modeText);
        } catch (IllegalArgumentException e) {
            throw new BadRequest("Unknown mode '" + modeText + "'.");
        }

        RoutePreferences.Builder builder = RoutePreferences.builder();
        if (mode == RoutingMode.CUSTOM) {
            String w = q.get("w");
            if (w == null || w.isBlank()) throw new BadRequest("Custom mode needs six weights.");
            String[] parts = w.split(",");
            if (parts.length != 6) throw new BadRequest("Custom mode needs exactly six weights.");
            double[] v = new double[6];
            for (int i = 0; i < 6; i++) {
                try {
                    v[i] = Double.parseDouble(parts[i].trim());
                } catch (NumberFormatException e) {
                    throw new BadRequest("Weight '" + parts[i] + "' is not a number.");
                }
            }
            try {
                builder.customWeights(v[0], v[1], v[2], v[3], v[4], v[5]);
            } catch (IllegalArgumentException e) {
                throw new BadRequest(e.getMessage());
            }
        } else {
            builder.mode(mode);
        }

        try {
            if (has(q, "maxPothole")) builder.avoidPotholesAbove(doubleParam(q, "maxPothole", 10));
            if (has(q, "maxTraffic")) builder.avoidTrafficAbove(doubleParam(q, "maxTraffic", 10));
            if (has(q, "minSafety")) builder.requireSafetyAtLeast(doubleParam(q, "minSafety", 0));
        } catch (IllegalArgumentException e) {
            throw new BadRequest(e.getMessage());
        }
        return builder.build();
    }

    private static boolean has(Map<String, String> q, String key) {
        String v = q.get(key);
        return v != null && !v.isBlank();
    }

    private static int intParam(Map<String, String> q, String key) {
        String v = q.get(key);
        if (v == null || v.isBlank()) throw new BadRequest("Missing parameter '" + key + "'.");
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            throw new BadRequest("Parameter '" + key + "' must be a whole number.");
        }
    }

    private static double doubleParam(Map<String, String> q, String key, double fallback) {
        String v = q.get(key);
        if (v == null || v.isBlank()) return fallback;
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            throw new BadRequest("Parameter '" + key + "' must be a number.");
        }
    }

    // ==================================================================
    // JSON shapes
    // ==================================================================

    static Map<String, Object> nodeJson(Node n) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", n.getId());
        m.put("name", n.getName());
        m.put("lat", n.getLatitude());
        m.put("lon", n.getLongitude());
        return m;
    }

    static Map<String, Object> routeJson(PathResult route) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("found", route.isFound());
        m.put("algorithm", route.getAlgorithmName());
        m.put("nodesExplored", route.getNodesExplored());
        m.put("runtimeMs", route.getRuntimeMillis());
        if (!route.isFound()) return m;

        m.put("nodeIds", route.getNodeIds());
        List<double[]> coordinates = new ArrayList<>();
        for (Node n : route.getNodes()) coordinates.add(new double[]{n.getLatitude(), n.getLongitude()});
        m.put("coordinates", coordinates);

        // Road names in driving order, without repeating the same road for consecutive segments.
        List<String> roads = new ArrayList<>();
        for (Edge e : route.getEdges()) {
            String name = e.getRoadName();
            if (roads.isEmpty() || !roads.get(roads.size() - 1).equals(name)) roads.add(name);
        }
        m.put("roads", roads);

        RouteMetrics r = RouteMetrics.of(route);
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("distanceKm", r.getDistanceKm());
        metrics.put("timeMin", r.getTimeMin());
        metrics.put("potholeExposure", r.getPotholeExposure());
        metrics.put("maxPothole", r.getMaxPothole());
        metrics.put("severeRoads", r.getSevereSegments());
        metrics.put("severeKm", r.getSevereKm());
        metrics.put("avgQuality", r.getAvgQuality());
        metrics.put("avgSafety", r.getAvgSafety());
        metrics.put("avgTraffic", r.getAvgTraffic());
        metrics.put("segments", r.getSegmentCount());
        m.put("metrics", metrics);
        return m;
    }

    static Map<String, Object> explanationJson(RouteExplanation e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("verdict", e.getVerdict().name());
        m.put("headline", e.getHeadline());
        m.put("simple", e.getSimpleSummary());
        m.put("tags", e.getTags());
        m.put("details", e.getDetails());
        m.put("reasons", e.getReasons());
        m.put("notes", e.getNotes());
        Map<String, Object> deltas = new LinkedHashMap<>();
        deltas.put("distanceKm", e.getDistanceDeltaKm());
        deltas.put("distancePct", e.getDistanceDeltaPercent());
        deltas.put("timeMin", e.getTimeDeltaMin());
        deltas.put("exposure", e.getPotholeExposureDelta());
        deltas.put("exposurePct", e.getPotholeExposureChangePercent());
        deltas.put("quality", e.getQualityDelta());
        deltas.put("safety", e.getSafetyDelta());
        deltas.put("traffic", e.getTrafficDelta());
        m.put("deltas", deltas);
        return m;
    }

    private static Map<String, Object> weightsJson(Weights w) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("distance", w.getDistanceWeight());
        m.put("time", w.getTravelTimeWeight());
        m.put("potholes", w.getPotholeWeight());
        m.put("quality", w.getRoadQualityWeight());
        m.put("traffic", w.getTrafficWeight());
        m.put("safety", w.getSafetyWeight());
        return m;
    }

    private static Map<String, Object> stats(PathResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("nodesExplored", r.getNodesExplored());
        m.put("runtimeMs", r.getRuntimeMillis());
        m.put("found", r.isFound());
        return m;
    }
}
