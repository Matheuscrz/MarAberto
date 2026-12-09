import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { sortAssignedCalls, sortOpenCalls } from "./sos-order.ts";
import type {
  DispatchAssignedCall,
  DispatchOpenCall,
} from "../types.ts";

function openCall(callId: string, createdAt: string): DispatchOpenCall {
  return {
    callId,
    status: "DISPATCHED",
    latitude: 0,
    longitude: 0,
    accuracyMeters: null,
    createdAt,
    dispatchId: `dispatch-${callId}`,
    round: 1,
    distanceMeters: null,
    positionStale: false,
  };
}

function assignedCall(
  callId: string,
  acknowledgedAt: string,
): DispatchAssignedCall {
  return {
    ...openCall(callId, acknowledgedAt),
    status: "ACKNOWLEDGED",
    acknowledgedAt,
    currentDistanceMeters: null,
    currentPositionAt: null,
    currentPositionStale: false,
  };
}

describe("sos-order", () => {
  it("ordena a fila aberta da mais recente para a mais antiga", () => {
    const sorted = sortOpenCalls([
      openCall("a", "2026-12-09T10:00:00Z"),
      openCall("c", "2026-12-09T12:00:00Z"),
      openCall("b", "2026-12-09T11:00:00Z"),
    ]);

    assert.deepEqual(
      sorted.map((call) => call.callId),
      ["c", "b", "a"],
    );
  });

  it("desempata pelo id quando o instante é o mesmo", () => {
    const sorted = sortOpenCalls([
      openCall("a", "2026-12-09T10:00:00Z"),
      openCall("c", "2026-12-09T10:00:00Z"),
      openCall("b", "2026-12-09T10:00:00Z"),
    ]);

    assert.deepEqual(
      sorted.map((call) => call.callId),
      ["c", "b", "a"],
    );
  });

  it("ordena o atendimento pelo horário do ack", () => {
    const sorted = sortAssignedCalls([
      assignedCall("a", "2026-12-09T10:00:00Z"),
      assignedCall("c", "2026-12-09T12:00:00Z"),
      assignedCall("b", "2026-12-09T11:00:00Z"),
    ]);

    assert.deepEqual(
      sorted.map((call) => call.callId),
      ["c", "b", "a"],
    );
  });

  it("não muta a lista recebida", () => {
    const calls = [
      openCall("a", "2026-12-09T10:00:00Z"),
      openCall("b", "2026-12-09T11:00:00Z"),
    ];

    sortOpenCalls(calls);

    assert.deepEqual(
      calls.map((call) => call.callId),
      ["a", "b"],
    );
  });
});
