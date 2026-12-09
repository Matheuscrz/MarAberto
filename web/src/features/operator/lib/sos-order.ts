import type { DispatchAssignedCall, DispatchOpenCall } from "../types.ts";

/**
 * Ordem do console do SOS: a mais recente primeiro.
 *
 * <p>O servidor já responde nessa ordem (`created_at DESC, id DESC` na fila e
 * `acknowledged_at DESC, id DESC` no atendimento). O cliente reaplica a mesma
 * regra para que um frame de tempo real, uma reconciliação parcial ou uma
 * mudança de transporte não alterem a lista sem o servidor. O `id` desempata
 * chamados criados/assumidos no mesmo instante.
 */
function newestFirst(
  firstInstant: string,
  secondInstant: string,
  firstId: string,
  secondId: string,
): number {
  const first = Date.parse(firstInstant);
  const second = Date.parse(secondInstant);
  const byInstant =
    (Number.isNaN(second) ? 0 : second) - (Number.isNaN(first) ? 0 : first);
  if (byInstant !== 0) {
    return byInstant;
  }
  return secondId.localeCompare(firstId);
}

/** Fila de disputa: mais recente primeiro, empate por id decrescente. */
export function sortOpenCalls(
  calls: readonly DispatchOpenCall[],
): DispatchOpenCall[] {
  return [...calls].sort((first, second) =>
    newestFirst(
      first.createdAt,
      second.createdAt,
      first.callId,
      second.callId,
    ),
  );
}

/** Atendimento em curso: assumido mais recentemente primeiro. */
export function sortAssignedCalls(
  calls: readonly DispatchAssignedCall[],
): DispatchAssignedCall[] {
  return [...calls].sort((first, second) =>
    newestFirst(
      first.acknowledgedAt,
      second.acknowledgedAt,
      first.callId,
      second.callId,
    ),
  );
}
