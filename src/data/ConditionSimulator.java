package data;

import model.Edge;
import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Gives every road of a real map SIMULATED road conditions (potholes, road quality,
 * traffic, safety). OpenStreetMap has no such data, so this lets SmartRoute's
 * multi-criteria routing be tested on a real city's road layout.
 *
 * The values are generated, not measured. Anything produced with this class must be
 * labelled "simulated road conditions" in reports and outputs.
 *
 * Rules (all random draws come from one seeded Random, so the same seed always gives
 * exactly the same conditions):
 *
 *   1. Road type (OSM highway=*) sets the base ranges:
 *        main roads (motorway/trunk/primary/secondary): few potholes, good surface,
 *            heavy traffic, safe
 *        tertiary roads: in between
 *        local roads (residential/unclassified/living_street/road): more potholes,
 *            rougher surface, light traffic, less safe
 *   2. OSM surface tag: unpaved/dirt/gravel roads get severe potholes and poor quality;
 *      asphalt/concrete/paved roads get slightly better values. Street lighting
 *      (lit=yes) raises safety.
 *   3. Damage zones: circular areas where roads are badly damaged, as real road damage
 *      tends to be clustered. The effect is strongest at the centre and fades to zero
 *      at the edge.
 *   4. Busy centre: traffic rises towards the middle of the map.
 *
 * Both directions of a two-way road always get the same conditions.
 */
public final class ConditionSimulator {

    public static final long DEFAULT_SEED = 2026L;
    public static final int DEFAULT_DAMAGE_ZONES = 20;

    /** A circular damaged area. */
    public record DamageZone(double latitude, double longitude, double radiusKm) {
    }

