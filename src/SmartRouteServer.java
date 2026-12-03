import server.ApiServer;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Starts the SmartRoute web app (Module 9).
 *
 * Run from the SmartRoute folder:
 *   java -cp out SmartRouteServer [port]
 * then open http://localhost:8080 in a browser. Press Ctrl+C to stop.
 *
 * The browser page only displays results: every route, explanation and metric is
 * computed by the Java engine behind the /api endpoints.
 */
public class SmartRouteServer {

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 8080;
        Path web = Path.of("web");
        Path data = Path.of("data");
        if (!Files.isRegularFile(web.resolve("index.html"))) {
            System.err.println("Could not find web/index.html. Run this from the SmartRoute folder.");
            System.exit(1);
        }

        ApiServer server = new ApiServer(data, web);
        try {
            server.start(port);
        } catch (java.net.BindException e) {
            System.err.println("Port " + port + " is already in use. Try: java -cp out SmartRouteServer 8081");
            System.exit(1);
        }
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));

        System.out.println("SmartRoute is running at http://localhost:" + port);
        System.out.println("Open that address in your browser. Press Ctrl+C to stop.");
        if (!Files.exists(data.resolve("patiala_roads.csv"))) {
            System.out.println("Note: data/patiala_roads.csv not found, so only the campus map is available.");
        }
    }
}
