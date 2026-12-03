// Leaflet map: base tiles, the road network overlay, start/destination markers and routes.
/* global L */

import { placeName, escapeHtml } from "./format.js";

const COLORS = {
  accent: "#47745B",
  slate: "#7D8790",
  alt: "#A8C3B0",
  casing: "#FFFFFF",
  network: "#9AA19A",
  cond: ["#A8C3B0", "#CDBF8E", "#C99A5B", "#A9603F"],
};

export class MapView {
  /**
   * @param {HTMLElement} element
   * @param {{onPick: (node, role) => void, onSelectRoute: (index) => void}} callbacks
   */
  constructor(element, callbacks) {
    this.callbacks = callbacks;
    this.map = L.map(element, {
      zoomControl: false,
      preferCanvas: true,
      attributionControl: true,
      minZoom: 11,
      maxZoom: 19,
      zoomSnap: 0.25,
    });
    L.control.zoom({ position: "bottomright" }).addTo(this.map);
    L.tileLayer("https://tile.openstreetmap.org/{z}/{x}/{y}.png", {
      maxZoom: 19,
      attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
    }).addTo(this.map);

    this.renderer = L.canvas({ padding: 0.4 });
    this.networkLayer = L.layerGroup().addTo(this.map);
    this.conditionsLayer = L.layerGroup();
    this.routeLayer = L.layerGroup().addTo(this.map);
    this.markerLayer = L.layerGroup().addTo(this.map);

    this.nodes = [];
    this.routes = null;
    this.view = "both";
    this.markers = { from: null, to: null };

    this.map.on("click", (e) => this.#openPicker(e.latlng));
    this.map.on("popupopen", (e) => this.#wirePicker(e.popup));
  }

  // ------------------------------------------------------------------
  // Network
  // ------------------------------------------------------------------

  /** Shows a new map: fits its bounds and draws the light network overlay (small maps only). */
  setNetwork(mapInfo, nodes, roads) {
    this.mapInfo = mapInfo;
    this.nodes = nodes;
    this.networkLayer.clearLayers();
    this.conditionsLayer.clearLayers();
    this.clearRoutes();

    if (roads && roads.length) {
      const lines = roads.map((r) => [[r[0], r[1]], [r[2], r[3]]]);
      L.polyline(lines, {
        renderer: this.renderer, color: COLORS.network, weight: 2, opacity: 0.55, interactive: false,
      }).addTo(this.networkLayer);
    }
    if (nodes.length <= 200) {
      for (const n of nodes) {
        const marker = L.marker([n.lat, n.lon], {
          icon: L.divIcon({ className: "", html: '<span class="node-dot"></span>', iconSize: [7, 7], iconAnchor: [3.5, 3.5] }),
          keyboard: false,
        });
        marker.bindTooltip(escapeHtml(placeName(n.name)), { className: "node-tip", direction: "top", offset: [0, -4] });
        marker.on("click", (e) => {
          L.DomEvent.stopPropagation(e);
          this.#openPicker(L.latLng(n.lat, n.lon), n);
        });
        marker.addTo(this.networkLayer);
      }
    }

    const b = mapInfo.bounds;
    this.map.fitBounds([[b[0], b[1]], [b[2], b[3]]], { padding: [40, 40] });
    const pad = nodes.length <= 200 ? 0.02 : 0.15;
    this.map.setMaxBounds(L.latLngBounds([[b[0], b[1]], [b[2], b[3]]]).pad(pad + 0.5));
  }

  /** Draws every road coloured by pothole severity (4 bands, one canvas layer each). */
  showConditions(roads) {
    this.conditionsLayer.clearLayers();
    const bands = [[], [], [], []];
    for (const r of roads) {
      const p = r[4];
      const band = p > 7 ? 3 : p > 5 ? 2 : p > 3 ? 1 : 0;
      bands[band].push([[r[0], r[1]], [r[2], r[3]]]);
    }
    const weight = this.nodes.length <= 200 ? 5 : 2.2;
    bands.forEach((lines, i) => {
      if (!lines.length) return;
      L.polyline(lines, {
        renderer: this.renderer, color: COLORS.cond[i], weight, opacity: 0.9, interactive: false, lineCap: "round",
      }).addTo(this.conditionsLayer);
    });
    this.conditionsLayer.addTo(this.map);
    this.networkLayer.eachLayer((l) => { if (l instanceof L.Polyline) l.setStyle({ opacity: 0 }); });
    this.routeLayer.bringToFront?.();
    this.#raiseRoutes();
  }

  hideConditions() {
    this.map.removeLayer(this.conditionsLayer);
    this.networkLayer.eachLayer((l) => { if (l instanceof L.Polyline) l.setStyle({ opacity: 0.55 }); });
  }

  // ------------------------------------------------------------------
  // Start / destination
  // ------------------------------------------------------------------

  setEndpoints(from, to) {
    this.markerLayer.clearLayers();
    this.markers = { from: null, to: null };
    if (from) {
      this.markers.from = L.marker([from.lat, from.lon], {
        icon: L.divIcon({ className: "", html: '<span class="pin pin-start"></span>', iconSize: [16, 16], iconAnchor: [8, 8] }),
        zIndexOffset: 1000, keyboard: false,
      }).bindTooltip(`Start: ${escapeHtml(placeName(from.name))}`, { className: "node-tip", direction: "top", offset: [0, -8] })
        .addTo(this.markerLayer);
    }
    if (to) {
      this.markers.to = L.marker([to.lat, to.lon], {
        icon: L.divIcon({ className: "", html: '<span class="pin pin-end"></span>', iconSize: [18, 18], iconAnchor: [9, 9] }),
        zIndexOffset: 1100, keyboard: false,
      }).bindTooltip(`Destination: ${escapeHtml(placeName(to.name))}`, { className: "node-tip", direction: "top", offset: [0, -9] })
        .addTo(this.markerLayer);
    }
    if (from && to && !this.routes) {
      this.map.fitBounds(L.latLngBounds([[from.lat, from.lon], [to.lat, to.lon]]), { padding: [80, 80], maxZoom: 17 });
    } else if ((from || to) && !this.routes) {
      const n = from || to;
      if (!this.map.getBounds().contains([n.lat, n.lon])) this.map.panTo([n.lat, n.lon]);
    }
  }

  // ------------------------------------------------------------------
  // Routes
  // ------------------------------------------------------------------

  /**
   * @param {{options: Array<{coordinates}>, shortest: {coordinates}|null, selected: number}} routes
   */
  showRoutes(routes, { fit = true } = {}) {
    this.routes = routes;
    this.#drawRoutes();
    if (fit) this.fitRoutes();
  }

  selectRoute(index) {
    if (!this.routes) return;
    this.routes.selected = index;
    this.#drawRoutes();
  }

  setView(view) {
    this.view = view;
    this.#drawRoutes();
  }

  clearRoutes() {
    this.routes = null;
    this.routeLayer.clearLayers();
  }

  fitRoutes() {
    if (!this.routes) return;
    const points = [];
    this.routes.options.forEach((o) => o && o.coordinates && points.push(...o.coordinates));
    if (this.routes.shortest && this.routes.shortest.coordinates) points.push(...this.routes.shortest.coordinates);
    if (points.length) this.map.fitBounds(L.latLngBounds(points), { padding: [70, 70], maxZoom: 17 });
  }

  invalidate() {
    this.map.invalidateSize({ pan: false });
  }

  #drawRoutes() {
    this.routeLayer.clearLayers();
    if (!this.routes) return;
    const { options, shortest, selected } = this.routes;
    const showSmart = this.view !== "shortest";
    const showShortest = this.view !== "smart";

    if (showSmart) {
      // Non-selected options: thin sage lines, clickable to select.
      options.forEach((o, i) => {
        if (i === selected || !o || !o.coordinates) return;
        const line = L.polyline(o.coordinates, { renderer: this.renderer, color: COLORS.alt, weight: 4, opacity: 0.95, lineCap: "round", lineJoin: "round" });
        line.on("click", (e) => { L.DomEvent.stopPropagation(e); this.callbacks.onSelectRoute(i); });
        line.addTo(this.routeLayer);
      });
    }
    if (showShortest && shortest && shortest.coordinates) {
      L.polyline(shortest.coordinates, { renderer: this.renderer, color: COLORS.casing, weight: 7, opacity: 0.9, interactive: false, lineCap: "round", lineJoin: "round" }).addTo(this.routeLayer);
      L.polyline(shortest.coordinates, { renderer: this.renderer, color: COLORS.slate, weight: 3.5, dashArray: "7 9", opacity: 1, interactive: false, lineCap: "round", lineJoin: "round" }).addTo(this.routeLayer);
    }
    const chosen = options[selected];
    if (showSmart && chosen && chosen.coordinates) {
      L.polyline(chosen.coordinates, { renderer: this.renderer, color: COLORS.casing, weight: 10, opacity: 1, interactive: false, lineCap: "round", lineJoin: "round" }).addTo(this.routeLayer);
      L.polyline(chosen.coordinates, { renderer: this.renderer, color: COLORS.accent, weight: 6, opacity: 1, interactive: false, lineCap: "round", lineJoin: "round" }).addTo(this.routeLayer);
    }
  }

  #raiseRoutes() {
    if (this.routes) this.#drawRoutes();
  }