    /** What was simulated, for printing and reports. */
    public record Summary(long seed, int roadsSimulated, List<DamageZone> zones, double centreLat, double centreLon,
                          double avgPothole, double avgQuality, double avgTraffic, double avgSafety,
                          int severePotholeRoads, int roadsInDamageZones) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT,
                    "SIMULATED conditions (seed %d) on %,d roads: avg potholes %.1f, quality %.1f, traffic %.1f, "
                            + "safety %.1f | %,d roads with severe potholes (>7) | %d damage zones covering %,d roads",
                    seed, roadsSimulated, avgPothole, avgQuality, avgTraffic, avgSafety,
                    severePotholeRoads, zones.size(), roadsInDamageZones);
        }
    }

    private ConditionSimulator() {
    }

    /** Applies simulated conditions with the default seed and number of damage zones. */
    public static Summary apply(RoadNetwork network, Map<Edge, OsmLoader.RoadTags> tags) {
        return apply(network, tags, DEFAULT_SEED, DEFAULT_DAMAGE_ZONES);
    }

    /**
     * Sets simulated RoadAttributes on every edge of {@code network}.
     *
     * @param tags OSM tags per edge (from OsmLoader.Result); edges without tags are treated as local roads
     */
    public static Summary apply(RoadNetwork network, Map<Edge, OsmLoader.RoadTags> tags, long seed, int damageZones) {
        if (network == null) throw new IllegalArgumentException("Network cannot be null.");
        Random random = new Random(seed);

        // Nodes sorted by ID so the random choices do not depend on HashMap order.
        List<Node> nodes = new ArrayList<>(network.getAllNodes());
        nodes.sort((a, b) -> Integer.compare(a.getId(), b.getId()));
        if (nodes.isEmpty()) {
            return new Summary(seed, 0, List.of(), 0, 0, 0, 0, 0, 0, 0, 0);
        }

        double centreLat = 0.0;
        double centreLon = 0.0;
        for (Node n : nodes) {
            centreLat += n.getLatitude();
            centreLon += n.getLongitude();
        }
        centreLat /= nodes.size();
        centreLon /= nodes.size();

        // Damage zones are centred on real intersections so they fall where the roads are.
        List<DamageZone> zones = new ArrayList<>();
        for (int i = 0; i < damageZones; i++) {
            Node c = nodes.get(random.nextInt(nodes.size()));
            zones.add(new DamageZone(c.getLatitude(), c.getLongitude(), uniform(random, 0.25, 0.60)));
        }
        Node centre = new Node(-1, "centre", centreLat, centreLon);

        // Edges in a fixed order (by source ID, then list order) for reproducibility.
        Map<String, RoadAttributes> byPhysicalRoad = new HashMap<>();
        double sumP = 0, sumQ = 0, sumT = 0, sumS = 0;
        int severe = 0;
        int inZones = 0;
        int count = 0;
        for (Node n : nodes) {
            for (Edge edge : network.getNeighbors(n.getId())) {
                String key = physicalKey(edge);
                RoadAttributes shared = byPhysicalRoad.get(key);
                boolean firstTime = shared == null;
                if (firstTime) {
                    OsmLoader.RoadTags t = tags == null ? null : tags.get(edge);
                    double zoneFactor = zoneFactor(edge, zones);
                    shared = simulate(random, t, zoneFactor, distanceToCentreKm(edge, centre));
                    byPhysicalRoad.put(key, shared);
                    if (zoneFactor > 0) inZones++;
                }
                edge.setAttributes(new RoadAttributes(shared.getPotholeSeverity(), shared.getRoadQuality(),
                        shared.getTrafficLevel(), shared.getSafetyScore()));
                if (firstTime) {
                    count++;
                    sumP += shared.getPotholeSeverity();
                    sumQ += shared.getRoadQuality();
                    sumT += shared.getTrafficLevel();
                    sumS += shared.getSafetyScore();
                    if (shared.getPotholeSeverity() > 7.0) severe++;
                }
            }
        }
        return new Summary(seed, count, zones, centreLat, centreLon,
                sumP / count, sumQ / count, sumT / count, sumS / count, severe, inZones);
    }

    private static RoadAttributes simulate(Random r, OsmLoader.RoadTags tags, double zoneFactor, double centreKm) {
        String highway = tags == null ? "residential" : tags.highway().replace("_link", "");
        double pothole;
        double quality;
        double traffic;
        double safety;
        switch (highway) {
            case "motorway", "trunk", "primary", "secondary" -> {
                pothole = uniform(r, 0.5, 2.5);
                quality = uniform(r, 7.0, 9.5);
                traffic = uniform(r, 5.0, 8.0);
                safety = uniform(r, 7.0, 9.0);
            }
            case "tertiary" -> {
                pothole = uniform(r, 1.5, 4.0);
                quality = uniform(r, 5.5, 8.0);
                traffic = uniform(r, 3.0, 6.0);
                safety = uniform(r, 6.0, 8.0);
            }
            default -> { // residential, unclassified, living_street, road
                pothole = uniform(r, 2.5, 5.5);
                quality = uniform(r, 4.0, 7.0);
                traffic = uniform(r, 0.5, 3.5);
                safety = uniform(r, 4.5, 7.5);
            }
        }

        String surface = tags == null ? "" : tags.surface();
        switch (surface) {
            case "unpaved", "dirt", "gravel", "ground", "sand", "earth", "mud" -> {
                pothole = Math.max(pothole, uniform(r, 7.0, 9.0));
                quality = Math.min(quality, uniform(r, 1.5, 3.5));
            }
            case "asphalt", "paved", "concrete", "concrete:plates" -> {
                pothole -= 1.0;
                quality += 0.8;
            }
            default -> { }
        }
        if (tags != null && "yes".equals(tags.lit())) safety += 1.0;

        // Damage zone: up to +5 pothole severity and -4 quality at the centre of a zone.
        pothole += 5.0 * zoneFactor;
        quality -= 4.0 * zoneFactor;

        // Busy centre: up to +2.5 traffic at the middle of the map, fading out over 2.5 km.
        traffic += 2.5 * Math.max(0.0, 1.0 - centreKm / 2.5);

        return new RoadAttributes(round1(pothole), round1(quality), round1(traffic), round1(safety));
    }

    /** 0 outside every zone, rising to 1 at a zone's centre (strongest zone wins). */
    static double zoneFactor(Edge edge, List<DamageZone> zones) {
        double lat = (edge.getSource().getLatitude() + edge.getDestination().getLatitude()) / 2.0;
        double lon = (edge.getSource().getLongitude() + edge.getDestination().getLongitude()) / 2.0;
        Node mid = new Node(-2, "mid", lat, lon);
        double best = 0.0;
        for (DamageZone z : zones) {
            double d = mid.distanceTo(new Node(-3, "zone", z.latitude(), z.longitude()));
            if (d < z.radiusKm()) best = Math.max(best, 1.0 - d / z.radiusKm());
        }
        return best;
    }

    private static double distanceToCentreKm(Edge edge, Node centre) {
        double lat = (edge.getSource().getLatitude() + edge.getDestination().getLatitude()) / 2.0;
        double lon = (edge.getSource().getLongitude() + edge.getDestination().getLongitude()) / 2.0;
        return new Node(-4, "mid", lat, lon).distanceTo(centre);
    }

    /** Same key for A->B and B->A on the same road, so both directions share conditions. */
    private static String physicalKey(Edge edge) {
        int a = edge.getSource().getId();
        int b = edge.getDestination().getId();
        return Math.min(a, b) + "-" + Math.max(a, b) + "-" + edge.getRoadName() + "-"
                + Math.round(edge.getDistance() * 1e6);
    }

    private static double uniform(Random r, double min, double max) {
        return min + (max - min) * r.nextDouble();
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
