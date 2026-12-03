package server;

import algo.AStar;
import algo.Dijkstra;
import cost.CostCalculator;
import data.MapCsv;
import data.SampleNetwork;
import model.Edge;
import model.Node;
import model.RoadNetwork;
import routing.RoutePlanner;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The maps the server can route on. The campus map is built in code; Patiala is loaded
 * from data/patiala_nodes.csv + data/patiala_roads.csv the first time it is requested.
 */
public final class MapRegistry {

    /** One loaded map with a planner per algorithm. */
    public record MapInfo(String id, String label, String description, boolean simulatedConditions,
                          RoadNetwork network, RoutePlanner dijkstra, RoutePlanner aStar,
                          double[] bounds, double[] center) {
    }

    public static final String CAMPUS = "campus";
    public static final String PATIALA = "patiala";

    private final Path dataDir;
    private final Map<String, MapInfo> loaded = new LinkedHashMap<>();

    public MapRegistry(Path dataDir) {
        this.dataDir = dataDir;
        loaded.put(CAMPUS, build(CAMPUS, "Thapar Campus",
                "Thapar University campus: 20 intersections with surveyed road-condition data.",
                false, SampleNetwork.createCampusNetwork()));
    }

    public List<String> ids() {
        return List.of(CAMPUS, PATIALA);
    }

    public boolean isAvailable(String id) {
        if (CAMPUS.equals(id)) return true;
        if (PATIALA.equals(id)) return Files.exists(patialaNodes()) && Files.exists(patialaRoads());
        return false;
    }

    /** Returns the map, loading it on first use. */
    public synchronized MapInfo get(String id) throws IOException {
        MapInfo info = loaded.get(id);
        if (info != null) return info;
        if (!PATIALA.equals(id)) throw new IllegalArgumentException("Unknown map: " + id);
        if (!isAvailable(PATIALA)) {
            throw new IOException("Patiala map files not found in " + dataDir.toAbsolutePath()
                    + ". Run: java -cp out PatialaMapBuilder");
        }
        RoadNetwork network = MapCsv.load(patialaNodes(), patialaRoads());
        info = build(PATIALA, "Patiala City",
                "Real Patiala road network from OpenStreetMap with SIMULATED road conditions.",
                true, network);
        loaded.put(PATIALA, info);
        return info;
    }

    public String label(String id) {
        return PATIALA.equals(id) ? "Patiala City" : "Thapar Campus";
    }

    private Path patialaNodes() { return dataDir.resolve("patiala_nodes.csv"); }
    private Path patialaRoads() { return dataDir.resolve("patiala_roads.csv"); }

    private static MapInfo build(String id, String label, String description, boolean simulated, RoadNetwork network) {
        CostCalculator calculator = new CostCalculator();
        double minLat = Double.POSITIVE_INFINITY, minLon = Double.POSITIVE_INFINITY;
        double maxLat = Double.NEGATIVE_INFINITY, maxLon = Double.NEGATIVE_INFINITY;
        double sumLat = 0, sumLon = 0;
        for (Node n : network.getAllNodes()) {
            minLat = Math.min(minLat, n.getLatitude());
            maxLat = Math.max(maxLat, n.getLatitude());
            minLon = Math.min(minLon, n.getLongitude());
            maxLon = Math.max(maxLon, n.getLongitude());
            sumLat += n.getLatitude();
            sumLon += n.getLongitude();
        }
        int count = Math.max(1, network.getTotalNodes());
        // Initial view: the area holding the middle 96% of intersections, so a few long
        // highways leaving the city do not zoom the map out too far.
        double[] lats = network.getAllNodes().stream().mapToDouble(Node::getLatitude).sorted().toArray();
        double[] lons = network.getAllNodes().stream().mapToDouble(Node::getLongitude).sorted().toArray();
        double[] bounds = lats.length < 50
                ? new double[]{minLat, minLon, maxLat, maxLon}
                : new double[]{lats[lats.length * 2 / 100], lons[lons.length * 2 / 100],
                               lats[lats.length * 98 / 100], lons[lons.length * 98 / 100]};
        return new MapInfo(id, label, description, simulated, network,
                new RoutePlanner(network, calculator, new Dijkstra()),
                new RoutePlanner(network, calculator, new AStar()),
                bounds,
                new double[]{sumLat / count, sumLon / count});
    }

    /** Intersections as compact rows: [id, name, lat, lon]. */
    public static List<Object[]> nodeRows(RoadNetwork network) {
        List<Node> nodes = new ArrayList<>(network.getAllNodes());
        nodes.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        List<Object[]> rows = new ArrayList<>(nodes.size());
        for (Node n : nodes) {
            rows.add(new Object[]{n.getId(), n.getName(), n.getLatitude(), n.getLongitude()});
        }
        return rows;
    }

    /**
     * Each physical road once (both directions of a two-way road share conditions):
     * [lat1, lon1, lat2, lon2, pothole, quality, traffic, safety, name].
     */
    public static List<Object[]> roadRows(RoadNetwork network) {
        Set<String> seen = new HashSet<>();
        List<Object[]> rows = new ArrayList<>();
        List<Node> nodes = new ArrayList<>(network.getAllNodes());
        nodes.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        for (Node n : nodes) {
            for (Edge e : network.getNeighbors(n.getId())) {
                int a = e.getSource().getId();
                int b = e.getDestination().getId();
                String key = Math.min(a, b) + "-" + Math.max(a, b) + "-" + Math.round(e.getDistance() * 1e6);
                if (!seen.add(key)) continue;
                rows.add(new Object[]{
                        e.getSource().getLatitude(), e.getSource().getLongitude(),
                        e.getDestination().getLatitude(), e.getDestination().getLongitude(),
                        e.getPotholeSeverity(), e.getRoadQuality(), e.getTrafficLevel(), e.getSafetyScore(),
                        e.getRoadName()});
            }
        }
        return rows;
    }
}
