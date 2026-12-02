package data;

import model.Edge;
import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;

import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * Loads a real road network from an OpenStreetMap XML extract (.osm or .osm.gz)
 * into a {@link RoadNetwork}. Used by Module 8 to compare Dijkstra and A* on the
 * real Patiala road map; it is also a first step towards Module 10 (OSM import).
 *
 * How OSM stores roads: a "way" is a road drawn as a chain of points ("nodes").
 * Many of those points are only bends. For routing we only need the points where
 * a driver can make a choice, so the loader:
 *
 *   1. Reads every node's coordinates and every drivable road way.
 *   2. Marks a point as an INTERSECTION if it is the start/end of a way or is shared
 *      by two or more ways (or visited twice by the same way, e.g. a loop).
 *   3. Splits every way at its intersections. Each piece becomes one edge whose
 *      length is the sum of its straight segments, so bends still count.
 *   4. Respects one-way roads (oneway=yes/-1, roundabouts, motorways).
 *   5. Keeps only the largest strongly connected component, i.e. the biggest set of
 *      intersections where every one can reach every other one. Roads cut off at the
 *      edge of the map box would otherwise make random trips "unreachable".
 *
 * Kept road types: motorway, trunk, primary, secondary, tertiary (and their _link
 * ramps), unclassified, residential, living_street, road.
 * Skipped: service roads (driveways, parking aisles), footpaths, tracks, cycleways,
 * roads under construction, and roads tagged access=private/no.
 *
 * OSM has no pothole/traffic/safety data, so every road gets neutral default
 * conditions; speed limits come from the maxspeed tag or a default per road type.
 *
 * Map data (c) OpenStreetMap contributors, ODbL. https://www.openstreetmap.org/copyright
 */
public final class OsmLoader {

    /** Road types (OSM highway=*) that cars drive on, excluding service roads. */
    static final Set<String> DRIVABLE_TYPES = Set.of(
            "motorway", "motorway_link", "trunk", "trunk_link",
            "primary", "primary_link", "secondary", "secondary_link",
            "tertiary", "tertiary_link", "unclassified", "residential",
            "living_street", "road");

    /** Edges shorter than this (duplicate points) are stored with this length instead. */
    static final double MIN_EDGE_KM = 0.001;

    private OsmLoader() {
    }

