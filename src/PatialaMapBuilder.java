import data.ConditionSimulator;
import data.MapCsv;
import data.OsmLoader;
import model.RoadNetwork;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Builds the Patiala map files once (run this after downloading data/patiala.osm.gz):
 *
 *   real roads from OpenStreetMap  ->  OsmLoader  ->  ConditionSimulator  ->  MapCsv
 *   data/patiala.osm.gz                                                       data/patiala_nodes.csv
 *                                                                             data/patiala_roads.csv
 *
 * After this, the rest of SmartRoute loads Patiala from the two CSV files, exactly like
 * the campus map. The road LAYOUT is real; the road CONDITIONS are simulated.
 *
 * Run from the SmartRoute folder:
 *   java -cp out PatialaMapBuilder [osmFile] [seed]
 */
public class PatialaMapBuilder {

    public static final Path NODES = Path.of("data", "patiala_nodes.csv");
    public static final Path ROADS = Path.of("data", "patiala_roads.csv");

    public static void main(String[] args) throws IOException {
        String osmFile = args.length > 0 ? args[0] : "data/patiala.osm.gz";
        long seed = args.length > 1 ? Long.parseLong(args[1]) : ConditionSimulator.DEFAULT_SEED;

        System.out.println("Reading " + osmFile + " ...");
        OsmLoader.Result loaded = OsmLoader.load(osmFile);
        System.out.println("  " + loaded.stats());

        ConditionSimulator.Summary sim = ConditionSimulator.apply(loaded.network(), loaded.roadTags(), seed,
                ConditionSimulator.DEFAULT_DAMAGE_ZONES);
        System.out.println("  " + sim);

        build(loaded.network(), sim, NODES, ROADS);
        System.out.println("Wrote " + NODES + " and " + ROADS);
    }

    /** Writes the network with the standard notice; shared with EvaluationDemo. */
    public static void build(RoadNetwork network, ConditionSimulator.Summary sim, Path nodes, Path roads)
            throws IOException {
        List<String> notice = List.of(
                "Patiala road network for SmartRoute.",
                "Road layout: real, from OpenStreetMap (c) OpenStreetMap contributors, ODbL, https://www.openstreetmap.org/copyright",
                "Road CONDITIONS (potholes, quality, traffic, safety) are SIMULATED by ConditionSimulator, seed "
                        + sim.seed() + ". They are not measured data.",
                "Regenerate with: java -cp out PatialaMapBuilder");
        MapCsv.save(network, nodes, roads, notice);
    }
}
