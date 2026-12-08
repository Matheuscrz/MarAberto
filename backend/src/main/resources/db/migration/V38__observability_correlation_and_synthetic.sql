-- V38: correlação durável e chamados sintéticos (observabilidade do SOS, ADR-032).
--
-- `correlation_id` nasce no TraceIdFilter (trace da abertura) e atravessa
-- emergency_calls -> emergency_outbox_events -> RabbitMQ -> STOMP/Push -> ACK.
-- `synthetic` isola a sonda de observabilidade das consultas operacionais, dos
-- gauges de negócio e da abertura de ocorrências.

ALTER TABLE emergency_calls
    ADD COLUMN correlation_id VARCHAR(64),
    ADD COLUMN synthetic BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE emergency_outbox_events
    ADD COLUMN correlation_id VARCHAR(64);

COMMENT ON COLUMN emergency_calls.correlation_id IS
    'Identificador da operação do SOS (trace da abertura). Nunca usar como label de métrica.';
COMMENT ON COLUMN emergency_calls.synthetic IS
    'Chamado da sonda de observabilidade (ADR-032): excluído das consultas operacionais e dos gauges de negócio.';
COMMENT ON COLUMN emergency_outbox_events.correlation_id IS
    'Correlação herdada do chamado para reconstruir o ciclo do SOS nos logs e na publicação.';

-- Busca de um ciclo completo por correlationId (logs/dashboards e suporte).
CREATE INDEX idx_emergency_calls_correlation
    ON emergency_calls (correlation_id)
    WHERE correlation_id IS NOT NULL;

-- Gauge sos_unacked_current: evita varrer chamados sintéticos da sonda.
CREATE INDEX idx_emergency_calls_unacked
    ON emergency_calls (created_at)
    WHERE status = 'DISPATCHED' AND synthetic = FALSE;

CREATE INDEX idx_emergency_outbox_correlation
    ON emergency_outbox_events (correlation_id)
    WHERE correlation_id IS NOT NULL;
