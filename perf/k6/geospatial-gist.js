import http from "k6/http";
import { check, sleep } from "k6";
import { Rate, Trend } from "k6/metrics";

/**
 * Estresse geoespacial (ST_DWithin + índice GiST) com coordenadas distribuídas
 * ao longo de uma grade costeira para evitar cache hit artificial de 120s no
 * BeachMapQueryService e exercitar diretamente o PostgreSQL/PostGIS.
 *
 * Uso:
 *   k6 run -e BASE_URL=http://localhost:8080 \
 *          -e CENTER_LAT=-10.985 -e CENTER_LON=-37.048 \
 *          perf/k6/geospatial-gist.js
 */

const BASE_URL = (__ENV.BASE_URL || "http://localhost:8080").replace(/\/$/, "");
const CENTER_LAT = Number(__ENV.CENTER_LAT || "-10.985");
const CENTER_LON = Number(__ENV.CENTER_LON || "-37.048");
const SPREAD_DEG = Number(__ENV.SPREAD_DEG || "0.8");

const readLatency = new Trend("read_latency", true);
const errors = new Rate("errors");

export const options = {
  scenarios: {
    geospatial_nearby: {
      executor: "ramping-vus",
      startVUs: 5,
      stages: [
        { duration: "20s", target: 25 },
        { duration: "60s", target: 60 },
        { duration: "20s", target: 0 },
      ],
      exec: "queryNearbyAndRiskZones",
    },
  },
  thresholds: {
    read_latency: ["p(95)<400", "p(99)<1000"],
    http_req_failed: ["rate<0.01"],
    errors: ["rate<0.01"],
  },
};

const RADII = [2000, 5000, 15000, 30000];

function randomCoord(center, spread) {
  return Number((center + (Math.random() - 0.5) * spread).toFixed(4));
}

export function queryNearbyAndRiskZones() {
  const lat = randomCoord(CENTER_LAT, SPREAD_DEG);
  const lon = randomCoord(CENTER_LON, SPREAD_DEG);
  const radius = RADII[Math.floor(Math.random() * RADII.length)];

  const nearbyRes = http.get(
    `${BASE_URL}/api/v1/public/beaches/nearby?lat=${lat}&lon=${lon}&radiusM=${radius}`,
    { tags: { endpoint: "public_beaches_nearby_gist" } },
  );
  readLatency.add(nearbyRes.timings.duration);
  const okNearby = check(nearbyRes, {
    "nearby 200": (r) => r.status === 200,
  });

  const minLon = (lon - 0.15).toFixed(4);
  const minLat = (lat - 0.15).toFixed(4);
  const maxLon = (lon + 0.15).toFixed(4);
  const maxLat = (lat + 0.15).toFixed(4);
  const riskRes = http.get(
    `${BASE_URL}/api/v1/public/risk-zones?bbox=${minLon},${minLat},${maxLon},${maxLat}`,
    { tags: { endpoint: "public_risk_zones_bbox" } },
  );
  readLatency.add(riskRes.timings.duration);
  const okRisk = check(riskRes, {
    "risk-zones 200": (r) => r.status === 200,
  });

  if (!okNearby || !okRisk) {
    errors.add(1);
  }
  sleep(0.2);
}
