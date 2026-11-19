package model;

import java.util.*;

/**
 * Graph-based representation of the geographical road network using an adjacency list.
 */
public class RoadNetwork {

    private final Map<Integer, Node> nodes;
    private final Map<Integer, List<Edge>> adjacencyList;

    public RoadNetwork() {
        this.nodes = new LinkedHashMap<>();
        this.adjacencyList = new LinkedHashMap<>();
    }

    /**
     * Adds an intersection / location to the network.
     *
     * @param node The node to add
     */
    public void addNode(Node node) {
        if (node == null) {
            throw new IllegalArgumentException("Node cannot be null.");
        }
        nodes.put(node.getId(), node);
        adjacencyList.putIfAbsent(node.getId(), new ArrayList<>());
    }

    /**
     * Checks if a node with the specified ID exists in the network.
     */
    public boolean containsNode(int nodeId) {
        return nodes.containsKey(nodeId);
    }

    /**
     * Retrieves a node by its ID.
     */
    public Node getNode(int nodeId) {
        return nodes.get(nodeId);
    }

    /**
     * Finds a node by its exact or partial name (case-insensitive).
     */
    public Node getNodeByName(String name) {
        if (name == null) return null;
        for (Node node : nodes.values()) {
            if (node.getName().equalsIgnoreCase(name.trim())) {
                return node;
            }
        }
        // Fallback: contains check
        for (Node node : nodes.values()) {
            if (node.getName().toLowerCase().contains(name.toLowerCase().trim())) {
                return node;
            }
        }
        return null;
    }

    /**
     * Returns an unmodifiable collection of all nodes in the network.
     */
    public Collection<Node> getAllNodes() {
        return Collections.unmodifiableCollection(nodes.values());
    }

    /**
     * Adds a bidirectional road between two nodes with default speed limit.
     */
    public void addRoad(Node source, Node destination, double distance) {
        addRoad(source, destination, distance, Edge.DEFAULT_CAMPUS_SPEED_LIMIT_KMH, "Road Segment");
    }

    /**
     * Adds a bidirectional road between two nodes with a specified name.
     */
    public void addRoad(Node source, Node destination, double distance, String roadName) {
        addRoad(source, destination, distance, Edge.DEFAULT_CAMPUS_SPEED_LIMIT_KMH, roadName);
    }

    /**
     * Adds a bidirectional road between two nodes with speed limit and road name.
     */
    public void addRoad(Node source, Node destination, double distance, double speedLimit, String roadName) {
        addRoad(source, destination, distance, speedLimit, roadName, new RoadAttributes());
    }

    /**
     * Adds a bidirectional road with full multi-criteria road attributes (Module 2).
     */
    public void addRoad(Node source, Node destination, double distance, double speedLimit, String roadName, RoadAttributes attributes) {
        validateNodesExist(source, destination);

        Edge forward = new Edge(source, destination, distance, speedLimit, roadName, attributes);
        // Create matching attributes for reverse direction
        RoadAttributes reverseAttributes = (attributes != null)
                ? new RoadAttributes(attributes.getPotholeSeverity(), attributes.getRoadQuality(), attributes.getTrafficLevel(), attributes.getSafetyScore())
                : new RoadAttributes();
        Edge backward = new Edge(destination, source, distance, speedLimit, roadName, reverseAttributes);

        adjacencyList.get(source.getId()).add(forward);
        adjacencyList.get(destination.getId()).add(backward);
    }

    /**
     * Adds a one-way (directed) road segment from source to destination.
     */
    public void addDirectedRoad(Node source, Node destination, double distance, double speedLimit, String roadName) {
        addDirectedRoad(source, destination, distance, speedLimit, roadName, new RoadAttributes());
    }

    /**
     * Adds a one-way (directed) road segment with multi-criteria road attributes (Module 2).
     */
    public void addDirectedRoad(Node source, Node destination, double distance, double speedLimit, String roadName, RoadAttributes attributes) {
        validateNodesExist(source, destination);

        Edge forward = new Edge(source, destination, distance, speedLimit, roadName, attributes);
        adjacencyList.get(source.getId()).add(forward);
    }

    /**
     * Updates road attributes on an existing edge.
     */
    public void updateRoadAttributes(int sourceId, int destId, RoadAttributes attributes, boolean bidirectional) {
        Edge edge = getEdge(sourceId, destId);
        if (edge != null && attributes != null) {
            edge.setAttributes(attributes);
        }
        if (bidirectional) {
            Edge reverseEdge = getEdge(destId, sourceId);
            if (reverseEdge != null && attributes != null) {
                reverseEdge.setAttributes(new RoadAttributes(
                        attributes.getPotholeSeverity(),
                        attributes.getRoadQuality(),
                        attributes.getTrafficLevel(),
                        attributes.getSafetyScore()
                ));
            }
        }
    }

    private void validateNodesExist(Node source, Node destination) {
        if (source == null || destination == null) {
            throw new IllegalArgumentException("Source and destination cannot be null.");
        }
        if (!nodes.containsKey(source.getId()) || !nodes.containsKey(destination.getId())) {
            throw new IllegalArgumentException("Both nodes must be added to the network before connecting them.");
        }
    }

