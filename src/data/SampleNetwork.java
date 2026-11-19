package data;

import model.Node;
import model.RoadAttributes;
import model.RoadNetwork;

/**
 * Factory class to create and populate the road network based on the
 * Thapar Institute of Engineering and Technology (TIET) campus map,
 * enriched with Module 2 road conditions:
 * - Heavy traffic corridor along the southern hostels stretch
 * - Light traffic corridor along the central spine (Library to Fete Area)
 * - Pothole clusters around SBOP Lawns / AUDI and other key warning locations
 */
public class SampleNetwork {

    /**
     * Builds and returns the complete TIET campus road network with 20 nodes
     * and 31 bidirectional roads, complete with Module 2 multi-criteria attributes.
     *
     * @return Fully constructed RoadNetwork with road conditions
     */
    public static RoadNetwork createCampusNetwork() {
        RoadNetwork network = new RoadNetwork();

        // ==========================================
        // 1. CREATE ALL INTERSECTIONS / NODES (1 to 20)
        // ==========================================
        Node n1MainGate          = new Node(1,  "Main Gate (East)",              30.3538, 76.3718);
        Node n2Roundabout        = new Node(2,  "Library Roundabout",            30.3552, 76.3685);
        Node n3CsedJunction      = new Node(3,  "CSED - Dean Office Junction",   30.3562, 76.3685);
        Node n4TslasJunction     = new Node(4,  "TSLAS Junction",                30.3575, 76.3710);
        Node n5HealthCentre      = new Node(5,  "Health Centre & Staff Qtrs",    30.3572, 76.3670);
        Node n6Polytechnic       = new Node(6,  "Polytechnic & L-Hostel",        30.3590, 76.3655);
        Node n7KHostel           = new Node(7,  "K-Hostel & North Field",        30.3592, 76.3625);
        Node n8SportsComplex     = new Node(8,  "Sports Complex & Kravings",     30.3552, 76.3650);
        Node n9TennisCourt       = new Node(9,  "Tennis Court & Fete Area",      30.3552, 76.3628);
        Node n10OatJunction      = new Node(10, "OAT - COS Junction",            30.3552, 76.3605);
        Node n11TrackJunction    = new Node(11, "Synthetic Track Junction",      30.3560, 76.3585);
        Node n12MHostel          = new Node(12, "M-Hostel Junction",             30.3530, 76.3585);
        Node n13DHostel          = new Node(13, "D & C Hostel Junction",         30.3525, 76.3605);
        Node n14BHostel          = new Node(14, "B & O Hostel Junction",         30.3525, 76.3622);
        Node n15MandirJunction   = new Node(15, "J & H Hostel (Mandir)",         30.3538, 76.3628);
        Node n16AHostel          = new Node(16, "A-Hostel Junction",             30.3525, 76.3634);
        Node n17QHostel          = new Node(17, "PG & Q Hostel (Nirvana S)",     30.3525, 76.3655);
        Node n18GuestHouse       = new Node(18, "Guest House & SBOP Lawns",      30.3528, 76.3680);
        Node n19AudiJunction     = new Node(19, "Audi & Academic Blocks",        30.3540, 76.3685);
        Node n20WorkshopParking  = new Node(20, "Workshop & East Parking",       30.3545, 76.3705);

        // Add all nodes to the network
        network.addNode(n1MainGate);
        network.addNode(n2Roundabout);
        network.addNode(n3CsedJunction);
        network.addNode(n4TslasJunction);
        network.addNode(n5HealthCentre);
        network.addNode(n6Polytechnic);
        network.addNode(n7KHostel);
        network.addNode(n8SportsComplex);
        network.addNode(n9TennisCourt);
        network.addNode(n10OatJunction);
        network.addNode(n11TrackJunction);
        network.addNode(n12MHostel);
        network.addNode(n13DHostel);
        network.addNode(n14BHostel);
        network.addNode(n15MandirJunction);
        network.addNode(n16AHostel);
        network.addNode(n17QHostel);
        network.addNode(n18GuestHouse);
        network.addNode(n19AudiJunction);
        network.addNode(n20WorkshopParking);

        // ==========================================
        // 2. CREATE ROADS WITH MULTI-CRITERIA CONDITIONS (MODULE 2)
        // Attributes: (PotholeSeverity, RoadQuality, TrafficLevel, SafetyScore)
        // ==========================================

        // --- VERY LIGHT TRAFFIC CORRIDOR (Central Spine: Library to Fete Area/OAT) ---
        // Smooth, well-lit, free-flow traffic
        network.addRoad(n10OatJunction, n9TennisCourt, 0.23, 25.0, "Central Spine Avenue",
                new RoadAttributes(0.5, 9.5, 1.0, 9.5));
        network.addRoad(n9TennisCourt, n8SportsComplex, 0.22, 25.0, "Central Spine Avenue",
                new RoadAttributes(0.8, 9.2, 1.2, 9.2));
        network.addRoad(n8SportsComplex, n2Roundabout, 0.35, 30.0, "Central Spine Avenue",
                new RoadAttributes(0.5, 9.5, 1.5, 9.0));

        // --- HEAVY TRAFFIC CORRIDOR (Southern Hostels: D, C, O, B, A, PG, Q Hostels to East Gate) ---
        // Dense pedestrian & vehicular traffic, moderate surface
        network.addRoad(n12MHostel, n13DHostel, 0.21, 20.0, "South-West Perimeter Road",
                new RoadAttributes(3.0, 6.0, 8.5, 7.5));
        network.addRoad(n13DHostel, n14BHostel, 0.18, 25.0, "Hostel South Promenade",
                new RoadAttributes(2.5, 6.0, 9.2, 7.5));
        network.addRoad(n14BHostel, n16AHostel, 0.12, 25.0, "Hostel South Promenade",
                new RoadAttributes(2.0, 6.5, 9.0, 7.5));
        network.addRoad(n16AHostel, n17QHostel, 0.21, 25.0, "Hostel South Promenade",
                new RoadAttributes(2.8, 6.0, 9.0, 7.5));
        network.addRoad(n17QHostel, n18GuestHouse, 0.25, 25.0, "South Campus Way",
                new RoadAttributes(3.2, 5.5, 8.8, 7.0));
        network.addRoad(n18GuestHouse, n1MainGate, 0.25, 30.0, "Admin South Loop",
                new RoadAttributes(3.5, 5.5, 8.5, 7.5));

        // --- SEVERE POTHOLE CLUSTER (Around SBOP Lawns, AUDI, Directorate, G-Block) ---
        // Damaged road surfaces, significant potholes
        network.addRoad(n2Roundabout, n19AudiJunction, 0.15, 20.0, "Central Academic Corridor",
                new RoadAttributes(8.5, 2.5, 4.5, 4.5));
        network.addRoad(n18GuestHouse, n19AudiJunction, 0.14, 20.0, "Auditorium Approach Road",
                new RoadAttributes(9.0, 2.0, 5.5, 4.0));
        network.addRoad(n19AudiJunction, n20WorkshopParking, 0.20, 25.0, "Directorate Link Road",
                new RoadAttributes(8.0, 3.0, 5.0, 4.5));

        // --- POTHOLE WARNING LOCATIONS (K-Hostel & North Field, Sports Complex Lane) ---
        network.addRoad(n6Polytechnic, n7KHostel, 0.30, 30.0, "North Campus Road",
                new RoadAttributes(6.0, 4.5, 2.5, 7.0));
        network.addRoad(n7KHostel, n9TennisCourt, 0.40, 25.0, "Cricket Ground Road",
                new RoadAttributes(5.5, 5.0, 2.0, 8.0));
        network.addRoad(n7KHostel, n11TrackJunction, 0.42, 30.0, "North-West Boundary Road",
                new RoadAttributes(6.5, 4.0, 1.5, 7.0));
        network.addRoad(n6Polytechnic, n8SportsComplex, 0.38, 25.0, "Hostel E-G Corridor",
                new RoadAttributes(6.5, 4.5, 5.0, 7.0));

        // --- ACADEMIC & NORTH-EAST SECTOR ---
        network.addRoad(n2Roundabout, n3CsedJunction, 0.12, 20.0, "Academic Walkway",
                new RoadAttributes(1.0, 9.0, 3.0, 9.0));
        network.addRoad(n3CsedJunction, n5HealthCentre, 0.15, 25.0, "Health Centre Road",
                new RoadAttributes(2.0, 8.0, 2.5, 8.5));
        network.addRoad(n3CsedJunction, n4TslasJunction, 0.22, 25.0, "Dean Office Way",
                new RoadAttributes(1.5, 8.5, 2.0, 8.5));
        network.addRoad(n4TslasJunction, n5HealthCentre, 0.30, 25.0, "Staff Quarters North Curve",
                new RoadAttributes(3.5, 7.0, 2.0, 7.5));
        network.addRoad(n4TslasJunction, n20WorkshopParking, 0.28, 25.0, "East Department Road",
                new RoadAttributes(2.0, 8.0, 3.0, 8.0));
        network.addRoad(n4TslasJunction, n1MainGate, 0.38, 30.0, "East Perimeter Road",
                new RoadAttributes(1.5, 8.5, 4.0, 8.5));
        network.addRoad(n5HealthCentre, n6Polytechnic, 0.22, 25.0, "Staff Quarters West Road",
                new RoadAttributes(3.5, 6.5, 2.0, 7.5));

        // --- WORKSHOP & EAST PARKING ---
        network.addRoad(n2Roundabout, n20WorkshopParking, 0.20, 25.0, "Workshop Road",
                new RoadAttributes(4.0, 6.5, 4.5, 7.5));
        network.addRoad(n20WorkshopParking, n1MainGate, 0.20, 30.0, "East Gate Boulevard",
                new RoadAttributes(1.0, 9.0, 6.0, 8.5));

        // --- WEST & CENTRAL CONNECTORS ---
        network.addRoad(n11TrackJunction, n10OatJunction, 0.20, 25.0, "OAT Approach Road",
                new RoadAttributes(1.0, 8.5, 1.5, 8.0));
        network.addRoad(n11TrackJunction, n12MHostel, 0.32, 25.0, "West Track Road",
                new RoadAttributes(3.5, 6.5, 3.0, 7.0));
        network.addRoad(n10OatJunction, n12MHostel, 0.26, 20.0, "M-Hostel Link Road",
                new RoadAttributes(3.0, 7.0, 2.5, 7.5));
        network.addRoad(n9TennisCourt, n15MandirJunction, 0.18, 20.0, "Tennis Court Lane",
                new RoadAttributes(2.5, 7.5, 2.0, 8.0));
        network.addRoad(n15MandirJunction, n16AHostel, 0.14, 20.0, "Mandir Link Road",
                new RoadAttributes(3.0, 7.0, 3.0, 7.5));
        network.addRoad(n8SportsComplex, n17QHostel, 0.30, 20.0, "Nirvana Park Road",
                new RoadAttributes(4.5, 6.5, 3.5, 8.0));

        return network;
    }
}
