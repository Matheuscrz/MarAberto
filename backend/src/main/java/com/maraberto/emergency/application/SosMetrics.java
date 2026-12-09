package com.maraberto.emergency.application;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;
import org.springframework.stereotype.Component;

/**
 * Métricas de negócio do SOS (ADR-032).
 *
 * <p>Nomes em notação de pontos; o Prometheus os expõe como
 * {@code sos_time_to_notify_seconds}, {@code sos_opened_total} etc. Chamados
 * sintéticos da sonda não passam por aqui: eles têm métricas próprias.
 */
@Component
public class SosMetrics {

    private final MeterRegistry registry;
    private final Counter created;
    private final Counter dispatchWithoutRecipient;
    private final Timer timeToNotify;
    private final Timer timeToAck;

    public SosMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.created = Counter.builder("sos.opened")
                .description("Chamados SOS reais criados")
                .register(registry);
        this.dispatchWithoutRecipient = Counter.builder("sos.dispatch.without.recipient")
                .description("Chamados SOS sem nenhum destinatário elegível")
                .register(registry);
        this.timeToNotify = Timer.builder("sos.time.to.notify")
                .description("Tempo entre a abertura do SOS e a publicação na outbox")
                .register(registry);
        this.timeToAck = Timer.builder("sos.time.to.ack")
                .description("Tempo entre a abertura do SOS e o ACK do operador")
                .register(registry);
    }

    public void callCreated() {
        created.increment();
    }

    public void dispatchWithoutRecipient() {
        dispatchWithoutRecipient.increment();
    }

    public void dispatchesNotified(int round, int recipients) {
        if (recipients <= 0) {
            return;
        }
        registry.counter("sos.dispatches.by.round", "round", Integer.toString(round))
                .increment(recipients);
    }

    public void escalationOpened(int round) {
        registry.counter("sos.escalation.opened", "round", Integer.toString(round)).increment();
    }

    public void escalationFailure(String reason) {
        registry.counter("sos.escalation.failures", "reason", reason).increment();
    }

    public void timeToNotify(Duration duration) {
        timeToNotify.record(nonNegative(duration));
    }

    public void timeToAck(Duration duration) {
        timeToAck.record(nonNegative(duration));
    }

    private static Duration nonNegative(Duration duration) {
        return duration.isNegative() ? Duration.ZERO : duration;
    }
}
