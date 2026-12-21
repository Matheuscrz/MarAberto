/**
 * Executa polling periódico consciente de visibilidade da aba e conectividade,
 * evitando cadeias duplicadas de timers e sobreposição de requisições.
 *
 * - Pausa completamente quando `document.hidden === true` (sem acordar timers em background).
 * - Garante no máximo uma execução em voo; se `visibilitychange`/`online` disparar
 *   durante uma execução em voo, agenda apenas uma nova execução ao término.
 * - Cancela sempre o timer anterior antes de agendar o próximo.
 */
export function startVisibilityPolling(
  task: () => Promise<void>,
  intervalMs: number,
): () => void {
  let disposed = false;
  let timer = 0;
  let inFlight = false;
  let rerunRequested = false;

  const clearTimer = () => {
    if (timer !== 0) {
      window.clearTimeout(timer);
      timer = 0;
    }
  };

  const schedule = () => {
    clearTimer();
    if (disposed || document.hidden) return;
    timer = window.setTimeout(() => {
      timer = 0;
      void run();
    }, intervalMs);
  };

  const run = async () => {
    if (disposed || document.hidden) return;
    if (inFlight) {
      rerunRequested = true;
      return;
    }
    clearTimer();
    inFlight = true;
    try {
      await task();
    } finally {
      inFlight = false;
      if (!disposed) {
        if (rerunRequested && !document.hidden) {
          rerunRequested = false;
          void run();
        } else {
          schedule();
        }
      }
    }
  };

  const onVisibleOrOnline = () => {
    if (disposed || document.hidden) {
      clearTimer();
      return;
    }
    void run();
  };

  void run();
  document.addEventListener("visibilitychange", onVisibleOrOnline);
  window.addEventListener("online", onVisibleOrOnline);

  return () => {
    disposed = true;
    clearTimer();
    document.removeEventListener("visibilitychange", onVisibleOrOnline);
    window.removeEventListener("online", onVisibleOrOnline);
  };
}
