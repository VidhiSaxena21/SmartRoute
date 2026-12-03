# SmartRoute
## Intelligent Multi-Criteria Route Optimization System

SmartRoute finds routes that balance **distance, travel time, potholes, road quality, traffic and safety**
instead of only the shortest distance, explains in plain language why it chose a route, and measures how
much better it is than plain shortest-path routing.

It runs on two maps:

- **Thapar campus**: a hand-built 20-node map with road-condition data.
- **Patiala city**: the real road network from OpenStreetMap (16,347 intersections, 1,760 km of road)
  with **simulated** road conditions (see [Data](#data)).

Requires **Java 17+** (tested on Java 21). No external libraries.

---

## Run the web app

```bash
# compile (Git Bash / macOS / Linux)
javac -d out $(find src -name '*.java')
# or in Windows PowerShell
javac -d out (Get-ChildItem -Path src -Recurse -Filter *.java).FullName

# start the server from the SmartRoute folder
java -cp out SmartRouteServer
```

Then open **http://localhost:8080** in a browser (stop the server with Ctrl+C; use
`java -cp out SmartRouteServer 8081` if port 8080 is busy).

Pick Campus or Patiala, choose a start and destination (search by name or click the map), pick a
mode, optionally set route preferences, and press **Find optimal route**. The page shows the
SmartRoute path against the plain shortest path, up to two alternatives, a plain-language
"Why this route?" explanation with a detailed breakdown, and a side-by-side comparison.

The background map tiles come from OpenStreetMap and need an internet connection; everything else
(routing, explanations, fonts and the Leaflet map library) runs locally. Campus intersection
positions are approximate, so campus routes may sit slightly off the streets on the background map.

---

## Demos and tests

Run all commands from the `SmartRoute` folder.

**Git Bash / macOS / Linux**
```bash
javac -d out $(find src -name '*.java')
java -cp out RoutingDemo       # Modules 4-6: Dijkstra, A*, preferences, alternative routes
java -cp out ExplainerDemo     # Module 7: explanation engine
java -cp out EvaluationDemo    # Module 8: evaluation on campus + Patiala (takes 1-2 min)
java -cp out Main              # Module 3: cost calculation engine
```

**Windows PowerShell** (`find` is a different command in PowerShell, so compile like this)
```powershell
javac -d out (Get-ChildItem -Path src -Recurse -Filter *.java).FullName
java -cp out RoutingDemo
java -cp out ExplainerDemo
java -cp out EvaluationDemo
java -cp out Main
```

Each demo prints `[PASS]` / `[FAIL]` checks and ends with `RESULT: N checks passed, 0 failed`.

---

## Modules

| # | Module | Package / files | Owner |
|---|--------|-----------------|-------|
| 1 | Graph model (intersections, roads, adjacency list) | `model/` | Vidhi |
| 2 | Road condition data (campus CSV, sample network) | `data/RoadDataLoader`, `data/SampleNetwork` | Vidhi |
| 3 | Cost calculation engine and routing modes | `cost/` | Vidhi |
| 4 | Routing algorithms: Dijkstra, A*, path reconstruction | `algo/` | Rajat |
| 5 | User preferences and hard limits (e.g. avoid potholes > 7) | `config/` | Rajat |
| 6 | Alternative routes (edge-penalty method) | `routing/` | Rajat |
| 7 | Explanation engine (simple driver view + detailed view) | `explain/` | Yashti |
| 8 | Comparison and evaluation (campus + Patiala) | `eval/`, `data/OsmLoader`, `data/ConditionSimulator`, `data/MapCsv` | Yashti |
| 9 | Web app: Java API server + map-based web page | `server/`, `SmartRouteServer`, `web/` | Yashti |

---

## Project structure

```
SmartRoute/
├── src/
│   ├── model/      Node, Edge, RoadAttributes, RoadNetwork
│   ├── data/       SampleNetwork, RoadDataLoader (campus)
│   │               OsmLoader, ConditionSimulator, MapCsv (Patiala / OpenStreetMap)
│   ├── cost/       CostCalculator, Weights, RoutingMode, PerSegmentCostCalculator
│   ├── algo/       Dijkstra, AStar, PathResult, EdgeCostFunction, PathFinder
│   ├── config/     RoutePreferences
│   ├── routing/    RoutePlanner, AlternativeRouteFinder
│   ├── explain/    RouteExplainer, RouteExplanation, RouteMetrics
│   ├── eval/       EvaluationRunner, RouteComparator, TripResult
│   ├── server/     ApiServer, RouteService, MapRegistry, Json (built-in HttpServer)
│   ├── Main.java, RoutingDemo.java, ExplainerDemo.java, EvaluationDemo.java
│   ├── PatialaMapBuilder.java
│   └── SmartRouteServer.java   starts the web app
├── web/            index.html, css/ (design tokens + styles), js/ (api, map, app),
│                   vendor/ (Leaflet 1.9.4, Inter font)
├── data/           campus_roads.csv, patiala.osm.gz, patiala_nodes.csv, patiala_roads.csv
├── results/        CSV output of EvaluationDemo
└── campus_map.html quick visual check of the campus graph (temporary)
```

---

## Web API

All endpoints are `GET` and return JSON. The web page uses only these; it never computes routes itself.

| Endpoint | Returns |
|----------|---------|
| `/api/health` | Engine status and which maps are available |
| `/api/maps` | Maps with size, bounds and centre |
| `/api/nodes?map=campus` | Intersections as `[id, name, lat, lon]` |
| `/api/roads?map=campus` | Roads with conditions (for the "Road conditions" layer) |
| `/api/route?map=..&from=..&to=..&mode=..` | Recommended route, shortest baseline, explanation, alternatives and Dijkstra/A* statistics |

`/api/route` also accepts `w=distance,time,potholes,quality,traffic,safety` (CUSTOM mode),
`maxPothole`, `maxTraffic`, `minSafety` (0-10 limits), `algorithm=astar|dijkstra` and `alternatives=0-3`.

---

## How routing works

### Cost function (Module 3)

Every road segment *e* gets one cost, and Dijkstra / A* find the route with the lowest total:

```
C(e) = wd·D(e) + wt·T(e) + D(e) · ( wp·P(e) + wq·Q(e) + wc·G(e) + ws·S(e) )
```

| Term | Meaning | Scale |
|------|---------|-------|
| D(e) | distance / 0.5 km | per reference distance |
| T(e) | estimated travel time / 3 min (includes traffic and pothole slowdowns) | per reference time |
| P(e) | pothole severity / 10 | 0 to 1 |
| Q(e) | 1 - road quality / 10 | 0 to 1 |
| G(e) | traffic level / 10 | 0 to 1 |
| S(e) | 1 - safety score / 10 | 0 to 1 |

The four road-condition penalties are multiplied by D(e), so they are charged **per km of road**:
1 km of potholes costs ten times more than 100 m of potholes. An earlier version charged them once per
road segment regardless of length; testing on the Patiala map showed that this made routes avoid
junctions instead of bad roads. The old formula is kept in `PerSegmentCostCalculator` only for the
before/after comparison in Module 8.

### Routing modes

| Mode | Distance | Time | Potholes | Quality | Traffic | Safety |
|------|---------:|-----:|---------:|--------:|--------:|-------:|
| SHORTEST | 1.00 | 0 | 0 | 0 | 0 | 0 |
| FASTEST | 0.10 | 0.90 | 0 | 0 | 0 | 0 |
| SMOOTHEST | 0.10 | 0.10 | 0.35 | 0.25 | 0.10 | 0.10 |
| BALANCED | 0.20 | 0.20 | 0.20 | 0.15 | 0.15 | 0.10 |
| CUSTOM | user-defined (normalised to sum to 1) |||||

FASTEST has no separate traffic weight because travel time already includes traffic slowdowns
(an earlier 0.60 time / 0.30 traffic split counted congestion twice).

### Algorithms (Module 4)

- **Dijkstra** with a binary-heap priority queue.
- **A\*** with a straight-line (Haversine) heuristic scaled by the cheapest cost per km of any road, so it
  never overestimates and always returns the same cost as Dijkstra.

---

## Data

### Campus map
`data/campus_roads.csv`: 20 intersections and their roads on the Thapar campus, with pothole severity,
road quality, traffic and safety scores (0-10) for each road.

### Patiala map (real roads, simulated conditions)

| File | What it is |
|------|------------|
| `data/patiala.osm.gz` | Raw OpenStreetMap extract of Patiala (box 76.33-76.46 E, 30.29-30.38 N), 1.7 MB |
| `data/patiala_nodes.csv` | 16,347 intersections with coordinates |
| `data/patiala_roads.csv` | 43,850 directed road segments with distance, speed limit and road conditions |

> **Important:** the Patiala **road layout is real** (OpenStreetMap), but the **road conditions are
> SIMULATED**. OpenStreetMap has no pothole, traffic or safety data. Any Patiala result must be described
> as "real road network with simulated road conditions".

How the Patiala files are made (`PatialaMapBuilder`):

1. `OsmLoader` reads `patiala.osm.gz`, keeps drivable roads (no service roads, footpaths or private roads),
   merges bends so only intersections remain (road lengths still include the bends), respects one-way roads,
   and keeps the largest connected network.
2. `ConditionSimulator` (fixed seed 2026, so the result is always identical) gives each road conditions by
   road type (main roads: smoother but busier; local lanes: rougher, quieter), OSM surface tags
   (unpaved roads get bad potholes), 20 circular "damage zones" with clustered potholes, and heavier traffic
   near the city centre.
3. `MapCsv` saves the result as the two CSV files.

To rebuild the CSVs (for example after downloading a newer map):
```bash
java -cp out PatialaMapBuilder
```

To download a fresh copy of the map: open
<https://extract.bbbike.org/?sw_lng=76.330&sw_lat=30.290&ne_lng=76.460&ne_lat=30.380&format=osm.gz&city=patiala&lang=en>,
check that the format is **OSM XML gzip'd (.osm.gz)**, enter your email, click **extract**, and save the
downloaded file as `data/patiala.osm.gz`.

---

## Evaluation results (Module 8)

`EvaluationDemo` writes all raw numbers to `results/`. Figures below are the change compared with plain
shortest-path routing, summed over all evaluated trips (negative = less).

### SmartRoute vs shortest path

| Setting | Campus (all 380 trips) | Patiala, simulated conditions (300 random trips) |
|---------|------------------------|--------------------------------------------------|
| FASTEST | +8.6% distance, -20.7% time, -18.5% potholes | +1.4% distance, -2.0% time, -5.0% potholes |
| SMOOTHEST | +12.9% distance, -17.8% time, -28.6% potholes | +4.4% distance, +1.2% time, -22.6% potholes |
| BALANCED | +7.4% distance, -19.5% time, -23.3% potholes | +1.1% distance, -1.2% time, -11.9% potholes |
| BALANCED + avoid potholes > 7 | +7.7% distance, -17.7% time, -26.7% potholes | +2.0% distance, -0.4% time, -12.3% potholes |

"Potholes" means pothole exposure = Σ (severity × km driven), so it counts both how bad the potholes are and
how long you drive on them.

### Dijkstra vs A* on Patiala (300 random trips, plain distance)

- A* returned **exactly the same distance** as Dijkstra on every trip.
- A* explored **78% fewer intersections** on average (1,744 vs 7,939).
- Median runtime: Dijkstra 4.2 ms, A* 5.7 ms. About 4.9 ms of each A* run is a setup step that rescans every
  road to scale the heuristic; the search itself takes about 0.8 ms (see Future work).

### Result files

| File | Contents |
|------|----------|
| `campus_per-km_*.csv`, `campus_per-segment_*.csv` | Campus, current vs old cost formula: one row per trip and setting, plus a summary |
| `patiala_simulated_per-km_*.csv`, `patiala_simulated_per-segment_*.csv` | The same for Patiala (simulated conditions) |
| `patiala_algorithms.csv` | Dijkstra vs A* per trip: nodes explored, runtime, distance check |

---

## Future work

- **A\* caching for real-time use:** compute A*'s heuristic scale once per routing mode and reuse it,
  recalculating whenever road conditions change. Expected ~5× speed-up over Dijkstra on Patiala.
- **Real road-condition data:** crowd-sourced pothole reports with GPS, timestamps, confirmations and
  age-based confidence (Module 11), replacing the simulated Patiala conditions.
- **Yen's k-shortest paths** for guaranteed distinct alternative routes.
- **Pareto-optimal route sets** (fast-but-bumpy vs slow-but-smooth trade-offs).
- **Database layer** (e.g. PostgreSQL) for road reports and map data.

---

## Credits

Map data © [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), available under the
Open Database License (ODbL). Patiala extract via [BBBike](https://extract.bbbike.org).
Map display: [Leaflet](https://leafletjs.com) (BSD-2-Clause). Font: [Inter](https://rsms.me/inter/) (SIL Open Font License).
Road conditions on the Patiala map are simulated by SmartRoute and are not OpenStreetMap data.