    /**
     * Retrieves all outgoing road segments for a given node ID.
     */
    public List<Edge> getNeighbors(int nodeId) {
        if (!nodes.containsKey(nodeId)) {
            System.err.println("Warning: Node with ID " + nodeId + " does not exist in the network.");
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(adjacencyList.get(nodeId));
    }

    /**
     * Retrieves all outgoing road segments for a given node.
     */
    public List<Edge> getNeighbors(Node node) {
        if (node == null) return Collections.emptyList();
        return getNeighbors(node.getId());
    }

    /**
     * Finds an edge from source to destination if it exists.
     */
    public Edge getEdge(int sourceId, int destId) {
        List<Edge> edges = adjacencyList.get(sourceId);
        if (edges == null) return null;
        for (Edge edge : edges) {
            if (edge.getDestination().getId() == destId) {
                return edge;
            }
        }
        return null;
    }

    /**
     * Returns a list of all directed edges across the network.
     */
    public List<Edge> getAllEdges() {
        List<Edge> allEdges = new ArrayList<>();
        for (List<Edge> edges : adjacencyList.values()) {
            allEdges.addAll(edges);
        }
        return allEdges;
    }

    public int getTotalNodes() {
        return nodes.size();
    }

    public int getTotalEdges() {
        int count = 0;
        for (List<Edge> edges : adjacencyList.values()) {
            count += edges.size();
        }
        return count;
    }

    /**
     * Prints a detailed view of the graph's adjacency list.
     */
    public void displayGraph() {
        System.out.println("================================================================================");
        System.out.println("                       SMARTROUTE: ROAD NETWORK GRAPH                           ");
        System.out.println("================================================================================");
        for (Node node : nodes.values()) {
            List<Edge> neighbors = adjacencyList.get(node.getId());
            System.out.printf("[%2d] %-32s (%8.4f, %8.4f)%n",
                    node.getId(), node.getName(), node.getLatitude(), node.getLongitude());

            if (neighbors.isEmpty()) {
                System.out.println("     \\-- (No outgoing roads)");
            } else {
                for (int i = 0; i < neighbors.size(); i++) {
                    Edge e = neighbors.get(i);
                    String prefix = (i == neighbors.size() - 1) ? "     \\-- " : "     +-- ";
                    System.out.printf("%s-> [%2d] %-28s | %-26s | %.2f km | ~%.1f min%n",
                            prefix,
                            e.getDestination().getId(),
                            e.getDestination().getName(),
                            e.getRoadName(),
                            e.getDistance(),
                            e.getEstimatedTime());
                }
            }
        }
        System.out.println("================================================================================");
    }

    /**
     * Prints a comprehensive table of road segments with their Module 2 condition attributes.
     */
    public void displayRoadConditions() {
        System.out.println("========================================================================================================");
        System.out.println("                        SMARTROUTE: MODULE 2 ROAD CONDITION METRICS                             ");
        System.out.println("========================================================================================================");
        System.out.printf("%-4s %-26s -> %-26s | %-6s | %-6s | %-8s | %-7s | %-7s | %-6s%n",
                "ID", "Source", "Destination", "Dist", "Time", "Potholes", "Quality", "Traffic", "Safety");
        System.out.println("--------------------------------------------------------------------------------------------------------");

        Set<String> printedPairs = new HashSet<>();
        for (Edge e : getAllEdges()) {
            int u = e.getSource().getId();
            int v = e.getDestination().getId();
            String key = Math.min(u, v) + "-" + Math.max(u, v);
            if (!printedPairs.contains(key)) {
                printedPairs.add(key);
                System.out.printf("[%2d-%2d] %-23s -> %-23s | %4.2fkm | ~%4.1fm | %5.1f/10 | %4.1f/10 | %4.1f/10 | %4.1f/10%n",
                        u, v,
                        truncate(e.getSource().getName(), 23),
                        truncate(e.getDestination().getName(), 23),
                        e.getDistance(),
                        e.getEstimatedTime(),
                        e.getPotholeSeverity(),
                        e.getRoadQuality(),
                        e.getTrafficLevel(),
                        e.getSafetyScore());
            }
        }
        System.out.println("========================================================================================================");
    }

    private String truncate(String text, int maxLen) {
        if (text == null) return "";
        return (text.length() <= maxLen) ? text : text.substring(0, maxLen - 2) + "..";
    }

    /**
     * Prints a high-level summary of the network.
     */
    public void printNetworkSummary() {
        double totalDistance = 0.0;
        for (Edge edge : getAllEdges()) {
            totalDistance += edge.getDistance();
        }
        System.out.println("--------------------------------------------------------------------------------");
        System.out.println("NETWORK SUMMARY:");
        System.out.printf("  Total Intersections (Nodes) : %d%n", getTotalNodes());
        System.out.printf("  Total Directed Road Segments: %d%n", getTotalEdges());
        System.out.printf("  Total Network Road Length   : %.2f km (both directions combined)%n", totalDistance);
        System.out.println("--------------------------------------------------------------------------------");
    }
}
