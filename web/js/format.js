// Number and name formatting shared by the UI.

export function distance(km) {
  if (km == null || Number.isNaN(km)) return "–";
  if (km < 1) return `${Math.max(10, Math.round(km * 100) * 10)} m`;
  return `${km.toFixed(km < 10 ? 2 : 1)} km`;
}

/** Distance difference without a sign, e.g. "240 m" or "1.4 km". */
export function distanceDelta(km) {
  const a = Math.abs(km);
  if (a < 1) return `${Math.max(10, Math.round(a * 100) * 10)} m`;
  return `${a.toFixed(1)} km`;
}

export function minutes(min) {
  if (min == null || Number.isNaN(min)) return "–";
  if (min < 1) return "< 1 min";
  if (min < 60) return `${Math.round(min)} min`;
  const h = Math.floor(min / 60);
  const m = Math.round(min - h * 60);
  return m ? `${h} h ${m} min` : `${h} h`;
}

export function minutesPrecise(min) {
  if (min == null || Number.isNaN(min)) return "–";
  return min < 10 ? `${min.toFixed(1)} min` : `${Math.round(min)} min`;
}

export function score(v) {
  return v == null || Number.isNaN(v) ? "–" : v.toFixed(1);
}

export function exposure(v) {
  return v == null || Number.isNaN(v) ? "–" : v.toFixed(2);
}

export function integer(n) {
  return n == null ? "–" : Math.round(n).toLocaleString("en-IN");
}

export function ms(v) {
  if (v == null || Number.isNaN(v)) return "–";
  return v < 10 ? `${v.toFixed(2)} ms` : `${v.toFixed(1)} ms`;
}

/**
 * OSM-derived intersection names look like "Mall Road (OSM 123)" or
 * "Junction (OSM 123)". Show a clean name and keep the ID as secondary text.
 */
export function placeName(raw) {
  if (!raw) return "Unnamed point";
  const junction = raw.match(/^Junction \(OSM \d+\)$/);
  if (junction) return "Unnamed junction";
  const osmNode = raw.match(/^OSM node \d+$/);
  if (osmNode) return "Unnamed point";
  return raw.replace(/\s*\(OSM \d+\)$/, "").replace(/^Unnamed (.+) road$/i, "Unnamed $1 road");
}

export function escapeHtml(text) {
  return String(text)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}
