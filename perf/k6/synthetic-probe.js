import http from "k6/http";
import ws from "k6/ws";
import { check, sleep } from "k6";
import { Counter, Trend } from "k6/metrics";

/**
 * Cliente da sonda sintética isolada do SOS (ADR-032).
 *
 * Conecta como operador de probe no STOMP (/user/queue/sos), mede a latência
 * entre a abertura sintética e a chegada do frame e confirma o recebimento em
 * POST /api/v1/dispatch/calls/{callId}/ack.
 *
 * Uso:
 *   k6 run -e BASE_URL=http://localhost:8080 \
 *          -e PROBE_IDENTIFIER=probe@maraberto.dev \
 *          -e PROBE_PASSWORD='...' \
 *          -e DURATION=15m \
 *          perf/k6/synthetic-probe.js
 *
 * Para exportar métricas para Prometheus, execute o k6 com
 * `-o experimental-prometheus-rw` (K6_PROMETHEUS_RW_SERVER_URL).
 */

const BASE_URL = (__ENV.BASE_URL || "http://localhost:8080").replace(/\/$/, "");
const WS_URL = BASE_URL.replace(/^http/, "ws") + "/ws";
const PROBE_IDENTIFIER = __ENV.PROBE_IDENTIFIER || "probe@maraberto.dev";
const PROBE_PASSWORD = __ENV.PROBE_PASSWORD || "";
const DURATION = __ENV.DURATION || "5m";
const SESSION_WINDOW_MS = Number(__ENV.SESSION_WINDOW_MS || "240000");

const probeFrames = new Counter("synthetic_probe_frames_received");
const probeAcks = new Counter("synthetic_probe_acks_ok");
const probeAckFailures = new Counter("synthetic_probe_acks_failed");
const probeDeliveryLatency = new Trend("synthetic_probe_delivery_ms", true);

export const options = {
  scenarios: {
    probe_listener: {
      executor: "constant-vus",
      vus: 1,
      duration: DURATION,
    },
  },
};

function login() {
  if (!PROBE_PASSWORD) {
    console.error("PROBE_PASSWORD não configurada para o cliente da sonda sintética");
    return null;
  }
  const res = http.post(
    `${BASE_URL}/api/v1/auth/login`,
    JSON.stringify({ identifier: PROBE_IDENTIFIER, password: PROBE_PASSWORD }),
    { headers: { "Content-Type": "application/json" } },
  );
  if (res.status !== 200) {
    console.error(`Falha no login da sonda: status=${res.status}`);
    return null;
  }
  return res.json()?.accessToken ?? null;
}

function acknowledgeCall(token, callId) {
  const res = http.post(
    `${BASE_URL}/api/v1/dispatch/calls/${callId}/ack`,
    null,
    {
      headers: {
        Authorization: `Bearer ${token}`,
        "Content-Type": "application/json",
      },
      tags: { endpoint: "synthetic_probe_ack" },
    },
  );
  if (res.status === 200) {
    probeAcks.add(1);
    return;
  }
  probeAckFailures.add(1);
  console.warn(`ACK sintético falhou para callId=${callId}: status=${res.status}`);
}

function handleStompFrame(msg, socket, subscribeFrame, token) {
  if (msg.startsWith("CONNECTED")) {
    socket.send(subscribeFrame);
    return;
  }
  if (!msg.startsWith("MESSAGE")) {
    return;
  }
  const bodyStart = msg.indexOf("\n\n");
  if (bodyStart === -1) {
    return;
  }
  const raw = msg.slice(bodyStart + 2);
  const cleanRaw = raw.endsWith("\u0000") ? raw.slice(0, -1) : raw;
  try {
    const payload = JSON.parse(cleanRaw);
    if (!payload?.callId || payload?.status !== "DISPATCHED") {
      return;
    }
    probeFrames.add(1);
    if (payload.occurredAt) {
      const delta = Date.now() - Date.parse(payload.occurredAt);
      if (Number.isFinite(delta) && delta >= 0) {
        probeDeliveryLatency.add(delta);
      }
    }
    acknowledgeCall(token, payload.callId);
  } catch {
    // Frame não-JSON ignorado.
  }
}

export default function runSyntheticProbe() {
  const token = login();
  if (!token) {
    sleep(5);
    return;
  }

  const connectFrame =
    `CONNECT\naccept-version:1.2\nhost:localhost\nAuthorization:Bearer ${token}\n\n\u0000`;
  const subscribeFrame =
    `SUBSCRIBE\nid:sub-sos-probe\ndestination:/user/queue/sos\n\n\u0000`;

  const res = ws.connect(WS_URL, {}, (socket) => {
    socket.on("open", () => {
      socket.send(connectFrame);
    });
    socket.on("message", (msg) => {
      handleStompFrame(msg, socket, subscribeFrame, token);
    });
    socket.setTimeout(() => {
      socket.close();
    }, SESSION_WINDOW_MS);
  });

  check(res, { "ws upgrade 101": (r) => r?.status === 101 });
  sleep(1);
}