  // ------------------------------------------------------------------
  // Picking a point on the map
  // ------------------------------------------------------------------

  nearestNode(latlng) {
    let best = null;
    let bestD = Infinity;
    const cos = Math.cos((latlng.lat * Math.PI) / 180);
    for (const n of this.nodes) {
      const dy = n.lat - latlng.lat;
      const dx = (n.lon - latlng.lng) * cos;
      const d = dx * dx + dy * dy;
      if (d < bestD) { bestD = d; best = n; }
    }
    return best;
  }

  #openPicker(latlng, node = null) {
    if (!this.nodes.length) return;
    const n = node || this.nearestNode(latlng);
    if (!n) return;
    const sub = this.nodes.length > 200 ? `Nearest intersection, #${n.id}` : "Campus intersection";
    const html = `
      <div class="pick-title">${escapeHtml(placeName(n.name))}</div>
      <div class="pick-sub">${sub}</div>
      <div class="pick-actions">
        <button type="button" data-role="from" data-id="${n.id}">Set as start</button>
        <button type="button" data-role="to" data-id="${n.id}">Set as destination</button>
      </div>`;
    L.popup({ closeButton: false, offset: [0, -4], autoPanPadding: [40, 40] })
      .setLatLng([n.lat, n.lon])
      .setContent(html)
      .openOn(this.map);
  }

  #wirePicker(popup) {
    const el = popup.getElement();
    if (!el) return;
    el.querySelectorAll("button[data-role]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const node = this.nodes.find((x) => x.id === Number(btn.dataset.id));
        this.map.closePopup();
        if (node) this.callbacks.onPick(node, btn.dataset.role);
      });
    });
  }
}
