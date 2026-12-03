// SmartRoute web app: state, controls and rendering. All routing happens in Java.

import { api } from "./api.js";
import * as fmt from "./format.js";
import { MapView } from "./mapview.js";

// ------------------------------------------------------------------
// Static configuration
// ------------------------------------------------------------------

const MODES = [
  { id: "SHORTEST", name: "Shortest", desc: "Minimise total distance." },
  { id: "FASTEST", name: "Fastest", desc: "Prioritise travel time." },
  { id: "SMOOTHEST", name: "Smoothest", desc: "Avoid poor road conditions." },
  { id: "BALANCED", name: "Balanced", desc: "Optimise across all factors." },
  { id: "CUSTOM", name: "Custom", desc: "Define your own priorities." },
];

const WEIGHTS = [
  { id: "distance", label: "Distance", initial: 4 },
  { id: "time", label: "Travel time", initial: 4 },
  { id: "potholes", label: "Potholes", initial: 4 },
  { id: "quality", label: "Road quality", initial: 3 },
  { id: "traffic", label: "Traffic", initial: 3 },
  { id: "safety", label: "Safety", initial: 2 },
];

const LIMITS = [
  { id: "maxPothole", label: "Maximum pothole severity", initial: 7, describe: (v) => `≤ ${v}` },
  { id: "maxTraffic", label: "Maximum traffic level", initial: 8, describe: (v) => `≤ ${v}` },
  { id: "minSafety", label: "Minimum safety score", initial: 4, describe: (v) => `≥ ${v}` },
];

// ------------------------------------------------------------------
// State
// ------------------------------------------------------------------

const state = {
  map: "campus",
  maps: {},
  nodes: [],
  nodeById: new Map(),
  roadsCache: {},
  from: null,
  to: null,
  mode: "BALANCED",
  weights: Object.fromEntries(WEIGHTS.map((w) => [w.id, w.initial])),
  limits: Object.fromEntries(LIMITS.map((l) => [l.id, { on: false, value: l.initial }])),
  algorithm: "astar",
  result: null,
  selected: 0,
  view: "both",
  conditions: false,
  loading: false,
  requestId: 0,
  online: false,
};

const $ = (id) => document.getElementById(id);
const el = {
  layout: $("layout"),
  mapSwitch: $("mapSwitch"),
  status: $("engineStatus"),
  modes: $("modes"),
  customBlock: $("customBlock"),
  weights: $("weights"),
  prefsHead: $("prefsHead"),
  prefsBody: $("prefsBody"),
  prefCount: $("prefCount"),
  limits: $("limits"),
  algoSwitch: $("algoSwitch"),
  findBtn: $("findBtn"),
  ctaNote: $("ctaNote"),
  results: $("results"),
  banner: $("mapBanner"),
  progress: $("progress"),
  routeView: $("routeView"),
  conditionsBtn: $("conditionsBtn"),
  legendAlt: $("legendAlt"),
  legendConditions: $("legendConditions"),
  infoModal: $("infoModal"),
};

const mapView = new MapView($("map"), {
  onPick: (node, role) => setEndpoint(role, node),
  onSelectRoute: (index) => selectOption(index),
});

// ------------------------------------------------------------------
// Location search (combobox)
// ------------------------------------------------------------------

class Combo {
  constructor(input, list, role) {
    this.input = input;
    this.list = list;
    this.role = role;
    this.items = [];
    this.active = -1;

    input.addEventListener("input", () => this.open());
    input.addEventListener("focus", () => { input.select(); this.open(); });
    input.addEventListener("keydown", (e) => this.onKey(e));
    input.addEventListener("blur", () => setTimeout(() => this.close(true), 120));
    list.addEventListener("mousedown", (e) => {
      const li = e.target.closest("li[data-id]");
      if (li) { e.preventDefault(); this.choose(Number(li.dataset.id)); }
    });
  }

