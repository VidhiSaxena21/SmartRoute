package data;

import model.Edge;
import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * Utility to load and persist road attribute and condition data from/to CSV files (Module 2).
 */
public class RoadDataLoader {

    /**
     * Loads road condition attributes from a CSV file into an existing RoadNetwork.
     * If the edges already exist, their attributes are updated. If not, roads are created.
     *
     * @param network     The RoadNetwork to update
     * @param csvFilePath Path to the CSV file
     * @return Number of road segments successfully loaded/updated
     */
    public static int loadRoadConditionsFromCsv(RoadNetwork network, String csvFilePath) {
        if (network == null || csvFilePath == null) {
            throw new IllegalArgumentException("Network and CSV path cannot be null.");
        }

        File file = new File(csvFilePath);
        if (!file.exists()) {
            System.err.println("Warning: CSV file not found at " + csvFilePath);
            return 0;
        }

        int loadedCount = 0;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
            String line = reader.readLine(); // Header
            if (line == null) return 0;

            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;

                String[] parts = line.split(",");
                if (parts.length < 8) continue;

                try {
                    int sourceId = Integer.parseInt(parts[0].trim());
                    int destId = Integer.parseInt(parts[1].trim());
                    double distance = Double.parseDouble(parts[2].trim());
                    double speedLimit = Double.parseDouble(parts[3].trim());
                    double potholeSeverity = Double.parseDouble(parts[4].trim());
                    double roadQuality = Double.parseDouble(parts[5].trim());
                    double trafficLevel = Double.parseDouble(parts[6].trim());
                    double safetyScore = Double.parseDouble(parts[7].trim());
                    String roadName = (parts.length >= 9) ? parts[8].trim() : "Road Segment";

                    RoadAttributes attrs = new RoadAttributes(potholeSeverity, roadQuality, trafficLevel, safetyScore);

                    // If edge already exists, update attributes; otherwise add road
                    Edge forward = network.getEdge(sourceId, destId);
                    if (forward != null) {
                        network.updateRoadAttributes(sourceId, destId, attrs, true);
                    } else {
                        Node source = network.getNode(sourceId);
                        Node dest = network.getNode(destId);
                        if (source != null && dest != null) {
                            network.addRoad(source, dest, distance, speedLimit, roadName, attrs);
                        }
                    }
                    loadedCount++;
                } catch (NumberFormatException ex) {
                    System.err.println("Skipping malformed CSV line: " + line);
                }
            }
        } catch (IOException e) {
            System.err.println("Error reading road conditions from CSV: " + e.getMessage());
        }

        return loadedCount;
    }

    /**
     * Exports all unique undirected roads in the network to a CSV file.
     *
     * @param network     The RoadNetwork to export
     * @param csvFilePath Target CSV file path
     */
    public static void exportRoadConditionsToCsv(RoadNetwork network, String csvFilePath) {
        if (network == null || csvFilePath == null) return;

        Set<String> processedPairs = new HashSet<>();

        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(csvFilePath), StandardCharsets.UTF_8))) {
            writer.write("source_id,dest_id,distance_km,speed_limit_kmh,pothole_severity,road_quality,traffic_level,safety_score,road_name");
            writer.newLine();

            for (Edge edge : network.getAllEdges()) {
                int u = edge.getSource().getId();
                int v = edge.getDestination().getId();
                String pairKey = Math.min(u, v) + "-" + Math.max(u, v);

                if (!processedPairs.contains(pairKey)) {
                    processedPairs.add(pairKey);
                    writer.write(String.format("%d,%d,%.2f,%.1f,%.1f,%.1f,%.1f,%.1f,%s",
                            u, v,
                            edge.getDistance(),
                            edge.getSpeedLimit(),
                            edge.getPotholeSeverity(),
                            edge.getRoadQuality(),
                            edge.getTrafficLevel(),
                            edge.getSafetyScore(),
                            edge.getRoadName()));
                    writer.newLine();
                }
            }
        } catch (IOException e) {
            System.err.println("Error exporting road conditions to CSV: " + e.getMessage());
        }
    }
}
