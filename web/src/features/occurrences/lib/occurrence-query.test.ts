import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  DEFAULT_OCCURRENCE_LIMIT,
  buildOccurrenceQuery,
  cursorParams,
  type OccurrenceQuery,
} from "./occurrence-query.ts";

function params(query: OccurrenceQuery = {}): URLSearchParams {
  return new URLSearchParams(buildOccurrenceQuery(query));
}

describe("occurrence-query", () => {
  it("usa o limite padrão quando a consulta não informa outro", () => {
    const query = params();

    assert.equal(query.get("limit"), String(DEFAULT_OCCURRENCE_LIMIT));
    assert.equal([...query.keys()].length, 1);
  });

  it("serializa todos os filtros do servidor", () => {
    const query = params({
      limit: 50,
      status: "CLOSED",
      active: true,
      closed: true,
      ciospPending: true,
      from: "2026-12-01T00:00:00.000Z",
      to: "2026-12-10T00:00:00.000Z",
      q: "  praia grande  ",
      emergencyCallId: "call-123",
    });

    assert.equal(query.get("limit"), "50");
    assert.equal(query.get("status"), "CLOSED");
    assert.equal(query.get("active"), "true");
    assert.equal(query.get("closed"), "true");
    assert.equal(query.get("ciospPending"), "true");
    assert.equal(query.get("from"), "2026-12-01T00:00:00.000Z");
    assert.equal(query.get("to"), "2026-12-10T00:00:00.000Z");
    assert.equal(query.get("q"), "praia grande");
    assert.equal(query.get("emergencyCallId"), "call-123");
  });

  it("omite filtros falsos ou em branco", () => {
    const query = params({
      active: false,
      closed: false,
      ciospPending: false,
      q: "   ",
    });

    assert.equal(query.has("active"), false);
    assert.equal(query.has("closed"), false);
    assert.equal(query.has("ciospPending"), false);
    assert.equal(query.has("q"), false);
  });

  it("só envia o cursor quando occurredAt e number estão presentes", () => {
    const complete = params({
      beforeOccurredAt: "2026-12-09T10:00:00.000Z",
      beforeNumber: 42,
    });
    assert.equal(
      complete.get("beforeOccurredAt"),
      "2026-12-09T10:00:00.000Z",
    );
    assert.equal(complete.get("beforeNumber"), "42");

    const partial = params({ beforeOccurredAt: "2026-12-09T10:00:00.000Z" });
    assert.equal(partial.has("beforeOccurredAt"), false);
    assert.equal(partial.has("beforeNumber"), false);
  });

  it("converte o cursor do servidor nos parâmetros da próxima página", () => {
    assert.deepEqual(cursorParams(null), {});
    assert.deepEqual(cursorParams(undefined), {});
    assert.deepEqual(
      cursorParams({ occurredAt: "2026-12-09T10:00:00.000Z", number: 7 }),
      { beforeOccurredAt: "2026-12-09T10:00:00.000Z", beforeNumber: 7 },
    );
  });
});
