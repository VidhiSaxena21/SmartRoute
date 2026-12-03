// Thin client for the SmartRoute Java API. Every route, explanation and metric
// shown in the page comes from these calls; nothing is computed in the browser
// except simple differences between two numbers the server returned.

async function getJson(path, params = {}) {
  const query = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null && value !== "") query.set(key, value);
  }
  const url = query.toString() ? `${path}?${query}` : path;

  let response;
  try {
    response = await fetch(url, { headers: { Accept: "application/json" } });
  } catch {
    throw new ApiError("Can't reach the routing engine. Check that SmartRouteServer is running.", 0);
  }

  let body = null;
  try {
    body = await response.json();
  } catch {
    // fall through: handled below
  }
  if (!response.ok) {
    const message = body && body.error ? body.error : `The engine returned an error (${response.status}).`;
    throw new ApiError(message, response.status);
  }
  if (body === null) throw new ApiError("The engine sent a response the page couldn't read.", response.status);
  return body;
}

export class ApiError extends Error {
  constructor(message, status) {
    super(message);
    this.status = status;
  }
}

export const api = {
  health: () => getJson("/api/health"),
  maps: () => getJson("/api/maps"),
  nodes: (map) => getJson("/api/nodes", { map }),
  roads: (map) => getJson("/api/roads", { map }),
  route: (params) => getJson("/api/route", params),
};
