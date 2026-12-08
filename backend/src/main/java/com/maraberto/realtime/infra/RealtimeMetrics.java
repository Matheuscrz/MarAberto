package com.maraberto.realtime.infra;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.QueueInformation;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Métricas do transporte do SOS: push, retry e DLQ (ADR-032).
 *
 * <p>Os contadores são incrementados no caminho da falha. A profundidade das
 * DLQs é consultada no broker por job, nunca no scrape. Com o RabbitMQ
 * desligado, os gauges de fila não são registrados.
 */
@Component
public class RealtimeMetrics {

    private static final Logger log = LoggerFactory.getLogger(RealtimeMetrics.class);

    private final MeterRegistry registry;
    private final AmqpAdmin amqpAdmin;
    private final Map<String, AtomicLong> dlqDepth = new LinkedHashMap<>();

    public RealtimeMetrics(
            MeterRegistry registry,
            ObjectProvider<AmqpAdmin> amqpAdminProvider,
            @Value("${maraberto.realtime.rabbit.enabled:true}") boolean rabbitEnabled) {
        this.registry = registry;
        this.amqpAdmin = rabbitEnabled ? amqpAdminProvider.getIfAvailable() : null;
        if (amqpAdmin != null) {
            registerDlqDepth(RabbitSosTopologyConfig.QUEUE_REALTIME_DLQ);
            registerDlqDepth(RabbitSosTopologyConfig.QUEUE_PUSH_DLQ);
        }
    }

    public void pushFailure(String channel) {
        registry.counter("push.delivery.failures", "channel", channel).increment();
    }

    public void retry(String queue) {
        registry.counter("sos.amqp.retry", "queue", queue).increment();
    }

    public void dlq(String queue) {
        registry.counter("sos.amqp.dlq", "queue", queue).increment();
    }

    @Scheduled(fixedDelayString = "${maraberto.observability.metrics.refresh-interval-ms:10000}")
    public void refresh() {
        if (amqpAdmin == null) {
            return;
        }
        dlqDepth.forEach((queue, value) -> {
            try {
                QueueInformation information = amqpAdmin.getQueueInfo(queue);
                if (information != null) {
                    value.set(information.getMessageCount());
                }
            } catch (RuntimeException exception) {
                // Broker fora: mantém o último valor e tenta no próximo ciclo.
                log.debug("Falha ao ler a profundidade da fila {}: {}",
                        queue, exception.getClass().getSimpleName());
            }
        });
    }

    private void registerDlqDepth(String queue) {
        AtomicLong value = new AtomicLong();
        dlqDepth.put(queue, value);
        Gauge.builder("amqp.dlq.depth", value, AtomicLong::get)
                .description("Mensagens paradas na DLQ")
                .tag("queue", queue)
                .register(registry);
    }
}
