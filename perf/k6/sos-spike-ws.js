import http from "k6/http";
import ws from "k6/ws";
import { check, sleep } from "k6";
import { Counter, Rate, Trend } from "k6/metrics";

/**
 * Pico de SOS simultâneos + validação end-to-end de entrega em tempo real via
 * Transactional Outbox -> RabbitMQ -> WebSocket STOMP (/user/queue/sos).
 *
 * Uso recomendado (ambiente de homologação com profile `prod,rabbit`):
 *   k6 run -e BASE_URL=http://localhost:8080 \
 *          -e OPERATOR_IDENTIFIER=gv@maraberto.dev \
 *          -e OPERATOR_PASSWORD='...' \
 *          -e SOS_PEAK_RPS=15 \
 *          perf/k6/sos-spike-ws.js
 *
 * Nota: Em homologação, defina SOS_RATE_LIMIT_ENABLED=false para medir a
 * capacidade real de escrita/outbox, ou mantenha true para validar o 429
 * (separado em `sos_rate_limited`).
 */

const BASE_URL = (__ENV.BASE_URL || "http://localhost:8080").replace(/\/$/, "");
const WS_URL = BASE_URL.replace(/^http/, "ws") + "/ws";
const OPERATOR_IDENTIFIER = __ENV.OPERATOR_IDENTIFIER || "gv@maraberto.dev";
const OPERATOR_PASSWORD = __ENV.OPERATOR_PASSWORD || "maraberto";
const LAT = Number(__ENV.LAT || "-10.985");
const LON = Number(__ENV.LON || "-37.048");
const SOS_PEAK_RPS = Number(__ENV.SOS_PEAK_RPS || "10");

const sosCreated = new Counter("sos_created");
const sosRateLimited = new Counter("sos_rate_limited");
const wsSosReceived = new Counter("ws_sos_received");
const sosWriteLatency = new Trend("sos_write_latency", true);
const sosDeliveryLatency = new Trend("sos_delivery_latency", true);
const errors = new Rate("errors");

export const options = {
  scenarios: {
    operator_stomp_listener: {
      executor: "constant-vus",
      vus: 1,
      duration: "90s",
      exec: "listenStomp",
    },
    sos_spike: {
      executor: "ramping-arrival-rate",
      startRate: 1,
      timeUnit: "1s",
      preAllocatedVUs: 20,
      maxVUs: 80,
      startTime: "5s",
      stages: [
        { duration: "15s", target: Math.max(2, Math.floor(SOS_PEAK_RPS / 2)) },
        { duration: "30s", target: SOS_PEAK_RPS },
        { duration: "20s", target: 2 },
        { duration: "10s", target: 0 },
      ],
      exec: "triggerSos",
    },
  },
  thresholds: {
    sos_write_latency: ["p(95)<500", "p(99)<1200"],
    errors: ["rate<0.01"],
  },
};

function uuidV4() {
  return "xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx".replace(/[xy]/g, (c) => {
    const r = Math.trunc(Math.random() * 16);
    const v = c === "x" ? r : (r & 0x3) | 0x8;
    return v.toString(16);
  });
}

function jitter(base, spreadDeg) {
  return Number((base + (Math.random() - 0.5) * spreadDeg).toFixed(6));
}

export function setup() {
  const loginRes = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ identifier: OPERATOR_IDENTIFIER, password: OPERATOR_PASSWORD }),
    { headers: { "Content-Type": "application/json" } },
  );
  if (loginRes.status !== 200) {
    return { token: null };
  }
  const body = loginRes.json();
  const token = body?.accessToken ?? null;
  if (token) {
    // Abre plantão livre na área de teste para que o operador seja destinatário do SOS.
    http.post(
      `${BASE_URL}/api/v1/operations/shifts/start`,
      JSON.stringify({ latitude: LAT, longitude: LON }),
      {
        headers: {
          "Content-Type": "application/json",
          Authorization: `Bearer ${token}`,
        },
      },
    );
  }
  return { token };
}

function recordSosDeliveryLatency(msg) {
  const bodyStart = msg.indexOf("\n\n");
  if (bodyStart === -1) {
    return;
  }
  const raw = msg.slice(bodyStart + 2);
  const cleanRaw = raw.endsWith("\u0000") ? raw.slice(0, -1) : raw;
  try {
    const payload = JSON.parse(cleanRaw);
    if (!payload?.createdAt) {
      return;
    }
    const delta = Date.now() - Date.parse(payload.createdAt);
    if (Number.isFinite(delta) && delta >= 0) {
      sosDeliveryLatency.add(delta);
    }
  } catch {
    // Frame não-JSON ignorado.
  }
}

function handleStompMessage(msg, socket, subscribeFrame) {
  if (msg.startsWith("CONNECTED")) {
    socket.send(subscribeFrame);
    return;
  }
  if (msg.startsWith("MESSAGE")) {
    wsSosReceived.add(1);
    recordSosDeliveryLatency(msg);
  }
}

export function listenStomp(data) {
  if (!data?.token) {
    sleep(5);
    return;
  }
  const connectFrame =
    `CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer ${data.token}\n\n\u0000`;
  const subscribeFrame =
    `SUBSCRIBE\nid:sub-sos-k6\ndestination:/user/queue/sos\n\n\u0000`;

  const res = ws.connect(WS_URL, {}, (socket) => {
    socket.on("open", () => {
      socket.send(connectFrame);
    });
    socket.on("message", (msg) => {
      handleStompMessage(msg, socket, subscribeFrame);
    });
    socket.setTimeout(() => {
      socket.close();
    }, 85_000);
  });

  check(res, { "ws upgrade 101": (r) => r?.status === 101 });
}

export function triggerSos() {
  const payload = JSON.stringify({
    clientRequestId: uuidV4(),
    latitude: jitter(LAT, 0.015),
    longitude: jitter(LON, 0.015),
    accuracyMeters: 12.0,
  });

  const res = http.post(`${BASE_URL}/api/v1/emergency-calls`, payload, {
    headers: { "Content-Type": "application/json" },
    tags: { endpoint: "sos_spike" },
  });

  sosWriteLatency.add(res.timings.duration);

  if (res.status === 201) {
    sosCreated.add(1);
  } else if (res.status === 429) {
    sosRateLimited.add(1);
  } else {
    errors.add(1);
  }

  check(res, {
    "sos status 201 ou 429": (r) => r.status === 201 || r.status === 429,
  });
}
