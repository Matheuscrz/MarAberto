package com.maraberto.emergency.application;

import java.time.Instant;
import java.util.UUID;

/**
 * Evento interno da outbox para a sonda sintética (ADR-032).
 *
 * <p>Usa tipo próprio para que o publicador não contamine
 * {@code sos_time_to_notify_seconds} nem as métricas de negócio.
 */
record SyntheticProbeDispatched(
        UUID callId,
        UUID dispatchId,
        UUID recipientUserId,
        int round,
        Instant occurredAt) {
}
