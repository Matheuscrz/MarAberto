import type { Occurrence, OccurrencePage } from "../types.ts";

/**
 * Reconciliação da primeira página (polling).
 *
 * <p>A página fresca vem do servidor e entra na frente; as já carregadas que
 * não vieram nela continuam no fim (páginas antigas do cursor). O `id` evita
 * duplicar uma ocorrência que mudou de posição entre duas consultas.
 */
export function mergeFirstOccurrencePage(
  current: readonly Occurrence[],
  page: OccurrencePage,
): readonly Occurrence[] {
  if (current.length === 0) {
    return page.items;
  }
  const fresh = new Set(page.items.map((occurrence) => occurrence.id));
  return [
    ...page.items,
    ...current.filter((occurrence) => !fresh.has(occurrence.id)),
  ];
}

/**
 * Anexa a página seguinte do cursor preservando a ordem já na tela.
 *
 * <p>O keyset não repete registros, mas uma ocorrência encerrada entre duas
 * consultas pode reaparecer: o `id` mantém a lista idempotente.
 */
export function appendOccurrencePage(
  current: readonly Occurrence[],
  page: OccurrencePage,
): readonly Occurrence[] {
  if (page.items.length === 0) {
    return current;
  }
  const known = new Set(current.map((occurrence) => occurrence.id));
  return [
    ...current,
    ...page.items.filter((occurrence) => !known.has(occurrence.id)),
  ];
}