  open() {
    const query = this.input.value.trim().toLowerCase();
    const selected = state[this.role];
    const showAll = !query || (selected && this.input.value === fmt.placeName(selected.name));
    const limit = 60;
    const matches = [];
    for (const n of state.nodes) {
      if (showAll || n.search.includes(query) || String(n.id) === query) {
        matches.push(n);
        if (matches.length >= limit) break;
      }
    }
    this.items = matches;
    this.active = matches.length ? 0 : -1;
    const big = state.nodes.length > 200;
    if (!matches.length) {
      this.list.innerHTML = `<li class="empty">No place matches “${fmt.escapeHtml(this.input.value)}”.</li>`;
    } else {
      this.list.innerHTML = matches.map((n, i) => `
        <li role="option" id="${this.role}-opt-${n.id}" data-id="${n.id}" aria-selected="${i === 0}">
          <span class="opt-name">${fmt.escapeHtml(fmt.placeName(n.name))}</span>
          ${big ? `<span class="opt-sub">Intersection #${n.id}</span>` : ""}
        </li>`).join("");
      if (showAll && big) {
        this.list.insertAdjacentHTML("beforeend", `<li class="empty">Type a road name to search ${fmt.integer(state.nodes.length)} intersections.</li>`);
      }
    }
    this.list.hidden = false;
    this.input.setAttribute("aria-expanded", "true");
  }

  close(restore = false) {
    this.list.hidden = true;
    this.input.setAttribute("aria-expanded", "false");
    this.input.removeAttribute("aria-activedescendant");
    if (restore) this.sync();
  }

  sync() {
    const n = state[this.role];
    this.input.value = n ? fmt.placeName(n.name) : "";
  }

  onKey(e) {
    if (this.list.hidden && (e.key === "ArrowDown" || e.key === "Enter")) { this.open(); return; }
    if (e.key === "ArrowDown" || e.key === "ArrowUp") {
      e.preventDefault();
      if (!this.items.length) return;
      this.active = (this.active + (e.key === "ArrowDown" ? 1 : -1) + this.items.length) % this.items.length;
      this.list.querySelectorAll("li[data-id]").forEach((li, i) => li.setAttribute("aria-selected", String(i === this.active)));
      const activeLi = this.list.querySelectorAll("li[data-id]")[this.active];
      if (activeLi) {
        activeLi.scrollIntoView({ block: "nearest" });
        this.input.setAttribute("aria-activedescendant", activeLi.id);
      }
    } else if (e.key === "Enter") {
      e.preventDefault();
      if (this.active >= 0) this.choose(this.items[this.active].id);
    } else if (e.key === "Escape") {
      this.close(true);
      this.input.blur();
    }
  }

  choose(id) {
    const node = state.nodeById.get(id);
    this.close();
    setEndpoint(this.role, node);
    this.input.blur();
  }
}

const combos = {
  from: new Combo($("fromInput"), $("fromList"), "from"),
  to: new Combo($("toInput"), $("toList"), "to"),
};

// ------------------------------------------------------------------
// Controls
// ------------------------------------------------------------------

function renderModes() {
  el.modes.innerHTML = MODES.map((m) => `
    <button type="button" class="mode" role="radio" data-mode="${m.id}" aria-checked="${m.id === state.mode}">
      <span class="radio" aria-hidden="true"></span>
      <span class="mode-name">${m.name}</span>
      <span class="mode-desc">${m.desc}</span>
    </button>`).join("");
}

function renderWeights() {
  const total = WEIGHTS.reduce((s, w) => s + state.weights[w.id], 0);
  el.weights.innerHTML = WEIGHTS.map((w) => {
    const v = state.weights[w.id];
    const share = total > 0 ? Math.round((100 * v) / total) : 0;
    return `
      <div class="slider-row">
        <label for="w-${w.id}">${w.label}</label>
        <output for="w-${w.id}" id="wo-${w.id}">${share}%</output>
        <input type="range" id="w-${w.id}" data-weight="${w.id}" min="0" max="10" step="1" value="${v}"
               style="--fill:${v * 10}%" aria-valuetext="${share} percent">
      </div>`;
  }).join("");
}

function updateWeightShares() {
  const total = WEIGHTS.reduce((s, w) => s + state.weights[w.id], 0);
  for (const w of WEIGHTS) {
    const share = total > 0 ? Math.round((100 * state.weights[w.id]) / total) : 0;
    $(`wo-${w.id}`).textContent = `${share}%`;
    $(`w-${w.id}`).setAttribute("aria-valuetext", `${share} percent`);
  }
}

function renderLimits() {
  el.limits.innerHTML = LIMITS.map((l) => {
    const s = state.limits[l.id];
    return `
      <div class="limit" data-on="${s.on}">
        <div class="limit-head">
          <span class="slider-label" id="ll-${l.id}">${l.label}</span>
          <output id="lo-${l.id}">${s.on ? l.describe(s.value) : "Off"}</output>
          <label class="switch"><input type="checkbox" data-limit-toggle="${l.id}" ${s.on ? "checked" : ""} aria-labelledby="ll-${l.id}"><span></span></label>
        </div>
        <input type="range" min="0" max="10" step="0.5" value="${s.value}" data-limit="${l.id}"
               style="--fill:${s.value * 10}%" ${s.on ? "" : "disabled"} aria-labelledby="ll-${l.id}">
      </div>`;
  }).join("");
  const active = LIMITS.filter((l) => state.limits[l.id].on).length;
  el.prefCount.textContent = active ? `${active} active` : "";
}

function bindControls() {
  el.mapSwitch.addEventListener("click", (e) => {
    const btn = e.target.closest("button[data-map]");
    if (btn && btn.dataset.map !== state.map) switchMap(btn.dataset.map);
  });

  el.modes.addEventListener("click", (e) => {
    const btn = e.target.closest(".mode");
    if (!btn) return;
    state.mode = btn.dataset.mode;
    renderModes();
    el.customBlock.hidden = state.mode !== "CUSTOM";
    if (state.mode === "CUSTOM") renderWeights();
    refreshCta();
  });
  el.modes.addEventListener("keydown", (e) => {
    if (!["ArrowDown", "ArrowUp"].includes(e.key)) return;
    e.preventDefault();
    const i = MODES.findIndex((m) => m.id === state.mode);
    const next = MODES[(i + (e.key === "ArrowDown" ? 1 : MODES.length - 1)) % MODES.length];
    state.mode = next.id;
    renderModes();
    el.customBlock.hidden = state.mode !== "CUSTOM";
    if (state.mode === "CUSTOM") renderWeights();
    el.modes.querySelector(`[data-mode="${next.id}"]`).focus();
    refreshCta();
  });

  el.weights.addEventListener("input", (e) => {
    const id = e.target.dataset.weight;
    if (!id) return;
    state.weights[id] = Number(e.target.value);
    e.target.style.setProperty("--fill", `${e.target.value * 10}%`);
    updateWeightShares();
    refreshCta();
  });

  el.prefsHead.addEventListener("click", () => {
    const open = el.prefsHead.getAttribute("aria-expanded") !== "true";
    el.prefsHead.setAttribute("aria-expanded", String(open));
    el.prefsBody.hidden = !open;
  });

  el.limits.addEventListener("input", (e) => {
    const id = e.target.dataset.limit;
    if (!id) return;
    state.limits[id].value = Number(e.target.value);
    e.target.style.setProperty("--fill", `${e.target.value * 10}%`);
    $(`lo-${id}`).textContent = LIMITS.find((l) => l.id === id).describe(state.limits[id].value);
  });
  el.limits.addEventListener("change", (e) => {
    const id = e.target.dataset.limitToggle;
    if (!id) return;
    state.limits[id].on = e.target.checked;
    renderLimits();
  });

  el.algoSwitch.addEventListener("click", (e) => {
    const btn = e.target.closest("button[data-algo]");
    if (!btn) return;
    state.algorithm = btn.dataset.algo;
    el.algoSwitch.querySelectorAll("button").forEach((b) => b.setAttribute("aria-checked", String(b === btn)));
  });

  $("swapBtn").addEventListener("click", () => {
    [state.from, state.to] = [state.to, state.from];
    combos.from.sync();
    combos.to.sync();
    endpointsChanged();
  });

  el.findBtn.addEventListener("click", findRoute);
  document.addEventListener("keydown", (e) => {
    if ((e.metaKey || e.ctrlKey) && e.key === "Enter" && !el.findBtn.disabled) findRoute();
  });

  el.routeView.addEventListener("click", (e) => {
    const btn = e.target.closest("button[data-view]");
    if (!btn) return;
    state.view = btn.dataset.view;
    el.routeView.querySelectorAll("button").forEach((b) => b.setAttribute("aria-checked", String(b === btn)));
    mapView.setView(state.view);
  });

  el.conditionsBtn.addEventListener("click", toggleConditions);

  $("infoBtn").addEventListener("click", () => el.infoModal.showModal());
  $("infoClose").addEventListener("click", () => el.infoModal.close());
  el.infoModal.addEventListener("click", (e) => { if (e.target === el.infoModal) el.infoModal.close(); });

  el.results.addEventListener("transitionend", () => mapView.invalidate());
  el.layout.addEventListener("transitionend", (e) => { if (e.target === el.layout) mapView.invalidate(); });
}

// ------------------------------------------------------------------
// Map switching and endpoints
// ------------------------------------------------------------------

async function switchMap(id) {
  const info = state.maps[id];
  if (!info) return;
  if (!info.available) {
    banner("The Patiala map files are missing. Run PatialaMapBuilder, then restart the server.", 6000);
    return;
  }
  state.map = id;
  el.mapSwitch.querySelectorAll("button").forEach((b) => b.setAttribute("aria-selected", String(b.dataset.map === id)));
  state.from = null;
  state.to = null;
  state.result = null;
  combos.from.sync();
  combos.to.sync();
  closeResults();
  mapView.clearRoutes();
  mapView.setEndpoints(null, null);
  await loadMap(id);
}

async function loadMap(id) {
  setBusy(true);
  try {
    const info = state.maps[id];
    const [{ nodes }, roads] = await Promise.all([
      api.nodes(id),
      info.nodes <= 200 ? api.roads(id).then((r) => r.roads) : Promise.resolve(null),
    ]);
    if (roads) state.roadsCache[id] = roads;
    state.nodes = nodes.map(([nid, name, lat, lon]) => ({
      id: nid, name, lat, lon, search: `${fmt.placeName(name)} ${name}`.toLowerCase(),
    }));
    state.nodeById = new Map(state.nodes.map((n) => [n.id, n]));
    mapView.setNetwork(info, state.nodes, roads);
    if (state.conditions) await showConditions();
    $("pickHint").textContent = info.nodes > 200
      ? `Search ${fmt.integer(info.nodes)} intersections by road name, or click the map.`
      : "Search by name, or click the map to pick a point.";
    banner(info.simulatedConditions
      ? "Real Patiala road layout. Road conditions on this map are simulated."
      : "", info.simulatedConditions ? 6000 : 0);
  } catch (err) {
    banner(err.message, 8000);
  } finally {
    setBusy(false);
    refreshCta();
  }
}

function setEndpoint(role, node) {
  state[role] = node || null;
  combos[role].sync();
  endpointsChanged();
}

function endpointsChanged() {
  if (state.result) {
    state.result = null;
    mapView.clearRoutes();
    closeResults();
  }
  mapView.setEndpoints(state.from, state.to);
  refreshCta();
}

async function toggleConditions() {
  state.conditions = !state.conditions;
  el.conditionsBtn.setAttribute("aria-pressed", String(state.conditions));
  el.legendConditions.hidden = !state.conditions;
  if (state.conditions) await showConditions();
  else mapView.hideConditions();
}

async function showConditions() {
  try {
    let roads = state.roadsCache[state.map];
    if (!roads) {
      el.conditionsBtn.dataset.loading = "true";
      setBusy(true);
      roads = (await api.roads(state.map)).roads;
      state.roadsCache[state.map] = roads;
    }
    if (state.conditions) mapView.showConditions(roads);
  } catch (err) {
    banner(err.message, 6000);
  } finally {
    delete el.conditionsBtn.dataset.loading;
    setBusy(false);
  }
}

// ------------------------------------------------------------------
// Finding a route
// ------------------------------------------------------------------

function refreshCta() {
  let note = "";
  let tone = "";
  let ready = true;
  if (!state.online) { note = "Waiting for the routing engine."; ready = false; }
  else if (!state.nodes.length) { note = "Loading map."; ready = false; }
  else if (!state.from || !state.to) { note = "Choose a start and a destination."; ready = false; }
  else if (state.from.id === state.to.id) { note = "Start and destination are the same place."; tone = "warn"; ready = false; }
  else if (state.mode === "CUSTOM" && WEIGHTS.every((w) => state.weights[w.id] === 0)) {
    note = "Give at least one priority a weight above zero."; tone = "warn"; ready = false;
  } else {
    note = navigator.platform.includes("Mac") ? "Press ⌘ Enter to route." : "Press Ctrl + Enter to route.";
  }
  el.findBtn.disabled = !ready || state.loading;
  el.ctaNote.textContent = note;
  if (tone) el.ctaNote.dataset.tone = tone; else delete el.ctaNote.dataset.tone;
}

function requestParams() {
  const params = {
    map: state.map,
    from: state.from.id,
    to: state.to.id,
    mode: state.mode,
    algorithm: state.algorithm,
    alternatives: 2,
  };
  if (state.mode === "CUSTOM") params.w = WEIGHTS.map((w) => state.weights[w.id]).join(",");
  for (const l of LIMITS) if (state.limits[l.id].on) params[l.id] = state.limits[l.id].value;
  return params;
}

async function findRoute() {
  if (el.findBtn.disabled) return;
  const id = ++state.requestId;
  state.loading = true;
  el.findBtn.dataset.loading = "true";
  el.findBtn.querySelector(".cta-label").textContent = "Finding route";
  setBusy(true);
  refreshCta();
  try {
    const result = await api.route(requestParams());
    if (id !== state.requestId) return;
    state.result = result;
    state.selected = 0;
    renderResult();
  } catch (err) {
    if (id !== state.requestId) return;
    renderError(err.message);
  } finally {
    if (id === state.requestId) {
      state.loading = false;
      delete el.findBtn.dataset.loading;
      el.findBtn.querySelector(".cta-label").textContent = "Find optimal route";
      setBusy(false);
      refreshCta();
    }
  }
}

function selectedRoute() {
  const r = state.result;
  if (state.selected === 0) return { route: r.recommended, explanation: r.explanation, label: "Recommended" };
  const alt = r.alternatives[state.selected - 1];
  return { route: alt.route, explanation: alt.explanation, label: `Alternative ${state.selected}` };
}

function selectOption(index) {
  if (!state.result || index === state.selected) return;
  state.selected = index;
  mapView.selectRoute(index);
  renderResultPanel();
}

// ------------------------------------------------------------------
// Results rendering
// ------------------------------------------------------------------

function renderResult() {
  const r = state.result;
  const options = r.found ? [r.recommended, ...r.alternatives.map((a) => a.route)] : [];
  mapView.showRoutes({ options, shortest: r.shortest.found ? r.shortest : null, selected: 0 });
  el.routeView.hidden = !r.found;
  el.legendAlt.hidden = r.alternatives.length === 0;
  openResults(() => mapView.fitRoutes());
  renderResultPanel();
}

function renderResultPanel() {
  const r = state.result;
  if (!r.found) {
    el.results.innerHTML = `<div class="results-inner">${headerHtml(r)}${noRouteHtml(r)}</div>`;
    bindResultEvents();
    return;
  }
  const sel = selectedRoute();
  el.results.innerHTML = `
    <div class="results-inner">
      ${headerHtml(r)}
      ${optionsHtml(r)}
      ${highlightsHtml(sel.route, r.shortest)}
      ${whyHtml(r, sel)}
      ${compareHtml(r, sel)}
    </div>`;
  bindResultEvents();
}

function headerHtml(r) {
  const badges = [`<span class="badge badge-mode">${fmt.escapeHtml(modeName(r.mode))}</span>`];
  if (r.constraints.length) badges.push(`<span class="badge limit">${r.constraints.length} ${r.constraints.length === 1 ? "limit" : "limits"}</span>`);
  if (r.simulatedConditions) badges.push('<span class="badge sim">Simulated road conditions</span>');
  return `
    <div class="res-head">
      <div class="res-trip">
        <h2 class="res-places">${fmt.escapeHtml(fmt.placeName(r.from.name))} <span class="to-sep">to</span> ${fmt.escapeHtml(fmt.placeName(r.to.name))}</h2>
        <div class="res-meta">${badges.join("")}</div>
      </div>
      <button type="button" class="icon-btn close-results" data-action="close" aria-label="Close results">
        <svg viewBox="0 0 20 20" aria-hidden="true"><path d="m5.5 5.5 9 9m0-9-9 9"/></svg>
      </button>
    </div>`;
}

function optionsHtml(r) {
  const list = [{ route: r.recommended, explanation: r.explanation, label: "Recommended" },
    ...r.alternatives.map((a, i) => ({ route: a.route, explanation: a.explanation, label: `Alternative ${i + 1}` }))];
  return `
    <div class="options" role="radiogroup" aria-label="Route options">
      ${list.map((o, i) => {
        const m = o.route.metrics;
        const line = i === 0 ? routeSummaryLine(o.route, r.shortest) : alternativeLine(o, r.shortest);
        return `
          <button type="button" class="option" role="radio" data-option="${i}" aria-checked="${i === state.selected}">
            <span class="bar" aria-hidden="true"></span>
            <span class="opt-text">
              <span class="opt-label">${o.label}</span>
              <span class="opt-line" title="${fmt.escapeHtml(line)}">${fmt.escapeHtml(line)}</span>
            </span>
            <span class="opt-figs">
              <span class="opt-time">${fmt.minutes(m.timeMin)}</span>
              <span class="opt-dist">${fmt.distance(m.distanceKm)}</span>
            </span>
          </button>`;
      }).join("")}
    </div>`;
}

/** Short line for an alternative: how it differs from the recommended route, costs first. */
function alternativeLine(option, shortest) {
  if (sameRoute(option.route, shortest)) return "Same roads as the shortest path";
  const tags = option.explanation.tags || [];
  const worse = tags.filter((t) => /slower|More|Rougher|Less safe|^\+|Some/.test(t));
  const better = tags.filter((t) => !worse.includes(t));
  const parts = [...worse, ...better].slice(0, 3).map((t, i) => (i === 0 ? t : t.charAt(0).toLowerCase() + t.slice(1)));
  return parts.length ? parts.join(", ") : "Different roads, similar trip";
}

function routeSummaryLine(route, shortest) {
  if (sameRoute(route, shortest)) return "Same roads as the shortest path";
  const n = route.roads.length;
  return `Via ${fmt.placeName(route.roads[Math.floor(n / 2)] || route.roads[0])}`;
}

/** Key differences against the shortest path, from the two routes' real metrics. */
function highlights(route, shortest) {
  if (sameRoute(route, shortest)) return [{ kind: "neutral", text: "Same as the shortest path" }];
  const a = route.metrics;
  const b = shortest.metrics;
  const out = [];

  const dt = b.timeMin - a.timeMin;
  if (Math.abs(dt) >= 0.3) {
    const mins = Math.round(Math.abs(dt));
    const text = mins >= 1 ? `${mins} ${mins === 1 ? "minute" : "minutes"} ${dt > 0 ? "faster" : "slower"}` : `Slightly ${dt > 0 ? "faster" : "slower"}`;
    out.push({ kind: dt > 0 ? "gain" : "cost", text });
  }

  if (b.potholeExposure > 0) {
    const pct = (100 * (a.potholeExposure - b.potholeExposure)) / b.potholeExposure;
    if (Math.abs(pct) >= 5 && Math.abs(a.potholeExposure - b.potholeExposure) >= 0.05) {
      out.push({ kind: pct < 0 ? "gain" : "cost", text: `${Math.round(Math.abs(pct))}% ${pct < 0 ? "lower" : "higher"} pothole exposure` });
    }
  } else if (a.potholeExposure >= 0.05) {
    out.push({ kind: "cost", text: "Adds some pothole exposure" });
  }

  if (b.severeRoads > a.severeRoads) {
    const n = b.severeRoads - a.severeRoads;
    out.push({ kind: "gain", text: `Avoids ${n} severe-pothole ${n === 1 ? "road" : "roads"}` });
  } else if (a.severeRoads > b.severeRoads) {
    out.push({ kind: "cost", text: `${a.severeRoads - b.severeRoads} more severe-pothole ${a.severeRoads - b.severeRoads === 1 ? "road" : "roads"}` });
  }

  const dd = a.distanceKm - b.distanceKm;
  const ddPct = b.distanceKm > 0 ? (100 * dd) / b.distanceKm : 0;
  if (Math.abs(dd) >= 0.02 && Math.abs(ddPct) >= 2) {
    if (dd > 0) out.push({ kind: ddPct <= 25 ? "neutral" : "cost", text: `${ddPct <= 25 ? "Only " : ""}${fmt.distanceDelta(dd)} longer` });
    else out.push({ kind: "gain", text: `${fmt.distanceDelta(dd)} shorter` });
  }

  const dq = a.avgQuality - b.avgQuality;
  if (Math.abs(dq) >= 0.5) out.push({ kind: dq > 0 ? "gain" : "cost", text: dq > 0 ? "Smoother roads" : "Rougher roads" });
  const dtr = a.avgTraffic - b.avgTraffic;
  if (Math.abs(dtr) >= 0.5) out.push({ kind: dtr < 0 ? "gain" : "cost", text: dtr < 0 ? "Less traffic" : "More traffic" });

  return out.length ? out : [{ kind: "neutral", text: "About the same as the shortest path" }];
}

function highlightsHtml(route, shortest) {
  return `<div class="highlights">${highlights(route, shortest)
    .map((h) => `<span class="hl ${h.kind}">${fmt.escapeHtml(h.text)}</span>`).join("")}</div>`;
}

function whyHtml(r, sel) {
  const ex = sel.explanation;
  const isAlt = state.selected > 0;
  const groups = [];
  if (ex.details.length) groups.push([isAlt ? "Compared with the recommended route" : "Compared with the shortest path", ex.details]);
  const reasons = ex.reasons.filter(Boolean);
  if (reasons.length) groups.push([isAlt ? "Roads it avoids" : "What shaped this route", reasons]);
  const notes = [...ex.notes];
  if (!isAlt && r.constraints.length && !notes.some((n) => n.startsWith("Your limits"))) notes.unshift(`Your limits: ${r.constraints.join("; ")}`);
  if (notes.length) groups.push(["Limits and notes", notes]);

  return `
    <section class="res-section">
      <div class="why">
        <h3 class="why-title">${isAlt ? "How this route compares" : "Why this route?"}</h3>
        <ol class="thread">${ex.simple.map((line) => `<li>${fmt.escapeHtml(line)}</li>`).join("")}</ol>
        ${groups.length ? `
          <button type="button" class="details-toggle" data-action="details" aria-expanded="false" aria-controls="whyDetails">
            View detailed breakdown
            <svg class="chevron" viewBox="0 0 20 20" aria-hidden="true"><path d="m6 8 4 4 4-4"/></svg>
          </button>
          <div class="details" id="whyDetails" hidden>
            ${groups.map(([title, lines]) => `<h4>${title}</h4><ul>${lines.map((l) => `<li>${fmt.escapeHtml(l)}</li>`).join("")}</ul>`).join("")}
          </div>` : ""}
      </div>
    </section>`;
}

function compareHtml(r, sel) {
  const a = sel.route.metrics;
  const b = r.shortest.metrics;
  const rows = [
    ["Distance", fmt.distance(a.distanceKm), fmt.distance(b.distanceKm), cmp(a.distanceKm, b.distanceKm, true, 0.005)],
    ["Estimated time", fmt.minutesPrecise(a.timeMin), fmt.minutesPrecise(b.timeMin), cmp(a.timeMin, b.timeMin, true, 0.1)],
    ["Pothole exposure", fmt.exposure(a.potholeExposure), fmt.exposure(b.potholeExposure), cmp(a.potholeExposure, b.potholeExposure, true, 0.01)],
    ["Worst pothole", `${fmt.score(a.maxPothole)} / 10`, `${fmt.score(b.maxPothole)} / 10`, cmp(a.maxPothole, b.maxPothole, true, 0.05)],
    ["Severe roads", String(a.severeRoads), String(b.severeRoads), cmp(a.severeRoads, b.severeRoads, true, 0.5)],
    ["Road quality", `${fmt.score(a.avgQuality)} / 10`, `${fmt.score(b.avgQuality)} / 10`, cmp(a.avgQuality, b.avgQuality, false, 0.05)],
    ["Traffic", `${fmt.score(a.avgTraffic)} / 10`, `${fmt.score(b.avgTraffic)} / 10`, cmp(a.avgTraffic, b.avgTraffic, true, 0.05)],
    ["Safety", `${fmt.score(a.avgSafety)} / 10`, `${fmt.score(b.avgSafety)} / 10`, cmp(a.avgSafety, b.avgSafety, false, 0.05)],
  ];
  const smartLabel = state.selected === 0 ? "SmartRoute" : `Alt. ${state.selected}`;
  const e = r.engine;
  const algoKey = r.algorithm === "A*" ? "astar" : "dijkstra";
  const otherKey = algoKey === "astar" ? "dijkstra" : "astar";
  const otherName = otherKey === "astar" ? "A*" : "Dijkstra";
  const engineRows = state.selected === 0 ? `
      <tr class="engine group"><td>Nodes explored</td><td>${fmt.integer(e.recommended[algoKey].nodesExplored)}</td><td>${fmt.integer(e.shortest[algoKey].nodesExplored)}</td></tr>
      <tr class="engine"><td>Algorithm runtime</td><td>${fmt.ms(e.recommended[algoKey].runtimeMs)}</td><td>${fmt.ms(e.shortest[algoKey].runtimeMs)}</td></tr>` : "";
  const note = state.selected === 0
    ? `Found with ${r.algorithm} on a network of ${fmt.integer(e.networkNodes)} intersections. ${otherName} explored ${fmt.integer(e.recommended[otherKey].nodesExplored)} for the same SmartRoute and returned the same cost.`
    : "Alternatives are found by penalising roads already used and searching again.";

  return `
    <section class="res-section">
      <h3 class="res-title">Side by side</h3>
      <table class="compare">
        <thead><tr><th scope="col"><span class="visually-hidden">Metric</span></th>
          <th scope="col"><span class="key">${smartLabel}</span></th>
          <th scope="col"><span class="key shortest">Shortest</span></th></tr></thead>
        <tbody>
          ${rows.map(([label, av, bv, c]) => `
            <tr><td>${label}</td><td class="${c === 1 ? "better" : c === -1 ? "worse" : ""}">${av}</td><td class="${c === -1 ? "better" : ""}">${bv}</td></tr>`).join("")}
          ${engineRows}
        </tbody>
      </table>
      <p class="engine-note">${fmt.escapeHtml(note)}</p>
    </section>`;
}

/** 1 if a is better, -1 if b is better, 0 if about equal. */
function cmp(a, b, lowerIsBetter, tolerance) {
  if (a == null || b == null || Math.abs(a - b) <= tolerance) return 0;
  return (a < b) === lowerIsBetter ? 1 : -1;
}

function noRouteHtml(r) {
  const ex = r.explanation;
  const lines = ex.simple.slice(1);
  const notes = ex.notes.filter((n) => !n.startsWith("Try relaxing"));
  return `
    <div class="state">
      <div class="state-mark"><svg viewBox="0 0 20 20" aria-hidden="true"><circle cx="10" cy="10" r="7.25"/><path d="M10 6.5v4.5M10 13.5v.01"/></svg></div>
      <h3>${r.constraints.length ? "No route meets your preferences" : "No route found"}</h3>
      <p>${fmt.escapeHtml(lines[0] || ex.headline)}</p>
      ${notes.length ? `<ul>${notes.map((n) => `<li>${fmt.escapeHtml(n)}</li>`).join("")}</ul>` : ""}
      ${r.constraints.length ? '<p style="margin-top:12px">Open Route preferences and relax or turn off a limit, then try again.</p>' : ""}
    </div>`;
}

function renderError(message) {
  openResults();
  mapView.clearRoutes();
  el.routeView.hidden = true;
  el.results.innerHTML = `
    <div class="results-inner">
      <div class="res-head"><div class="res-trip"></div>
        <button type="button" class="icon-btn close-results" data-action="close" aria-label="Close results">
          <svg viewBox="0 0 20 20" aria-hidden="true"><path d="m5.5 5.5 9 9m0-9-9 9"/></svg></button></div>
      <div class="state">
        <div class="state-mark"><svg viewBox="0 0 20 20" aria-hidden="true"><circle cx="10" cy="10" r="7.25"/><path d="M10 6.5v4.5M10 13.5v.01"/></svg></div>
        <h3>Route could not be calculated</h3>
        <p>${fmt.escapeHtml(message)}</p>
      </div>
    </div>`;
  bindResultEvents();
}

function bindResultEvents() {
  el.results.querySelectorAll("[data-option]").forEach((btn) =>
    btn.addEventListener("click", () => selectOption(Number(btn.dataset.option))));
  const toggle = el.results.querySelector('[data-action="details"]');
  if (toggle) {
    toggle.addEventListener("click", () => {
      const open = toggle.getAttribute("aria-expanded") !== "true";
      toggle.setAttribute("aria-expanded", String(open));
      toggle.firstChild.textContent = open ? "Hide detailed breakdown " : "View detailed breakdown ";
      $("whyDetails").hidden = !open;
    });
  }
  const close = el.results.querySelector('[data-action="close"]');
  if (close) close.addEventListener("click", closeResults);
}

function openResults(afterResize) {
  const wasOpen = el.layout.dataset.results === "open";
  el.layout.dataset.results = "open";
  setTimeout(() => {
    mapView.invalidate();
    if (afterResize) afterResize();
  }, wasOpen ? 0 : 300);
}

function closeResults() {
  el.layout.dataset.results = "closed";
  setTimeout(() => mapView.invalidate(), 300);
}

// ------------------------------------------------------------------
// Helpers
// ------------------------------------------------------------------

function sameRoute(a, b) {
  if (!a || !b || !a.nodeIds || !b.nodeIds || a.nodeIds.length !== b.nodeIds.length) return false;
  return a.nodeIds.every((id, i) => id === b.nodeIds[i]);
}

function modeName(id) {
  return (MODES.find((m) => m.id === id) || { name: id }).name;
}

let bannerTimer = null;
function banner(text, duration = 0) {
  clearTimeout(bannerTimer);
  el.banner.textContent = text || "";
  if (text && duration) bannerTimer = setTimeout(() => { el.banner.textContent = ""; }, duration);
}

let busyCount = 0;
function setBusy(on) {
  busyCount = Math.max(0, busyCount + (on ? 1 : -1));
  el.progress.dataset.active = String(busyCount > 0);
}

// ------------------------------------------------------------------
// Engine status
// ------------------------------------------------------------------

async function checkHealth() {
  try {
    await api.health();
    setOnline(true);
  } catch {
    setOnline(false);
  }
}

function setOnline(online) {
  const changed = online !== state.online;
  state.online = online;
  el.status.dataset.state = online ? "online" : "offline";
  el.status.querySelector(".status-text").textContent = online ? "Engine connected" : "Engine offline";
  if (changed) refreshCta();
}

// ------------------------------------------------------------------
// Start
// ------------------------------------------------------------------

async function init() {
  renderModes();
  renderLimits();
  bindControls();
  refreshCta();
  try {
    const { maps } = await api.maps();
    setOnline(true);
    for (const m of maps) state.maps[m.id] = m;
    const patiala = state.maps.patiala;
    if (patiala && !patiala.available) {
      const btn = el.mapSwitch.querySelector('[data-map="patiala"]');
      btn.title = "Patiala map files not found";
    }
    await loadMap(state.map);
  } catch (err) {
    setOnline(false);
    banner(err.message);
  }
  setInterval(checkHealth, 15000);
}

init();
