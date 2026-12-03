package server;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SmartRoute's web server, built on Java's built-in com.sun.net.httpserver (no libraries).
 *
 * API (all GET, all JSON):
 *   /api/health                      engine status and available maps
 *   /api/maps                        map list with size, bounds and centre
 *   /api/nodes?map=campus            intersections [id, name, lat, lon]
 *   /api/roads?map=campus            roads with conditions, for the map overlay
 *   /api/route?map=..&from=..&to=..&mode=..   route + shortest baseline + explanation +
 *                                    alternatives + engine statistics (see RouteService)
 *
 * Everything else is served as a static file from the web/ folder (index.html, css, js).
 */
public final class ApiServer {

    private final MapRegistry maps;
    private final RouteService routes;
    private final Path webRoot;
    private HttpServer server;
    private ExecutorService executor;

    public ApiServer(Path dataDir, Path webRoot) {
        this.maps = new MapRegistry(dataDir);
        this.routes = new RouteService(maps);
        this.webRoot = webRoot.toAbsolutePath().normalize();
    }

    public void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        server.createContext("/api/health", ex -> handle(ex, this::health));
        server.createContext("/api/maps", ex -> handle(ex, this::mapList));
        server.createContext("/api/nodes", ex -> handle(ex, this::nodes));
        server.createContext("/api/roads", ex -> handle(ex, this::roads));
        server.createContext("/api/route", ex -> handle(ex, routes::route));
        server.createContext("/", this::staticFile);
        executor = Executors.newFixedThreadPool(4);
        server.setExecutor(executor);
        server.start();
    }

    public void stop() {
        if (server != null) server.stop(0);
        if (executor != null) executor.shutdownNow();
    }

    // ==================================================================
    // API handlers
    // ==================================================================

    @FunctionalInterface
    private interface Handler {
        Object handle(Map<String, String> query) throws Exception;
    }

    private Object health(Map<String, String> q) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("status", "ok");
        m.put("engine", "SmartRoute Java engine");
        Map<String, Object> available = new LinkedHashMap<>();
        for (String id : maps.ids()) available.put(id, maps.isAvailable(id));
        m.put("maps", available);
        return m;
    }

    private Object mapList(Map<String, String> q) throws Exception {
        List<Map<String, Object>> list = new java.util.ArrayList<>();
        for (String id : maps.ids()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("label", maps.label(id));
            m.put("available", maps.isAvailable(id));
            if (maps.isAvailable(id)) {
                MapRegistry.MapInfo info = maps.get(id);
                m.put("description", info.description());
                m.put("simulatedConditions", info.simulatedConditions());
                m.put("nodes", info.network().getTotalNodes());
                m.put("edges", info.network().getTotalEdges());
                m.put("bounds", info.bounds());
                m.put("center", info.center());
            }
            list.add(m);
        }
        return Map.of("maps", list);
    }

    private Object nodes(Map<String, String> q) throws Exception {
        MapRegistry.MapInfo info = map(q);
        return Map.of("map", info.id(), "nodes", MapRegistry.nodeRows(info.network()));
    }

    private Object roads(Map<String, String> q) throws Exception {
        MapRegistry.MapInfo info = map(q);
        return Map.of("map", info.id(), "roads", MapRegistry.roadRows(info.network()));
    }

    private MapRegistry.MapInfo map(Map<String, String> q) throws Exception {
        String id = q.getOrDefault("map", MapRegistry.CAMPUS);
        if (!maps.ids().contains(id)) throw new RouteService.BadRequest("Unknown map '" + id + "'.");
        return maps.get(id);
    }

    private void handle(HttpExchange ex, Handler handler) throws IOException {
        try {
            if (!"GET".equalsIgnoreCase(ex.getRequestMethod())) {
                send(ex, 405, "application/json", Json.write(Map.of("error", "Only GET is supported.")));
                return;
            }
            Object result = handler.handle(query(ex.getRequestURI().getRawQuery()));
            send(ex, 200, "application/json", Json.write(result));
        } catch (RouteService.BadRequest e) {
            send(ex, 400, "application/json", Json.write(Map.of("error", e.getMessage())));
        } catch (IOException e) {
            send(ex, 503, "application/json", Json.write(Map.of("error", e.getMessage())));
        } catch (Exception e) {
            e.printStackTrace();
            send(ex, 500, "application/json",
                    Json.write(Map.of("error", "Internal error: " + e.getClass().getSimpleName() + ": " + e.getMessage())));
        }
    }

    static Map<String, String> query(String raw) {
        Map<String, String> q = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) return q;
        for (String pair : raw.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            String value = eq < 0 ? "" : pair.substring(eq + 1);
            q.put(URLDecoder.decode(key, StandardCharsets.UTF_8), URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return q;
    }

    // ==================================================================
    // Static files from web/
    // ==================================================================

    private void staticFile(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        if (path.equals("/") || path.isEmpty()) path = "/index.html";
        Path file = webRoot.resolve(path.substring(1)).normalize();
        if (!file.startsWith(webRoot) || !Files.isRegularFile(file)) {
            send(ex, 404, "text/plain; charset=utf-8", "Not found: " + path);
            return;
        }
        byte[] body = Files.readAllBytes(file);
        ex.getResponseHeaders().set("Content-Type", contentType(file.getFileName().toString()));
        ex.getResponseHeaders().set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, body.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(body);
        }
    }

    private static String contentType(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html")) return "text/html; charset=utf-8";
        if (n.endsWith(".css")) return "text/css; charset=utf-8";
        if (n.endsWith(".js")) return "text/javascript; charset=utf-8";
        if (n.endsWith(".json")) return "application/json";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }

    private static void send(HttpExchange ex, int status, String type, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
