import assert from "node:assert/strict";
import { describe, it } from "node:test";
import {
  appendOccurrencePage,
  mergeFirstOccurrencePage,
} from "./occurrence-pagination.ts";
import type { Occurrence, OccurrencePage } from "../types.ts";

function occurrence(id: string): Occurrence {
  return { id } as Occurrence;
}

function page(ids: readonly string[]): OccurrencePage {
  return {
    items: ids.map(occurrence),
    nextCursor: ids.length > 0 ? { occurredAt: "2026-12-09T10:00:00Z", number: 1 } : null,
    hasMore: ids.length > 0,
  };
}

describe("occurrence-pagination", () => {
  it("coloca a primeira página fresca na frente e mantém as antigas", () => {
    const merged = mergeFirstOccurrencePage(
      [occurrence("a"), occurrence("b"), occurrence("c")],
      page(["c", "d"]),
    );

    assert.deepEqual(
      merged.map((item) => item.id),
      ["c", "d", "a", "b"],
    );
  });

  it("usa a página como lista quando ainda não há nada carregado", () => {
    const merged = mergeFirstOccurrencePage([], page(["a", "b"]));

    assert.deepEqual(
      merged.map((item) => item.id),
      ["a", "b"],
    );
  });

  it("anexa a próxima página sem duplicar registros já carregados", () => {
    const merged = appendOccurrencePage(
      [occurrence("a"), occurrence("b")],
      page(["b", "c", "d"]),
    );

    assert.deepEqual(
      merged.map((item) => item.id),
      ["a", "b", "c", "d"],
    );
  });

  it("devolve a lista atual quando a página vem vazia", () => {
    const current = [occurrence("a")];

    assert.equal(appendOccurrencePage(current, page([])), current);
  });

  it("não muta as listas recebidas", () => {
    const current = [occurrence("a")];
    const incoming = page(["b"]);

    appendOccurrencePage(current, incoming);
    mergeFirstOccurrencePage(current, incoming);

    assert.deepEqual(
      current.map((item) => item.id),
      ["a"],
    );
    assert.deepEqual(
      incoming.items.map((item) => item.id),
      ["b"],
    );
  });
});
