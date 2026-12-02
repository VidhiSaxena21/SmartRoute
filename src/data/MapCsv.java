package data;

import model.Edge;
import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Saves and loads a complete road network (intersections + roads with conditions)
 * as two CSV files, in the same style as the campus data:
 *
 *   nodes file: id,name,latitude,longitude
 *   roads file: source_id,dest_id,distance_km,speed_limit_kmh,pothole_severity,road_quality,
 *               traffic_level,safety_score,road_name
 *
 * Every row of the roads file is ONE direction of travel: a two-way road has two rows,
 * a one-way road has one. Lines starting with '#' are comments (used for the
 * "simulated conditions" notice and the data credit).
 */
public final class MapCsv {

    public static final String NODES_HEADER = "id,name,latitude,longitude";
    public static final String ROADS_HEADER = "source_id,dest_id,distance_km,speed_limit_kmh,pothole_severity,"
            + "road_quality,traffic_level,safety_score,road_name";

    private MapCsv() {
    }

    /**
     * Writes the network to the two files.
     *
     * @param commentLines written at the top of both files as '#' comments (may be empty)
     */
    public static void save(RoadNetwork network, Path nodesFile, Path roadsFile, List<String> commentLines)
            throws IOException {
        List<Node> nodes = new ArrayList<>(network.getAllNodes());
        nodes.sort((a, b) -> Integer.compare(a.getId(), b.getId()));

        try (PrintWriter out = writer(nodesFile)) {
            for (String c : commentLines) out.println("# " + c);
            out.println(NODES_HEADER);
            for (Node n : nodes) {
                out.println(n.getId() + "," + quote(n.getName()) + ","
                        + String.format(Locale.ROOT, "%.7f,%.7f", n.getLatitude(), n.getLongitude()));
            }
        }
        try (PrintWriter out = writer(roadsFile)) {
            for (String c : commentLines) out.println("# " + c);
            out.println(ROADS_HEADER);
            for (Node n : nodes) {
                for (Edge e : network.getNeighbors(n.getId())) {
                    out.println(String.format(Locale.ROOT, "%d,%d,%.6f,%.1f,%.1f,%.1f,%.1f,%.1f,%s",
                            e.getSource().getId(), e.getDestination().getId(), e.getDistance(), e.getSpeedLimit(),
                            e.getPotholeSeverity(), e.getRoadQuality(), e.getTrafficLevel(), e.getSafetyScore(),
                            quote(e.getRoadName())));
                }
            }
        }
    }

    /** Loads a network saved by {@link #save}. */
    public static RoadNetwork load(Path nodesFile, Path roadsFile) throws IOException {
        RoadNetwork network = new RoadNetwork();
        try (BufferedReader in = Files.newBufferedReader(nodesFile, StandardCharsets.UTF_8)) {
            String line;
            int lineNo = 0;
            boolean header = true;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (line.isBlank() || line.startsWith("#")) continue;
                if (header) {
                    header = false;
                    continue;
                }
                List<String> f = split(line);
                if (f.size() < 4) throw new IOException(nodesFile + " line " + lineNo + ": expected 4 fields");
                network.addNode(new Node(Integer.parseInt(f.get(0)), f.get(1),
                        Double.parseDouble(f.get(2)), Double.parseDouble(f.get(3))));
            }
        }
        try (BufferedReader in = Files.newBufferedReader(roadsFile, StandardCharsets.UTF_8)) {
            String line;
            int lineNo = 0;
            boolean header = true;
            while ((line = in.readLine()) != null) {
                lineNo++;
                if (line.isBlank() || line.startsWith("#")) continue;
                if (header) {
                    header = false;
                    continue;
                }
                List<String> f = split(line);
                if (f.size() < 9) throw new IOException(roadsFile + " line " + lineNo + ": expected 9 fields");
                Node from = network.getNode(Integer.parseInt(f.get(0)));
                Node to = network.getNode(Integer.parseInt(f.get(1)));
                if (from == null || to == null) {
                    throw new IOException(roadsFile + " line " + lineNo + ": unknown node ID");
                }
                network.addDirectedRoad(from, to, Double.parseDouble(f.get(2)), Double.parseDouble(f.get(3)), f.get(8),
                        new RoadAttributes(Double.parseDouble(f.get(4)), Double.parseDouble(f.get(5)),
                                Double.parseDouble(f.get(6)), Double.parseDouble(f.get(7))));
            }
        }
        return network;
    }

    /** Splits one CSV line, honouring "quoted, fields" and doubled "" quotes. */
    static List<String> split(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    current.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(ch);
            }
        }
        fields.add(current.toString());
        return fields;
    }

    private static String quote(String text) {
        String t = text == null ? "" : text;
        if (t.contains(",") || t.contains("\"") || t.contains("\n")) {
            return "\"" + t.replace("\"", "\"\"") + "\"";
        }
        return t;
    }

    private static PrintWriter writer(Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) Files.createDirectories(parent);
        return new PrintWriter(Files.newBufferedWriter(file, StandardCharsets.UTF_8));
    }
}
