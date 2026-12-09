import type { OccurrenceCursor, OccurrenceStatus } from "../types.ts";

/**
 * Consulta de ocorrências (`GET /api/v1/occurrences`).
 *
 * <p>Os filtros são aplicados no servidor; o cliente só monta a query string.
 * A paginação é keyset: `beforeOccurredAt` + `beforeNumber` vêm de
 * `cursorParams(nextCursor)` e nunca de um offset.
 */
export interface OccurrenceQuery {
  /** Tamanho da página; o servidor usa 20 quando omitido e limita a 100. */
  readonly limit?: number;
  readonly status?: OccurrenceStatus;
  /** Só o que ainda pede ação: atendimento aberto/em curso ou CIOSP pendente. */
  readonly active?: boolean;
  /** Só as encerradas (desfecho, cancelamento ou falso alarme). */
  readonly closed?: boolean;
  /** Só o que ainda falta transcrever no CIOSP. */
  readonly ciospPending?: boolean;
  /** Início do período do fato (ISO-8601, inclusive). */
  readonly from?: string;
  /** Fim do período do fato (ISO-8601, exclusivo). */
  readonly to?: string;
  /** Localiza a ficha aberta pelo ack de um chamado do SOS. */
  readonly emergencyCallId?: string;
  /** Busca tolerante por número, praia, setor, posto, atendente ou protocolo. */
  readonly q?: string;
  readonly beforeOccurredAt?: string;
  readonly beforeNumber?: number;
}

/** Limite padrão do servidor quando a consulta não pede outro tamanho. */
export const DEFAULT_OCCURRENCE_LIMIT = 20;

/**
 * Serializa a consulta para a query string.
 *
 * <p>Só envia os filtros presentes (booleanos só quando `true`, texto só depois
 * de `trim`) e o cursor apenas quando as duas chaves estão presentes — um
 * `beforeNumber` solto seria rejeitado pelo servidor.
 */
export function buildOccurrenceQuery(query: OccurrenceQuery = {}): string {
  const params = new URLSearchParams();
  params.set("limit", String(query.limit ?? DEFAULT_OCCURRENCE_LIMIT));
  if (query.status) params.set("status", query.status);
  if (query.active) params.set("active", "true");
  if (query.closed) params.set("closed", "true");
  if (query.ciospPending) params.set("ciospPending", "true");
  if (query.from) params.set("from", query.from);
  if (query.to) params.set("to", query.to);
  const search = query.q?.trim();
  if (search) params.set("q", search);
  if (query.emergencyCallId) {
    params.set("emergencyCallId", query.emergencyCallId);
  }
  if (query.beforeOccurredAt && query.beforeNumber !== undefined) {
    params.set("beforeOccurredAt", query.beforeOccurredAt);
    params.set("beforeNumber", String(query.beforeNumber));
  }
  return params.toString();
}

/**
 * Converte o cursor devolvido pelo servidor nos parâmetros da próxima página.
 *
 * <p>Sem cursor não há próxima página: devolve objeto vazio para que a consulta
 * caia na primeira página em vez de repetir a última.
 */
export function cursorParams(
  cursor: OccurrenceCursor | null | undefined,
): Pick<OccurrenceQuery, "beforeOccurredAt" | "beforeNumber"> {
  if (!cursor) return {};
  return {
    beforeOccurredAt: cursor.occurredAt,
    beforeNumber: cursor.number,
  };
}