    /** Numbers describing what was loaded, for reports and the eval. */
    public record Stats(int osmNodesRead, int roadWaysUsed, int roadWaysSkipped,
                        int intersectionsFound, int nodesKept, int directedEdgesKept,
                        int oneWayEdges, double totalRoadKm) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT,
                    "%,d OSM points read | %,d roads used (%,d skipped) | %,d intersections found | "
                            + "largest connected network: %,d intersections, %,d directed road segments "
                            + "(%,d one-way), %.1f km of road",
                    osmNodesRead, roadWaysUsed, roadWaysSkipped, intersectionsFound,
                    nodesKept, directedEdgesKept, oneWayEdges, totalRoadKm);
        }
    }

    /** OSM tags of a road segment that later steps (e.g. ConditionSimulator) can use. Missing tags are "". */
    public record RoadTags(String highway, String surface, String lit) {
    }

    /**
     * The loaded network, its statistics, and the OSM tags of every edge
     * (keyed by the Edge object itself).
     */
    public record Result(RoadNetwork network, Stats stats, Map<Edge, RoadTags> roadTags) {
    }

    /** One drivable OSM way: its point IDs and the tags we use. */
    private record Way(long[] nodeRefs, String name, String highway, int oneway, double speedKmh, RoadTags tags) {
    }

    /** One graph edge before it is added to the RoadNetwork (indices into the intersection list). */
    private record Segment(int from, int to, double km, String name, double speedKmh,
                           boolean oneWay, boolean countsTowardKm, RoadTags tags) {
    }

    /**
     * Loads an .osm or .osm.gz file.
     *
     * @throws IOException if the file cannot be read or is not valid OSM XML
     */
    public static Result load(String path) throws IOException {
        return load(Path.of(path));
    }

    public static Result load(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new IOException("OSM file not found: " + path.toAbsolutePath());
        }
        Map<Long, double[]> coordinates = new HashMap<>();
        List<Way> ways = new ArrayList<>();
        int[] skipped = new int[1];

        try (InputStream raw = new BufferedInputStream(Files.newInputStream(path), 1 << 16);
             InputStream in = path.toString().endsWith(".gz") ? new GZIPInputStream(raw, 1 << 16) : raw) {
            parse(in, coordinates, ways, skipped);
        } catch (XMLStreamException e) {
            throw new IOException("Could not parse OSM XML in " + path + ": " + e.getMessage(), e);
        }
        return build(coordinates, ways, skipped[0]);
    }

    // ==================================================================
    // Step 1: read the XML (streaming, so the 19 MB file is never held as a tree)
    // ==================================================================

    private static void parse(InputStream in, Map<Long, double[]> coordinates, List<Way> ways, int[] skipped)
            throws XMLStreamException {
        XMLInputFactory factory = XMLInputFactory.newInstance();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, false);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
        XMLStreamReader xml = factory.createXMLStreamReader(in, "UTF-8");

        boolean inWay = false;
        List<Long> refs = new ArrayList<>();
        Map<String, String> tags = new HashMap<>();

        while (xml.hasNext()) {
            int event = xml.next();
            if (event == XMLStreamConstants.START_ELEMENT) {
                switch (xml.getLocalName()) {
                    case "node" -> {
                        String lat = xml.getAttributeValue(null, "lat");
                        String lon = xml.getAttributeValue(null, "lon");
                        if (lat != null && lon != null) {
                            coordinates.put(Long.parseLong(xml.getAttributeValue(null, "id")),
                                    new double[]{Double.parseDouble(lat), Double.parseDouble(lon)});
                        }
                    }
                    case "way" -> {
                        inWay = true;
                        refs.clear();
                        tags.clear();
                    }
                    case "nd" -> {
                        if (inWay) refs.add(Long.parseLong(xml.getAttributeValue(null, "ref")));
                    }
                    case "tag" -> {
                        if (inWay) tags.put(xml.getAttributeValue(null, "k"), xml.getAttributeValue(null, "v"));
                    }
                    default -> { }
                }
            } else if (event == XMLStreamConstants.END_ELEMENT && "way".equals(xml.getLocalName())) {
                inWay = false;
                String highway = tags.get("highway");
                if (highway == null) continue;                       // not a road (building, river, ...)
                if (!DRIVABLE_TYPES.contains(highway) || isPrivate(tags) || refs.size() < 2) {
                    skipped[0]++;
                    continue;
                }
                long[] nodeRefs = refs.stream().mapToLong(Long::longValue).toArray();
                RoadTags roadTags = new RoadTags(highway, tags.getOrDefault("surface", ""), tags.getOrDefault("lit", ""));
                ways.add(new Way(nodeRefs, roadName(tags, highway), highway, onewayDirection(tags, highway),
                        speedLimit(tags, highway), roadTags));
            }
        }
        xml.close();
    }

    private static boolean isPrivate(Map<String, String> tags) {
        String access = tags.getOrDefault("access", "");
        return access.equals("private") || access.equals("no");
    }

    /** +1 = one-way along the drawing direction, -1 = one-way against it, 0 = two-way. */
    static int onewayDirection(Map<String, String> tags, String highway) {
        String oneway = tags.getOrDefault("oneway", "").toLowerCase(Locale.ROOT);
        if (oneway.equals("-1") || oneway.equals("reverse")) return -1;
        if (oneway.equals("yes") || oneway.equals("true") || oneway.equals("1")) return 1;
        if (oneway.equals("no") || oneway.equals("false") || oneway.equals("0")) return 0;
        String junction = tags.getOrDefault("junction", "");
        if (junction.equals("roundabout") || junction.equals("circular")) return 1;
        if (highway.equals("motorway")) return 1;
        return 0;
    }

    private static String roadName(Map<String, String> tags, String highway) {
        String name = tags.get("name:en");
        if (name == null || name.isBlank()) name = tags.get("name");
        if (name == null || name.isBlank()) name = tags.get("ref");
        if (name == null || name.isBlank()) name = "Unnamed " + highway.replace('_', ' ') + " road";
        return name.trim();
    }

    /** maxspeed tag if it is a plain number in km/h, otherwise a typical Indian urban speed for the road type. */
    static double speedLimit(Map<String, String> tags, String highway) {
        String maxspeed = tags.get("maxspeed");
        if (maxspeed != null) {
            try {
                double value = Double.parseDouble(maxspeed.trim().split("\\s+")[0]);
                if (value > 0 && value < 200) {
                    return maxspeed.contains("mph") ? value * 1.609 : value;
                }
            } catch (NumberFormatException ignored) {
                // fall through to the default for this road type
            }
        }
        String base = highway.replace("_link", "");
        return switch (base) {
            case "motorway" -> 80;
            case "trunk" -> 60;
            case "primary" -> 50;
            case "secondary" -> 40;
            case "tertiary" -> 35;
            case "unclassified", "road" -> 30;
            case "living_street" -> 15;
            default -> 25; // residential
        };
    }

    // ==================================================================
    // Steps 2-5: intersections, edges, one-ways, largest connected component
    // ==================================================================

    private static Result build(Map<Long, double[]> coordinates, List<Way> ways, int skippedWays) {
        // Step 2: how many times each point is used by road ways.
        Map<Long, Integer> useCount = new HashMap<>();
        Set<Long> intersections = new LinkedHashSet<>();
        int usedWays = 0;
        List<Way> usable = new ArrayList<>();
        for (Way way : ways) {
            long[] refs = Arrays.stream(way.nodeRefs()).filter(coordinates::containsKey).toArray();
            if (refs.length < 2) {
                skippedWays++;
                continue;
            }
            usable.add(new Way(refs, way.name(), way.highway(), way.oneway(), way.speedKmh(), way.tags()));
            usedWays++;
            for (long ref : refs) useCount.merge(ref, 1, Integer::sum);
            intersections.add(refs[0]);
            intersections.add(refs[refs.length - 1]);
        }
        for (Map.Entry<Long, Integer> e : useCount.entrySet()) {
            if (e.getValue() >= 2) intersections.add(e.getKey());
        }

        // Give each intersection a compact index 0..n-1.
        Map<Long, Integer> index = new HashMap<>();
        List<Long> osmIds = new ArrayList<>();
        for (long id : intersections) {
            index.put(id, osmIds.size());
            osmIds.add(id);
        }

        // Step 3 + 4: split ways at intersections into directed segments.
        List<Segment> segments = new ArrayList<>();
        for (Way way : usable) {
            long[] refs = way.nodeRefs();
            int start = 0;
            double km = 0.0;
            for (int i = 1; i < refs.length; i++) {
                km += haversineKm(coordinates.get(refs[i - 1]), coordinates.get(refs[i]));
                if (index.containsKey(refs[i])) {
                    int a = index.get(refs[start]);
                    int b = index.get(refs[i]);
                    if (a != b) {
                        double length = Math.max(MIN_EDGE_KM, km);
                        boolean oneWay = way.oneway() != 0;
                        // A two-way road becomes two directed segments; only the first counts toward total km.
                        if (way.oneway() >= 0) {
                            segments.add(new Segment(a, b, length, way.name(), way.speedKmh(), oneWay, true, way.tags()));
                        }
                        if (way.oneway() <= 0) {
                            segments.add(new Segment(b, a, length, way.name(), way.speedKmh(), oneWay, oneWay, way.tags()));
                        }
                    }
                    start = i;
                    km = 0.0;
                }
            }
        }

        // Step 5: keep the largest strongly connected component.
        int n = osmIds.size();
        boolean[] keep = largestStronglyConnectedComponent(n, segments);

        // Name each intersection after the roads that meet there.
        Map<Integer, Set<String>> roadsAt = new HashMap<>();
        for (Segment s : segments) {
            if (!keep[s.from()] || !keep[s.to()]) continue;
            roadsAt.computeIfAbsent(s.from(), k -> new LinkedHashSet<>()).add(s.name());
            roadsAt.computeIfAbsent(s.to(), k -> new LinkedHashSet<>()).add(s.name());
        }

        RoadNetwork network = new RoadNetwork();
        Node[] nodes = new Node[n];
        int nodeId = 1;
        for (int i = 0; i < n; i++) {
            if (!keep[i]) continue;
            double[] c = coordinates.get(osmIds.get(i));
            nodes[i] = new Node(nodeId++, intersectionName(roadsAt.get(i), osmIds.get(i)), c[0], c[1]);
            network.addNode(nodes[i]);
        }

        int keptEdges = 0;
        int keptOneWay = 0;
        double totalKm = 0.0;
        Map<Edge, RoadTags> edgeTags = new IdentityHashMap<>();
        for (Segment s : segments) {
            if (!keep[s.from()] || !keep[s.to()]) continue;
            network.addDirectedRoad(nodes[s.from()], nodes[s.to()], s.km(), s.speedKmh(), s.name(), new RoadAttributes());
            List<Edge> out = network.getNeighbors(nodes[s.from()].getId());
            edgeTags.put(out.get(out.size() - 1), s.tags());
            keptEdges++;
            if (s.oneWay()) keptOneWay++;
            if (s.countsTowardKm()) totalKm += s.km();
        }

        int kept = nodeId - 1;
        Stats stats = new Stats(coordinates.size(), usedWays, skippedWays, n, kept, keptEdges, keptOneWay, totalKm);
        return new Result(network, stats, edgeTags);
    }

    private static String intersectionName(Set<String> roads, long osmId) {
        if (roads == null || roads.isEmpty()) return "OSM node " + osmId;
        List<String> named = new ArrayList<>();
        for (String r : roads) if (!r.startsWith("Unnamed")) named.add(r);
        if (named.isEmpty()) return "Junction (OSM " + osmId + ")";
        if (named.size() == 1) return named.get(0) + " (OSM " + osmId + ")";
        return named.get(0) + " & " + named.get(1);
    }

    /**
     * Kosaraju's algorithm (iterative, so a long chain of roads cannot overflow the stack):
     *   1. DFS on the graph, recording nodes in order of finishing.
     *   2. DFS on the reversed graph in reverse finishing order; each tree is one
     *      strongly connected component.
     * Returns a mask of the nodes in the largest component.
     */
    static boolean[] largestStronglyConnectedComponent(int n, List<Segment> segments) {
        int[][] out = adjacency(n, segments, false);
        int[][] in = adjacency(n, segments, true);

        boolean[] visited = new boolean[n];
        int[] order = new int[n];
        int orderSize = 0;
        int[] stack = new int[n];
        int[] edgePos = new int[n];
        for (int start = 0; start < n; start++) {
            if (visited[start]) continue;
            int top = 0;
            stack[top] = start;
            edgePos[start] = 0;
            visited[start] = true;
            while (top >= 0) {
                int u = stack[top];
                if (edgePos[u] < out[u].length) {
                    int v = out[u][edgePos[u]++];
                    if (!visited[v]) {
                        visited[v] = true;
                        edgePos[v] = 0;
                        stack[++top] = v;
                    }
                } else {
                    order[orderSize++] = u;
                    top--;
                }
            }
        }

        int[] component = new int[n];
        Arrays.fill(component, -1);
        int bestComponent = -1;
        int bestSize = 0;
        int components = 0;
        Deque<Integer> work = new ArrayDeque<>();
        for (int i = n - 1; i >= 0; i--) {
            int root = order[i];
            if (component[root] != -1) continue;
            int size = 0;
            work.push(root);
            component[root] = components;
            while (!work.isEmpty()) {
                int u = work.pop();
                size++;
                for (int v : in[u]) {
                    if (component[v] == -1) {
                        component[v] = components;
                        work.push(v);
                    }
                }
            }
            if (size > bestSize) {
                bestSize = size;
                bestComponent = components;
            }
            components++;
        }

        boolean[] keep = new boolean[n];
        for (int i = 0; i < n; i++) keep[i] = component[i] == bestComponent;
        return keep;
    }

    private static int[][] adjacency(int n, List<Segment> segments, boolean reversed) {
        int[] degree = new int[n];
        for (Segment s : segments) degree[reversed ? s.to() : s.from()]++;
        int[][] adj = new int[n][];
        for (int i = 0; i < n; i++) adj[i] = new int[degree[i]];
        int[] fill = new int[n];
        for (Segment s : segments) {
            int from = reversed ? s.to() : s.from();
            int to = reversed ? s.from() : s.to();
            adj[from][fill[from]++] = to;
        }
        return adj;
    }

    /** Same great-circle formula as Node.distanceTo, so A*'s heuristic stays consistent with edge lengths. */
    static double haversineKm(double[] a, double[] b) {
        final double earthRadiusKm = 6371.0;
        double lat1 = Math.toRadians(a[0]);
        double lat2 = Math.toRadians(b[0]);
        double dLat = Math.toRadians(b[0] - a[0]);
        double dLon = Math.toRadians(b[1] - a[1]);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return earthRadiusKm * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }
}
